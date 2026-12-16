package pe.unmsm.pcp.pack;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import pe.unmsm.pcp.contracts.RegistroLeido;
import pe.unmsm.pcp.index.Indexador;
import pe.unmsm.pcp.recovery.Manifiesto;
import pe.unmsm.pcp.storage.CodecDat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static pe.unmsm.pcp.contracts.FormatoArchivo.CABECERA_DAT_BYTES;
import static pe.unmsm.pcp.contracts.FormatoArchivo.ESTADO_ACTIVO;
import static pe.unmsm.pcp.index.ArchivoIndice.*;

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
                    for (long restantes = entrada.length(); restantes > 0; ) {
                        verificarInterrupcion();
                        int bytes = (int) Math.min(restantes, buffer.length);
                        entrada.readFully(buffer, 0, bytes);
                        salida.write(buffer, 0, bytes);
                        restantes -= bytes;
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

    /** Prepara la generación para publicar tras completar las tareas PACK, bajo la misma exclusión. */
    public static Manifiesto prepararPack(Path repositorio, Manifiesto origen, File[] partesOrdenadas)
            throws IOException, InterruptedException {
        if (!Manifiesto.leer(repositorio).equals(origen)) throw new IOException("Cambió la generación de origen");
        long activos;
        try (RandomAccessFile raf = new RandomAccessFile(origen.datos(repositorio), "r")) {
            CodecDat.Cabecera cab = CodecDat.leerCabecera(raf);
            if (cab.generacion() != origen.generacionDatos()) throw new IOException("Generación de origen inválida");
            activos = cab.activos();
        }
        Manifiesto destino = siguienteGeneracion(repositorio, origen);
        File dat = destino.datos(repositorio);
        concatenar(partesOrdenadas, dat, destino.generacionDatos(), activos);

        Path temporal = Files.createTempDirectory(Files.createDirectories(repositorio.resolve("tmp")), "pack-");
        File[] segmentos = {temporal.resolve("id.seg").toFile(), temporal.resolve("fecha.seg").toFile(),
                temporal.resolve("sku.seg").toFile()};
        Indexador.indexarSegmento(dat, CABECERA_DAT_BYTES, dat.length(), CodecDat::leerEn,
                temporal.toFile(), "pack", segmentos[0], segmentos[1], segmentos[2]);
        for (int tipo = TIPO_ID; tipo <= TIPO_SKU; tipo++) {
            File segmento = segmentos[tipo - TIPO_ID];
            Indexador.fusionarSegmentos(tipo, new File[]{segmento}, destino.generacionDatos(),
                    destino.indice(repositorio, tipo), temporal.toFile(), "pack-fusion");
            Files.delete(segmento.toPath());
        }
        Files.delete(temporal);
        return destino;
    }

    private static Manifiesto siguienteGeneracion(Path repositorio, Manifiesto origen) throws IOException {
        long datos = origen.generacionDatos(), indices = origen.generacionIndices();
        while (datos < Long.MAX_VALUE && indices < Long.MAX_VALUE) {
            Manifiesto candidato = new Manifiesto(++datos, ++indices);
            if (Files.notExists(candidato.datos(repositorio).toPath(), NOFOLLOW_LINKS)
                    && Files.notExists(candidato.indice(repositorio, TIPO_ID).toPath(), NOFOLLOW_LINKS)
                    && Files.notExists(candidato.indice(repositorio, TIPO_FECHA).toPath(), NOFOLLOW_LINKS)
                    && Files.notExists(candidato.indice(repositorio, TIPO_SKU).toPath(), NOFOLLOW_LINKS)) {
                return candidato;
            }
        }
        throw new IOException("Se agotaron las generaciones disponibles");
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
