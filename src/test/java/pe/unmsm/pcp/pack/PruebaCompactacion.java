package pe.unmsm.pcp.pack;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.TimeUnit;
import pe.unmsm.pcp.contracts.RegistroVenta;
import pe.unmsm.pcp.storage.CodecDat;

import static pe.unmsm.pcp.contracts.FormatoArchivo.*;

public final class PruebaCompactacion {
    private static void comprobar(boolean condicion, String mensaje) {
        if (!condicion) throw new AssertionError(mensaje);
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("prueba-pack-");
        try {
            probar(Files.createDirectory(dir.resolve("vacio")), 0, 0);
            probar(Files.createDirectory(dir.resolve("activos")), 40, 0);
            probar(Files.createDirectory(dir.resolve("eliminados")), 40, 1);
            Path mixto = Files.createDirectory(dir.resolve("mixto"));
            probar(mixto, 100_000, 5);
            probarFallos(mixto);
        } finally {
            try (var rutas = Files.walk(dir)) {
                for (Path ruta : rutas.sorted(Comparator.reverseOrder()).toList()) Files.delete(ruta);
            }
        }
    }

    private static void probar(Path dir, int total, int eliminarCada) throws Exception {
        File dat = dir.resolve("origen.dat").toFile();
        long[] cortes = new long[9];
        Arrays.fill(cortes, CABECERA_DAT_BYTES);
        long activos = total - (eliminarCada == 0 ? 0 : total / eliminarCada);
        try (RandomAccessFile raf = new RandomAccessFile(dat, "rw")) {
            CodecDat.escribirCabecera(raf, new CodecDat.Cabecera(1, total, activos, total - activos));
            for (int i = 1; i <= total; i++) {
                byte estado = eliminarCada != 0 && i % eliminarCada == 0 ? ESTADO_ELIMINADO : ESTADO_ACTIVO;
                CodecDat.escribir(raf, new RegistroVenta(i, i * 1000L, 1, i, "SKU-" + i % 13,
                        "Línea " + i, estado));
                if (i % (total / 8) == 0) cortes[i / (total / 8)] = raf.getFilePointer();
            }
        }

        for (int hilos : new int[]{1, 2, 4, 8}) {
            File[] partes = new File[hilos];
            Thread[] workers = new Thread[hilos];
            Throwable[] errores = new Throwable[hilos];
            for (int i = 0; i < hilos; i++) {
                int p = i, salto = 8 / hilos;
                partes[p] = dir.resolve("parte-" + hilos + "-" + i + ".part").toFile();
                workers[p] = new Thread(() -> {
                    try {
                        var r = Compactador.compactarSegmento(dat, cortes[p * salto],
                                cortes[(p + 1) * salto], partes[p]);
                        comprobar(r.bytes() == partes[p].length() && r.registros() == activos / hilos,
                                "Contadores de la parte " + p);
                    } catch (Exception | AssertionError e) {
                        errores[p] = e;
                    }
                });
                workers[p].start();
            }
            for (Thread worker : workers) worker.join();
            for (Throwable error : errores) if (error != null) throw new AssertionError(error);
            File destino = dir.resolve("compactado-" + hilos + ".dat").toFile();
            Compactador.concatenar(partes, destino, 2, activos);
            compararActivos(dat, destino, activos);
            System.out.printf("PASS PACK %d hilos, %d/%d activos, %d -> %d bytes%n",
                    hilos, activos, total, dat.length(), destino.length());
        }
        if (total == 0) {
            File vacio = dir.resolve("sin-partes.dat").toFile();
            Compactador.concatenar(new File[0], vacio, 2, 0);
            compararActivos(dat, vacio, 0);
        }
    }

    private static void probarFallos(Path dir) throws Exception {
        File dat = dir.resolve("origen.dat").toFile();
        probarInterrupcion(dat, dir.resolve("interrumpida.part").toFile());
        File parcial = dir.resolve("fallo.part").toFile();
        try {
            Compactador.compactarSegmento(dat, CABECERA_DAT_BYTES, CABECERA_DAT_BYTES + 1, parcial);
            throw new AssertionError("Se aceptó un segmento desalineado");
        } catch (IOException esperado) {
            comprobar(!parcial.exists(), "Quedó una parte de un segmento fallido");
        }
        File truncado = dir.resolve("parte-1-0.part").toFile();
        try (RandomAccessFile raf = new RandomAccessFile(truncado, "rw")) {
            raf.setLength(raf.length() - 1);
        }
        File fallido = dir.resolve("fallido.dat").toFile();
        try {
            Compactador.concatenar(new File[]{truncado}, fallido, 2, 80_000);
            throw new AssertionError("Se aceptó una parte truncada");
        } catch (IOException esperado) {
            comprobar(!fallido.exists(), "Quedó un DAT incompleto");
        }
        System.out.println("PASS PACK segmento desalineado y parte truncada");

        byte[] contenido = {17, 31, 52};
        Files.write(parcial.toPath(), contenido);
        try {
            Compactador.compactarSegmento(dat, CABECERA_DAT_BYTES, dat.length(), parcial);
            throw new AssertionError("Se aceptó una ruta de parte existente");
        } catch (FileAlreadyExistsException esperado) {
            comprobar(Arrays.equals(contenido, Files.readAllBytes(parcial.toPath())), "Se alteró la parte existente");
        }
        Files.write(fallido.toPath(), contenido);
        try {
            Compactador.concatenar(new File[0], fallido, 2, 0);
            throw new AssertionError("Se aceptó una ruta DAT existente");
        } catch (FileAlreadyExistsException esperado) {
            comprobar(Arrays.equals(contenido, Files.readAllBytes(fallido.toPath())), "Se alteró el DAT existente");
        }
        System.out.println("PASS PACK conserva los archivos preexistentes al rechazar ambas salidas");
    }

    private static void probarInterrupcion(File dat, File parte) throws InterruptedException {
        Throwable[] fallo = new Throwable[1];
        Thread trabajador = new Thread(() -> {
            try {
                Compactador.compactarSegmento(dat, CABECERA_DAT_BYTES, dat.length(), parte);
            } catch (IOException | InterruptedException e) {
                fallo[0] = e;
            }
        });
        trabajador.start();
        try {
            long inicio = System.nanoTime();
            while (parte.length() == 0 && trabajador.isAlive()
                    && System.nanoTime() - inicio < TimeUnit.SECONDS.toNanos(10)) Thread.sleep(1);
            comprobar(parte.length() > 0 && trabajador.isAlive(), "No se observó la parte en escritura");
        } finally {
            trabajador.interrupt();
            trabajador.join();
        }
        if (!(fallo[0] instanceof InterruptedException)) throw new AssertionError("PACK no interrumpido", fallo[0]);
        comprobar(!parte.exists(), "Quedó la parte interrumpida");
        System.out.println("PASS PACK interrupción durante la escritura y eliminación de la parte incompleta");
    }

    private static void compararActivos(File origen, File destino, long activos) throws IOException {
        try (RandomAccessFile antes = new RandomAccessFile(origen, "r");
             RandomAccessFile despues = new RandomAccessFile(destino, "r")) {
            comprobar(CodecDat.leerCabecera(despues).equals(new CodecDat.Cabecera(2, activos, activos, 0)),
                    "Cabecera compactada");
            byte[] esperado = new byte[REGISTRO_DAT_MAX_BYTES], obtenido = esperado.clone();
            long nuevo = CABECERA_DAT_BYTES, bytesEliminados = 0;
            for (long offset = CABECERA_DAT_BYTES; offset < antes.length(); ) {
                var leido = CodecDat.leerEn(antes, offset);
                int tam = leido.getRecordBytes();
                if (leido.getRegistro().getEstado() == ESTADO_ACTIVO) {
                    antes.seek(offset);
                    antes.readFully(esperado, 0, tam);
                    despues.seek(nuevo);
                    despues.readFully(obtenido, 0, tam);
                    comprobar(Arrays.equals(esperado, 0, tam, obtenido, 0, tam), "Registro alterado");
                    nuevo += tam;
                } else {
                    bytesEliminados += tam;
                }
                offset += tam;
            }
            comprobar(nuevo == despues.length() && nuevo == antes.length() - bytesEliminados,
                    "Tamaño compactado incorrecto");
        }
    }
}
