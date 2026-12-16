package pe.unmsm.pcp.storage;

import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

public class PruebaGeneradorVentas {
    private static String probar(Path ruta, int cantidad, long semilla, boolean verificar) throws Exception {
        GeneradorVentas.generar(ruta, cantidad, semilla);
        try (RandomAccessFile f = new RandomAccessFile(ruta.toFile(), "r")) {
            var esperada = new CodecDat.Cabecera(1, cantidad, cantidad, 0);
            if (!CodecDat.leerCabecera(f).equals(esperada)) throw new AssertionError("Cabecera");
            if (verificar) {
                long pos = 64;
                for (int id = 1; id <= cantidad; id++) {
                    var leido = CodecDat.leerEn(f, pos);
                    if (leido.getRegistro().getVentaLineaId() != id || leido.getRegistro().getEstado() != 0)
                        throw new AssertionError("Venta " + id);
                    pos += leido.getRecordBytes();
                }
                if (pos != f.length()) throw new AssertionError("Fin incorrecto");
            }
            f.seek(0);
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            byte[] bloque = new byte[8192];
            int n;
            while ((n = f.read(bloque)) != -1) hash.update(bloque, 0, n);
            return f.length() + " bytes " + HexFormat.of().formatHex(hash.digest());
        } finally {
            Files.delete(ruta);
        }
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("ventas");
        Path ruta = dir.resolve("ventas.dat");
        try {
            for (int n : new int[]{0, 1, 100_000, 1_000_000}) {
                String resultado = probar(ruta, n, 42, true);
                if (!resultado.equals(probar(ruta, n, 42, false))) throw new AssertionError("Repetición");
                if (n == 1 && resultado.equals(probar(ruta, n, 43, false))) throw new AssertionError("Semilla");
                System.out.println("PASS " + n + " " + resultado);
            }
        } finally {
            Files.delete(dir);
        }
    }
}
