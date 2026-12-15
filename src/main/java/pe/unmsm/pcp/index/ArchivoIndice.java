package pe.unmsm.pcp.index;

import java.io.IOException;
import java.io.RandomAccessFile;
import pe.unmsm.pcp.contracts.FormatoArchivo;
import pe.unmsm.pcp.contracts.RegistroLeido;
import pe.unmsm.pcp.contracts.RegistroVenta;

/**
 * Formato binario, cabecera de 32 bytes y operaciones de entrada para los tres
 * archivos de índice (.idx): ID (16 B), FECHA (24 B) y SKU (48 B).
 */
public final class ArchivoIndice {
    public static final int TIPO_ID = 1;
    public static final int TIPO_FECHA = 2;
    public static final int TIPO_SKU = 3;

    private static final byte[] MAGIA_ID = { 'I', 'D', 'X', 'I', 'D', '0', '0', '1' };
    private static final byte[] MAGIA_FECHA = { 'I', 'D', 'X', 'F', 'E', '0', '0', '1' };
    private static final byte[] MAGIA_SKU = { 'I', 'D', 'X', 'S', 'K', '0', '0', '1' };

    /** Metadatos validados de la cabecera de 32 bytes de un archivo .idx. */
    public static final class Cabecera {
        public final int tipo;
        public final int version;
        public final int bytesPorEntrada;
        public final long generacionDat;
        public final long cantidadEntradas;

        public Cabecera(int tipo, int version, int bytesPorEntrada,
                long generacionDat, long cantidadEntradas) {
            this.tipo = tipo;
            this.version = version;
            this.bytesPorEntrada = bytesPorEntrada;
            this.generacionDat = generacionDat;
            this.cantidadEntradas = cantidadEntradas;
        }
    }

    private ArchivoIndice() { }

    public static int bytesPorEntrada(int tipo) {
        if (tipo == TIPO_ID) {
            return FormatoArchivo.ENTRADA_IDX_ID_BYTES;
        }
        if (tipo == TIPO_FECHA) {
            return FormatoArchivo.ENTRADA_IDX_FECHA_BYTES;
        }
        if (tipo == TIPO_SKU) {
            return FormatoArchivo.ENTRADA_IDX_SKU_BYTES;
        }
        throw new IllegalArgumentException("Tipo de índice inválido: " + tipo);
    }

    public static byte[] magiaDe(int tipo) {
        if (tipo == TIPO_ID) {
            return MAGIA_ID;
        }
        if (tipo == TIPO_FECHA) {
            return MAGIA_FECHA;
        }
        if (tipo == TIPO_SKU) {
            return MAGIA_SKU;
        }
        throw new IllegalArgumentException("Tipo de índice inválido: " + tipo);
    }

    /** Calcula 32 + posicion * bytesPorEntrada controlando desbordamiento. */
    public static long offsetDePosicion(long posicion, int bytesPorEntrada) throws IOException {
        if (posicion < 0 || bytesPorEntrada <= 0) {
            throw new IOException("Posición o tamaño de entrada inválido: " + posicion);
        }
        long maxPos = (Long.MAX_VALUE - FormatoArchivo.CABECERA_IDX_BYTES) / bytesPorEntrada;
        if (posicion > maxPos) {
            throw new IOException("Desbordamiento al calcular offset en índice: " + posicion);
        }
        return FormatoArchivo.CABECERA_IDX_BYTES + posicion * bytesPorEntrada;
    }

    public static void escribirCabecera(RandomAccessFile raf, int tipo,
            long generacionDat, long cantidadEntradas) throws IOException {
        if (generacionDat < 1) {
            throw new IllegalArgumentException("Generación DAT inválida: " + generacionDat);
        }
        if (cantidadEntradas < 0) {
            throw new IllegalArgumentException("Cantidad de entradas negativa: " + cantidadEntradas);
        }
        int tamEntrada = bytesPorEntrada(tipo);
        offsetDePosicion(cantidadEntradas, tamEntrada);

        byte[] cab = new byte[FormatoArchivo.CABECERA_IDX_BYTES];
        byte[] magia = magiaDe(tipo);
        for (int i = 0; i < 8; i++) {
            cab[i] = magia[i];
        }
        escribirInt(cab, 8, FormatoArchivo.VERSION);
        escribirInt(cab, 12, tamEntrada);
        escribirLong(cab, 16, generacionDat);
        escribirLong(cab, 24, cantidadEntradas);

        raf.seek(0L);
        raf.write(cab);
    }

    /** Lee y valida la cabecera de 32 bytes y la longitud física exacta del archivo. */
    public static Cabecera leerYValidarCabecera(RandomAccessFile raf, int tipoEsperado) throws IOException {
        long longitudArchivo = raf.length();
        if (longitudArchivo < FormatoArchivo.CABECERA_IDX_BYTES) {
            throw new IOException("Archivo de índice truncado: " + longitudArchivo + " bytes");
        }

        byte[] cab = new byte[FormatoArchivo.CABECERA_IDX_BYTES];
        raf.seek(0L);
        raf.readFully(cab);

        byte[] magiaEsperada = magiaDe(tipoEsperado);
        for (int i = 0; i < 8; i++) {
            if (cab[i] != magiaEsperada[i]) {
                throw new IOException("Magia de índice inválida para tipo " + tipoEsperado);
            }
        }

        int version = leerInt(cab, 8);
        if (version != FormatoArchivo.VERSION) {
            throw new IOException("Versión de índice no soportada: " + version);
        }

        int bytesEntrada = leerInt(cab, 12);
        int bytesEsperados = bytesPorEntrada(tipoEsperado);
        if (bytesEntrada != bytesEsperados) {
            throw new IOException("Bytes por entrada inválidos: " + bytesEntrada
                    + " (esperado " + bytesEsperados + ")");
        }

        long generacion = leerLong(cab, 16);
        if (generacion < 1) {
            throw new IOException("Generación DAT inválida en índice: " + generacion);
        }

        long cantidad = leerLong(cab, 24);
        if (cantidad < 0) {
            throw new IOException("Cantidad de entradas negativa en índice: " + cantidad);
        }

        long longitudEsperada = offsetDePosicion(cantidad, bytesEntrada);
        if (longitudArchivo != longitudEsperada) {
            throw new IOException("Longitud física inconsistente: real=" + longitudArchivo
                    + ", esperada=" + longitudEsperada);
        }

        return new Cabecera(tipoEsperado, version, bytesEntrada, generacion, cantidad);
    }

    public static void leerEntrada(RandomAccessFile raf, Cabecera cabecera,
            long posicion, byte[] destino) throws IOException {
        if (posicion < 0 || posicion >= cabecera.cantidadEntradas) {
            throw new IOException("Lectura fuera de límites: posicion=" + posicion
                    + ", cantidad=" + cabecera.cantidadEntradas);
        }
        long offset = offsetDePosicion(posicion, cabecera.bytesPorEntrada);
        raf.seek(offset);
        raf.readFully(destino, 0, cabecera.bytesPorEntrada);
    }

    /** Extrae las entradas binarias de un registro leído (solo si está ACTIVO). */
    public static boolean extraerEntradas(RegistroLeido leido,
            byte[] entradaId, byte[] entradaFecha, byte[] entradaSku) throws IOException {
        if (leido == null || leido.getRegistro() == null) {
            throw new IOException("Registro leído nulo");
        }
        RegistroVenta reg = leido.getRegistro();
        byte estado = reg.getEstado();
        if (estado == FormatoArchivo.ESTADO_ELIMINADO) {
            return false;
        }
        if (estado != FormatoArchivo.ESTADO_ACTIVO) {
            throw new IOException("Estado de registro inválido: " + estado);
        }

        long id = reg.getVentaLineaId();
        long offsetDat = leido.getOffset();
        int recordBytes = leido.getRecordBytes();
        if (id <= 0) {
            throw new IOException("ventaLineaId inválido: " + id);
        }
        if (offsetDat < FormatoArchivo.CABECERA_DAT_BYTES) {
            throw new IOException("Offset DAT inválido: " + offsetDat);
        }
        if (recordBytes < FormatoArchivo.REGISTRO_DAT_MIN_BYTES
                || recordBytes > FormatoArchivo.REGISTRO_DAT_MAX_BYTES) {
            throw new IOException("recordBytes fuera de rango: " + recordBytes);
        }

        long fecha = reg.getFechaEpochMillis();

        // ID: [id:8][offset:8]
        escribirLong(entradaId, 0, id);
        escribirLong(entradaId, 8, offsetDat);

        // FECHA: [fecha:8][id:8][offset:8]
        escribirLong(entradaFecha, 0, fecha);
        escribirLong(entradaFecha, 8, id);
        escribirLong(entradaFecha, 16, offsetDat);

        // SKU: [sku32:32][id:8][offset:8]
        codificarSku(reg.getSku(), entradaSku, 0);
        escribirLong(entradaSku, 32, id);
        escribirLong(entradaSku, 40, offsetDat);
        return true;
    }

    /** Codifica un SKU ASCII [A-Z0-9-] en 32 bytes rellenados con 0x00. */
    public static void codificarSku(String sku, byte[] destino, int pos) {
        if (sku == null) {
            throw new IllegalArgumentException("SKU nulo");
        }
        int len = sku.length();
        if (len < FormatoArchivo.SKU_MIN_BYTES || len > FormatoArchivo.SKU_MAX_BYTES) {
            throw new IllegalArgumentException("Longitud de SKU inválida: " + len);
        }
        for (int i = 0; i < len; i++) {
            char c = sku.charAt(i);
            boolean valido = (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-';
            if (!valido) {
                throw new IllegalArgumentException("Carácter inválido en SKU: " + c);
            }
            destino[pos + i] = (byte) c;
        }
        for (int i = len; i < FormatoArchivo.SKU_MAX_BYTES; i++) {
            destino[pos + i] = 0;
        }
    }

    /** Compara dos entradas binarias según el orden definido para cada tipo de índice. */
    public static int compararEntradas(int tipo, byte[] a, int posA, byte[] b, int posB) {
        if (tipo == TIPO_ID) {
            return Long.compare(leerLong(a, posA), leerLong(b, posB));
        }
        if (tipo == TIPO_FECHA) {
            int cmpFecha = Long.compare(leerLong(a, posA), leerLong(b, posB));
            if (cmpFecha != 0) {
                return cmpFecha;
            }
            return Long.compare(leerLong(a, posA + 8), leerLong(b, posB + 8));
        }
        if (tipo == TIPO_SKU) {
            int cmpSku = compararBytesSinSigno(a, posA, b, posB, FormatoArchivo.SKU_MAX_BYTES);
            if (cmpSku != 0) {
                return cmpSku;
            }
            return Long.compare(leerLong(a, posA + 32), leerLong(b, posB + 32));
        }
        throw new IllegalArgumentException("Tipo de índice inválido: " + tipo);
    }

    public static int compararBytesSinSigno(byte[] a, int posA, byte[] b, int posB, int len) {
        for (int i = 0; i < len; i++) {
            int ba = a[posA + i] & 0xFF;
            int bb = b[posB + i] & 0xFF;
            if (ba != bb) {
                return ba - bb;
            }
        }
        return 0;
    }

    public static int leerInt(byte[] buf, int pos) {
        return ((buf[pos] & 0xFF) << 24)
                | ((buf[pos + 1] & 0xFF) << 16)
                | ((buf[pos + 2] & 0xFF) << 8)
                | (buf[pos + 3] & 0xFF);
    }

    public static void escribirInt(byte[] buf, int pos, int valor) {
        buf[pos] = (byte) (valor >>> 24);
        buf[pos + 1] = (byte) (valor >>> 16);
        buf[pos + 2] = (byte) (valor >>> 8);
        buf[pos + 3] = (byte) valor;
    }

    public static long leerLong(byte[] buf, int pos) {
        return ((long) (buf[pos] & 0xFF) << 56)
                | ((long) (buf[pos + 1] & 0xFF) << 48)
                | ((long) (buf[pos + 2] & 0xFF) << 40)
                | ((long) (buf[pos + 3] & 0xFF) << 32)
                | ((long) (buf[pos + 4] & 0xFF) << 24)
                | ((long) (buf[pos + 5] & 0xFF) << 16)
                | ((long) (buf[pos + 6] & 0xFF) << 8)
                | ((long) (buf[pos + 7] & 0xFF));
    }

    public static void escribirLong(byte[] buf, int pos, long valor) {
        buf[pos] = (byte) (valor >>> 56);
        buf[pos + 1] = (byte) (valor >>> 48);
        buf[pos + 2] = (byte) (valor >>> 40);
        buf[pos + 3] = (byte) (valor >>> 32);
        buf[pos + 4] = (byte) (valor >>> 24);
        buf[pos + 5] = (byte) (valor >>> 16);
        buf[pos + 6] = (byte) (valor >>> 8);
        buf[pos + 7] = (byte) valor;
    }
}
