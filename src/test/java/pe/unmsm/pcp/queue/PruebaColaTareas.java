package pe.unmsm.pcp.queue;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import pe.unmsm.pcp.contracts.FormatoArchivo;
import pe.unmsm.pcp.contracts.Tarea;
import pe.unmsm.pcp.queue.ColaTareas.ResumenTrabajo;

/** Pruebas autoejecutables de la cola persistente (I04). Sin dependencias externas. */
public class PruebaColaTareas {
    static final byte INDEX = FormatoArchivo.TIPO_TAREA_INDEX;
    static final byte PACK = FormatoArchivo.TIPO_TAREA_PACK;
    static final byte PEND = FormatoArchivo.ESTADO_TAREA_PENDIENTE;
    static final byte RUN = FormatoArchivo.ESTADO_TAREA_EN_EJECUCION;
    static final byte DONE = FormatoArchivo.ESTADO_TAREA_TERMINADA;
    static final byte FAIL = FormatoArchivo.ESTADO_TAREA_FALLIDA;

    interface Accion { void ejecutar() throws Exception; }

    static void comprobar(boolean ok, String msg) {
        if (!ok) throw new AssertionError(msg);
    }

    static void rechazar(Class<? extends Throwable> tipo, Accion accion) throws Exception {
        try {
            accion.ejecutar();
        } catch (Throwable t) {
            if (tipo.isInstance(t)) return;
            throw new AssertionError("Se esperaba " + tipo.getSimpleName() + " y se obtuvo " + t);
        }
        throw new AssertionError("Se esperaba " + tipo.getSimpleName());
    }

    static File nuevaCola() throws IOException {
        File f = Files.createTempFile("tasks", ".queue").toFile();
        f.delete();
        f.deleteOnExit();
        return f;
    }

    static ColaTareas abrir(File f) throws IOException {
        return ColaTareas.abrir(f, ColaTareas.LimpiadorParcial.NINGUNO);
    }

    static long[] r(long... v) { return v; }

    public static void main(String[] args) throws Exception {
        if (args.length == 2 && args[0].equals("--hijo-reserva")) {
            hijoQueReservaYEspera(new File(args[1]));
            return;
        }
        formatoEnDisco();
        cicloDeVidaYAck();
        exclusionEntreTrabajos();
        falloCancelaHermanas();
        reinicioReponeRunning();
        caidaRealDeProceso();
        intentosAgotados();
        cabeceraDesactualizadaYAppendCortado();
        corrupcionDetectada();
        detenerEInterrumpir();
        concurrenciaSinDuplicadosNiPerdidas();
        System.out.println("PruebaColaTareas (I04): OK");
    }

    /** Cabecera 32 bytes y entradas de 64 en 32 + i*64, big-endian. */
    static void formatoEnDisco() throws Exception {
        File f = nuevaCola();
        try (ColaTareas c = abrir(f)) {
            comprobar(f.length() == 32, "cola nueva = 32 bytes");
            long job = c.encolarTrabajo(INDEX, r(64, 5000, 9000), r(5000, 9000, 12345));
            comprobar(job == 1, "jobId = taskId de la parte 0");
            comprobar(f.length() == 32 + 3 * 64, "3 entradas = 224 bytes");
            Tarea t = c.reservar();
            c.completar(t.getTaskId(), 777, 11);
        }
        try (RandomAccessFile raw = new RandomAccessFile(f, "r")) {
            byte[] magia = new byte[8];
            raw.readFully(magia);
            comprobar(new String(magia, StandardCharsets.US_ASCII).equals("LSDFQUE1"), "magia");
            comprobar(raw.readInt() == 1 && raw.readInt() == 64, "version/entryBytes");
            comprobar(raw.readLong() == 4 && raw.readLong() == 3, "nextTaskId=4, entryCount=3");
            // Entrada 0 (offset 32), ya DONE.
            raw.seek(32);
            comprobar(raw.readLong() == 1 && raw.readLong() == 1, "taskId/parent e0");
            comprobar(raw.readByte() == INDEX && raw.readByte() == DONE, "tipo/estado e0");
            comprobar(raw.readShort() == 0 && raw.readLong() == 64 && raw.readLong() == 5000, "parte/rango e0");
            comprobar(raw.readInt() == 1 && raw.readInt() == 0, "attempt=1, reserved=0");
            comprobar(raw.readLong() == 777 && raw.readLong() == 11 && raw.readInt() == 0, "salidas e0");
            // Entrada 2 (offset 32 + 2*64 = 160), PENDING.
            raw.seek(160);
            comprobar(raw.readLong() == 3 && raw.readLong() == 1, "taskId/parent e2");
            comprobar(raw.readByte() == INDEX && raw.readByte() == PEND && raw.readShort() == 2, "e2");
            comprobar(raw.readLong() == 9000 && raw.readLong() == 12345, "rango e2");
            raw.seek(32 + 64 + 17);
            comprobar(raw.readByte() == PEND, "estado e1 en offset 113");
        }
        System.out.println("PASS formato: cabecera 32 + 3*64 = 224 bytes; estado e1 en offset 113");
    }

    static void cicloDeVidaYAck() throws Exception {
        File f = nuevaCola();
        try (ColaTareas c = abrir(f)) {
            rechazar(IllegalArgumentException.class, () -> c.encolarTrabajo((byte) 9, r(64), r(100)));
            rechazar(IllegalArgumentException.class, () -> c.encolarTrabajo(INDEX, r(10), r(100)));
            rechazar(IllegalArgumentException.class, () -> c.encolarTrabajo(INDEX, r(100), r(100)));
            rechazar(IllegalArgumentException.class, () -> c.encolarTrabajo(INDEX, r(64, 70), r(70)));
            comprobar(c.getEntradas() == 0, "rechazos no escriben");

            long job = c.encolarTrabajo(PACK, r(64, 200), r(200, 400));
            rechazar(IllegalStateException.class, () -> c.completar(1, 0, 0)); // aún PENDING
            Tarea a = c.reservar();
            comprobar(a.getTaskId() == 1 && a.getEstado() == RUN && a.getAttempt() == 1, "reserva");
            comprobar(c.leer(1).getEstado() == RUN, "RUNNING persistido");
            c.completar(1, 10, 1);
            rechazar(IllegalStateException.class, () -> c.completar(1, 10, 1)); // ack duplicado
            rechazar(IllegalArgumentException.class, () -> c.completar(99, 0, 0));
            Tarea b = c.reservar();
            comprobar(b.getTaskId() == 2 && b.getPartNumber() == 1, "segunda parte");
            c.completar(2, 20, 2);
            ResumenTrabajo res = c.esperarTrabajo(job);
            comprobar(res.exitoso() && res.partes() == 2 && res.terminadas() == 2 && res.tipo() == PACK, "resumen");
        }
        System.out.println("PASS ciclo PENDING->RUNNING->DONE, ack duplicado rechazado");
    }

    /** Un trabajo posterior no se reserva hasta que el anterior termine por completo. */
    static void exclusionEntreTrabajos() throws Exception {
        File f = nuevaCola();
        try (ColaTareas c = abrir(f)) {
            long a = c.encolarTrabajo(INDEX, r(64, 100), r(100, 200));
            long b = c.encolarTrabajo(PACK, r(64), r(200));
            Tarea a0 = c.reservar(), a1 = c.reservar();
            comprobar(a0.getParentJobId() == a && a1.getParentJobId() == a, "partes de A");

            Tarea[] obtenida = new Tarea[1];
            Thread espera = new Thread(() -> {
                try {
                    obtenida[0] = c.reservar();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }, "consumidor-espera");
            espera.start();
            Thread.sleep(300);
            comprobar(espera.isAlive() && c.leer(b).getEstado() == PEND, "PACK espera mientras INDEX corre");
            c.completar(a0.getTaskId(), 0, 0);
            Thread.sleep(150);
            comprobar(espera.isAlive(), "sigue esperando con una parte de A en RUNNING");
            c.completar(a1.getTaskId(), 0, 0);
            espera.join(2000);
            comprobar(!espera.isAlive() && obtenida[0] != null && obtenida[0].getParentJobId() == b,
                    "B se entrega al terminar A");
        }
        System.out.println("PASS exclusión: PACK esperó a que terminara INDEX");
    }

    static void falloCancelaHermanas() throws Exception {
        File f = nuevaCola();
        try (ColaTareas c = abrir(f)) {
            long a = c.encolarTrabajo(INDEX, r(64, 100, 200), r(100, 200, 300));
            long b = c.encolarTrabajo(INDEX, r(64), r(300));
            Tarea t = c.reservar();
            rechazar(IllegalArgumentException.class, () -> c.fallar(t.getTaskId(), 0));
            c.fallar(t.getTaskId(), 100);
            ResumenTrabajo res = c.esperarTrabajo(a);
            comprobar(res.finalizado() && !res.exitoso() && res.fallidas() == 3, "trabajo A fallido");
            comprobar(c.leer(1).getErrorCode() == 100, "código del fallo original");
            comprobar(c.leer(2).getErrorCode() == ColaTareas.ERROR_CANCELADA_POR_TRABAJO
                    && c.leer(3).getEstado() == FAIL, "hermanas canceladas");
            Tarea siguiente = c.reservar();
            comprobar(siguiente.getParentJobId() == b, "la cola avanza al siguiente trabajo");
        }
        System.out.println("PASS fallo de una parte cancela el resto del trabajo");
    }

    static void reinicioReponeRunning() throws Exception {
        File f = nuevaCola();
        try (ColaTareas c = abrir(f)) {
            c.encolarTrabajo(INDEX, r(64, 100), r(100, 200));
            c.reservar();
            c.completar(c.reservar().getTaskId(), 5, 1);
            // Se cierra con la tarea 1 en RUNNING (estado ya sincronizado en disco).
        }
        long[] limpiadas = new long[1];
        try (ColaTareas c = ColaTareas.abrir(f, t -> limpiadas[0] = t.getTaskId())) {
            comprobar(limpiadas[0] == 1, "se limpió el parcial de la tarea 1");
            Tarea t1 = c.leer(1);
            comprobar(t1.getEstado() == PEND && t1.getAttempt() == 1, "RUNNING -> PENDING");
            comprobar(c.leer(2).getEstado() == DONE, "DONE se conserva");
            Tarea re = c.reservar();
            comprobar(re.getTaskId() == 1 && re.getAttempt() == 2, "reintento con attempt=2");
        }
        System.out.println("PASS reinicio: RUNNING repuesta a PENDING tras limpiar parcial");
    }

    /** Proceso hijo: reserva una tarea, avisa y queda esperando a ser matado. */
    static void hijoQueReservaYEspera(File f) throws Exception {
        ColaTareas c = abrir(f);
        Tarea t = c.reservar();
        System.out.println("RESERVADA " + t.getTaskId());
        System.out.flush();
        Thread.sleep(60_000);
    }

    static void caidaRealDeProceso() throws Exception {
        File f = nuevaCola();
        try (ColaTareas c = abrir(f)) {
            c.encolarTrabajo(PACK, r(64, 128), r(128, 256));
        }
        String java = ProcessHandle.current().info().command().orElse("java");
        Process hijo = new ProcessBuilder(java, "-Xmx16m", "-cp", System.getProperty("java.class.path"),
                PruebaColaTareas.class.getName(), "--hijo-reserva", f.getAbsolutePath())
                .redirectErrorStream(true).start();
        BufferedReader salida = new BufferedReader(new InputStreamReader(hijo.getInputStream()));
        String linea = salida.readLine();
        comprobar("RESERVADA 1".equals(linea), "el hijo reservó la tarea 1: " + linea);
        hijo.destroyForcibly();
        hijo.waitFor();
        try (RandomAccessFile raw = new RandomAccessFile(f, "r")) {
            raw.seek(32 + 17);
            comprobar(raw.readByte() == RUN, "RUNNING quedó en disco tras matar el proceso");
        }
        try (ColaTareas c = abrir(f)) {
            comprobar(c.leer(1).getEstado() == PEND && c.leer(2).getEstado() == PEND, "repuesta tras la caída");
            Tarea t = c.reservar();
            comprobar(t.getTaskId() == 1 && t.getAttempt() == 2, "reintento tras la caída");
        }
        System.out.println("PASS caída real: proceso matado con tarea RUNNING, recuperada al reabrir");
    }

    static void intentosAgotados() throws Exception {
        File f = nuevaCola();
        try (ColaTareas c = abrir(f)) {
            c.encolarTrabajo(INDEX, r(64, 100), r(100, 200));
        }
        int[] limpiezas = new int[1];
        for (int intento = 1; intento <= ColaTareas.MAX_INTENTOS; intento++) {
            try (ColaTareas c = ColaTareas.abrir(f, t -> limpiezas[0]++)) {
                Tarea t = c.reservar();
                comprobar(t.getTaskId() == 1 && t.getAttempt() == intento, "intento " + intento);
            }
        }
        try (ColaTareas c = ColaTareas.abrir(f, t -> limpiezas[0]++)) {
            Tarea t1 = c.leer(1);
            comprobar(t1.getEstado() == FAIL && t1.getErrorCode() == ColaTareas.ERROR_INTENTOS_AGOTADOS,
                    "FAILED por intentos agotados");
            comprobar(c.leer(2).getErrorCode() == ColaTareas.ERROR_CANCELADA_POR_TRABAJO, "hermana cancelada");
            comprobar(c.resumenTrabajo(1).finalizado(), "trabajo finalizado, no bloquea la cola");
        }
        comprobar(limpiezas[0] == 3, "tres limpiezas de parcial");
        System.out.println("PASS tarea defectuosa: FAILED tras " + ColaTareas.MAX_INTENTOS + " intentos");
    }

    /** Corte entre escribir entradas y actualizar cabecera, y append cortado a medias. */
    static void cabeceraDesactualizadaYAppendCortado() throws Exception {
        File f = nuevaCola();
        try (ColaTareas c = abrir(f)) {
            c.encolarTrabajo(INDEX, r(64), r(100));
            c.encolarTrabajo(PACK, r(64, 100), r(100, 200));
        }
        try (RandomAccessFile raw = new RandomAccessFile(f, "rw")) {
            raw.seek(16);
            raw.writeLong(2); // nextTaskId antiguo
            raw.writeLong(1); // entryCount antiguo: el trabajo 2 no se confirmó
            raw.seek(raw.length());
            raw.write(new byte[23]); // entrada siguiente escrita a medias
        }
        try (ColaTareas c = abrir(f)) {
            comprobar(f.length() == 32 + 3 * 64, "append cortado recortado a 224 bytes");
            comprobar(c.getEntradas() == 3, "cabecera reconstruida por tamaño");
            comprobar(c.leer(1).getEstado() == PEND, "trabajo confirmado intacto");
            comprobar(c.leer(2).getErrorCode() == ColaTareas.ERROR_ENCOLADO_INCOMPLETO
                    && c.leer(3).getErrorCode() == ColaTareas.ERROR_ENCOLADO_INCOMPLETO, "no confirmado -> FAILED");
            long nuevo = c.encolarTrabajo(INDEX, r(64), r(100));
            comprobar(nuevo == 4, "nextTaskId reconstruido");
        }
        try (RandomAccessFile raw = new RandomAccessFile(f, "r")) {
            raw.seek(16);
            comprobar(raw.readLong() == 5 && raw.readLong() == 4, "cabecera persistida 5/4");
        }
        System.out.println("PASS cabecera desactualizada reconstruida; encolado sin confirmar invalidado");
    }

    static void corrupcionDetectada() throws Exception {
        File f = nuevaCola();
        try (ColaTareas c = abrir(f)) {
            c.encolarTrabajo(INDEX, r(64, 100, 200), r(100, 200, 300));
        }
        File truncada = nuevaCola();
        Files.copy(f.toPath(), truncada.toPath());
        try (RandomAccessFile raw = new RandomAccessFile(truncada, "rw")) {
            raw.setLength(32 + 64); // la cabecera confirma 3 entradas
        }
        rechazar(IOException.class, () -> abrir(truncada));

        File reservado = nuevaCola();
        Files.copy(f.toPath(), reservado.toPath());
        try (RandomAccessFile raw = new RandomAccessFile(reservado, "rw")) {
            raw.seek(32 + 64 + 40);
            raw.writeInt(7);
        }
        rechazar(IOException.class, () -> abrir(reservado));

        File magia = nuevaCola();
        Files.copy(f.toPath(), magia.toPath());
        try (RandomAccessFile raw = new RandomAccessFile(magia, "rw")) {
            raw.seek(0);
            raw.writeByte('X');
        }
        rechazar(IOException.class, () -> abrir(magia));

        File corta = nuevaCola();
        try (RandomAccessFile raw = new RandomAccessFile(corta, "rw")) {
            raw.write(new byte[10]);
        }
        rechazar(IOException.class, () -> abrir(corta));
        System.out.println("PASS corrupción: truncado, reserved!=0, magia y cabecera corta rechazados");
    }

    static void detenerEInterrumpir() throws Exception {
        File f = nuevaCola();
        ColaTareas c = abrir(f);
        int n = 4;
        Thread[] hilos = new Thread[n];
        boolean[] recibieronNull = new boolean[n];
        for (int i = 0; i < n; i++) {
            int k = i;
            hilos[i] = new Thread(() -> {
                try {
                    recibieronNull[k] = c.reservar() == null;
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }, "espera-" + i);
            hilos[i].start();
        }
        boolean[] interrumpido = new boolean[1];
        Thread victima = new Thread(() -> {
            try {
                c.reservar();
            } catch (InterruptedException e) {
                interrumpido[0] = true;
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }, "interrumpido");
        victima.start();
        Thread.sleep(200);
        victima.interrupt();
        victima.join(2000);
        comprobar(!victima.isAlive() && interrumpido[0], "interrupción atendida en wait()");

        c.detener();
        for (int i = 0; i < n; i++) {
            hilos[i].join(2000);
            comprobar(!hilos[i].isAlive() && recibieronNull[i], "hilo " + i + " terminó con null");
        }
        rechazar(IllegalStateException.class, () -> c.encolarTrabajo(INDEX, r(64), r(100)));
        c.close();
        rechazar(IllegalStateException.class, () -> c.leer(1));
        System.out.println("PASS cierre: detener() libera " + n + " hilos, join() y una interrupción controlada");
    }

    /** 8 consumidores + 1 productor: cada tarea se procesa exactamente una vez y en orden de trabajo. */
    static void concurrenciaSinDuplicadosNiPerdidas() throws Exception {
        final int trabajos = 6, partes = 40, hilosTrabajo = 8;
        File f = nuevaCola();
        ColaTareas c = abrir(f);
        int[] vecesProcesada = new int[trabajos * partes + 1];
        String[] error = new String[1];
        Object monitorPrueba = new Object();

        Thread productor = new Thread(() -> {
            try {
                for (int j = 0; j < trabajos; j++) {
                    long[] ini = new long[partes], fin = new long[partes];
                    for (int p = 0; p < partes; p++) {
                        ini[p] = 64 + p * 1000L;
                        fin[p] = ini[p] + 1000;
                    }
                    c.encolarTrabajo(j % 2 == 0 ? INDEX : PACK, ini, fin);
                    Thread.sleep(5);
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }, "productor");

        Thread[] trabajadores = new Thread[hilosTrabajo];
        for (int w = 0; w < hilosTrabajo; w++) {
            trabajadores[w] = new Thread(() -> {
                try {
                    Tarea t;
                    while ((t = c.reservar()) != null) {
                        long anterior = t.getParentJobId() - partes;
                        if (anterior >= 1 && !c.resumenTrabajo(anterior).finalizado())
                            synchronized (monitorPrueba) { error[0] = "solapamiento de trabajos en " + t.getTaskId(); }
                        synchronized (monitorPrueba) { vecesProcesada[(int) t.getTaskId()]++; }
                        c.completar(t.getTaskId(), t.getEndOffset() - t.getStartOffset(), 1);
                    }
                } catch (Exception e) {
                    synchronized (monitorPrueba) { error[0] = e.toString(); }
                }
            }, "trabajador-" + w);
        }
        long t0 = System.nanoTime();
        for (Thread t : trabajadores) t.start();
        productor.start();
        productor.join();
        for (int j = 0; j < trabajos; j++) {
            ResumenTrabajo res = c.esperarTrabajo(1 + (long) j * partes);
            comprobar(res.exitoso() && res.terminadas() == partes, "trabajo " + j + " completo");
        }
        c.detener();
        for (Thread t : trabajadores) {
            t.join(5000);
            comprobar(!t.isAlive(), t.getName() + " terminó");
        }
        double ms = (System.nanoTime() - t0) / 1e6;
        comprobar(error[0] == null, "sin errores: " + error[0]);
        for (int id = 1; id <= trabajos * partes; id++)
            comprobar(vecesProcesada[id] == 1, "tarea " + id + " procesada " + vecesProcesada[id] + " veces");
        comprobar(c.getEntradas() == trabajos * partes, "sin entradas extra");
        c.close();
        comprobar(f.length() == 32 + (long) trabajos * partes * 64, "tamaño final de la cola");
        try (ColaTareas c2 = abrir(f)) {
            for (int j = 0; j < trabajos; j++)
                comprobar(c2.resumenTrabajo(1 + (long) j * partes).exitoso(), "DONE persistido tras reabrir");
        }
        System.out.printf("PASS concurrencia: %d tareas, %d hilos, 0 duplicadas, 0 perdidas, %d bytes (%.1f ms)%n",
                trabajos * partes, hilosTrabajo, f.length(), ms);
    }
}
