package pe.unmsm.pcp.index;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import pe.unmsm.pcp.contracts.FormatoArchivo;
import pe.unmsm.pcp.contracts.RegistroLeido;

/**
 * Motor de indexación externa por segmentos para los índices ID, FECHA y SKU.
 * No modifica CURRENT ni implementa códec DAT; recibe un LectorDat como punto de integración.
 */
public final class Indexador {
    private static final int TAM_BUFFER_IO = 16 * 1024;

    /** Punto de integración mínimo con storage/ para leer un registro por offset. */
    public interface LectorDat {
        RegistroLeido leerEn(RandomAccessFile rafDat, long offset) throws IOException;
    }

    private Indexador() { }

    /**
     * Lee un segmento alineado [startOffset, endOffset) del DAT con un RandomAccessFile propio,
     * descarta eliminados y genera los tres archivos temporales ordenados del segmento.
     */
    public static long indexarSegmento(File archivoDat, long startOffset, long endOffset,
            LectorDat lectorDat, File dirTemp, String prefijoSegmento,
            File salidaSegId, File salidaSegFecha, File salidaSegSku)
            throws IOException, InterruptedException {
        if (startOffset < FormatoArchivo.CABECERA_DAT_BYTES || endOffset < startOffset) {
            throw new IllegalArgumentException("Rango de segmento inválido: ["
                    + startOffset + ", " + endOffset + ")");
        }
        if (!dirTemp.exists() && !dirTemp.mkdirs()) {
            throw new IOException("No se pudo crear directorio temporal: " + dirTemp);
        }

        File crudoId = new File(dirTemp, prefijoSegmento + "-raw-id.tmp");
        File crudoFecha = new File(dirTemp, prefijoSegmento + "-raw-fecha.tmp");
        File crudoSku = new File(dirTemp, prefijoSegmento + "-raw-sku.tmp");
        boolean completado = false;

        try {
            long activos = extraerSegmentoACrudos(archivoDat, startOffset, endOffset,
                    lectorDat, crudoId, crudoFecha, crudoSku);

            OrdenamientoExterno.ordenarArchivoCrudo(ArchivoIndice.TIPO_ID,
                    crudoId, salidaSegId, dirTemp, prefijoSegmento + "-id");
            OrdenamientoExterno.ordenarArchivoCrudo(ArchivoIndice.TIPO_FECHA,
                    crudoFecha, salidaSegFecha, dirTemp, prefijoSegmento + "-fecha");
            OrdenamientoExterno.ordenarArchivoCrudo(ArchivoIndice.TIPO_SKU,
                    crudoSku, salidaSegSku, dirTemp, prefijoSegmento + "-sku");

            completado = true;
            return activos;
        } finally {
            crudoId.delete();
            crudoFecha.delete();
            crudoSku.delete();
            if (!completado) {
                if (salidaSegId != null) {
                    salidaSegId.delete();
                }
                if (salidaSegFecha != null) {
                    salidaSegFecha.delete();
                }
                if (salidaSegSku != null) {
                    salidaSegSku.delete();
                }
            }
        }
    }

    private static long extraerSegmentoACrudos(File archivoDat, long startOffset, long endOffset,
            LectorDat lectorDat, File crudoId, File crudoFecha, File crudoSku)
            throws IOException, InterruptedException {
        int capId = (TAM_BUFFER_IO / FormatoArchivo.ENTRADA_IDX_ID_BYTES)
                * FormatoArchivo.ENTRADA_IDX_ID_BYTES;
        int capFecha = (TAM_BUFFER_IO / FormatoArchivo.ENTRADA_IDX_FECHA_BYTES)
                * FormatoArchivo.ENTRADA_IDX_FECHA_BYTES;
        int capSku = (TAM_BUFFER_IO / FormatoArchivo.ENTRADA_IDX_SKU_BYTES)
                * FormatoArchivo.ENTRADA_IDX_SKU_BYTES;

        // 3 buffers de <= 16 KiB = <= 48 KiB totales por trabajador
        byte[] bufId = new byte[capId];
        byte[] bufFecha = new byte[capFecha];
        byte[] bufSku = new byte[capSku];
        int posId = 0, posFecha = 0, posSku = 0;

        byte[] entId = new byte[FormatoArchivo.ENTRADA_IDX_ID_BYTES];
        byte[] entFecha = new byte[FormatoArchivo.ENTRADA_IDX_FECHA_BYTES];
        byte[] entSku = new byte[FormatoArchivo.ENTRADA_IDX_SKU_BYTES];

        long activos = 0;
        try (RandomAccessFile rafDat = new RandomAccessFile(archivoDat, "r");
             RandomAccessFile rafId = new RandomAccessFile(crudoId, "rw");
             RandomAccessFile rafFecha = new RandomAccessFile(crudoFecha, "rw");
             RandomAccessFile rafSku = new RandomAccessFile(crudoSku, "rw")) {

            rafId.setLength(0L);
            rafFecha.setLength(0L);
            rafSku.setLength(0L);

            if (endOffset > rafDat.length()) {
                throw new IOException("endOffset supera el tamaño físico del DAT: " + endOffset);
            }

            long offset = startOffset;
            while (offset < endOffset) {
                OrdenamientoExterno.verificarInterrupcion();
                RegistroLeido leido = lectorDat.leerEn(rafDat, offset);
                if (leido == null || leido.getOffset() != offset) {
                    throw new IOException("Registro inválido o desalineado en offset " + offset);
                }
                int recordBytes = leido.getRecordBytes();
                if (recordBytes < FormatoArchivo.REGISTRO_DAT_MIN_BYTES
                        || recordBytes > FormatoArchivo.REGISTRO_DAT_MAX_BYTES) {
                    throw new IOException("recordBytes inválido en offset " + offset + ": " + recordBytes);
                }
                long siguiente = offset + recordBytes;
                if (siguiente > endOffset) {
                    throw new IOException("Registro excede el límite del segmento en offset " + offset);
                }

                if (ArchivoIndice.extraerEntradas(leido, entId, entFecha, entSku)) {
                    posId = escribirEnBuffer(rafId, bufId, posId, entId);
                    posFecha = escribirEnBuffer(rafFecha, bufFecha, posFecha, entFecha);
                    posSku = escribirEnBuffer(rafSku, bufSku, posSku, entSku);
                    activos++;
                }
                offset = siguiente;
            }

            if (posId > 0) {
                rafId.write(bufId, 0, posId);
            }
            if (posFecha > 0) {
                rafFecha.write(bufFecha, 0, posFecha);
            }
            if (posSku > 0) {
                rafSku.write(bufSku, 0, posSku);
            }
        }
        return activos;
    }

    private static int escribirEnBuffer(RandomAccessFile raf, byte[] buf,
            int pos, byte[] entrada) throws IOException {
        System.arraycopy(entrada, 0, buf, pos, entrada.length);
        pos += entrada.length;
        if (pos == buf.length) {
            raf.write(buf, 0, pos);
            return 0;
        }
        return pos;
    }

    /**
     * Fusiona en orden determinista los segmentos ordenados (crudos) y escribe el archivo
     * .idx final en una ruta nueva (no preexistente), sincronizado en disco y validado.
     */
    public static long fusionarSegmentos(int tipo, File[] segmentosOrdenados,
            long generacionDat, File archivoFinal, File dirTemp, String prefijo)
            throws IOException, InterruptedException {
        if (segmentosOrdenados == null) {
            throw new IllegalArgumentException("Lista de segmentos nula");
        }
        if (archivoFinal == null) {
            throw new IllegalArgumentException("Archivo final nulo");
        }
        if (generacionDat < 1) {
            throw new IllegalArgumentException("Generación DAT inválida: " + generacionDat);
        }
        if (archivoFinal.exists()) {
            throw new IOException("La ruta de salida ya existe; usar una ruta nueva no publicada: "
                    + archivoFinal);
        }
        if (!dirTemp.exists() && !dirTemp.mkdirs()) {
            throw new IOException("No se pudo crear directorio temporal: " + dirTemp);
        }

        int tamEntrada = ArchivoIndice.bytesPorEntrada(tipo);
        File[] actuales = new File[segmentosOrdenados.length];
        boolean[] esTemporal = new boolean[segmentosOrdenados.length];
        for (int i = 0; i < segmentosOrdenados.length; i++) {
            actuales[i] = segmentosOrdenados[i];
            esTemporal[i] = false;
        }

        File[] siguientes = null;
        boolean[] sigTemp = null;
        boolean archivoFinalCreado = false;
        boolean completado = false;
        try {
            if (actuales.length == 0) {
                archivoFinalCreado = true;
                escribirIndiceFinal(tipo, null, 0L, generacionDat, archivoFinal);
                validarIndice(tipo, archivoFinal, generacionDat);
                completado = true;
                return 0L;
            }

            int ronda = 0;
            while (actuales.length > 1) {
                OrdenamientoExterno.verificarInterrupcion();
                int sigLen = (actuales.length + 1) / 2;
                siguientes = new File[sigLen];
                sigTemp = new boolean[sigLen];

                for (int i = 0; i < actuales.length; i += 2) {
                    int idx = i / 2;
                    if (i + 1 < actuales.length) {
                        File a = actuales[i];
                        File b = actuales[i + 1];
                        long entA = validarLongitudCruda(a, tamEntrada);
                        long entB = validarLongitudCruda(b, tamEntrada);
                        File mezclado = new File(dirTemp, prefijo + "-m" + ronda + "-" + idx + ".tmp");
                        siguientes[idx] = mezclado;
                        sigTemp[idx] = true;
                        try (RandomAccessFile rafLimpiar = new RandomAccessFile(mezclado, "rw")) {
                            rafLimpiar.setLength(0L);
                        }
                        OrdenamientoExterno.fusionarRangosOrdenados(tipo,
                                a, 0L, entA, b, 0L, entB, mezclado, 0L);
                    } else {
                        siguientes[idx] = actuales[i];
                        sigTemp[idx] = esTemporal[i];
                        esTemporal[i] = false;
                    }
                }

                borrarTemporales(actuales, esTemporal);
                actuales = siguientes;
                esTemporal = sigTemp;
                siguientes = null;
                sigTemp = null;
                ronda++;
            }

            long totalEntradas = validarLongitudCruda(actuales[0], tamEntrada);
            archivoFinalCreado = true;
            escribirIndiceFinal(tipo, actuales[0], totalEntradas, generacionDat, archivoFinal);
            validarIndice(tipo, archivoFinal, generacionDat);
            completado = true;
            return totalEntradas;
        } finally {
            borrarTemporales(actuales, esTemporal);
            borrarTemporales(siguientes, sigTemp);
            if (!completado && archivoFinalCreado && archivoFinal.exists()) {
                archivoFinal.delete();
            }
        }
    }

    private static void borrarTemporales(File[] archivos, boolean[] temporales) {
        if (archivos == null || temporales == null) {
            return;
        }
        for (int i = 0; i < archivos.length; i++) {
            if (temporales[i] && archivos[i] != null) {
                archivos[i].delete();
            }
        }
    }

    private static long validarLongitudCruda(File archivo, int tamEntrada) throws IOException {
        if (archivo == null || !archivo.exists()) {
            throw new IOException("Archivo de segmento inexistente: " + archivo);
        }
        long len = archivo.length();
        if (len % tamEntrada != 0) {
            throw new IOException("Segmento truncado o corrupto (" + len + " bytes): " + archivo);
        }
        return len / tamEntrada;
    }

    private static void escribirIndiceFinal(int tipo, File crudoOrdenado, long totalEntradas,
            long generacionDat, File archivoFinal) throws IOException, InterruptedException {
        byte[] buf = new byte[TAM_BUFFER_IO];
        try (RandomAccessFile rafOut = new RandomAccessFile(archivoFinal, "rw")) {
            rafOut.setLength(0L);
            ArchivoIndice.escribirCabecera(rafOut, tipo, generacionDat, totalEntradas);

            if (crudoOrdenado != null && totalEntradas > 0) {
                try (RandomAccessFile rafIn = new RandomAccessFile(crudoOrdenado, "r")) {
                    int leidos;
                    while ((leidos = rafIn.read(buf)) != -1) {
                        OrdenamientoExterno.verificarInterrupcion();
                        rafOut.write(buf, 0, leidos);
                    }
                }
            }
            rafOut.getFD().sync();
        }
    }

    /**
     * Valida cabecera, longitud exacta, orden, offsets válidos y unicidad de IDs
     * recorriendo el archivo en disco con un buffer acotado de <= 16 KiB.
     */
    public static long validarIndice(int tipo, File archivoIdx, long generacionDatEsperada)
            throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(archivoIdx, "r")) {
            ArchivoIndice.Cabecera cab = ArchivoIndice.leerYValidarCabecera(raf, tipo);
            if (cab.generacionDat != generacionDatEsperada) {
                throw new IOException("Generación incompatible en índice: encontrada="
                        + cab.generacionDat + ", esperada=" + generacionDatEsperada);
            }
            if (cab.cantidadEntradas == 0) {
                return 0L;
            }

            int tam = cab.bytesPorEntrada;
            int capBuf = (TAM_BUFFER_IO / tam) * tam;
            byte[] buf = new byte[capBuf];
            byte[] anterior = new byte[tam];
            boolean tieneAnterior = false;
            long restantes = cab.cantidadEntradas;
            int posId = (tipo == ArchivoIndice.TIPO_ID) ? 0
                    : (tipo == ArchivoIndice.TIPO_FECHA ? 8 : 32);
            int posOffset = tam - 8;

            raf.seek(FormatoArchivo.CABECERA_IDX_BYTES);
            while (restantes > 0) {
                int aLeer = (int) Math.min(restantes, capBuf / tam) * tam;
                raf.readFully(buf, 0, aLeer);

                for (int off = 0; off < aLeer; off += tam) {
                    long id = ArchivoIndice.leerLong(buf, off + posId);
                    long offsetDat = ArchivoIndice.leerLong(buf, off + posOffset);
                    if (id <= 0) {
                        throw new IOException("ID inválido en índice: " + id);
                    }
                    if (offsetDat < FormatoArchivo.CABECERA_DAT_BYTES) {
                        throw new IOException("Offset DAT inválido en índice: " + offsetDat);
                    }
                    if (tieneAnterior) {
                        int cmp = ArchivoIndice.compararEntradas(tipo, anterior, 0, buf, off);
                        if (tipo == ArchivoIndice.TIPO_ID && cmp == 0) {
                            throw new IOException("ID duplicado en índice primario: " + id);
                        }
                        if (cmp > 0) {
                            throw new IOException("Índice desordenado detectado en tipo " + tipo);
                        }
                    }
                    System.arraycopy(buf, off, anterior, 0, tam);
                    tieneAnterior = true;
                }
                restantes -= aLeer / tam;
            }
            return cab.cantidadEntradas;
        }
    }
}
