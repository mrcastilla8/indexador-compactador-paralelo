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

    /**
     * Busca un ID únicamente en el índice primario y devuelve su offset físico en DAT,
     * o -1 si no existe.
     */
    public static long buscarOffsetPorId(File archivoIdxId, long generacionDatEsperada,
            long idBuscado) throws IOException {
        if (idBuscado <= 0) {
            return -1L;
        }
        try (RandomAccessFile rafIdx = new RandomAccessFile(archivoIdxId, "r")) {
            ArchivoIndice.Cabecera cab = leerCabeceraCompatible(
                    rafIdx, ArchivoIndice.TIPO_ID, generacionDatEsperada);
            if (cab.cantidadEntradas == 0) {
                return -1L;
            }

            byte[] entrada = new byte[FormatoArchivo.ENTRADA_IDX_ID_BYTES];
            long izq = 0;
            long der = cab.cantidadEntradas - 1;
            while (izq <= der) {
                long medio = izq + ((der - izq) >>> 1);
                ArchivoIndice.leerEntrada(rafIdx, cab, medio, entrada);
                long idActual = ArchivoIndice.leerLong(entrada, 0);
                if (idActual == idBuscado) {
                    return ArchivoIndice.leerLong(entrada, 8);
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

    /**
     * Busca una venta activa por ID. Devuelve null si no existe o si fue eliminada
     * lógicamente (tombstone) en el archivo DAT.
     */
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

    /**
     * Busca todas las ventas activas con el SKU exacto usando límite inferior por búsqueda
     * binaria y recorrido consecutivo. Entrega cada coincidencia al receptor.
     *
     * @return cantidad de registros activos entregados.
     */
    public static long buscarPorSku(File archivoIdxSku, File archivoDat,
            long generacionDatEsperada, String skuBuscado,
            Indexador.LectorDat lectorDat, ReceptorResultado receptor) throws IOException {
        byte[] claveSku = new byte[FormatoArchivo.SKU_MAX_BYTES];
        ArchivoIndice.codificarSku(skuBuscado, claveSku, 0);

        try (RandomAccessFile rafIdx = new RandomAccessFile(archivoIdxSku, "r");
             RandomAccessFile rafDat = new RandomAccessFile(archivoDat, "r")) {
            validarGeneracionDat(rafDat, generacionDatEsperada);
            ArchivoIndice.Cabecera cab = leerCabeceraCompatible(
                    rafIdx, ArchivoIndice.TIPO_SKU, generacionDatEsperada);
            if (cab.cantidadEntradas == 0) {
                return 0L;
            }

            byte[] entrada = new byte[FormatoArchivo.ENTRADA_IDX_SKU_BYTES];
            // Búsqueda binaria del límite inferior (primera entrada con sku >= claveSku)
            long izq = 0;
            long der = cab.cantidadEntradas;
            while (izq < der) {
                long medio = izq + ((der - izq) >>> 1);
                ArchivoIndice.leerEntrada(rafIdx, cab, medio, entrada);
                int cmp = ArchivoIndice.compararBytesSinSigno(
                        entrada, 0, claveSku, 0, FormatoArchivo.SKU_MAX_BYTES);
                if (cmp < 0) {
                    izq = medio + 1;
                } else {
                    der = medio;
                }
            }

            long encontrados = 0;
            for (long pos = izq; pos < cab.cantidadEntradas; pos++) {
                ArchivoIndice.leerEntrada(rafIdx, cab, pos, entrada);
                int cmp = ArchivoIndice.compararBytesSinSigno(
                        entrada, 0, claveSku, 0, FormatoArchivo.SKU_MAX_BYTES);
                if (cmp != 0) {
                    break;
                }
                long idIndice = ArchivoIndice.leerLong(entrada, 32);
                long offsetDat = ArchivoIndice.leerLong(entrada, 40);
                RegistroLeido leido = leerYValidarRegistro(
                        rafDat, lectorDat, offsetDat, idIndice, skuBuscado, false, 0L);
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

    /**
     * Busca ventas activas en el intervalo inclusivo [fechaDesde, fechaHasta] usando
     * búsqueda binaria del límite inferior y recorrido consecutivo.
     *
     * @return cantidad de registros activos entregados.
     */
    public static long buscarPorRangoFecha(File archivoIdxFecha, File archivoDat,
            long generacionDatEsperada, long fechaDesde, long fechaHasta,
            Indexador.LectorDat lectorDat, ReceptorResultado receptor) throws IOException {
        if (fechaDesde > fechaHasta) {
            throw new IllegalArgumentException("Intervalo de fechas inválido: "
                    + fechaDesde + " > " + fechaHasta);
        }

        try (RandomAccessFile rafIdx = new RandomAccessFile(archivoIdxFecha, "r");
             RandomAccessFile rafDat = new RandomAccessFile(archivoDat, "r")) {
            validarGeneracionDat(rafDat, generacionDatEsperada);
            ArchivoIndice.Cabecera cab = leerCabeceraCompatible(
                    rafIdx, ArchivoIndice.TIPO_FECHA, generacionDatEsperada);
            if (cab.cantidadEntradas == 0) {
                return 0L;
            }

            byte[] entrada = new byte[FormatoArchivo.ENTRADA_IDX_FECHA_BYTES];
            // Búsqueda binaria del límite inferior (primera entrada con fecha >= fechaDesde)
            long izq = 0;
            long der = cab.cantidadEntradas;
            while (izq < der) {
                long medio = izq + ((der - izq) >>> 1);
                ArchivoIndice.leerEntrada(rafIdx, cab, medio, entrada);
                long fechaActual = ArchivoIndice.leerLong(entrada, 0);
                if (fechaActual < fechaDesde) {
                    izq = medio + 1;
                } else {
                    der = medio;
                }
            }

            long encontrados = 0;
            for (long pos = izq; pos < cab.cantidadEntradas; pos++) {
                ArchivoIndice.leerEntrada(rafIdx, cab, pos, entrada);
                long fechaActual = ArchivoIndice.leerLong(entrada, 0);
                if (fechaActual > fechaHasta) {
                    break;
                }
                long idIndice = ArchivoIndice.leerLong(entrada, 8);
                long offsetDat = ArchivoIndice.leerLong(entrada, 16);
                RegistroLeido leido = leerYValidarRegistro(
                        rafDat, lectorDat, offsetDat, idIndice, null, true, fechaActual);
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
            throw new IllegalArgumentException("Generación DAT esperada inválida: "
                    + generacionEsperada);
        }
        if (rafDat.length() < FormatoArchivo.CABECERA_DAT_BYTES) {
            throw new IOException("Archivo DAT truncado: " + rafDat.length() + " bytes");
        }
        byte[] prefijo = new byte[24];
        rafDat.seek(0L);
        rafDat.readFully(prefijo);
        for (int i = 0; i < 8; i++) {
            if (prefijo[i] != MAGIA_DAT[i]) {
                throw new IOException("Magia de archivo DAT inválida");
            }
        }
        if (ArchivoIndice.leerInt(prefijo, 8) != FormatoArchivo.VERSION
                || ArchivoIndice.leerInt(prefijo, 12) != FormatoArchivo.CABECERA_DAT_BYTES) {
            throw new IOException("Versión o tamaño de cabecera DAT inválido");
        }
        long genDat = ArchivoIndice.leerLong(prefijo, 16);
        if (genDat != generacionEsperada) {
            throw new IOException("Generación incompatible en archivo DAT (" + genDat
                    + ") frente a la esperada (" + generacionEsperada + ")");
        }
    }

    private static ArchivoIndice.Cabecera leerCabeceraCompatible(
            RandomAccessFile rafIdx, int tipo, long generacionDatEsperada) throws IOException {
        if (generacionDatEsperada < 1) {
            throw new IllegalArgumentException("Generación DAT esperada inválida: "
                    + generacionDatEsperada);
        }
        ArchivoIndice.Cabecera cab = ArchivoIndice.leerYValidarCabecera(rafIdx, tipo);
        if (cab.generacionDat != generacionDatEsperada) {
            throw new IOException("Generación incompatible entre índice (" + cab.generacionDat
                    + ") y DAT (" + generacionDatEsperada + ")");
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
        if (reg.getVentaLineaId() != idEsperado) {
            throw new IOException("ID de registro DAT (" + reg.getVentaLineaId()
                    + ") no coincide con índice (" + idEsperado + ")");
        }
        if (skuEsperado != null && !skuEsperado.equals(reg.getSku())) {
            throw new IOException("SKU de registro DAT (" + reg.getSku()
                    + ") no coincide con índice (" + skuEsperado + ")");
        }
        if (validarFecha && reg.getFechaEpochMillis() != fechaEsperada) {
            throw new IOException("Fecha de registro DAT (" + reg.getFechaEpochMillis()
                    + ") no coincide con índice (" + fechaEsperada + ")");
        }

        byte estado = reg.getEstado();
        if (estado == FormatoArchivo.ESTADO_ELIMINADO) {
            return null;
        }
        if (estado != FormatoArchivo.ESTADO_ACTIVO) {
            throw new IOException("Estado de registro DAT inválido: " + estado);
        }
        return leido;
    }
}
