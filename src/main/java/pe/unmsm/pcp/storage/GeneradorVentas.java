package pe.unmsm.pcp.storage;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import pe.unmsm.pcp.contracts.RegistroVenta;

import static pe.unmsm.pcp.contracts.FormatoArchivo.*;

public final class GeneradorVentas {
    private GeneradorVentas() {}

    /** Crea un DAT nuevo de generación 1 sin sobrescribir archivos existentes. */
    public static void generar(Path destino, int cantidad, long semilla) throws IOException {
        if (cantidad < 0) throw new IllegalArgumentException("Cantidad negativa");
        Random azar = new Random(semilla);
        Files.createFile(destino);
        try (RandomAccessFile raf = new RandomAccessFile(destino.toFile(), "rw")) {
            raf.seek(CABECERA_DAT_BYTES);
            for (long id = 1; id <= cantidad; id++) {
                long fecha = 1_704_067_200_000L + azar.nextInt(366) * 86_400_000L; // Días de 2024 UTC
                int unidades = 1 + azar.nextInt(20);
                long total = unidades * (100L + azar.nextInt(100_000));
                String sku = "SKU-" + azar.nextInt(1000);
                String cliente = "Cliente " + azar.nextInt(10_000);
                CodecDat.escribir(raf, new RegistroVenta(id, fecha, unidades, total, sku, cliente, ESTADO_ACTIVO));
            }
            CodecDat.escribirCabecera(raf, new CodecDat.Cabecera(1, cantidad, cantidad, 0));
            raf.getFD().sync();
        } catch (IOException e) {
            Files.deleteIfExists(destino);
            throw e;
        }
    }
}
