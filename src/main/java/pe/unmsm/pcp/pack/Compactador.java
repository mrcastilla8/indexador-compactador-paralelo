package pe.unmsm.pcp.pack;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import pe.unmsm.pcp.contracts.RegistroLeido;
import pe.unmsm.pcp.storage.CodecDat;

import static pe.unmsm.pcp.contracts.FormatoArchivo.CABECERA_DAT_BYTES;
import static pe.unmsm.pcp.contracts.FormatoArchivo.ESTADO_ACTIVO;

public final class Compactador {
    private static final int BUFFER_BYTES = 16 * 1024;

    private Compactador() { }

    public record Salida(long bytes, long registros) { }

    /** Escribe una parte nueva, sin cabecera, para un rango alineado por el coordinador. */
    public static Salida compactarSegmento(File dat, long inicio, long fin, File parte)
            throws IOException, InterruptedException {
        if (inicio < CABECERA_DAT_BYTES || fin < inicio) {
            throw new IOException("Rango de compactación inválido [" + inicio + ", " + fin + ")");
        }
        verificarInterrupcion();
        Files.createFile(parte.toPath());
        try (RandomAccessFile entrada = new RandomAccessFile(dat, "r");
             RandomAccessFile salida = new RandomAccessFile(parte, "rw")) {
            if (fin > entrada.length()) throw new IOException("El segmento supera el final del DAT");
            byte[] buffer = new byte[BUFFER_BYTES];
            int usados = 0;
            long activos = 0;
            for (long offset = inicio; offset < fin; ) {
                verificarInterrupcion();
                RegistroLeido leido = CodecDat.leerEn(entrada, offset);
                int bytes = leido.getRecordBytes();
                if (bytes > fin - offset) throw new IOException("Segmento desalineado en " + offset);
                if (leido.getRegistro().getEstado() == ESTADO_ACTIVO) {
                    if (bytes > buffer.length - usados) {
                        salida.write(buffer, 0, usados);
                        usados = 0;
                    }
                    entrada.seek(offset);
                    entrada.readFully(buffer, usados, bytes);
                    usados += bytes;
                    activos++;
                }
                offset += bytes;
            }
            salida.write(buffer, 0, usados);
            salida.getFD().sync();
            return new Salida(salida.length(), activos);
        } catch (IOException | InterruptedException | RuntimeException e) {
            descartar(parte, e);
            throw e;
        }
    }

    /** Ensambla las partes completadas en orden de offset, bajo exclusión del repositorio. */
    public static void concatenar(File[] partes, File destino, long generacion, long activos)
            throws IOException, InterruptedException {
        CodecDat.Cabecera cabecera = new CodecDat.Cabecera(generacion, activos, activos, 0);
        verificarInterrupcion();
        Files.createFile(destino.toPath());
        try (RandomAccessFile salida = new RandomAccessFile(destino, "rw")) {
            CodecDat.escribirCabecera(salida, cabecera);
            byte[] buffer = new byte[BUFFER_BYTES];
            for (File parte : partes) {
                verificarInterrupcion();
                try (RandomAccessFile entrada = new RandomAccessFile(parte, "r")) {
                    for (int bytes; (bytes = entrada.read(buffer)) != -1; ) {
                        verificarInterrupcion();
                        salida.write(buffer, 0, bytes);
                    }
                }
            }
            if (!CodecDat.validarYReparar(salida).equals(cabecera)) {
                throw new IOException("El DAT compactado contiene registros eliminados");
            }
            verificarInterrupcion();
            salida.getFD().sync();
        } catch (IOException | InterruptedException | RuntimeException e) {
            descartar(destino, e);
            throw e;
        }
    }

    private static void verificarInterrupcion() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException("PACK interrumpido");
    }

    private static void descartar(File archivo, Exception fallo) {
        try {
            Files.deleteIfExists(archivo.toPath());
        } catch (IOException e) {
            fallo.addSuppressed(e);
        }
    }
}
