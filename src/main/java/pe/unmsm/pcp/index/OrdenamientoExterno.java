package pe.unmsm.pcp.index;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/**
 * Ordenamiento externo iterativo de dos vías sobre disco usando RandomAccessFile.
 * Memoria de trabajo acotada por trabajador: <= 48 KiB de buffers (límite: 64 KiB).
 */
public final class OrdenamientoExterno {
    private static final int TAM_BLOQUE_INICIAL = 32 * 1024;
    private static final int TAM_BUFFER_MERGE = 16 * 1024;

    private OrdenamientoExterno() { }

    /**
     * Ordena un archivo de entradas crudas (sin cabecera) y escribe el resultado
     * ordenado (sin cabecera) en archivoSalida. Rechaza IDs duplicados si tipo == TIPO_ID.
     */
    public static long ordenarArchivoCrudo(int tipo, File archivoCrudo,
            File archivoSalida, File dirTemp, String prefijo)
            throws IOException, InterruptedException {
        int tamEntrada = ArchivoIndice.bytesPorEntrada(tipo);
        long longitud = archivoCrudo.length();
        if (longitud % tamEntrada != 0) {
            throw new IOException("Archivo temporal desalineado: " + longitud
                    + " bytes para entradas de " + tamEntrada + " bytes");
        }
        long totalEntradas = longitud / tamEntrada;
        if (totalEntradas == 0) {
            try (RandomAccessFile rafOut = new RandomAccessFile(archivoSalida, "rw")) {
                rafOut.setLength(0L);
            }
            return 0L;
        }

        int entradasPorBloque = TAM_BLOQUE_INICIAL / tamEntrada;
        File tmpA = new File(dirTemp, prefijo + "-runA.tmp");
        File tmpB = new File(dirTemp, prefijo + "-runB.tmp");

        try {
            // Fase 1: generar corridas iniciales ordenadas en bloques de <= 32 KiB
            generarCorridasIniciales(tipo, tamEntrada, entradasPorBloque, archivoCrudo, tmpA);

            // Fase 2: fusión iterativa de dos vías duplicando tamaño de corrida
            long tamCorrida = entradasPorBloque;
            File origen = tmpA;
            File destino = tmpB;

            while (tamCorrida < totalEntradas) {
                verificarInterrupcion();
                fusionarPasada(tipo, tamEntrada, origen, destino, totalEntradas, tamCorrida);
                File aux = origen;
                origen = destino;
                destino = aux;
                tamCorrida = tamCorrida * 2L;
            }

            copiarArchivo(origen, archivoSalida);
            return totalEntradas;
        } finally {
            tmpA.delete();
            tmpB.delete();
        }
    }

    /**
     * Fusiona dos rangos ordenados de dos archivos (o del mismo archivo) escribiendo
     * el resultado ordenado en archivoSalida a partir de offsetSalida.
     */
    public static long fusionarRangosOrdenados(int tipo,
            File archivoA, long offsetA, long entradasA,
            File archivoB, long offsetB, long entradasB,
            File archivoSalida, long offsetSalida) throws IOException, InterruptedException {
        int tamEntrada = ArchivoIndice.bytesPorEntrada(tipo);
        int capBuf = (TAM_BUFFER_MERGE / tamEntrada) * tamEntrada;
        byte[] bufA = new byte[capBuf];
        byte[] bufB = new byte[capBuf];
        byte[] bufOut = new byte[capBuf];

        try (RandomAccessFile rafA = new RandomAccessFile(archivoA, "r");
             RandomAccessFile rafB = new RandomAccessFile(archivoB, "r");
             RandomAccessFile rafOut = new RandomAccessFile(archivoSalida, "rw")) {

            rafA.seek(offsetA);
            rafB.seek(offsetB);
            rafOut.seek(offsetSalida);

            long restA = entradasA;
            long restB = entradasB;
            int posA = 0, limA = 0;
            int posB = 0, limB = 0;
            int posOut = 0;
            long escritas = 0;

            while (restA > 0 || restB > 0) {
                verificarInterrupcion();
                if (restA > 0 && posA == limA) {
                    int aLeer = (int) Math.min(restA, capBuf / tamEntrada) * tamEntrada;
                    rafA.readFully(bufA, 0, aLeer);
                    posA = 0;
                    limA = aLeer;
                }
                if (restB > 0 && posB == limB) {
                    int aLeer = (int) Math.min(restB, capBuf / tamEntrada) * tamEntrada;
                    rafB.readFully(bufB, 0, aLeer);
                    posB = 0;
                    limB = aLeer;
                }

                boolean tomarA;
                if (restA == 0) {
                    tomarA = false;
                } else if (restB == 0) {
                    tomarA = true;
                } else {
                    int cmp = ArchivoIndice.compararEntradas(tipo, bufA, posA, bufB, posB);
                    if (cmp == 0 && tipo == ArchivoIndice.TIPO_ID) {
                        long idDup = ArchivoIndice.leerLong(bufA, posA);
                        throw new IOException("ID duplicado detectado en índice primario: " + idDup);
                    }
                    tomarA = (cmp <= 0);
                }

                if (tomarA) {
                    System.arraycopy(bufA, posA, bufOut, posOut, tamEntrada);
                    posA += tamEntrada;
                    restA--;
                } else {
                    System.arraycopy(bufB, posB, bufOut, posOut, tamEntrada);
                    posB += tamEntrada;
                    restB--;
                }
                posOut += tamEntrada;
                escritas++;

                if (posOut == capBuf) {
                    rafOut.write(bufOut, 0, posOut);
                    posOut = 0;
                }
            }

            if (posOut > 0) {
                rafOut.write(bufOut, 0, posOut);
            }
            return escritas;
        }
    }

    private static void generarCorridasIniciales(int tipo, int tamEntrada,
            int entradasPorBloque, File archivoCrudo, File archivoCorridas)
            throws IOException, InterruptedException {
        byte[] bloque = new byte[entradasPorBloque * tamEntrada];
        byte[] temp = new byte[tamEntrada];

        try (RandomAccessFile rafIn = new RandomAccessFile(archivoCrudo, "r");
             RandomAccessFile rafOut = new RandomAccessFile(archivoCorridas, "rw")) {
            rafOut.setLength(0L);
            long restantes = rafIn.length() / tamEntrada;

            while (restantes > 0) {
                verificarInterrupcion();
                int cantidad = (int) Math.min(restantes, entradasPorBloque);
                int bytes = cantidad * tamEntrada;
                rafIn.readFully(bloque, 0, bytes);

                ordenarBloqueHeapsort(tipo, bloque, cantidad, tamEntrada, temp);
                if (tipo == ArchivoIndice.TIPO_ID) {
                    verificarSinIdDuplicado(bloque, cantidad, tamEntrada);
                }

                rafOut.write(bloque, 0, bytes);
                restantes -= cantidad;
            }
        }
    }

    private static void fusionarPasada(int tipo, int tamEntrada,
            File origen, File destino, long totalEntradas, long tamCorrida)
            throws IOException, InterruptedException {
        try (RandomAccessFile rafLimpiar = new RandomAccessFile(destino, "rw")) {
            rafLimpiar.setLength(0L);
        }

        long inicio = 0;
        while (inicio < totalEntradas) {
            verificarInterrupcion();
            long entradasA = Math.min(tamCorrida, totalEntradas - inicio);
            long inicioB = inicio + entradasA;
            long entradasB = Math.min(tamCorrida, totalEntradas - inicioB);

            long offsetA = inicio * tamEntrada;
            long offsetB = inicioB * tamEntrada;
            fusionarRangosOrdenados(tipo,
                    origen, offsetA, entradasA,
                    origen, offsetB, entradasB,
                    destino, offsetA);

            inicio += entradasA + entradasB;
        }
    }

    /** Heapsort iterativo in-place sobre un bloque de entradas de tamaño fijo (O(1) extra). */
    private static void ordenarBloqueHeapsort(int tipo, byte[] bloque,
            int n, int tamEntrada, byte[] temp) {
        for (int i = n / 2 - 1; i >= 0; i--) {
            hundir(tipo, bloque, n, i, tamEntrada, temp);
        }
        for (int fin = n - 1; fin > 0; fin--) {
            intercambiar(bloque, 0, fin, tamEntrada, temp);
            hundir(tipo, bloque, fin, 0, tamEntrada, temp);
        }
    }

    private static void hundir(int tipo, byte[] bloque, int limite,
            int raiz, int tamEntrada, byte[] temp) {
        int actual = raiz;
        while (true) {
            int mayor = actual;
            int izq = 2 * actual + 1;
            int der = izq + 1;

            if (izq < limite && ArchivoIndice.compararEntradas(
                    tipo, bloque, izq * tamEntrada, bloque, mayor * tamEntrada) > 0) {
                mayor = izq;
            }
            if (der < limite && ArchivoIndice.compararEntradas(
                    tipo, bloque, der * tamEntrada, bloque, mayor * tamEntrada) > 0) {
                mayor = der;
            }
            if (mayor == actual) {
                return;
            }
            intercambiar(bloque, actual, mayor, tamEntrada, temp);
            actual = mayor;
        }
    }

    private static void intercambiar(byte[] bloque, int i, int j, int tamEntrada, byte[] temp) {
        int offI = i * tamEntrada;
        int offJ = j * tamEntrada;
        System.arraycopy(bloque, offI, temp, 0, tamEntrada);
        System.arraycopy(bloque, offJ, bloque, offI, tamEntrada);
        System.arraycopy(temp, 0, bloque, offJ, tamEntrada);
    }

    private static void verificarSinIdDuplicado(byte[] bloque, int n, int tamEntrada)
            throws IOException {
        for (int i = 1; i < n; i++) {
            long anterior = ArchivoIndice.leerLong(bloque, (i - 1) * tamEntrada);
            long actual = ArchivoIndice.leerLong(bloque, i * tamEntrada);
            if (anterior == actual) {
                throw new IOException("ID duplicado detectado en segmento: " + actual);
            }
        }
    }

    public static void copiarArchivo(File origen, File destino)
            throws IOException, InterruptedException {
        byte[] buf = new byte[TAM_BUFFER_MERGE];
        try (RandomAccessFile rafIn = new RandomAccessFile(origen, "r");
             RandomAccessFile rafOut = new RandomAccessFile(destino, "rw")) {
            rafOut.setLength(0L);
            int leidos;
            while ((leidos = rafIn.read(buf)) != -1) {
                verificarInterrupcion();
                rafOut.write(buf, 0, leidos);
            }
        }
    }

    static void verificarInterrupcion() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException("Operación de indexación interrumpida");
        }
    }
}
