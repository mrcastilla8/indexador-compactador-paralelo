package pe.unmsm.pcp.storage;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import pe.unmsm.pcp.contracts.RegistroVenta;
import pe.unmsm.pcp.storage.CodecDat.Cabecera;

public class PruebaCodecDat {
    interface Accion { void ejecutar() throws IOException; }

    static void rechazar(Accion accion) throws IOException {
        try {
            accion.ejecutar();
            throw new AssertionError("Se aceptó un DAT inválido");
        } catch (IOException esperada) { }
    }

    static void comprobar(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    static RegistroVenta venta(long id, String sku, String cliente) {
        return new RegistroVenta(id, -123, 2, 999, sku, cliente, (byte) 0);
    }

    public static void main(String[] args) throws IOException {
        Path ruta = Files.createTempFile("codec", ".dat");
        try (RandomAccessFile f = new RandomAccessFile(ruta.toFile(), "rw")) {
            Cabecera c = new Cabecera(7, 2, 2, 0);
            CodecDat.escribirCabecera(f, c);
            comprobar(f.length() == 64);
            comprobar(CodecDat.escribir(f, venta(1, "A", "B")) == 38);
            String cliente = "ñ".repeat(127) + "!";
            comprobar(CodecDat.escribir(f, venta(2, "Z-09".repeat(8), cliente)) == 323);
            comprobar(f.length() == 425 && CodecDat.validarYReparar(f).equals(c));
            f.seek(64);
            comprobar(f.readUnsignedByte() == 0 && f.readUnsignedShort() == 0 && f.readUnsignedByte() == 38);
            f.seek(69);
            comprobar(f.readLong() == 1 && f.readLong() == -123 && f.readInt() == 2 && f.readLong() == 999);
            var segundo = CodecDat.leerEn(f, 102);
            comprobar(segundo.getOffset() == 102 && segundo.getRecordBytes() == 323);
            comprobar(segundo.getRegistro().getCliente().equals(cliente));
            rechazar(() -> CodecDat.eliminar(f, 64, 2));
            comprobar(CodecDat.eliminar(f, 64, 1) && !CodecDat.eliminar(f, 64, 1));
            f.seek(68);
            comprobar(f.readByte() == 1 && f.length() == 425);
            Cabecera actual = new Cabecera(7, 2, 1, 1);
            comprobar(CodecDat.leerCabecera(f).equals(actual));
            CodecDat.escribirCabecera(f, c);
            comprobar(CodecDat.validarYReparar(f).equals(actual) && CodecDat.leerCabecera(f).equals(actual));
            // Corte después de decrementar activos y antes de incrementar eliminados.
            f.seek(40);
            f.writeLong(0);
            rechazar(() -> CodecDat.leerCabecera(f));
            comprobar(CodecDat.validarYReparar(f).equals(actual) && CodecDat.leerCabecera(f).equals(actual));

            for (String sku : new String[]{"", "á", "a", "A".repeat(33)})
                rechazar(() -> CodecDat.escribir(f, venta(3, sku, "X")));
            for (String nombre : new String[]{"", cliente + "X", "\uD800"})
                rechazar(() -> CodecDat.escribir(f, venta(3, "A", nombre)));
            rechazar(() -> CodecDat.escribir(f, venta(0, "A", "X")));
            rechazar(() -> CodecDat.leerEn(f, 425));
            for (int pos : new int[]{0, 11, 15, 16, 31, 48}) {
                f.seek(pos);
                f.writeByte(255);
                rechazar(() -> CodecDat.leerCabecera(f));
                CodecDat.escribirCabecera(f, actual);
            }
            // Longitud, estado, Lsku, ASCII, Lcliente y UTF-8 del primer registro.
            for (int pos : new int[]{64, 68, 97, 98, 100, 101}) {
                f.seek(pos);
                byte original = f.readByte();
                f.seek(pos);
                f.writeByte(255);
                rechazar(() -> CodecDat.leerEn(f, 64));
                f.seek(pos);
                f.writeByte(original);
            }
            comprobar(CodecDat.leerEn(f, 64).getRegistro().getEstado() == 1);
            f.setLength(424);
            rechazar(() -> CodecDat.validarYReparar(f));
            comprobar(CodecDat.leerCabecera(f).equals(actual));
            f.setLength(102); // Falta todo el segundo registro.
            rechazar(() -> CodecDat.validarYReparar(f));
            comprobar(CodecDat.leerCabecera(f).equals(actual));
            System.out.println("PASS CodecDat: 64 + 38 + 323 = 425 bytes");
        } finally {
            Files.delete(ruta);
        }
    }
}
