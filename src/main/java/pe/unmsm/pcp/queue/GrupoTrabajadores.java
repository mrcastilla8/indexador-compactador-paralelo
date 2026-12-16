package pe.unmsm.pcp.queue;

import java.io.IOException;
import pe.unmsm.pcp.contracts.Tarea;

/**
 * Trabajadores {@code Thread} explícitos (1 a 8) que consumen la {@link ColaTareas}.
 *
 * <p>Cada hilo: reserva una tarea, ejecuta su manejador (con sus propios RAF), y la marca
 * DONE o, si falla, limpia su parcial y la marca FAILED, lo que cancela el resto del
 * trabajo. Serial = 1 hilo con el mismo algoritmo. Cierre ordenado con
 * {@link #detenerYEsperar()} y cancelación con {@link #cancelar()}; ambos terminan con
 * {@code join()} de todos los hilos.
 *
 * <p>Error fatal: si no se puede resolver una tarea (falla la cola o la limpieza de su
 * parcial), la tarea queda RUNNING en disco y la cola se marca averiada. Eso despierta al
 * coordinador ({@link ColaTareas#esperarTrabajo} lanza {@link IOException}) y hace terminar
 * a los demás hilos; al reabrir la cola, la recuperación limpia el parcial y repone la tarea.
 */
public final class GrupoTrabajadores {
    public static final int MAX_HILOS = 8;

    /** Códigos de error de manejadores (los 1..3 son de la propia cola). */
    public static final int ERROR_IO = 100;
    public static final int ERROR_INTERRUMPIDA = 101;
    public static final int ERROR_SIN_MANEJADOR = 102;
    public static final int ERROR_INESPERADO = 103;

    private final ColaTareas cola;
    private final DespachadorTareas despachador;
    private final Thread[] hilos;
    private boolean iniciado;
    private Throwable errorFatal;

    public GrupoTrabajadores(ColaTareas cola, int cantidadHilos, DespachadorTareas despachador) {
        if (cola == null || despachador == null)
            throw new IllegalArgumentException("cola o despachador nulos");
        if (cantidadHilos < 1 || cantidadHilos > MAX_HILOS)
            throw new IllegalArgumentException("Hilos fuera de 1.." + MAX_HILOS + ": " + cantidadHilos);
        this.cola = cola;
        this.despachador = despachador;
        this.hilos = new Thread[cantidadHilos];
    }

    public synchronized void iniciar() {
        if (iniciado) throw new IllegalStateException("El grupo ya fue iniciado");
        iniciado = true;
        for (int i = 0; i < hilos.length; i++) {
            hilos[i] = new Thread(this::bucle, "trabajador-" + i);
            hilos[i].start();
        }
    }

    public ColaTareas getCola() {
        return cola;
    }

    public int getCantidadHilos() {
        return hilos.length;
    }

    /** Pide a la cola que no entregue más tareas y espera a que cada hilo termine la suya. */
    public void detenerYEsperar() {
        cola.detener();
        esperar();
    }

    /**
     * Detiene la cola, interrumpe a los hilos y espera su fin: las tareas en curso terminan
     * FAILED. Al volver, ningún trabajador sigue vivo, aunque el llamador sea interrumpido
     * durante la espera (se conserva su estado de interrupción).
     */
    public void cancelar() {
        cola.detener();
        for (Thread h : hilosIniciados()) h.interrupt();
        esperar();
    }

    /** Error que hizo terminar a algún hilo dejando la cola averiada; {@code null} si no hubo. */
    public synchronized Throwable getErrorFatal() {
        return errorFatal;
    }

    /** Hilos trabajadores aún vivos (diagnóstico y pruebas). */
    int hilosVivos() {
        int vivos = 0;
        for (Thread h : hilosIniciados()) if (h.isAlive()) vivos++;
        return vivos;
    }

    private void esperar() {
        boolean interrumpido = false;
        for (Thread h : hilosIniciados()) {
            while (true) {
                try {
                    h.join();
                    break;
                } catch (InterruptedException e) {
                    interrumpido = true;
                }
            }
        }
        if (interrumpido) Thread.currentThread().interrupt();
    }

    private synchronized Thread[] hilosIniciados() {
        return iniciado ? hilos : new Thread[0];
    }

    private void registrarFatal(Throwable e) {
        synchronized (this) {
            if (errorFatal == null) errorFatal = e;
        }
        cola.marcarAveriada(e);
    }

    private void bucle() {
        while (true) {
            Tarea t;
            try {
                t = cola.reservar();
            } catch (InterruptedException e) {
                return;
            } catch (IOException | RuntimeException e) {
                registrarFatal(e);
                return;
            }
            if (t == null) return;
            if (!procesar(t)) return;
        }
    }

    /** @return {@code false} si el hilo debe terminar */
    private boolean procesar(Tarea t) {
        int codigo;
        boolean seguir = true;
        Throwable causa;
        try {
            if (!despachador.soporta(t.getTipo())) {
                codigo = ERROR_SIN_MANEJADOR;
                causa = null;
            } else {
                ManejadorTarea.Salida s = despachador.ejecutar(t);
                try {
                    cola.completar(t.getTaskId(), s.bytes(), s.registros());
                    return true;
                } catch (IOException | RuntimeException e) {
                    registrarFatal(e);
                    return false;
                }
            }
        } catch (InterruptedException e) {
            codigo = ERROR_INTERRUMPIDA;
            causa = e;
            seguir = false;
        } catch (IOException e) {
            codigo = ERROR_IO;
            causa = e;
        } catch (RuntimeException e) {
            codigo = ERROR_INESPERADO;
            causa = e;
        }
        try {
            despachador.limpiar(t);
        } catch (IOException | RuntimeException e) {
            // No se marca FAILED: la recuperación solo limpia tareas RUNNING. La tarea queda
            // RUNNING, la cola se avería y al reabrirla se reintenta la limpieza.
            if (causa != null) e.addSuppressed(causa);
            registrarFatal(e);
            return false;
        }
        try {
            cola.fallar(t.getTaskId(), codigo);
        } catch (IOException | RuntimeException e) {
            registrarFatal(e);
            return false;
        }
        return seguir;
    }
}
