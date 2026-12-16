package pe.unmsm.pcp.pack;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import pe.unmsm.pcp.contracts.RegistroLeido;
import pe.unmsm.pcp.index.Indexador;
import pe.unmsm.pcp.queue.CoordinadorTrabajos;
import pe.unmsm.pcp.queue.GrupoTrabajadores;
import pe.unmsm.pcp.recovery.Manifiesto;
import pe.unmsm.pcp.storage.CodecDat;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static pe.unmsm.pcp.contracts.FormatoArchivo.*;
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

    /** Prepara la generación a partir de partes completas del DAT de origen, en orden físico y bajo exclusión. */
    public static Manifiesto prepararPack(Path repositorio, Manifiesto origen, File[] partesOrdenadas)
            throws IOException, InterruptedException {
        return prepararPack(repositorio, origen, partesOrdenadas, leerActivos(repositorio, origen));
    }

    /**
     * Encola PACK en el grupo ya iniciado y prepara la generación cuando todas sus partes terminan.
     * El coordinador mantiene la exclusión desde antes de esta llamada hasta publicar o descartar.
     * Debe usar el mismo manejador que el grupo y decidir qué trabajos persistidos corresponden al DAT
     * de origen antes de iniciar los trabajadores. El descriptor v1 no identifica esa generación.
     */
    public static Manifiesto prepararPack(Path repositorio, Manifiesto origen,
            GrupoTrabajadores grupo, ManejadorPack manejador) throws IOException, InterruptedException {
        File dat = origen.datos(repositorio);
        long activos = leerActivos(repositorio, origen);
        if (!Files.isSameFile(dat.toPath(), manejador.getArchivoDat().toPath())) {
            throw new IOException("El manejador PACK corresponde a otro DAT");
        }
        var trabajo = CoordinadorTrabajos.ejecutarTrabajo(grupo, TIPO_TAREA_PACK, dat, grupo.getCantidadHilos());
        if (!trabajo.exitoso()) throw new IOException("Trabajo PACK incompleto o fallido: " + trabajo.jobId());

        File[] partes = new File[trabajo.partes()];
        long registros = 0;
        for (int i = 0; i < partes.length; i++) {
            var tarea = grupo.getCola().leer(trabajo.jobId() + i);
            File parte = manejador.parte(trabajo.jobId(), i);
            if (tarea.getParentJobId() != trabajo.jobId() || tarea.getPartNumber() != i
                    || tarea.getTipo() != TIPO_TAREA_PACK || tarea.getEstado() != ESTADO_TAREA_TERMINADA
                    || !Files.isRegularFile(parte.toPath(), NOFOLLOW_LINKS)
                    || Files.size(parte.toPath()) != tarea.getOutputBytes()) {
                throw new IOException("Parte PACK incompatible con la cola: " + parte);
            }
            partes[i] = parte;
            registros += tarea.getOutputRecords();
        }
        if (registros != activos) throw new IOException("Los contadores de las partes no coinciden con el DAT");
        return prepararPack(repositorio, origen, partes, activos);
    }

    private static long leerActivos(Path repositorio, Manifiesto origen) throws IOException {
        if (!Manifiesto.leer(repositorio).equals(origen)) throw new IOException("Cambió la generación de origen");
        try (RandomAccessFile raf = new RandomAccessFile(origen.datos(repositorio), "r")) {
            CodecDat.Cabecera cab = CodecDat.leerCabecera(raf);
            if (cab.generacion() != origen.generacionDatos()) throw new IOException("Generación de origen inválida");
            return cab.activos();
        }
    }

    private static Manifiesto prepararPack(Path repositorio, Manifiesto origen, File[] partesOrdenadas, long activos)
            throws IOException, InterruptedException {
        Manifiesto destino = siguienteGeneracion(repositorio, origen);
        File dat = destino.datos(repositorio);
        concatenar(partesOrdenadas, dat, destino.generacionDatos(), activos);
        compararActivos(origen.datos(repositorio), dat);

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

    private static void compararActivos(File origen, File destino) throws IOException, InterruptedException {
        try (RandomAccessFile antes = new RandomAccessFile(origen, "r");
             RandomAccessFile despues = new RandomAccessFile(destino, "r")) {
            byte[] esperado = new byte[REGISTRO_DAT_MAX_BYTES], obtenido = new byte[REGISTRO_DAT_MAX_BYTES];
            long nuevoOffset = CABECERA_DAT_BYTES, finCompacto = despues.length(), fin = antes.length();
            despues.seek(nuevoOffset);
            for (long offset = CABECERA_DAT_BYTES; offset < fin; ) {
                verificarInterrupcion();
                antes.seek(offset);
                int bytes = antes.readInt();
                if (bytes < REGISTRO_DAT_MIN_BYTES || bytes > REGISTRO_DAT_MAX_BYTES || bytes > fin - offset) {
                    throw new IOException("Longitud inválida en DAT de origen en " + offset);
                }
                byte estado = antes.readByte();
                if (estado == ESTADO_ACTIVO) {
                    if (bytes > finCompacto - nuevoOffset || despues.readInt() != bytes) {
                        throw new IOException("Longitud distinta en DAT compactado para el registro en " + offset);
                    }
                    int contenido = bytes - Integer.BYTES;
                    antes.seek(offset + Integer.BYTES);
                    antes.readFully(esperado, 0, contenido);
                    despues.readFully(obtenido, 0, contenido);
                    if (!Arrays.equals(esperado, 0, contenido, obtenido, 0, contenido)) {
                        throw new IOException("Contenido distinto en DAT compactado para el registro en " + offset);
                    }
                    nuevoOffset += bytes;
                } else if (estado != ESTADO_ELIMINADO) {
                    throw new IOException("Estado inválido en DAT de origen en " + offset);
                }
                offset += bytes;
            }
            if (nuevoOffset != finCompacto) throw new IOException("Sobran bytes en DAT compactado");
        }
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
