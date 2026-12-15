package pe.unmsm.pcp.index;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import pe.unmsm.pcp.contracts.FormatoArchivo;
import pe.unmsm.pcp.contracts.RegistroLeido;

/**
 * Motor de indexación externa por segmentos para los índices ID, FECHA y SKU.
 * No modifica CURRENT ni implementa códec DAT; recibe un LectorDat de integración.
 */
public final class Indexador {
    private static final int TAM_BUFFER_IO = 16 * 1024;

    /** Punto de integración mínimo con storage/ para leer un registro por offset. */
    public interface LectorDat {
        RegistroLeido leerEn(RandomAccessFile rafDat, long offset) throws IOException;
    }

    private Indexador() { }

    /**
     * Procesa un segmento alineado [startOffset, endOffset) del DAT con RAF propio,
     * descarta eliminados y genera los tres archivos temporales ordenados del segmento.
     */
    public static long indexarSegmento(File archivoDat, long startOffset, long endOffset,
            LectorDat lectorDat, File dirTemp, String prefijoSegmento,
            File salidaSegId, File salidaSegFecha, File salidaSegSku)
            throws IOException, InterruptedException {
        if (startOffset < FormatoArchivo.CABECERA_DAT_BYTES || endOffset < startOffset) {
            throw new IllegalArgumentException("Rango inválido: [" + startOffset + ", " + endOffset + ")");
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
            borrarSiExiste(crudoId);
            borrarSiExiste(crudoFecha);
            borrarSiExiste(crudoSku);
            if (!completado) {
                borrarSiExiste(salidaSegId);
                borrarSiExiste(salidaSegFecha);
                borrarSiExiste(salidaSegSku);
            }
        }
    }

    private static long extraerSegmentoACrudos(File archivoDat, long startOffset, long endOffset,
            LectorDat lectorDat, File crudoId, File crudoFecha, File crudoSku)
            throws IOException, InterruptedException {
        // 3 buffers de <= 16 KiB = <= 48 KiB totales por trabajador
        byte[] bufId = new byte[(TAM_BUFFER_IO / 16) * 16];
        byte[] bufFecha = new byte[(TAM_BUFFER_IO / 24) * 24];
        byte[] bufSku = new byte[(TAM_BUFFER_IO / 48) * 48];
        byte[] entId = new byte[16], entFecha = new byte[24], entSku = new byte[48];
        int posId = 0, posFecha = 0, posSku = 0;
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
            for (long offset = startOffset; offset < endOffset; ) {
                OrdenamientoExterno.verificarInterrupcion();
                RegistroLeido leido = lectorDat.leerEn(rafDat, offset);
                if (leido == null || leido.getOffset() != offset) {
                    throw new IOException("Registro inválido o desalineado en offset " + offset);
                }
                int recBytes = leido.getRecordBytes();
                if (recBytes < FormatoArchivo.REGISTRO_DAT_MIN_BYTES
                        || recBytes > FormatoArchivo.REGISTRO_DAT_MAX_BYTES
                        || offset + recBytes > endOffset) {
                    throw new IOException("recordBytes inválido o desalineado en offset " + offset);
                }
                if (ArchivoIndice.extraerEntradas(leido, entId, entFecha, entSku)) {
                    posId = escribirEnBuffer(rafId, bufId, posId, entId);
                    posFecha = escribirEnBuffer(rafFecha, bufFecha, posFecha, entFecha);
                    posSku = escribirEnBuffer(rafSku, bufSku, posSku, entSku);
                    activos++;
                }
                offset += recBytes;
            }
            if (posId > 0) rafId.write(bufId, 0, posId);
            if (posFecha > 0) rafFecha.write(bufFecha, 0, posFecha);
            if (posSku > 0) rafSku.write(bufSku, 0, posSku);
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
     * Fusiona en orden determinista los segmentos ordenados (crudos) y escribe el .idx
     * final en una ruta nueva no preexistente, sincronizado en disco y validado.
     */
    public static long fusionarSegmentos(int tipo, File[] segmentosOrdenados,
            long generacionDat, File archivoFinal, File dirTemp, String prefijo)
            throws IOException, InterruptedException {
        if (segmentosOrdenados == null || archivoFinal == null || generacionDat < 1) {
            throw new IllegalArgumentException("Parámetros inválidos en fusionarSegmentos");
        }
        if (archivoFinal.exists()) {
            throw new IOException("La ruta de salida ya existe; usar ruta nueva no publicada: "
                    + archivoFinal);
        }
        if (!dirTemp.exists() && !dirTemp.mkdirs()) {
            throw new IOException("No se pudo crear directorio temporal: " + dirTemp);
        }

        int tam = ArchivoIndice.bytesPorEntrada(tipo);
        File[] actuales = new File[segmentosOrdenados.length];
        boolean[] esTemp = new boolean[segmentosOrdenados.length];
        System.arraycopy(segmentosOrdenados, 0, actuales, 0, segmentosOrdenados.length);

        File[] siguientes = null;
        boolean[] sigTemp = null;
        boolean finalCreado = false, completado = false;
        try {
            if (actuales.length == 0) {
                finalCreado = true;
                escribirIndiceFinal(tipo, null, 0L, generacionDat, archivoFinal);
                validarIndice(tipo, archivoFinal, generacionDat);
                completado = true;
                return 0L;
            }
            for (int ronda = 0; actuales.length > 1; ronda++) {
                OrdenamientoExterno.verificarInterrupcion();
                int sigLen = (actuales.length + 1) / 2;
                siguientes = new File[sigLen];
                sigTemp = new boolean[sigLen];

                for (int i = 0; i < actuales.length; i += 2) {
                    int idx = i / 2;
                    if (i + 1 < actuales.length) {
                        long entA = validarLongitudCruda(actuales[i], tam);
                        long entB = validarLongitudCruda(actuales[i + 1], tam);
                        File mezclado = new File(dirTemp, prefijo + "-m" + ronda + "-" + idx + ".tmp");
                        siguientes[idx] = mezclado;
                        sigTemp[idx] = true;
                        try (RandomAccessFile raf = new RandomAccessFile(mezclado, "rw")) {
                            raf.setLength(0L);
                        }
                        OrdenamientoExterno.fusionarRangosOrdenados(tipo,
                                actuales[i], 0L, entA, actuales[i + 1], 0L, entB, mezclado, 0L);
                    } else {
                        siguientes[idx] = actuales[i];
                        sigTemp[idx] = esTemp[i];
                        esTemp[i] = false;
                    }
                }
                borrarTemporales(actuales, esTemp);
                actuales = siguientes;
                esTemp = sigTemp;
                siguientes = null;
                sigTemp = null;
            }

            long total = validarLongitudCruda(actuales[0], tam);
            finalCreado = true;
            escribirIndiceFinal(tipo, actuales[0], total, generacionDat, archivoFinal);
            validarIndice(tipo, archivoFinal, generacionDat);
            completado = true;
            return total;
        } finally {
            borrarTemporales(actuales, esTemp);
            borrarTemporales(siguientes, sigTemp);
            if (!completado && finalCreado) {
                borrarSiExiste(archivoFinal);
            }
        }
    }

    private static long validarLongitudCruda(File archivo, int tam) throws IOException {
        if (archivo == null || !archivo.exists() || archivo.length() % tam != 0) {
            throw new IOException("Segmento inexistente o corrupto: " + archivo);
        }
        return archivo.length() / tam;
    }

    private static void escribirIndiceFinal(int tipo, File crudo, long total,
            long generacionDat, File archivoFinal) throws IOException, InterruptedException {
        byte[] buf = new byte[TAM_BUFFER_IO];
        try (RandomAccessFile rafOut = new RandomAccessFile(archivoFinal, "rw")) {
            rafOut.setLength(0L);
            ArchivoIndice.escribirCabecera(rafOut, tipo, generacionDat, total);
            if (crudo != null && total > 0) {
                try (RandomAccessFile rafIn = new RandomAccessFile(crudo, "r")) {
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

    /** Valida cabecera, longitud exacta, orden, offsets y unicidad de IDs en <= 16 KiB. */
    public static long validarIndice(int tipo, File archivoIdx, long generacionDatEsperada)
            throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(archivoIdx, "r")) {
            ArchivoIndice.Cabecera cab = ArchivoIndice.leerYValidarCabecera(raf, tipo);
            if (cab.generacionDat != generacionDatEsperada) {
                throw new IOException("Generación incompatible: " + cab.generacionDat
                        + " != " + generacionDatEsperada);
            }
            if (cab.cantidadEntradas == 0) {
                return 0L;
            }
            int tam = cab.bytesPorEntrada;
            int cap = (TAM_BUFFER_IO / tam) * tam;
            int posId = (tipo == ArchivoIndice.TIPO_ID) ? 0
                    : (tipo == ArchivoIndice.TIPO_FECHA ? 8 : 32);
            byte[] buf = new byte[cap], anterior = new byte[tam];
            boolean tieneAnterior = false;

            raf.seek(FormatoArchivo.CABECERA_IDX_BYTES);
            for (long rest = cab.cantidadEntradas; rest > 0; ) {
                int aLeer = (int) Math.min(rest, cap / tam) * tam;
                raf.readFully(buf, 0, aLeer);
                for (int off = 0; off < aLeer; off += tam) {
                    long id = ArchivoIndice.leerLong(buf, off + posId);
                    long offDat = ArchivoIndice.leerLong(buf, off + tam - 8);
                    if (id <= 0 || offDat < FormatoArchivo.CABECERA_DAT_BYTES) {
                        throw new IOException("Entrada inválida en índice (id=" + id + ")");
                    }
                    if (tieneAnterior) {
                        int cmp = ArchivoIndice.compararEntradas(tipo, anterior, 0, buf, off);
                        if ((tipo == ArchivoIndice.TIPO_ID && cmp == 0) || cmp > 0) {
                            throw new IOException("Índice desordenado o con ID duplicado: " + id);
                        }
                    }
                    System.arraycopy(buf, off, anterior, 0, tam);
                    tieneAnterior = true;
                }
                rest -= aLeer / tam;
            }
            return cab.cantidadEntradas;
        }
    }

    private static void borrarTemporales(File[] archivos, boolean[] temporales) {
        if (archivos != null && temporales != null) {
            for (int i = 0; i < archivos.length; i++) {
                if (temporales[i]) {
                    borrarSiExiste(archivos[i]);
                }
            }
        }
    }

    private static void borrarSiExiste(File f) {
        if (f != null && f.exists()) {
            f.delete();
        }
    }
}
