package pe.unmsm.pcp.index;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/**
 * Ordenamiento externo iterativo de dos vías sobre disco usando RandomAccessFile.
 * Buffers acotados por trabajador: <= 48 KiB (límite: 64 KiB).
 */
public final class OrdenamientoExterno {
    private static final int TAM_BLOQUE_INICIAL = 32 * 1024;
    private static final int TAM_BUFFER_MERGE = 16 * 1024;

    private OrdenamientoExterno() { }

    /** Ordena un archivo de entradas crudas (sin cabecera) y rechaza IDs duplicados en TIPO_ID. */
    public static long ordenarArchivoCrudo(int tipo, File archivoCrudo,
            File archivoSalida, File dirTemp, String prefijo)
            throws IOException, InterruptedException {
        int tam = ArchivoIndice.bytesPorEntrada(tipo);
        long longitud = archivoCrudo.length();
        if (longitud % tam != 0) {
            throw new IOException("Archivo temporal desalineado: " + longitud + " bytes");
        }
        long total = longitud / tam;
        if (total == 0) {
            try (RandomAccessFile rafOut = new RandomAccessFile(archivoSalida, "rw")) {
                rafOut.setLength(0L);
            }
            return 0L;
        }

        int porBloque = TAM_BLOQUE_INICIAL / tam;
        File tmpA = new File(dirTemp, prefijo + "-runA.tmp");
        File tmpB = new File(dirTemp, prefijo + "-runB.tmp");
        try {
            generarCorridasIniciales(tipo, tam, porBloque, archivoCrudo, tmpA);
            long tamCorrida = porBloque;
            File origen = tmpA, destino = tmpB;

            while (tamCorrida < total) {
                verificarInterrupcion();
                try (RandomAccessFile raf = new RandomAccessFile(destino, "rw")) {
                    raf.setLength(0L);
                }
                for (long ini = 0; ini < total; ) {
                    long entA = Math.min(tamCorrida, total - ini);
                    long entB = Math.min(tamCorrida, total - (ini + entA));
                    fusionarRangosOrdenados(tipo, origen, ini * tam, entA,
                            origen, (ini + entA) * tam, entB, destino, ini * tam);
                    ini += entA + entB;
                }
                File aux = origen;
                origen = destino;
                destino = aux;
                tamCorrida *= 2L;
            }
            copiarArchivo(origen, archivoSalida);
            return total;
        } finally {
            tmpA.delete();
            tmpB.delete();
        }
    }

    /** Fusiona dos rangos ordenados con 3 buffers de <= 16 KiB (<= 48 KiB totales). */
    public static long fusionarRangosOrdenados(int tipo,
            File archivoA, long offsetA, long entradasA,
            File archivoB, long offsetB, long entradasB,
            File archivoSalida, long offsetSalida) throws IOException, InterruptedException {
        int tam = ArchivoIndice.bytesPorEntrada(tipo);
        int cap = (TAM_BUFFER_MERGE / tam) * tam;
        byte[] bufA = new byte[cap], bufB = new byte[cap], bufOut = new byte[cap];

        try (RandomAccessFile rafA = new RandomAccessFile(archivoA, "r");
             RandomAccessFile rafB = new RandomAccessFile(archivoB, "r");
             RandomAccessFile rafOut = new RandomAccessFile(archivoSalida, "rw")) {
            rafA.seek(offsetA);
            rafB.seek(offsetB);
            rafOut.seek(offsetSalida);

            long restA = entradasA, restB = entradasB, escritas = 0;
            int posA = 0, limA = 0, posB = 0, limB = 0, posOut = 0;

            while (restA > 0 || restB > 0) {
                verificarInterrupcion();
                if (restA > 0 && posA == limA) {
                    limA = (int) Math.min(restA, cap / tam) * tam;
                    rafA.readFully(bufA, 0, limA);
                    posA = 0;
                }
                if (restB > 0 && posB == limB) {
                    limB = (int) Math.min(restB, cap / tam) * tam;
                    rafB.readFully(bufB, 0, limB);
                    posB = 0;
                }

                boolean tomarA;
                if (restA == 0) {
                    tomarA = false;
                } else if (restB == 0) {
                    tomarA = true;
                } else {
                    int cmp = ArchivoIndice.compararEntradas(tipo, bufA, posA, bufB, posB);
                    if (cmp == 0 && tipo == ArchivoIndice.TIPO_ID) {
                        throw new IOException("ID duplicado detectado en índice primario: "
                                + ArchivoIndice.leerLong(bufA, posA));
                    }
                    tomarA = (cmp <= 0);
                }

                if (tomarA) {
                    System.arraycopy(bufA, posA, bufOut, posOut, tam);
                    posA += tam;
                    restA--;
                } else {
                    System.arraycopy(bufB, posB, bufOut, posOut, tam);
                    posB += tam;
                    restB--;
                }
                posOut += tam;
                escritas++;
                if (posOut == cap) {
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

    private static void generarCorridasIniciales(int tipo, int tam, int porBloque,
            File crudo, File corridas) throws IOException, InterruptedException {
        byte[] bloque = new byte[porBloque * tam];
        byte[] temp = new byte[tam];
        try (RandomAccessFile rafIn = new RandomAccessFile(crudo, "r");
             RandomAccessFile rafOut = new RandomAccessFile(corridas, "rw")) {
            rafOut.setLength(0L);
            for (long rest = rafIn.length() / tam; rest > 0; ) {
                verificarInterrupcion();
                int cant = (int) Math.min(rest, porBloque);
                rafIn.readFully(bloque, 0, cant * tam);
                ordenarBloqueHeapsort(tipo, bloque, cant, tam, temp);
                if (tipo == ArchivoIndice.TIPO_ID) {
                    for (int i = 1; i < cant; i++) {
                        if (ArchivoIndice.leerLong(bloque, (i - 1) * tam)
                                == ArchivoIndice.leerLong(bloque, i * tam)) {
                            throw new IOException("ID duplicado en segmento: "
                                    + ArchivoIndice.leerLong(bloque, i * tam));
                        }
                    }
                }
                rafOut.write(bloque, 0, cant * tam);
                rest -= cant;
            }
        }
    }

    /** Heapsort iterativo in-place sobre un bloque de entradas de tamaño fijo. */
    private static void ordenarBloqueHeapsort(int tipo, byte[] b, int n, int tam, byte[] tmp) {
        for (int i = n / 2 - 1; i >= 0; i--) {
            hundir(tipo, b, n, i, tam, tmp);
        }
        for (int fin = n - 1; fin > 0; fin--) {
            intercambiar(b, 0, fin, tam, tmp);
            hundir(tipo, b, fin, 0, tam, tmp);
        }
    }

    private static void hundir(int tipo, byte[] b, int lim, int actual, int tam, byte[] tmp) {
        while (true) {
            int mayor = actual, izq = 2 * actual + 1, der = izq + 1;
            if (izq < lim && ArchivoIndice.compararEntradas(tipo, b, izq * tam, b, mayor * tam) > 0) {
                mayor = izq;
            }
            if (der < lim && ArchivoIndice.compararEntradas(tipo, b, der * tam, b, mayor * tam) > 0) {
                mayor = der;
            }
            if (mayor == actual) {
                return;
            }
            intercambiar(b, actual, mayor, tam, tmp);
            actual = mayor;
        }
    }

    private static void intercambiar(byte[] b, int i, int j, int tam, byte[] tmp) {
        System.arraycopy(b, i * tam, tmp, 0, tam);
        System.arraycopy(b, j * tam, b, i * tam, tam);
        System.arraycopy(tmp, 0, b, j * tam, tam);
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
