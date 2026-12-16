package pe.unmsm.pcp.queue;

import java.io.IOException;
import pe.unmsm.pcp.contracts.Tarea;

/**
 * Trabajo concreto de una tarea de cola (INDEX o PACK).
 *
 * <p>Contrato: abre sus propios {@code RandomAccessFile}, escribe solo en archivos de salida
 * exclusivos de la tarea, los valida antes de devolver y deja de trabajar con
 * {@link InterruptedException} si el hilo es interrumpido. {@link #limpiar(Tarea)} borra
 * cualquier salida parcial de la tarea (tras un fallo o al reponerla después de un corte).
 */
public interface ManejadorTarea extends ColaTareas.LimpiadorParcial {

    /** Contadores que se guardan en la entrada de cola al marcarla DONE. */
    record Salida(long bytes, long registros) { }

    Salida ejecutar(Tarea tarea) throws IOException, InterruptedException;
}
