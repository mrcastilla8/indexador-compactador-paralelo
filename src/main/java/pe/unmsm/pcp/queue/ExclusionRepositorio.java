package pe.unmsm.pcp.queue;

/**
 * Exclusión por repositorio entre lecturas y mutaciones (§7 y docs/04).
 *
 * <p>Lecturas ({@code BUSCAR_*}) pueden convivir entre sí. Una mutación ({@code INDEX},
 * {@code PACK}, {@code ELIMINAR}, {@code GENERAR}) es exclusiva: espera a que salgan las
 * lecturas en curso y, mientras espera, no deja entrar lecturas nuevas (preferencia de
 * escritura, evita inanición del mutador). Implementado con {@code synchronized},
 * {@code wait()} y {@code notifyAll()}; no es reentrante.
 */
public final class ExclusionRepositorio {
    private int lectores;
    private int mutadoresEsperando;
    private Thread mutador;

    public synchronized void entrarLectura() throws InterruptedException {
        while (mutador != null || mutadoresEsperando > 0) wait();
        lectores++;
    }

    public synchronized void salirLectura() {
        if (lectores == 0) throw new IllegalStateException("salirLectura sin lectura activa");
        lectores--;
        if (lectores == 0) notifyAll();
    }

    public synchronized void entrarMutacion() throws InterruptedException {
        if (mutador == Thread.currentThread())
            throw new IllegalStateException("Mutación no reentrante");
        mutadoresEsperando++;
        try {
            while (mutador != null || lectores > 0) wait();
        } catch (InterruptedException e) {
            mutadoresEsperando--;
            notifyAll(); // las lecturas bloqueadas por esta espera pueden continuar
            throw e;
        }
        mutadoresEsperando--;
        mutador = Thread.currentThread();
    }

    public synchronized void salirMutacion() {
        if (mutador != Thread.currentThread())
            throw new IllegalStateException("salirMutacion desde un hilo que no muta");
        mutador = null;
        notifyAll();
    }

    public synchronized int getLectoresActivos() {
        return lectores;
    }

    public synchronized boolean hayMutacionActiva() {
        return mutador != null;
    }
}
