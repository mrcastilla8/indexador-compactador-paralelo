package pe.unmsm.pcp.storage;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.util.regex.Pattern;
import pe.unmsm.pcp.contracts.RegistroLeido;
import pe.unmsm.pcp.contracts.RegistroVenta;

import static java.nio.charset.StandardCharsets.*;
import static pe.unmsm.pcp.contracts.FormatoArchivo.*;

/** Cada llamador conserva y cierra su propio RAF. ByteBuffer usa big-endian. */
public final class CodecDat {
    private static final Pattern SKU = Pattern.compile("[A-Z0-9-]+");

    private CodecDat() {}

    public record Cabecera(long generacion, long total, long activos, long eliminados) {}

    private static void exigir(boolean valido, String campo) throws IOException {
        if (!valido) throw new IOException("DAT inválido: " + campo);
    }

    private static void validar(Cabecera c) throws IOException {
        exigir(c.generacion > 0, "generación");
        exigir(c.total >= 0 && c.activos >= 0 && c.eliminados >= 0
                && c.total - c.activos == c.eliminados, "contadores");
    }

    public static void escribirCabecera(RandomAccessFile raf, Cabecera c) throws IOException {
        validar(c);
        ByteBuffer b = ByteBuffer.allocate(CABECERA_DAT_BYTES);
        b.put("LSDFDAT1".getBytes(US_ASCII)).putInt(VERSION).putInt(CABECERA_DAT_BYTES);
        b.putLong(c.generacion).putLong(c.total).putLong(c.activos).putLong(c.eliminados);
        raf.seek(0);
        raf.write(b.array());
    }

    private static Cabecera leerCampos(RandomAccessFile raf) throws IOException {
        raf.seek(0);
        byte[] magia = new byte[8];
        raf.readFully(magia);
        exigir("LSDFDAT1".equals(new String(magia, US_ASCII)), "firma");
        exigir(raf.readInt() == VERSION && raf.readInt() == CABECERA_DAT_BYTES, "versión o tamaño");
        Cabecera c = new Cabecera(raf.readLong(), raf.readLong(), raf.readLong(), raf.readLong());
        exigir(c.generacion > 0, "generación");
        exigir(raf.readLong() == 0 && raf.readLong() == 0, "reservado");
        return c;
    }

    public static Cabecera leerCabecera(RandomAccessFile raf) throws IOException {
        Cabecera c = leerCampos(raf);
        validar(c);
        return c;
    }

    /** Al abrir el repositorio en exclusiva, reparar solo tras recorrer todo el DAT. */
    public static Cabecera validarYReparar(RandomAccessFile raf) throws IOException {
        Cabecera inicial = leerCampos(raf);
        long fin = raf.length(), total = 0, activos = 0;
        for (long pos = CABECERA_DAT_BYTES; pos < fin; total++) {
            RegistroLeido leido = leerEn(raf, pos);
            if (leido.getRegistro().getEstado() == ESTADO_ACTIVO) activos++;
            pos += leido.getRecordBytes();
        }
        // Una eliminación lógica nunca cambia el número de registros físicos.
        exigir(total == inicial.total, "total físico distinto al declarado en la cabecera");
        Cabecera real = new Cabecera(inicial.generacion, total, activos, total - activos);
        if (!real.equals(inicial)) {
            escribirCabecera(raf, real);
            raf.getFD().sync();
        }
        return real;
    }

    private static void validar(RegistroVenta r) throws IOException {
        exigir(r.getEstado() == ESTADO_ACTIVO || r.getEstado() == ESTADO_ELIMINADO, "estado");
        exigir(r.getVentaLineaId() > 0 && r.getCantidad() > 0 && r.getTotalCentavos() >= 0,
                "ID, cantidad o total");
        String sku = r.getSku();
        exigir(sku != null && sku.length() <= SKU_MAX_BYTES && SKU.matcher(sku).matches(), "SKU");
        String cliente = r.getCliente();
        exigir(cliente != null && !cliente.isEmpty() && cliente.length() <= CLIENTE_MAX_BYTES, "cliente");
    }

    /** Escribe en el cursor actual y devuelve el tamaño. El lote gestiona la cabecera. */
    public static int escribir(RandomAccessFile raf, RegistroVenta r) throws IOException {
        validar(r);
        byte[] sku = r.getSku().getBytes(US_ASCII);
        ByteBuffer cliente = UTF_8.newEncoder().encode(CharBuffer.wrap(r.getCliente()));
        int n = cliente.remaining();
        exigir(n <= CLIENTE_MAX_BYTES, "bytes de cliente");
        int tam = REGISTRO_DAT_BYTES_BASE + sku.length + n;
        ByteBuffer b = ByteBuffer.allocate(tam);
        b.putInt(tam).put(r.getEstado()).putLong(r.getVentaLineaId()).putLong(r.getFechaEpochMillis());
        b.putInt(r.getCantidad()).putLong(r.getTotalCentavos());
        b.put((byte) sku.length).put(sku).putShort((short) n).put(cliente);
        raf.write(b.array());
        return tam;
    }

    public static RegistroLeido leerEn(RandomAccessFile raf, long offset) throws IOException {
        exigir(offset >= CABECERA_DAT_BYTES, "offset");
        raf.seek(offset);
        int tam = raf.readInt();
        exigir(tam >= REGISTRO_DAT_MIN_BYTES && tam <= REGISTRO_DAT_MAX_BYTES, "recordBytes");
        ByteBuffer b = ByteBuffer.allocate(tam - Integer.BYTES);
        raf.readFully(b.array());
        byte estado = b.get();
        long id = b.getLong(), fecha = b.getLong();
        int cantidad = b.getInt();
        long total = b.getLong();
        int k = Byte.toUnsignedInt(b.get());
        exigir(k >= SKU_MIN_BYTES && k <= SKU_MAX_BYTES && b.remaining() >= k + 2, "Lsku");
        String sku = new String(b.array(), b.position(), k, US_ASCII);
        b.position(b.position() + k);
        int n = Short.toUnsignedInt(b.getShort());
        exigir(n >= CLIENTE_MIN_BYTES && n <= CLIENTE_MAX_BYTES && n == b.remaining(), "Lcliente");
        String cliente = UTF_8.newDecoder().decode(b).toString();
        RegistroVenta r = new RegistroVenta(id, fecha, cantidad, total, sku, cliente, estado);
        validar(r);
        return new RegistroLeido(r, offset, tam);
    }

    /** El coordinador excluye otras mutaciones y aporta el offset del índice primario. */
    public static boolean eliminar(RandomAccessFile raf, long offset, long id) throws IOException {
        Cabecera c = leerCabecera(raf);
        RegistroVenta r = leerEn(raf, offset).getRegistro();
        exigir(r.getVentaLineaId() == id, "ID distinto al buscado");
        if (r.getEstado() == ESTADO_ELIMINADO) return false;
        exigir(c.activos > 0, "activos");
        raf.seek(offset + Integer.BYTES);
        raf.writeByte(ESTADO_ELIMINADO);
        raf.seek(32);
        raf.writeLong(c.activos - 1);
        raf.writeLong(c.eliminados + 1);
        raf.getFD().sync();
        return true;
    }
}
