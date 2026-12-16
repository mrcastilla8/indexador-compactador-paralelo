package pe.unmsm.pcp.queue;

import java.io.IOException;
import pe.unmsm.pcp.contracts.FormatoArchivo;
import pe.unmsm.pcp.contracts.Tarea;

/**
 * Elige el manejador según el tipo de tarea. Se usa como manejador de los trabajadores y
 * como limpiador de parciales al abrir la cola: {@code ColaTareas.abrir(archivo, despachador)}.
 * Un manejador {@code null} significa que ese tipo aún no está integrado.
 */
public final class DespachadorTareas implements ManejadorTarea {
    private final ManejadorTarea index;
    private final ManejadorTarea pack;

    public DespachadorTareas(ManejadorTarea index, ManejadorTarea pack) {
        this.index = index;
        this.pack = pack;
    }

    public boolean soporta(byte tipo) {
        return para(tipo) != null;
    }

    @Override
    public Salida ejecutar(Tarea tarea) throws IOException, InterruptedException {
        ManejadorTarea m = para(tarea.getTipo());
        if (m == null) throw new IllegalStateException("Sin manejador para el tipo " + tarea.getTipo());
        return m.ejecutar(tarea);
    }

    @Override
    public void limpiar(Tarea tarea) throws IOException {
        ManejadorTarea m = para(tarea.getTipo());
        if (m != null) m.limpiar(tarea);
    }

    private ManejadorTarea para(byte tipo) {
        if (tipo == FormatoArchivo.TIPO_TAREA_INDEX) return index;
        if (tipo == FormatoArchivo.TIPO_TAREA_PACK) return pack;
        return null;
    }
}
