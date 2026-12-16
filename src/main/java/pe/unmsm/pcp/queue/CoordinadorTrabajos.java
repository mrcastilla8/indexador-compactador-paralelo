package pe.unmsm.pcp.queue;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import pe.unmsm.pcp.queue.ColaTareas.ResumenTrabajo;

/**
 * Lanza un trabajo INDEX o PACK completo sobre la cola del grupo y espera su fin.
 *
 * <p>Particiona el DAT en segmentos alineados, encola todas las partes de una vez y bloquea
 * hasta que estén DONE/FAILED. El llamador debe tener la mutación del repositorio
 * ({@link ExclusionRepositorio#entrarMutacion()}) desde antes de llamar hasta después de
 * publicar o descartar el resultado, y solo publicar si {@code resumen.exitoso()}.
 * El {@code dat} debe ser el mismo con el que se configuró el manejador del tipo.
 *
 * <p>Si la espera se interrumpe, la cola se avería o se detiene antes de terminar el
 * trabajo, se cancela el grupo ({@link GrupoTrabajadores#cancelar()}: interrupción y
 * {@code join()}) antes de propagar o devolver, de modo que al liberar la exclusión no
 * queda ningún trabajador vivo. Tras una cancelación la cola queda detenida.
 */
public final class CoordinadorTrabajos {
    private CoordinadorTrabajos() { }

    /**
     * @param partes segmentos deseados (normalmente = hilos); se crean menos si hay menos registros
     * @return resumen final; con {@code jobId == 0} y 0 partes si el DAT no tiene registros
     */
    public static ResumenTrabajo ejecutarTrabajo(GrupoTrabajadores grupo, byte tipo, File dat, int partes)
            throws IOException, InterruptedException {
        if (grupo == null) throw new IllegalArgumentException("grupo nulo");
        if (partes < 1 || partes > ColaTareas.MAX_PARTES_POR_TRABAJO)
            throw new IllegalArgumentException("partes fuera de rango: " + partes);
        long[] inicios = new long[partes], fines = new long[partes];
        int n = Particionador.particionar(dat, partes, inicios, fines);
        if (n == 0) return new ResumenTrabajo(0, tipo, 0, 0, 0, 0, 0);
        ColaTareas cola = grupo.getCola();
        ResumenTrabajo r;
        try {
            long jobId = cola.encolarTrabajo(tipo, Arrays.copyOf(inicios, n), Arrays.copyOf(fines, n));
            r = cola.esperarTrabajo(jobId);
        } catch (InterruptedException | IOException | RuntimeException e) {
            grupo.cancelar();
            throw e;
        }
        if (!r.finalizado()) grupo.cancelar(); // cola detenida por otro hilo: no dejar workers vivos
        return r;
    }
}
