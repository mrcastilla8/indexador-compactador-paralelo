package pe.unmsm.pcp.queue;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import pe.unmsm.pcp.contracts.Tarea;
import pe.unmsm.pcp.index.ArchivoIndice;
import pe.unmsm.pcp.index.Indexador;
import pe.unmsm.pcp.storage.CodecDat;

/**
 * Manejador de tareas INDEX: une la cola con el motor de Poma ({@link Indexador}) y el
 * códec de Brickzon ({@link CodecDat#leerEn}).
 *
 * <p>Cada tarea produce tres segmentos ordenados exclusivos en {@code dirTemp}, con nombres
 * {@code idx-j<job>-p<parte>-{id,fecha,sku}.seg}; todos sus temporales empiezan por
 * {@code idx-j<job>-p<parte>-}. Tras terminar el trabajo, {@link #fusionar} construye un
 * {@code .idx} final (sin tocar {@code CURRENT}) y {@link #limpiarTrabajo} borra los segmentos.
 * Los tres segmentos se validan y se sincronizan físicamente antes de devolver, es decir,
 * antes de que la tarea pueda marcarse DONE.
 */
public final class ManejadorIndex implements ManejadorTarea {
    private static final int[] TIPOS = {ArchivoIndice.TIPO_ID, ArchivoIndice.TIPO_FECHA, ArchivoIndice.TIPO_SKU};
    private static final int[] BYTES = {16, 24, 48};

    /** Fuerza a disco el contenido de un archivo ya escrito. */
    interface Sincronizador {
        Sincronizador FSYNC = f -> {
            try (RandomAccessFile raf = new RandomAccessFile(f, "rw")) {
                raf.getFD().sync();
            }
        };

        void sincronizar(File archivo) throws IOException;
    }

    private final File dat;
    private final File dirTemp;
    private final Sincronizador sincronizador;

    public ManejadorIndex(File dat, File dirTemp) {
        this(dat, dirTemp, Sincronizador.FSYNC);
    }

    /** Permite observar la sincronización en pruebas. */
    ManejadorIndex(File dat, File dirTemp, Sincronizador sincronizador) {
        if (dat == null || dirTemp == null || sincronizador == null)
            throw new IllegalArgumentException("argumentos nulos");
        this.dat = dat;
        this.dirTemp = dirTemp;
        this.sincronizador = sincronizador;
    }

    public File getArchivoDat() {
        return dat;
    }

    @Override
    public Salida ejecutar(Tarea t) throws IOException, InterruptedException {
        limpiar(t); // restos de un intento anterior
        String prefijo = prefijo(t.getParentJobId(), t.getPartNumber());
        File[] seg = new File[3];
        for (int k = 0; k < 3; k++) seg[k] = segmento(t.getParentJobId(), t.getPartNumber(), TIPOS[k]);
        long activos = Indexador.indexarSegmento(dat, t.getStartOffset(), t.getEndOffset(),
                CodecDat::leerEn, dirTemp, prefijo, seg[0], seg[1], seg[2]);
        long bytes = 0;
        for (int k = 0; k < 3; k++) {
            if (seg[k].length() != activos * BYTES[k])
                throw new IOException("Segmento con tamaño inesperado: " + seg[k] + " (" + seg[k].length()
                        + " bytes para " + activos + " entradas de " + BYTES[k] + ")");
            bytes += seg[k].length();
        }
        for (int k = 0; k < 3; k++) sincronizador.sincronizar(seg[k]);
        return new Salida(bytes, activos);
    }

    @Override
    public void limpiar(Tarea t) throws IOException {
        borrarConPrefijo(prefijo(t.getParentJobId(), t.getPartNumber()) + "-");
    }

    /** Segmento ordenado de una parte para el tipo de índice dado ({@code ArchivoIndice.TIPO_*}). */
    public File segmento(long jobId, int parte, int tipoIndice) {
        return new File(dirTemp, prefijo(jobId, parte) + "-" + sufijo(tipoIndice) + ".seg");
    }

    /**
     * Fusiona en orden de parte los segmentos de un trabajo terminado en un {@code .idx}
     * nuevo (ruta no existente), sincronizado y validado por {@link Indexador}.
     *
     * @return número de entradas del índice
     */
    public long fusionar(long jobId, int partes, int tipoIndice, long generacionDat, File destino)
            throws IOException, InterruptedException {
        File[] segs = new File[partes];
        for (int p = 0; p < partes; p++) segs[p] = segmento(jobId, p, tipoIndice);
        return Indexador.fusionarSegmentos(tipoIndice, segs, generacionDat, destino, dirTemp,
                "idx-j" + jobId + "-fusion-" + sufijo(tipoIndice));
    }

    /** Borra todos los segmentos y temporales del trabajo. */
    public void limpiarTrabajo(long jobId) throws IOException {
        borrarConPrefijo("idx-j" + jobId + "-");
    }

    private static String prefijo(long jobId, int parte) {
        return "idx-j" + jobId + "-p" + parte;
    }

    private static String sufijo(int tipoIndice) {
        return switch (tipoIndice) {
            case ArchivoIndice.TIPO_ID -> "id";
            case ArchivoIndice.TIPO_FECHA -> "fecha";
            case ArchivoIndice.TIPO_SKU -> "sku";
            default -> throw new IllegalArgumentException("Tipo de índice inválido: " + tipoIndice);
        };
    }

    private void borrarConPrefijo(String prefijo) throws IOException {
        File[] restos = dirTemp.listFiles((d, nombre) -> nombre.startsWith(prefijo));
        if (restos == null) return;
        for (File f : restos)
            if (f.exists() && !f.delete()) throw new IOException("No se pudo borrar el parcial " + f);
    }
}
