package pe.unmsm.pcp.queue;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import pe.unmsm.pcp.contracts.FormatoArchivo;
import pe.unmsm.pcp.contracts.Tarea;

/**
 * Cola sincronizada persistente de descriptores de tareas ({@code tasks.queue}).
 *
 * <p>Formato (especificación v1.0, §7): cabecera de 32 bytes
 * {@code [LSDFQUE1][int version=1][int entryBytes=64][long nextTaskId][long entryCount]}
 * y entradas fijas de 64 bytes; la entrada {@code i} está en {@code 32 + i * 64}.
 *
 * <p>Invariantes propias del módulo: {@code taskId = i + 1}; las partes de un trabajo
 * se encolan contiguas y {@code parentJobId = taskId - partNumber}, de modo que el
 * identificador del trabajo es el {@code taskId} de su parte 0.
 *
 * <p>Concurrencia: un único {@link RandomAccessFile} usado solo dentro del monitor de la
 * instancia ({@code synchronized}); los consumidores esperan con {@code wait()} y se
 * despiertan con {@code notifyAll()}. En RAM solo se guardan contadores escalares y un
 * búfer de 64 bytes. Cada cambio de estado se sincroniza a disco antes de devolverse.
 *
 * <p>Exclusión entre trabajos: {@link #reservar()} solo entrega tareas del trabajo más
 * antiguo que aún tenga tareas sin terminar; un trabajo posterior (por ejemplo, PACK
 * tras INDEX) espera en la cola hasta que el anterior quede DONE/FAILED por completo.
 *
 * <p>Avería: si falla una escritura o sincronización, el archivo puede no coincidir con el
 * estado en memoria. La cola queda averiada: despierta a quienes esperan y toda operación
 * posterior lanza {@link IOException}; hay que cerrarla y reabrirla para recuperarla.
 */
public final class ColaTareas implements AutoCloseable {
    public static final String MAGIA = "LSDFQUE1";
    /** {@code maxIntentos} por defecto: al reabrir, toda tarea RUNNING vuelve a PENDING (§7). */
    public static final int SIN_LIMITE_INTENTOS = 0;
    /** {@code partNumber} es un short no negativo: partes 0..32767. */
    public static final int MAX_PARTES_POR_TRABAJO = Short.MAX_VALUE + 1;

    public static final int ERROR_NINGUNO = 0;
    /** Tarea PENDING cancelada porque otra parte de su trabajo falló. */
    public static final int ERROR_CANCELADA_POR_TRABAJO = 1;
    /** Tarea interrumpida {@code maxIntentos} veces; solo con límite explícito en {@link #abrir(File, LimpiadorParcial, int)}. */
    public static final int ERROR_INTENTOS_AGOTADOS = 2;
    /** Entrada escrita pero no confirmada en la cabecera antes de un corte. */
    public static final int ERROR_ENCOLADO_INCOMPLETO = 3;

    /** Borra la salida parcial de una tarea que quedó RUNNING antes de reponerla. */
    public interface LimpiadorParcial {
        LimpiadorParcial NINGUNO = tarea -> { };
        void limpiar(Tarea tarea) throws IOException;
    }

    /** Conteo de estados de las partes de un trabajo. */
    public record ResumenTrabajo(long jobId, byte tipo, int partes, int pendientes,
            int enEjecucion, int terminadas, int fallidas) {
        public boolean finalizado() { return pendientes == 0 && enEjecucion == 0; }
        public boolean exitoso() { return finalizado() && fallidas == 0; }
    }

    private static final int CAB = FormatoArchivo.CABECERA_COLA_BYTES;
    private static final int ENT = FormatoArchivo.ENTRADA_COLA_BYTES;

    private final RandomAccessFile raf;
    private final int maxIntentos;
    private final byte[] buf = new byte[ENT];
    private final ByteBuffer bb = ByteBuffer.wrap(buf);
    private long entradas;
    /** Índice de la primera entrada que podría no estar terminada. */
    private long cabeza;
    private boolean detenida;
    private boolean cerrada;
    private IOException averia;

    private ColaTareas(RandomAccessFile raf, int maxIntentos) {
        this.raf = raf;
        this.maxIntentos = maxIntentos;
    }

    /**
     * Abre o crea la cola, repara la cabecera y repone tareas interrumpidas.
     * Debe llamarse al arrancar, antes de lanzar trabajadores.
     */
    public static ColaTareas abrir(File archivo, LimpiadorParcial limpiador) throws IOException {
        return abrir(archivo, limpiador, SIN_LIMITE_INTENTOS);
    }

    /**
     * Igual que {@link #abrir(File, LimpiadorParcial)}, con un límite opcional: si
     * {@code maxIntentos > 0}, una tarea RUNNING con {@code attempt >= maxIntentos} pasa a
     * FAILED en vez de reponerse. El límite no está fijado en los contratos; por defecto no se usa.
     */
    public static ColaTareas abrir(File archivo, LimpiadorParcial limpiador, int maxIntentos)
            throws IOException {
        if (archivo == null) throw new IllegalArgumentException("archivo nulo");
        return abrir(new RandomAccessFile(archivo, "rw"), limpiador, maxIntentos);
    }

    /** Punto de apertura sobre un RAF ya creado (permite inyectar fallos de E/S en pruebas). */
    static ColaTareas abrir(RandomAccessFile raf, LimpiadorParcial limpiador, int maxIntentos)
            throws IOException {
        try {
            if (limpiador == null) throw new IllegalArgumentException("limpiador nulo");
            if (maxIntentos < 0) throw new IllegalArgumentException("maxIntentos negativo");
            ColaTareas cola = new ColaTareas(raf, maxIntentos);
            cola.recuperar(limpiador);
            return cola;
        } catch (IOException | RuntimeException e) {
            raf.close();
            throw e;
        }
    }

    // ------------------------------------------------------------------ productor

    /**
     * Encola un trabajo completo: una tarea PENDING por rango {@code [inicios[i], fines[i])}.
     * Las entradas se sincronizan antes de actualizar la cabecera; un corte intermedio deja
     * el trabajo sin confirmar y se marca FAILED al reabrir.
     *
     * @return {@code parentJobId} del trabajo (taskId de su parte 0)
     */
    public synchronized long encolarTrabajo(byte tipo, long[] inicios, long[] fines) throws IOException {
        verificarOperativa();
        if (detenida) throw new IllegalStateException("La cola está detenida");
        if (tipo != FormatoArchivo.TIPO_TAREA_INDEX && tipo != FormatoArchivo.TIPO_TAREA_PACK)
            throw new IllegalArgumentException("Tipo de tarea inválido: " + tipo);
        if (inicios == null || fines == null || inicios.length != fines.length
                || inicios.length == 0 || inicios.length > MAX_PARTES_POR_TRABAJO)
            throw new IllegalArgumentException("Rangos inválidos para el trabajo");
        for (int i = 0; i < inicios.length; i++)
            if (inicios[i] < FormatoArchivo.CABECERA_DAT_BYTES || inicios[i] >= fines[i])
                throw new IllegalArgumentException("Rango inválido en parte " + i
                        + ": [" + inicios[i] + ", " + fines[i] + ")");

        long jobId = entradas + 1;
        try {
            for (int i = 0; i < inicios.length; i++)
                escribirEntrada(entradas + i, new Tarea(jobId + i, jobId, tipo,
                        FormatoArchivo.ESTADO_TAREA_PENDIENTE, (short) i, inicios[i], fines[i],
                        0, 0L, 0L, ERROR_NINGUNO));
            sincronizar();
            escribirCabecera(entradas + inicios.length);
            sincronizar();
        } catch (IOException e) {
            throw averiar(e);
        }
        entradas += inicios.length;
        notifyAll();
        return jobId;
    }

    // ---------------------------------------------------------------- consumidores

    /**
     * Bloquea hasta obtener una tarea PENDING del trabajo en curso, la marca RUNNING
     * (incrementando {@code attempt}) y la sincroniza. Devuelve {@code null} si la cola
     * fue detenida o cerrada; lanza {@link IOException} si está averiada.
     */
    public synchronized Tarea reservar() throws InterruptedException, IOException {
        while (true) {
            if (cerrada) return null;
            if (averia != null) verificarOperativa();
            if (detenida) return null;
            try {
                long i = buscarPendienteDelTrabajoEnCurso();
                if (i >= 0) {
                    Tarea t = leerEntrada(i);
                    Tarea r = con(t, FormatoArchivo.ESTADO_TAREA_EN_EJECUCION, t.getAttempt() + 1,
                            0L, 0L, ERROR_NINGUNO);
                    escribirEntrada(i, r);
                    sincronizar();
                    return r;
                }
            } catch (IOException e) {
                throw averiar(e);
            }
            wait();
        }
    }

    /** RUNNING → DONE con sus contadores de salida, ya validados por el trabajador. */
    public synchronized void completar(long taskId, long outputBytes, long outputRecords)
            throws IOException {
        verificarOperativa();
        if (outputBytes < 0 || outputRecords < 0)
            throw new IllegalArgumentException("Contadores de salida negativos");
        long i = indiceDe(taskId);
        try {
            Tarea t = exigirEnEjecucion(i);
            escribirEntrada(i, con(t, FormatoArchivo.ESTADO_TAREA_TERMINADA, t.getAttempt(),
                    outputBytes, outputRecords, ERROR_NINGUNO));
            sincronizar();
        } catch (IOException e) {
            throw averiar(e);
        }
        notifyAll();
    }

    /**
     * RUNNING → FAILED. Las partes PENDING del mismo trabajo se cancelan (FAILED con
     * {@link #ERROR_CANCELADA_POR_TRABAJO}) para que el trabajo termine y no bloquee la cola.
     */
    public synchronized void fallar(long taskId, int errorCode) throws IOException {
        verificarOperativa();
        if (errorCode == ERROR_NINGUNO) throw new IllegalArgumentException("errorCode debe ser distinto de 0");
        long i = indiceDe(taskId);
        try {
            Tarea t = exigirEnEjecucion(i);
            escribirEntrada(i, con(t, FormatoArchivo.ESTADO_TAREA_FALLIDA, t.getAttempt(),
                    0L, 0L, errorCode));
            cancelarPendientes(t.getParentJobId());
            sincronizar();
        } catch (IOException e) {
            throw averiar(e);
        }
        notifyAll();
    }

    // ------------------------------------------------------------- coordinación

    /**
     * Bloquea hasta que todas las partes del trabajo estén DONE/FAILED o la cola se detenga.
     * Lanza {@link IOException} si la cola se avería mientras espera.
     */
    public synchronized ResumenTrabajo esperarTrabajo(long jobId) throws InterruptedException, IOException {
        while (true) {
            ResumenTrabajo r = resumenTrabajo(jobId);
            if (r.finalizado() || detenida || cerrada) return r;
            wait();
        }
    }

    public synchronized ResumenTrabajo resumenTrabajo(long jobId) throws IOException {
        verificarOperativa();
        long i0 = indiceDe(jobId);
        Tarea primera = leerEntrada(i0);
        if (primera.getPartNumber() != 0)
            throw new IllegalArgumentException(jobId + " no es un parentJobId");
        int partes = 0, pend = 0, run = 0, done = 0, fail = 0;
        for (long i = i0; i < entradas; i++) {
            Tarea t = leerEntrada(i);
            if (t.getParentJobId() != jobId) break;
            partes++;
            switch (t.getEstado()) {
                case FormatoArchivo.ESTADO_TAREA_PENDIENTE -> pend++;
                case FormatoArchivo.ESTADO_TAREA_EN_EJECUCION -> run++;
                case FormatoArchivo.ESTADO_TAREA_TERMINADA -> done++;
                default -> fail++;
            }
        }
        return new ResumenTrabajo(jobId, primera.getTipo(), partes, pend, run, done, fail);
    }

    public synchronized Tarea leer(long taskId) throws IOException {
        verificarOperativa();
        return leerEntrada(indiceDe(taskId));
    }

    public synchronized long getEntradas() { return entradas; }

    /**
     * Marca la cola como averiada (la primera causa se conserva) y despierta a todos los hilos
     * en espera. La usan los trabajadores ante un error que deja tareas sin resolver.
     */
    public synchronized void marcarAveriada(Throwable causa) {
        if (averia == null)
            averia = new IOException("Cola averiada; cerrar y reabrir para recuperar", causa);
        detenida = true;
        notifyAll();
    }

    public synchronized boolean estaAveriada() {
        return averia != null;
    }

    /** Solicita el cierre: los hilos en {@link #reservar()} reciben {@code null}. */
    public synchronized void detener() {
        detenida = true;
        notifyAll();
    }

    /** Detiene la cola y cierra el archivo. Llamar tras {@code join()} de los trabajadores. */
    @Override
    public synchronized void close() throws IOException {
        if (cerrada) return;
        detenida = true;
        cerrada = true;
        notifyAll();
        raf.close();
    }

    // -------------------------------------------------------------- recuperación

    private void recuperar(LimpiadorParcial limpiador) throws IOException {
        long largo = raf.length();
        if (largo == 0) {
            escribirCabecera(0);
            sincronizar();
            return;
        }
        if (largo < CAB) throw new IOException("Cabecera de cola incompleta: " + largo + " bytes");
        raf.seek(0);
        byte[] magia = new byte[8];
        raf.readFully(magia);
        if (!Arrays.equals(magia, MAGIA.getBytes(StandardCharsets.US_ASCII)))
            throw new IOException("Magia de cola inválida");
        int version = raf.readInt(), bytesEntrada = raf.readInt();
        if (version != FormatoArchivo.VERSION || bytesEntrada != ENT)
            throw new IOException("Versión o tamaño de entrada de cola no soportados: "
                    + version + "/" + bytesEntrada);
        raf.readLong(); // nextTaskId: se reconstruye como entradas + 1
        long confirmadas = raf.readLong();
        long completas = (largo - CAB) / ENT;
        if (confirmadas < 0 || confirmadas > completas)
            throw new IOException("La cabecera declara " + confirmadas
                    + " entradas y el archivo solo contiene " + completas + " completas");
        if ((largo - CAB) % ENT != 0) raf.setLength(CAB + completas * ENT); // append cortado
        entradas = completas;

        // Pasada 1: validar, invalidar encolados sin confirmar y reponer RUNNING.
        long jobActual = 0;
        byte tipoActual = 0;
        for (long i = 0; i < entradas; i++) {
            Tarea t = leerEntrada(i);
            if (t.getPartNumber() == 0) {
                jobActual = t.getParentJobId();
                tipoActual = t.getTipo();
            } else if (t.getParentJobId() != jobActual || t.getTipo() != tipoActual) {
                throw new IOException("Partes no contiguas en la entrada " + i);
            }
            if (i >= confirmadas) {
                if (t.getEstado() != FormatoArchivo.ESTADO_TAREA_FALLIDA)
                    escribirEntrada(i, con(t, FormatoArchivo.ESTADO_TAREA_FALLIDA, t.getAttempt(),
                            0L, 0L, ERROR_ENCOLADO_INCOMPLETO));
            } else if (t.getEstado() == FormatoArchivo.ESTADO_TAREA_EN_EJECUCION) {
                limpiador.limpiar(t);
                if (maxIntentos > 0 && t.getAttempt() >= maxIntentos)
                    escribirEntrada(i, con(t, FormatoArchivo.ESTADO_TAREA_FALLIDA, t.getAttempt(),
                            0L, 0L, ERROR_INTENTOS_AGOTADOS));
                else
                    escribirEntrada(i, con(t, FormatoArchivo.ESTADO_TAREA_PENDIENTE, t.getAttempt(),
                            0L, 0L, ERROR_NINGUNO));
            }
        }
        // Pasada 2: un trabajo con alguna parte FAILED no deja partes PENDING.
        for (long i = 0; i < entradas; ) {
            Tarea primera = leerEntrada(i);
            long job = primera.getParentJobId();
            boolean conFallo = false;
            long fin = i;
            for (; fin < entradas; fin++) {
                Tarea t = leerEntrada(fin);
                if (t.getParentJobId() != job) break;
                conFallo |= t.getEstado() == FormatoArchivo.ESTADO_TAREA_FALLIDA;
            }
            if (conFallo) cancelarPendientes(job);
            i = fin;
        }
        sincronizar();
        escribirCabecera(entradas);
        sincronizar();
    }

    // ------------------------------------------------------------------- internos

    private long buscarPendienteDelTrabajoEnCurso() throws IOException {
        while (cabeza < entradas && esTerminal(leerEntrada(cabeza).getEstado())) cabeza++;
        if (cabeza == entradas) return -1;
        long job = leerEntrada(cabeza).getParentJobId();
        for (long i = cabeza; i < entradas; i++) {
            Tarea t = leerEntrada(i);
            if (t.getParentJobId() != job) break;
            if (t.getEstado() == FormatoArchivo.ESTADO_TAREA_PENDIENTE) return i;
        }
        return -1;
    }

    private void cancelarPendientes(long jobId) throws IOException {
        for (long i = jobId - 1; i < entradas; i++) {
            Tarea t = leerEntrada(i);
            if (t.getParentJobId() != jobId) break;
            if (t.getEstado() == FormatoArchivo.ESTADO_TAREA_PENDIENTE)
                escribirEntrada(i, con(t, FormatoArchivo.ESTADO_TAREA_FALLIDA, t.getAttempt(),
                        0L, 0L, ERROR_CANCELADA_POR_TRABAJO));
        }
    }

    private Tarea exigirEnEjecucion(long i) throws IOException {
        Tarea t = leerEntrada(i);
        if (t.getEstado() != FormatoArchivo.ESTADO_TAREA_EN_EJECUCION)
            throw new IllegalStateException("La tarea " + t.getTaskId()
                    + " no está RUNNING (estado " + t.getEstado() + ")");
        return t;
    }

    private long indiceDe(long taskId) {
        if (taskId < 1 || taskId > entradas)
            throw new IllegalArgumentException("taskId inexistente: " + taskId);
        return taskId - 1;
    }

    private void verificarAbierta() {
        if (cerrada) throw new IllegalStateException("La cola está cerrada");
    }

    private void verificarOperativa() throws IOException {
        verificarAbierta();
        if (averia != null) throw new IOException(averia.getMessage(), averia.getCause());
    }

    private IOException averiar(IOException e) {
        marcarAveriada(e);
        return e;
    }

    private static boolean esTerminal(byte estado) {
        return estado == FormatoArchivo.ESTADO_TAREA_TERMINADA
                || estado == FormatoArchivo.ESTADO_TAREA_FALLIDA;
    }

    private static Tarea con(Tarea t, byte estado, int attempt, long outBytes, long outRecords, int error) {
        return new Tarea(t.getTaskId(), t.getParentJobId(), t.getTipo(), estado, t.getPartNumber(),
                t.getStartOffset(), t.getEndOffset(), attempt, outBytes, outRecords, error);
    }

    private void escribirCabecera(long numEntradas) throws IOException {
        bb.clear();
        bb.put(MAGIA.getBytes(StandardCharsets.US_ASCII))
          .putInt(FormatoArchivo.VERSION)
          .putInt(ENT)
          .putLong(numEntradas + 1)
          .putLong(numEntradas);
        raf.seek(0);
        raf.write(buf, 0, CAB);
    }

    private void escribirEntrada(long i, Tarea t) throws IOException {
        bb.clear();
        bb.putLong(t.getTaskId())
          .putLong(t.getParentJobId())
          .put(t.getTipo())
          .put(t.getEstado())
          .putShort(t.getPartNumber())
          .putLong(t.getStartOffset())
          .putLong(t.getEndOffset())
          .putInt(t.getAttempt())
          .putInt(0) // reserved
          .putLong(t.getOutputBytes())
          .putLong(t.getOutputRecords())
          .putInt(t.getErrorCode());
        raf.seek(CAB + i * ENT);
        raf.write(buf, 0, ENT);
    }

    private Tarea leerEntrada(long i) throws IOException {
        raf.seek(CAB + i * ENT);
        raf.readFully(buf, 0, ENT);
        bb.clear();
        long taskId = bb.getLong(), parent = bb.getLong();
        byte tipo = bb.get(), estado = bb.get();
        short parte = bb.getShort();
        long inicio = bb.getLong(), fin = bb.getLong();
        int attempt = bb.getInt(), reservado = bb.getInt();
        long outBytes = bb.getLong(), outRecords = bb.getLong();
        int error = bb.getInt();
        if (taskId != i + 1 || parte < 0 || parent != taskId - parte
                || (tipo != FormatoArchivo.TIPO_TAREA_INDEX && tipo != FormatoArchivo.TIPO_TAREA_PACK)
                || estado < FormatoArchivo.ESTADO_TAREA_PENDIENTE || estado > FormatoArchivo.ESTADO_TAREA_FALLIDA
                || inicio < FormatoArchivo.CABECERA_DAT_BYTES || inicio >= fin || attempt < 0
                || reservado != 0 || outBytes < 0 || outRecords < 0)
            throw new IOException("Entrada de cola corrupta en el índice " + i
                    + " (offset " + (CAB + i * ENT) + ")");
        return new Tarea(taskId, parent, tipo, estado, parte, inicio, fin, attempt,
                outBytes, outRecords, error);
    }

    private void sincronizar() throws IOException {
        raf.getFD().sync();
    }
}
