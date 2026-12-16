package pe.unmsm.pcp.pack;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Objects;
import pe.unmsm.pcp.contracts.Tarea;
import pe.unmsm.pcp.queue.ManejadorTarea;

/** Ejecuta tareas PACK del DAT indicado. También las tareas recuperadas deben usar su DAT de origen. */
public final class ManejadorPack implements ManejadorTarea {
    private final File dat;
    private final File dirTemp;

    public ManejadorPack(File dat, File dirTemp) {
        this.dat = Objects.requireNonNull(dat);
        this.dirTemp = Objects.requireNonNull(dirTemp);
    }

    @Override
    public Salida ejecutar(Tarea tarea) throws IOException, InterruptedException {
        Files.createDirectories(dirTemp.toPath());
        var salida = Compactador.compactarSegmento(dat, tarea.getStartOffset(), tarea.getEndOffset(),
                parte(tarea.getParentJobId(), tarea.getPartNumber()));
        return new Salida(salida.bytes(), salida.registros());
    }

    @Override
    public void limpiar(Tarea tarea) throws IOException {
        Files.deleteIfExists(parte(tarea.getParentJobId(), tarea.getPartNumber()).toPath());
    }

    File getArchivoDat() {
        return dat;
    }

    File parte(long jobId, int numero) {
        return new File(dirTemp, "pack-j" + jobId + "-p" + numero + ".part");
    }
}
