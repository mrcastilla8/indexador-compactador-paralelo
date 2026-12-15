package pe.unmsm.pcp.index;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import pe.unmsm.pcp.contracts.FormatoArchivo;
import pe.unmsm.pcp.contracts.RegistroLeido;
import pe.unmsm.pcp.contracts.RegistroVenta;

/**
 * Búsquedas binarias manuales sobre archivos .idx con RandomAccessFile y validación
 * de registros activos sobre el archivo .dat, entregando coincidencias una a una.
 */
public final class Buscador {
    private static final byte[] MAGIA_DAT = { 'L', 'S', 'D', 'F', 'D', 'A', 'T', '1' };

    /** Callback para recibir resultados uno a uno sin acumularlos en memoria. */
    public interface ReceptorResultado {
        void aceptar(RegistroLeido registro) throws IOException;
    }

    private Buscador() { }

    /** Busca un ID únicamente en el índice primario y devuelve su offset DAT, o -1. */
    public static long buscarOffsetPorId(File archivoIdxId, long generacionDatEsperada,
            long idBuscado) throws IOException {
        if (idBuscado <= 0) {
            return -1L;
        }
        try (RandomAccessFile rafIdx = new RandomAccessFile(archivoIdxId, "r")) {
            ArchivoIndice.Cabecera cab = leerCabeceraCompatible(
                    rafIdx, ArchivoIndice.TIPO_ID, generacionDatEsperada);
            byte[] ent = new byte[FormatoArchivo.ENTRADA_IDX_ID_BYTES];
            long izq = 0, der = cab.cantidadEntradas - 1;
            while (izq <= der) {
                long medio = izq + ((der - izq) >>> 1);
                ArchivoIndice.leerEntrada(rafIdx, cab, medio, ent);
                long idActual = ArchivoIndice.leerLong(ent, 0);
                if (idActual == idBuscado) {
                    return ArchivoIndice.leerLong(ent, 8);
                }
                if (idActual < idBuscado) {
                    izq = medio + 1;
                } else {
                    der = medio - 1;
                }
            }
            return -1L;
        }
    }

    /** Busca una venta activa por ID. Devuelve null si no existe o está eliminada. */
    public static RegistroLeido buscarPorId(File archivoIdxId, File archivoDat,
            long generacionDatEsperada, long idBuscado, Indexador.LectorDat lectorDat)
            throws IOException {
        try (RandomAccessFile rafDat = new RandomAccessFile(archivoDat, "r")) {
            validarGeneracionDat(rafDat, generacionDatEsperada);
            long offsetDat = buscarOffsetPorId(archivoIdxId, generacionDatEsperada, idBuscado);
            if (offsetDat < 0) {
                return null;
            }
            return leerYValidarRegistro(rafDat, lectorDat, offsetDat, idBuscado, null, false, 0L);
        }
    }

    /** Busca ventas activas con SKU exacto (límite inferior binario + recorrido consecutivo). */
    public static long buscarPorSku(File archivoIdxSku, File archivoDat,
            long generacionDatEsperada, String skuBuscado,
            Indexador.LectorDat lectorDat, ReceptorResultado receptor) throws IOException {
        byte[] clave = new byte[FormatoArchivo.SKU_MAX_BYTES];
        ArchivoIndice.codificarSku(skuBuscado, clave, 0);

        try (RandomAccessFile rafIdx = new RandomAccessFile(archivoIdxSku, "r");
             RandomAccessFile rafDat = new RandomAccessFile(archivoDat, "r")) {
            validarGeneracionDat(rafDat, generacionDatEsperada);
            ArchivoIndice.Cabecera cab = leerCabeceraCompatible(
                    rafIdx, ArchivoIndice.TIPO_SKU, generacionDatEsperada);
            byte[] ent = new byte[FormatoArchivo.ENTRADA_IDX_SKU_BYTES];
            long izq = 0, der = cab.cantidadEntradas;
            while (izq < der) {
                long medio = izq + ((der - izq) >>> 1);
                ArchivoIndice.leerEntrada(rafIdx, cab, medio, ent);
                if (ArchivoIndice.compararBytesSinSigno(ent, 0, clave, 0, 32) < 0) {
                    izq = medio + 1;
                } else {
                    der = medio;
                }
            }
            long encontrados = 0;
            for (long pos = izq; pos < cab.cantidadEntradas; pos++) {
                ArchivoIndice.leerEntrada(rafIdx, cab, pos, ent);
                if (ArchivoIndice.compararBytesSinSigno(ent, 0, clave, 0, 32) != 0) {
                    break;
                }
                RegistroLeido leido = leerYValidarRegistro(rafDat, lectorDat,
                        ArchivoIndice.leerLong(ent, 40), ArchivoIndice.leerLong(ent, 32),
                        skuBuscado, false, 0L);
                if (leido != null) {
                    receptor.aceptar(leido);
                    encontrados++;
                }
            }
            return encontrados;
        }
    }

    /** Busca ventas activas con fecha exacta (delega en búsqueda por rango inclusivo). */
    public static long buscarPorFechaExacta(File archivoIdxFecha, File archivoDat,
            long generacionDatEsperada, long fechaEpochMillis,
            Indexador.LectorDat lectorDat, ReceptorResultado receptor) throws IOException {
        return buscarPorRangoFecha(archivoIdxFecha, archivoDat, generacionDatEsperada,
                fechaEpochMillis, fechaEpochMillis, lectorDat, receptor);
    }

    /** Busca ventas activas en el intervalo inclusivo [fechaDesde, fechaHasta]. */
    public static long buscarPorRangoFecha(File archivoIdxFecha, File archivoDat,
            long generacionDatEsperada, long fechaDesde, long fechaHasta,
            Indexador.LectorDat lectorDat, ReceptorResultado receptor) throws IOException {
        if (fechaDesde > fechaHasta) {
            throw new IllegalArgumentException("Intervalo inválido: " + fechaDesde + " > " + fechaHasta);
        }
        try (RandomAccessFile rafIdx = new RandomAccessFile(archivoIdxFecha, "r");
             RandomAccessFile rafDat = new RandomAccessFile(archivoDat, "r")) {
            validarGeneracionDat(rafDat, generacionDatEsperada);
            ArchivoIndice.Cabecera cab = leerCabeceraCompatible(
                    rafIdx, ArchivoIndice.TIPO_FECHA, generacionDatEsperada);
            byte[] ent = new byte[FormatoArchivo.ENTRADA_IDX_FECHA_BYTES];
            long izq = 0, der = cab.cantidadEntradas;
            while (izq < der) {
                long medio = izq + ((der - izq) >>> 1);
                ArchivoIndice.leerEntrada(rafIdx, cab, medio, ent);
                if (ArchivoIndice.leerLong(ent, 0) < fechaDesde) {
                    izq = medio + 1;
                } else {
                    der = medio;
                }
            }
            long encontrados = 0;
            for (long pos = izq; pos < cab.cantidadEntradas; pos++) {
                ArchivoIndice.leerEntrada(rafIdx, cab, pos, ent);
                long fechaActual = ArchivoIndice.leerLong(ent, 0);
                if (fechaActual > fechaHasta) {
                    break;
                }
                RegistroLeido leido = leerYValidarRegistro(rafDat, lectorDat,
                        ArchivoIndice.leerLong(ent, 16), ArchivoIndice.leerLong(ent, 8),
                        null, true, fechaActual);
                if (leido != null) {
                    receptor.aceptar(leido);
                    encontrados++;
                }
            }
            return encontrados;
        }
    }

    /** Verifica únicamente magia, versión, tamaño de cabecera y generación del DAT. */
    private static void validarGeneracionDat(RandomAccessFile rafDat,
            long generacionEsperada) throws IOException {
        if (generacionEsperada < 1) {
            throw new IllegalArgumentException("Generación DAT inválida: " + generacionEsperada);
        }
        if (rafDat.length() < FormatoArchivo.CABECERA_DAT_BYTES) {
            throw new IOException("Archivo DAT truncado: " + rafDat.length() + " bytes");
        }
        rafDat.seek(0L);
        byte[] magia = new byte[8];
        rafDat.readFully(magia);
        if (ArchivoIndice.compararBytesSinSigno(magia, 0, MAGIA_DAT, 0, 8) != 0
                || rafDat.readInt() != FormatoArchivo.VERSION
                || rafDat.readInt() != FormatoArchivo.CABECERA_DAT_BYTES) {
            throw new IOException("Cabecera de archivo DAT inválida");
        }
        long genDat = rafDat.readLong();
        if (genDat != generacionEsperada) {
            throw new IOException("Generación DAT incompatible (" + genDat
                    + " != " + generacionEsperada + ")");
        }
    }

    private static ArchivoIndice.Cabecera leerCabeceraCompatible(
            RandomAccessFile rafIdx, int tipo, long generacionDatEsperada) throws IOException {
        if (generacionDatEsperada < 1) {
            throw new IllegalArgumentException("Generación DAT inválida: " + generacionDatEsperada);
        }
        ArchivoIndice.Cabecera cab = ArchivoIndice.leerYValidarCabecera(rafIdx, tipo);
        if (cab.generacionDat != generacionDatEsperada) {
            throw new IOException("Generación IDX incompatible (" + cab.generacionDat
                    + " != " + generacionDatEsperada + ")");
        }
        return cab;
    }

    private static RegistroLeido leerYValidarRegistro(RandomAccessFile rafDat,
            Indexador.LectorDat lectorDat, long offsetDat, long idEsperado,
            String skuEsperado, boolean validarFecha, long fechaEsperada) throws IOException {
        if (offsetDat < FormatoArchivo.CABECERA_DAT_BYTES || offsetDat >= rafDat.length()) {
            throw new IOException("Offset DAT fuera de rango físico: " + offsetDat);
        }
        RegistroLeido leido = lectorDat.leerEn(rafDat, offsetDat);
        if (leido == null || leido.getRegistro() == null || leido.getOffset() != offsetDat) {
            throw new IOException("Registro DAT inconsistente en offset " + offsetDat);
        }
        RegistroVenta reg = leido.getRegistro();
        if (reg.getVentaLineaId() != idEsperado
                || (skuEsperado != null && !skuEsperado.equals(reg.getSku()))
                || (validarFecha && reg.getFechaEpochMillis() != fechaEsperada)) {
            throw new IOException("Registro DAT no coincide con índice en offset " + offsetDat);
        }
        if (reg.getEstado() == FormatoArchivo.ESTADO_ELIMINADO) {
            return null;
        }
        if (reg.getEstado() != FormatoArchivo.ESTADO_ACTIVO) {
            throw new IOException("Estado de registro DAT inválido: " + reg.getEstado());
        }
        return leido;
    }
}
