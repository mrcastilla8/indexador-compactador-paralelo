package pe.unmsm.pcp.queue;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import pe.unmsm.pcp.queue.ColaTareas.ResumenTrabajo;

/**
 * Lanza un trabajo INDEX o PACK completo sobre la cola y espera su fin.
 *
 * <p>Particiona el DAT en segmentos alineados, encola todas las partes de una vez y bloquea
 * hasta que estén DONE/FAILED. El llamador debe tener la mutación del repositorio
 * ({@link ExclusionRepositorio#entrarMutacion()}) desde antes de llamar hasta después de
 * publicar o descartar el resultado, y solo publicar si {@code resumen.exitoso()}.
 * El {@code dat} debe ser el mismo con el que se configuró el manejador del tipo.
 */
public final class CoordinadorTrabajos {
    private CoordinadorTrabajos() { }

    /**
     * @param partes segmentos deseados (normalmente = hilos); se crean menos si hay menos registros
     * @return resumen final; con {@code jobId == 0} y 0 partes si el DAT no tiene registros
     */
    public static ResumenTrabajo ejecutarTrabajo(ColaTareas cola, byte tipo, File dat, int partes)
            throws IOException, InterruptedException {
        if (partes < 1 || partes > ColaTareas.MAX_PARTES_POR_TRABAJO)
            throw new IllegalArgumentException("partes fuera de rango: " + partes);
        long[] inicios = new long[partes], fines = new long[partes];
        int n = Particionador.particionar(dat, partes, inicios, fines);
        if (n == 0) return new ResumenTrabajo(0, tipo, 0, 0, 0, 0, 0);
        long jobId = cola.encolarTrabajo(tipo, Arrays.copyOf(inicios, n), Arrays.copyOf(fines, n));
        return cola.esperarTrabajo(jobId);
    }
}
