package pe.unmsm.pcp.index;

import java.io.IOException;
import java.io.RandomAccessFile;
import pe.unmsm.pcp.contracts.FormatoArchivo;
import pe.unmsm.pcp.contracts.RegistroLeido;
import pe.unmsm.pcp.contracts.RegistroVenta;

/** Formato binario, cabecera de 32 bytes y operaciones de entrada para índices .idx. */
public final class ArchivoIndice {
    public static final int TIPO_ID = 1;
    public static final int TIPO_FECHA = 2;
    public static final int TIPO_SKU = 3;

    private static final byte[][] MAGIAS = {
        null,
        { 'I', 'D', 'X', 'I', 'D', '0', '0', '1' },
        { 'I', 'D', 'X', 'F', 'E', '0', '0', '1' },
        { 'I', 'D', 'X', 'S', 'K', '0', '0', '1' }
    };
    private static final int[] TAMANIOS = {
        0,
        FormatoArchivo.ENTRADA_IDX_ID_BYTES,
        FormatoArchivo.ENTRADA_IDX_FECHA_BYTES,
        FormatoArchivo.ENTRADA_IDX_SKU_BYTES
    };

    /** Metadatos validados de la cabecera de 32 bytes de un archivo .idx. */
    public static final class Cabecera {
        public final int tipo, version, bytesPorEntrada;
        public final long generacionDat, cantidadEntradas;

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
        if (tipo < TIPO_ID || tipo > TIPO_SKU) {
            throw new IllegalArgumentException("Tipo de índice inválido: " + tipo);
        }
        return TAMANIOS[tipo];
    }

    public static byte[] magiaDe(int tipo) {
        bytesPorEntrada(tipo);
        return MAGIAS[tipo];
    }

    /** Calcula 32 + posicion * bytesPorEntrada controlando desbordamiento. */
    public static long offsetDePosicion(long posicion, int bytesPorEntrada) throws IOException {
        if (posicion < 0 || bytesPorEntrada <= 0) {
            throw new IOException("Posición o tamaño de entrada inválido: " + posicion);
        }
        if (posicion > (Long.MAX_VALUE - FormatoArchivo.CABECERA_IDX_BYTES) / bytesPorEntrada) {
            throw new IOException("Desbordamiento al calcular offset en índice: " + posicion);
        }
        return FormatoArchivo.CABECERA_IDX_BYTES + posicion * bytesPorEntrada;
    }

    public static void escribirCabecera(RandomAccessFile raf, int tipo,
            long generacionDat, long cantidadEntradas) throws IOException {
        if (generacionDat < 1 || cantidadEntradas < 0) {
            throw new IllegalArgumentException("Cabecera inválida: gen=" + generacionDat
                    + ", cant=" + cantidadEntradas);
        }
        int tamEntrada = bytesPorEntrada(tipo);
        offsetDePosicion(cantidadEntradas, tamEntrada);
        raf.seek(0L);
        raf.write(MAGIAS[tipo]);
        raf.writeInt(FormatoArchivo.VERSION);
        raf.writeInt(tamEntrada);
        raf.writeLong(generacionDat);
        raf.writeLong(cantidadEntradas);
    }

    /** Lee y valida la cabecera de 32 bytes y la longitud física exacta del archivo. */
    public static Cabecera leerYValidarCabecera(RandomAccessFile raf, int tipoEsperado) throws IOException {
        int tamEsperado = bytesPorEntrada(tipoEsperado);
        long longitudArchivo = raf.length();
        if (longitudArchivo < FormatoArchivo.CABECERA_IDX_BYTES) {
            throw new IOException("Archivo de índice truncado: " + longitudArchivo + " bytes");
        }
        raf.seek(0L);
        byte[] magia = new byte[8];
        raf.readFully(magia);
        if (compararBytesSinSigno(magia, 0, MAGIAS[tipoEsperado], 0, 8) != 0) {
            throw new IOException("Magia de índice inválida para tipo " + tipoEsperado);
        }
        int version = raf.readInt();
        int bytesEntrada = raf.readInt();
        long generacion = raf.readLong();
        long cantidad = raf.readLong();

        if (version != FormatoArchivo.VERSION || bytesEntrada != tamEsperado
                || generacion < 1 || cantidad < 0) {
            throw new IOException("Cabecera de índice inválida (ver=" + version
                    + ", bytes=" + bytesEntrada + ", gen=" + generacion + ", cant=" + cantidad + ")");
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
            throw new IOException("Lectura fuera de límites: " + posicion);
        }
        raf.seek(offsetDePosicion(posicion, cabecera.bytesPorEntrada));
        raf.readFully(destino, 0, cabecera.bytesPorEntrada);
    }

    /** Extrae las entradas binarias de un registro leído (solo si está ACTIVO). */
    public static boolean extraerEntradas(RegistroLeido leido,
            byte[] entId, byte[] entFecha, byte[] entSku) throws IOException {
        if (leido == null || leido.getRegistro() == null) {
            throw new IOException("Registro leído nulo");
        }
        RegistroVenta reg = leido.getRegistro();
        if (reg.getEstado() == FormatoArchivo.ESTADO_ELIMINADO) {
            return false;
        }
        if (reg.getEstado() != FormatoArchivo.ESTADO_ACTIVO) {
            throw new IOException("Estado de registro inválido: " + reg.getEstado());
        }
        long id = reg.getVentaLineaId();
        long offsetDat = leido.getOffset();
        int recBytes = leido.getRecordBytes();
        if (id <= 0 || offsetDat < FormatoArchivo.CABECERA_DAT_BYTES
                || recBytes < FormatoArchivo.REGISTRO_DAT_MIN_BYTES
                || recBytes > FormatoArchivo.REGISTRO_DAT_MAX_BYTES) {
            throw new IOException("Metadatos de registro inválidos en offset " + offsetDat);
        }

        escribirLong(entId, 0, id);
        escribirLong(entId, 8, offsetDat);

        escribirLong(entFecha, 0, reg.getFechaEpochMillis());
        escribirLong(entFecha, 8, id);
        escribirLong(entFecha, 16, offsetDat);

        codificarSku(reg.getSku(), entSku, 0);
        escribirLong(entSku, 32, id);
        escribirLong(entSku, 40, offsetDat);
        return true;
    }

    /** Codifica un SKU ASCII [A-Z0-9-] en 32 bytes rellenados con 0x00. */
    public static void codificarSku(String sku, byte[] destino, int pos) {
        if (sku == null || sku.length() < FormatoArchivo.SKU_MIN_BYTES
                || sku.length() > FormatoArchivo.SKU_MAX_BYTES) {
            throw new IllegalArgumentException("SKU nulo o de longitud inválida");
        }
        int len = sku.length();
        for (int i = 0; i < len; i++) {
            char c = sku.charAt(i);
            if (!((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-')) {
                throw new IllegalArgumentException("Carácter inválido en SKU: " + c);
            }
            destino[pos + i] = (byte) c;
        }
        for (int i = len; i < FormatoArchivo.SKU_MAX_BYTES; i++) {
            destino[pos + i] = 0;
        }
    }

    /** Compara dos entradas binarias según el orden definido para cada índice. */
    public static int compararEntradas(int tipo, byte[] a, int posA, byte[] b, int posB) {
        if (tipo == TIPO_ID) {
            return Long.compare(leerLong(a, posA), leerLong(b, posB));
        }
        if (tipo == TIPO_FECHA) {
            int cmp = Long.compare(leerLong(a, posA), leerLong(b, posB));
            return (cmp != 0) ? cmp : Long.compare(leerLong(a, posA + 8), leerLong(b, posB + 8));
        }
        if (tipo == TIPO_SKU) {
            int cmp = compararBytesSinSigno(a, posA, b, posB, FormatoArchivo.SKU_MAX_BYTES);
            return (cmp != 0) ? cmp : Long.compare(leerLong(a, posA + 32), leerLong(b, posB + 32));
        }
        throw new IllegalArgumentException("Tipo de índice inválido: " + tipo);
    }

    public static int compararBytesSinSigno(byte[] a, int posA, byte[] b, int posB, int len) {
        for (int i = 0; i < len; i++) {
            int diff = (a[posA + i] & 0xFF) - (b[posB + i] & 0xFF);
            if (diff != 0) {
                return diff;
            }
        }
        return 0;
    }

    public static long leerLong(byte[] buf, int pos) {
        return ((long) (buf[pos] & 0xFF) << 56) | ((long) (buf[pos + 1] & 0xFF) << 48)
                | ((long) (buf[pos + 2] & 0xFF) << 40) | ((long) (buf[pos + 3] & 0xFF) << 32)
                | ((long) (buf[pos + 4] & 0xFF) << 24) | ((long) (buf[pos + 5] & 0xFF) << 16)
                | ((long) (buf[pos + 6] & 0xFF) << 8) | ((long) (buf[pos + 7] & 0xFF));
    }

    public static void escribirLong(byte[] buf, int pos, long valor) {
        for (int i = 7; i >= 0; i--) {
            buf[pos + i] = (byte) valor;
            valor >>>= 8;
        }
    }
}
