package pe.unmsm.pcp.queue;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Random;
import pe.unmsm.pcp.contracts.FormatoArchivo;
import pe.unmsm.pcp.contracts.RegistroLeido;
import pe.unmsm.pcp.contracts.RegistroVenta;
import pe.unmsm.pcp.contracts.Tarea;
import pe.unmsm.pcp.index.ArchivoIndice;
import pe.unmsm.pcp.queue.ColaTareas.ResumenTrabajo;
import pe.unmsm.pcp.storage.CodecDat;
import pe.unmsm.pcp.storage.GeneradorVentas;

/** Pruebas autoejecutables de trabajadores, particionado y exclusión (I05). */
public class PruebaTrabajadores {
    static final byte INDEX = FormatoArchivo.TIPO_TAREA_INDEX;
    static final byte PACK = FormatoArchivo.TIPO_TAREA_PACK;
    static final int[] HILOS = {1, 2, 4, 8};
    static final int[] TIPOS_IDX = {ArchivoIndice.TIPO_ID, ArchivoIndice.TIPO_FECHA, ArchivoIndice.TIPO_SKU};
    static final String[] NOMBRES_IDX = {"id", "fecha", "sku"};

    static File raiz;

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

    static File dir(String nombre) {
        File d = new File(raiz, nombre);
        d.mkdirs();
        return d;
    }

    public static void main(String[] args) throws Exception {
        raiz = Files.createTempDirectory("pcp-test-i05-").toFile();
        try {
            particionadoAlineado();
            particionadoRechazaCorrupcion();
            particionadoConTamaniosExtremos();
            exclusionLectoresYMutador();
            trabajadoresSinDuplicadosConHilos();
            falloDeManejadorYTipoSinManejador();
            cancelacionConInterrupcion();
            averiaDesbloqueaAlCoordinador();
            coordinadorInterrumpidoCancelaYUne();
            limpiezaFallidaDejaRunning();
            segmentosSincronizadosAntesDeDone();
            indexRealEquivalenteConHilos();
        } catch (Throwable t) {
            t.printStackTrace();
            borrarRecursivo(raiz);
            System.exit(1); // no esperar a hilos de una prueba fallida
        }
        borrarRecursivo(raiz);
        comprobar(!raiz.exists(), "quedaron archivos abiertos o sin borrar en " + raiz);
        System.out.println("PruebaTrabajadores (I05): OK");
    }

    // ----------------------------------------------------------------- particionado

    static void particionadoAlineado() throws Exception {
        File d = dir("particion");
        File dat = new File(d, "ventas.dat");
        GeneradorVentas.generar(dat.toPath(), 5_000, 7L);
        long largo = dat.length();
        for (int p : new int[]{1, 2, 3, 4, 8, 64}) {
            long[] ini = new long[p], fin = new long[p];
            int n = Particionador.particionar(dat, p, ini, fin);
            comprobar(n == p, "se esperaban " + p + " segmentos y hubo " + n);
            comprobar(ini[0] == 64 && fin[n - 1] == largo, "cobertura completa [64, " + largo + ")");
            long registros = 0, minBytes = Long.MAX_VALUE, maxBytes = 0;
            try (RandomAccessFile raf = new RandomAccessFile(dat, "r")) {
                for (int i = 0; i < n; i++) {
                    comprobar(ini[i] < fin[i], "segmento no vacío");
                    if (i > 0) comprobar(ini[i] == fin[i - 1], "segmentos contiguos y disjuntos");
                    long off = ini[i];
                    while (off < fin[i]) {
                        RegistroLeido r = CodecDat.leerEn(raf, off); // falla si el corte no está alineado
                        off += r.getRecordBytes();
                        registros++;
                    }
                    comprobar(off == fin[i], "el segmento termina en límite de registro");
                    minBytes = Math.min(minBytes, fin[i] - ini[i]);
                    maxBytes = Math.max(maxBytes, fin[i] - ini[i]);
                }
            }
            comprobar(registros == 5_000, "ningún registro omitido ni duplicado");
            comprobar(maxBytes - minBytes <= 2L * FormatoArchivo.REGISTRO_DAT_MAX_BYTES,
                    "segmentos balanceados en bytes");
        }
        File chico = new File(d, "tres.dat");
        GeneradorVentas.generar(chico.toPath(), 3, 1L);
        long[] ini = new long[8], fin = new long[8];
        comprobar(Particionador.particionar(chico, 8, ini, fin) == 3, "3 registros -> 3 segmentos");
        File vacio = new File(d, "vacio.dat");
        GeneradorVentas.generar(vacio.toPath(), 0, 1L);
        comprobar(Particionador.particionar(vacio, 4, ini, fin) == 0, "DAT vacío -> 0 segmentos");
        rechazar(IllegalArgumentException.class, () -> Particionador.particionar(chico, 0, ini, fin));
        rechazar(IllegalArgumentException.class, () -> Particionador.particionar(chico, 9, ini, fin));
        System.out.println("PASS particionado: 1..64 segmentos alineados, contiguos y sin pérdidas (5000 registros, "
                + largo + " bytes)");
    }

    static void particionadoRechazaCorrupcion() throws Exception {
        File d = dir("particion-corrupta");
        File base = new File(d, "base.dat");
        GeneradorVentas.generar(base.toPath(), 100, 3L);
        long[] ini = new long[4], fin = new long[4];

        File truncado = new File(d, "truncado.dat");
        Files.copy(base.toPath(), truncado.toPath());
        try (RandomAccessFile raf = new RandomAccessFile(truncado, "rw")) {
            raf.setLength(raf.length() - 5);
        }
        rechazar(IOException.class, () -> Particionador.particionar(truncado, 4, ini, fin));

        File malo = new File(d, "recordbytes.dat");
        Files.copy(base.toPath(), malo.toPath());
        try (RandomAccessFile raf = new RandomAccessFile(malo, "rw")) {
            raf.seek(64);
            raf.writeInt(9_999);
        }
        rechazar(IOException.class, () -> Particionador.particionar(malo, 4, ini, fin));

        File cabecera = new File(d, "cabecera.dat");
        Files.copy(base.toPath(), cabecera.toPath());
        try (RandomAccessFile raf = new RandomAccessFile(cabecera, "rw")) {
            raf.seek(24);
            raf.writeLong(101); // total declarado distinto del físico
            raf.seek(32);
            raf.writeLong(101);
        }
        rechazar(IOException.class, () -> Particionador.particionar(cabecera, 4, ini, fin));
        System.out.println("PASS particionado: truncado, recordBytes inválido y total distinto rechazados");
    }

    /** A08: registros de 38, 38 y 323 bytes y tamaños aleatorios extremos -> min(partes, registros). */
    static void particionadoConTamaniosExtremos() throws Exception {
        File d = dir("particion-extremos");
        File dat = new File(d, "38-38-323.dat");
        escribirDat(dat, new int[]{38, 38, 323});
        comprobar(dat.length() == 64 + 38 + 38 + 323, "DAT de 463 bytes");
        long[] ini = new long[8], fin = new long[8];
        int n = Particionador.particionar(dat, 3, ini, fin);
        comprobar(n == 3 && ini[0] == 64 && fin[0] == 102 && ini[1] == 102 && fin[1] == 140
                && ini[2] == 140 && fin[2] == 463, "3 segmentos [64,102) [102,140) [140,463), hubo " + n);
        comprobar(Particionador.particionar(dat, 2, ini, fin) == 2, "2 partes -> 2 segmentos");
        comprobar(Particionador.particionar(dat, 8, ini, fin) == 3, "8 partes -> 3 segmentos");

        Random azar = new Random(2026);
        int casos = 0;
        for (int registros = 1; registros <= 12; registros++) {
            for (int rep = 0; rep < 5; rep++) {
                int[] tam = new int[registros];
                for (int i = 0; i < registros; i++) tam[i] = azar.nextBoolean() ? 38 : 323;
                File f = new File(d, "azar-" + registros + "-" + rep + ".dat");
                escribirDat(f, tam);
                for (int partes = 1; partes <= 8; partes++) {
                    int m = Particionador.particionar(f, partes, ini, fin);
                    comprobar(m == Math.min(partes, registros), "registros=" + registros + " partes=" + partes
                            + " -> " + m + " segmentos");
                    long off = 64;
                    int k = 0;
                    for (int s2 = 0; s2 < m; s2++) {
                        comprobar(ini[s2] == off && ini[s2] < fin[s2], "contiguo y no vacío");
                        while (off < fin[s2]) off += tam[k++];
                        comprobar(off == fin[s2], "corte alineado");
                    }
                    comprobar(k == registros && off == f.length(), "cobertura completa");
                    casos++;
                }
            }
        }
        System.out.println("PASS particionado A08: 38+38+323 bytes -> 3 segmentos; " + casos
                + " casos aleatorios con min(partes, registros)");
    }

    /** Escribe un DAT válido con registros de los tamaños dados (38..323 bytes). */
    static void escribirDat(File f, int[] tamanios) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(f, "rw")) {
            raf.setLength(0);
            CodecDat.escribirCabecera(raf, new CodecDat.Cabecera(1, tamanios.length, tamanios.length, 0));
            raf.seek(64);
            for (int i = 0; i < tamanios.length; i++) {
                int resto = tamanios[i] - 36; // Lsku + Lcliente
                int lsku = Math.min(32, resto - 1);
                String sku = "A".repeat(lsku);
                String cliente = "c".repeat(resto - lsku);
                int escritos = CodecDat.escribir(raf, new RegistroVenta(i + 1, 0, 1, 0, sku, cliente,
                        FormatoArchivo.ESTADO_ACTIVO));
                comprobar(escritos == tamanios[i], "registro de " + tamanios[i] + " bytes");
            }
        }
    }

    // -------------------------------------------------------------------- exclusión

    static void exclusionLectoresYMutador() throws Exception {
        ExclusionRepositorio ex = new ExclusionRepositorio();
        ex.entrarLectura();
        ex.entrarLectura();
        comprobar(ex.getLectoresActivos() == 2, "dos lecturas simultáneas");

        boolean[] mutando = new boolean[1];
        Thread mutador = new Thread(() -> {
            try {
                ex.entrarMutacion();
                mutando[0] = true;
                Thread.sleep(200);
                ex.salirMutacion();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }, "mutador");
        mutador.start();
        Thread.sleep(150);
        comprobar(!ex.hayMutacionActiva(), "la mutación espera a las lecturas");

        boolean[] lectorTardioEntro = new boolean[1];
        boolean[] mutacionVistaPorLector = new boolean[1];
        Thread lectorTardio = new Thread(() -> {
            try {
                ex.entrarLectura();
                lectorTardioEntro[0] = true;
                mutacionVistaPorLector[0] = ex.hayMutacionActiva();
                ex.salirLectura();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }, "lector-tardio");
        lectorTardio.start();
        Thread.sleep(150);
        comprobar(!lectorTardioEntro[0], "preferencia de escritura: lector nuevo espera");

        ex.salirLectura();
        ex.salirLectura();
        mutador.join(2000);
        lectorTardio.join(2000);
        comprobar(mutando[0] && lectorTardioEntro[0] && !mutacionVistaPorLector[0],
                "mutación exclusiva y luego lectura");

        // Dos mutadores nunca a la vez.
        int[] dentro = new int[1], maxDentro = new int[1];
        Object m = new Object();
        Thread[] ts = new Thread[4];
        for (int i = 0; i < ts.length; i++) {
            ts[i] = new Thread(() -> {
                try {
                    for (int k = 0; k < 5; k++) {
                        ex.entrarMutacion();
                        synchronized (m) { dentro[0]++; maxDentro[0] = Math.max(maxDentro[0], dentro[0]); }
                        Thread.sleep(2);
                        synchronized (m) { dentro[0]--; }
                        ex.salirMutacion();
                    }
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
            }, "mutador-" + i);
            ts[i].start();
        }
        for (Thread t : ts) t.join(5000);
        comprobar(maxDentro[0] == 1, "nunca dos mutaciones simultáneas");
        rechazar(IllegalStateException.class, ex::salirMutacion);
        rechazar(IllegalStateException.class, ex::salirLectura);

        // Un mutador interrumpido mientras espera no bloquea a los lectores.
        ex.entrarLectura();
        Thread interrumpido = new Thread(() -> {
            try {
                ex.entrarMutacion();
            } catch (InterruptedException esperado) { }
        }, "mutador-interrumpido");
        interrumpido.start();
        Thread.sleep(100);
        interrumpido.interrupt();
        interrumpido.join(2000);
        Thread otroLector = new Thread(() -> {
            try {
                ex.entrarLectura();
                ex.salirLectura();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }, "otro-lector");
        otroLector.start();
        otroLector.join(2000);
        comprobar(!otroLector.isAlive() && !ex.hayMutacionActiva(), "lectores liberados tras la interrupción");
        ex.salirLectura();
        System.out.println("PASS exclusión: lecturas concurrentes, mutación exclusiva con preferencia, sin bloqueos");
    }

    // ------------------------------------------------------- trabajadores (simulado)

    /** Manejador de prueba: registra ejecuciones y concurrencia; puede fallar o tardar. */
    static final class ManejadorPrueba implements ManejadorTarea {
        final int[] ejecuciones;
        final int[] limpiezas;
        int enCurso, maxEnCurso;
        final long pausaMs;
        final long tareaQueFalla;
        final boolean esperarInterrupcion;

        ManejadorPrueba(int maxTareas, long pausaMs, long tareaQueFalla, boolean esperarInterrupcion) {
            this.ejecuciones = new int[maxTareas + 1];
            this.limpiezas = new int[maxTareas + 1];
            this.pausaMs = pausaMs;
            this.tareaQueFalla = tareaQueFalla;
            this.esperarInterrupcion = esperarInterrupcion;
        }

        @Override
        public Salida ejecutar(Tarea t) throws IOException, InterruptedException {
            synchronized (this) {
                ejecuciones[(int) t.getTaskId()]++;
                enCurso++;
                maxEnCurso = Math.max(maxEnCurso, enCurso);
            }
            try {
                if (esperarInterrupcion) {
                    while (true) Thread.sleep(10); // termina solo por interrupción
                }
                Thread.sleep(pausaMs);
                if (t.getTaskId() == tareaQueFalla) throw new IOException("fallo simulado");
                return new Salida(t.getEndOffset() - t.getStartOffset(), 1);
            } finally {
                synchronized (this) { enCurso--; }
            }
        }

        @Override
        public synchronized void limpiar(Tarea t) {
            limpiezas[(int) t.getTaskId()]++;
        }
    }

    static long[] rangos(int n, long desde) {
        long[] v = new long[n];
        for (int i = 0; i < n; i++) v[i] = desde + i * 100L;
        return v;
    }

    static void trabajadoresSinDuplicadosConHilos() throws Exception {
        final int partes = 32;
        for (int h : HILOS) {
            File q = new File(dir("simulado-h" + h), "tasks.queue");
            ManejadorPrueba m = new ManejadorPrueba(2 * partes, 5, -1, false);
            DespachadorTareas d = new DespachadorTareas(m, m);
            ColaTareas cola = ColaTareas.abrir(q, d);
            GrupoTrabajadores g = new GrupoTrabajadores(cola, h, d);
            g.iniciar();
            long a = cola.encolarTrabajo(INDEX, rangos(partes, 64), rangos(partes, 164));
            long b = cola.encolarTrabajo(PACK, rangos(partes, 64), rangos(partes, 164));
            ResumenTrabajo ra = cola.esperarTrabajo(a), rb = cola.esperarTrabajo(b);
            g.detenerYEsperar();
            cola.close();
            comprobar(ra.exitoso() && rb.exitoso(), "trabajos exitosos con " + h + " hilos");
            for (int id = 1; id <= 2 * partes; id++)
                comprobar(m.ejecuciones[id] == 1, "tarea " + id + " ejecutada " + m.ejecuciones[id] + " veces");
            comprobar(m.maxEnCurso <= h, "nunca más de " + h + " tareas a la vez");
            if (h > 1) comprobar(m.maxEnCurso > 1, "hubo ejecución paralela real con " + h + " hilos");
            comprobar(g.getErrorFatal() == null, "sin error fatal");
            System.out.println("PASS trabajadores " + h + " hilo(s): 64 tareas, 0 duplicadas, 0 perdidas, máx. "
                    + m.maxEnCurso + " simultáneas");
        }
        try (ColaTareas cola = ColaTareas.abrir(new File(dir("invalido"), "q"), ColaTareas.LimpiadorParcial.NINGUNO)) {
            DespachadorTareas d = new DespachadorTareas(null, null);
            rechazar(IllegalArgumentException.class, () -> new GrupoTrabajadores(cola, 0, d));
            rechazar(IllegalArgumentException.class, () -> new GrupoTrabajadores(cola, 9, d));
        }
    }

    static void falloDeManejadorYTipoSinManejador() throws Exception {
        File q = new File(dir("fallos"), "tasks.queue");
        ManejadorPrueba m = new ManejadorPrueba(20, 20, 2, false); // falla la tarea 2 = parte 1 del trabajo a
        DespachadorTareas d = new DespachadorTareas(m, null); // PACK aún no integrado (I08)
        ColaTareas cola = ColaTareas.abrir(q, d);
        GrupoTrabajadores g = new GrupoTrabajadores(cola, 4, d);
        g.iniciar();
        long a = cola.encolarTrabajo(INDEX, rangos(8, 64), rangos(8, 164));
        long b = cola.encolarTrabajo(PACK, rangos(2, 64), rangos(2, 164));
        long c = cola.encolarTrabajo(INDEX, rangos(2, 64), rangos(2, 164));
        ResumenTrabajo ra = cola.esperarTrabajo(a), rb = cola.esperarTrabajo(b), rc = cola.esperarTrabajo(c);
        comprobar(ra.finalizado() && !ra.exitoso(), "INDEX con una parte fallida no es exitoso");
        Tarea parte1 = cola.leer(a + 1);
        comprobar(parte1.getErrorCode() == GrupoTrabajadores.ERROR_IO && m.limpiezas[(int) (a + 1)] == 1,
                "parte fallida con código 100 y parcial limpiado");
        comprobar(rb.finalizado() && rb.fallidas() == 2
                && cola.leer(b).getErrorCode() == GrupoTrabajadores.ERROR_SIN_MANEJADOR,
                "PACK sin manejador -> FAILED 102");
        comprobar(rc.exitoso(), "la cola sigue con el trabajo siguiente");
        g.detenerYEsperar();
        cola.close();
        comprobar(g.getErrorFatal() == null, "sin error fatal");
        System.out.println("PASS fallos: IOException -> 100 y cancelación del trabajo; PACK sin manejador -> 102");
    }

    static void cancelacionConInterrupcion() throws Exception {
        File q = new File(dir("cancelar"), "tasks.queue");
        ManejadorPrueba m = new ManejadorPrueba(10, 0, -1, true);
        DespachadorTareas d = new DespachadorTareas(m, null);
        ColaTareas cola = ColaTareas.abrir(q, d);
        GrupoTrabajadores g = new GrupoTrabajadores(cola, 2, d);
        g.iniciar();
        long job = cola.encolarTrabajo(INDEX, rangos(4, 64), rangos(4, 164));
        while (cola.resumenTrabajo(job).enEjecucion() < 2) Thread.sleep(10);
        long t0 = System.nanoTime();
        g.cancelar();
        double ms = (System.nanoTime() - t0) / 1e6;
        ResumenTrabajo r = cola.resumenTrabajo(job);
        int interrumpidas = 0, canceladas = 0;
        for (long id = job; id < job + 4; id++) {
            int code = cola.leer(id).getErrorCode();
            if (code == GrupoTrabajadores.ERROR_INTERRUMPIDA) {
                interrumpidas++;
                comprobar(m.limpiezas[(int) id] == 1, "parcial de tarea interrumpida limpiado");
            }
            if (code == ColaTareas.ERROR_CANCELADA_POR_TRABAJO) canceladas++;
        }
        cola.close();
        comprobar(r.finalizado() && r.fallidas() == 4 && interrumpidas == 2 && canceladas == 2,
                "2 interrumpidas (101) y 2 canceladas (1)");
        System.out.printf("PASS cancelación: interrupt + join de 2 hilos en %.1f ms; trabajo FAILED sin publicar%n", ms);
    }

    // ------------------------------------------------------- regresiones de auditoría

    /** Manejador que ejecuta una acción al procesar y puede fallar al limpiar. */
    static final class ManejadorAccion implements ManejadorTarea {
        interface Paso { Salida ejecutar(Tarea t) throws IOException, InterruptedException; }

        final Paso paso;
        final boolean limpiezaFalla;
        int limpiezas;

        ManejadorAccion(Paso paso, boolean limpiezaFalla) {
            this.paso = paso;
            this.limpiezaFalla = limpiezaFalla;
        }

        @Override
        public Salida ejecutar(Tarea t) throws IOException, InterruptedException {
            return paso.ejecutar(t);
        }

        @Override
        public synchronized void limpiar(Tarea t) throws IOException {
            limpiezas++;
            if (limpiezaFalla) throw new IOException("no se pudo borrar el parcial (simulado)");
        }
    }

    /** Ejecuta el coordinador en otro hilo y devuelve su resultado o excepción (máx. 10 s). */
    static Object coordinarEnHilo(GrupoTrabajadores g, File dat, int partes, int[] vivosAlTerminar,
            Thread[] hiloOut) throws Exception {
        Object[] res = new Object[1];
        Thread t = new Thread(() -> {
            try {
                res[0] = CoordinadorTrabajos.ejecutarTrabajo(g, INDEX, dat, partes);
            } catch (Exception e) {
                res[0] = e;
            }
            vivosAlTerminar[0] = g.hilosVivos();
        }, "coordinador");
        if (hiloOut != null) hiloOut[0] = t;
        t.start();
        return new Object[]{t, res};
    }

    static Object esperarCoordinador(Object handle) throws Exception {
        Object[] h = (Object[]) handle;
        Thread t = (Thread) h[0];
        t.join(10_000);
        comprobar(!t.isAlive(), "el coordinador quedó bloqueado");
        return ((Object[]) h[1])[0];
    }

    /** A04: un error fatal en un trabajador despierta al coordinador; la tarea queda RUNNING. */
    static void averiaDesbloqueaAlCoordinador() throws Exception {
        File d = dir("averia");
        File dat = new File(d, "ventas.dat");
        GeneradorVentas.generar(dat.toPath(), 200, 5L);
        File q = new File(d, "tasks.queue");
        PruebaColaTareas.RafFalla raf = new PruebaColaTareas.RafFalla(q);
        ManejadorAccion m = new ManejadorAccion(t -> {
            raf.fallar = true; // el disco de la cola falla justo antes de marcar DONE
            return new ManejadorTarea.Salida(1, 1);
        }, false);
        DespachadorTareas desp = new DespachadorTareas(m, null);
        ColaTareas cola = ColaTareas.abrir(raf, desp, 0);
        GrupoTrabajadores g = new GrupoTrabajadores(cola, 2, desp);
        g.iniciar();
        int[] vivos = {-1};
        Object resultado = esperarCoordinador(coordinarEnHilo(g, dat, 2, vivos, null));
        comprobar(resultado instanceof IOException, "el coordinador recibe IOException, no se queda esperando: " + resultado);
        comprobar(vivos[0] == 0, "ningún trabajador vivo al volver el coordinador");
        comprobar(g.getErrorFatal() instanceof IOException && cola.estaAveriada(), "error fatal y cola averiada");
        cola.close();
        try (ColaTareas c2 = ColaTareas.abrir(q, desp)) {
            ResumenTrabajo r = c2.resumenTrabajo(1);
            comprobar(r.pendientes() == r.partes() && r.terminadas() == 0, "al reabrir, todo PENDING de nuevo");
        }
        System.out.println("PASS A04: fallo de E/S al marcar DONE -> cola averiada, coordinador despierto, join y recuperación");
    }

    /** A05: interrumpir al coordinador cancela y une a los trabajadores antes de propagar. */
    static void coordinadorInterrumpidoCancelaYUne() throws Exception {
        File d = dir("coordinador-interrumpido");
        File dat = new File(d, "ventas.dat");
        GeneradorVentas.generar(dat.toPath(), 200, 6L);
        ManejadorPrueba m = new ManejadorPrueba(10, 0, -1, true);
        DespachadorTareas desp = new DespachadorTareas(m, null);
        ColaTareas cola = ColaTareas.abrir(new File(d, "tasks.queue"), desp);
        GrupoTrabajadores g = new GrupoTrabajadores(cola, 2, desp);
        g.iniciar();
        int[] vivos = {-1};
        Thread[] hilo = new Thread[1];
        Object handle = coordinarEnHilo(g, dat, 4, vivos, hilo);
        while (cola.getEntradas() == 0 || cola.resumenTrabajo(1).enEjecucion() < 2) Thread.sleep(10);
        hilo[0].interrupt();
        Object resultado = esperarCoordinador(handle);
        comprobar(resultado instanceof InterruptedException, "se propaga la interrupción: " + resultado);
        comprobar(vivos[0] == 0 && g.hilosVivos() == 0, "trabajadores cancelados y unidos antes de propagar");
        ResumenTrabajo r = cola.resumenTrabajo(1);
        comprobar(r.finalizado() && r.fallidas() == 4 && r.enEjecucion() == 0, "trabajo FAILED, nada RUNNING");
        cola.close();
        System.out.println("PASS A05: coordinador interrumpido -> cancelar() + join, 0 trabajadores vivos, trabajo FAILED");
    }

    /** A07: si falla la limpieza del parcial, la tarea queda RUNNING para que la recuperación la limpie. */
    static void limpiezaFallidaDejaRunning() throws Exception {
        File d = dir("limpieza-fallida");
        File dat = new File(d, "ventas.dat");
        GeneradorVentas.generar(dat.toPath(), 50, 8L);
        File q = new File(d, "tasks.queue");
        ManejadorAccion m = new ManejadorAccion(t -> { throw new IOException("fallo del manejador"); }, true);
        DespachadorTareas desp = new DespachadorTareas(m, null);
        ColaTareas cola = ColaTareas.abrir(q, desp);
        GrupoTrabajadores g = new GrupoTrabajadores(cola, 1, desp);
        g.iniciar();
        int[] vivos = {-1};
        Object resultado = esperarCoordinador(coordinarEnHilo(g, dat, 1, vivos, null));
        comprobar(resultado instanceof IOException && vivos[0] == 0, "coordinador despierto y trabajadores unidos");
        comprobar(g.getErrorFatal() != null && cola.estaAveriada(), "limpieza fallida -> error fatal");
        cola.close();
        try (RandomAccessFile raw = new RandomAccessFile(q, "r")) {
            raw.seek(32 + 17);
            comprobar(raw.readByte() == FormatoArchivo.ESTADO_TAREA_EN_EJECUCION, "la tarea quedó RUNNING, no FAILED");
        }
        ManejadorAccion bueno = new ManejadorAccion(t -> new ManejadorTarea.Salida(0, 0), false);
        try (ColaTareas c2 = ColaTareas.abrir(q, new DespachadorTareas(bueno, null))) {
            comprobar(bueno.limpiezas == 1, "la recuperación reintentó la limpieza");
            comprobar(c2.leer(1).getEstado() == FormatoArchivo.ESTADO_TAREA_PENDIENTE, "y repuso la tarea");
        }
        System.out.println("PASS A07: limpieza fallida deja RUNNING; al reabrir se limpia y se repone");
    }

    /** A06: los tres segmentos se sincronizan mientras la tarea sigue RUNNING (antes de DONE). */
    static void segmentosSincronizadosAntesDeDone() throws Exception {
        File d = dir("fsync");
        File dat = new File(d, "ventas.dat");
        GeneradorVentas.generar(dat.toPath(), 2_000, 9L);
        File tmp = dir("fsync/tmp");
        ColaTareas[] colaRef = new ColaTareas[1];
        int[] sincronizados = new int[1];
        String[] error = new String[1];
        ManejadorIndex mi = new ManejadorIndex(dat, tmp, f -> {
            ManejadorIndex.Sincronizador.FSYNC.sincronizar(f);
            String nombre = f.getName(); // idx-j<job>-p<parte>-<tipo>.seg
            String[] partesNombre = nombre.split("-");
            long job = Long.parseLong(partesNombre[1].substring(1));
            int parte = Integer.parseInt(partesNombre[2].substring(1));
            byte estado = colaRef[0].leer(job + parte).getEstado();
            synchronized (sincronizados) {
                sincronizados[0]++;
                if (estado != FormatoArchivo.ESTADO_TAREA_EN_EJECUCION || !nombre.endsWith(".seg"))
                    error[0] = nombre + " sincronizado con la tarea en estado " + estado;
            }
        });
        DespachadorTareas desp = new DespachadorTareas(mi, null);
        ColaTareas cola = ColaTareas.abrir(new File(d, "tasks.queue"), desp);
        colaRef[0] = cola;
        GrupoTrabajadores g = new GrupoTrabajadores(cola, 2, desp);
        g.iniciar();
        ResumenTrabajo r = CoordinadorTrabajos.ejecutarTrabajo(g, INDEX, dat, 2);
        g.detenerYEsperar();
        comprobar(r.exitoso() && error[0] == null, "sincronización antes de DONE: " + error[0]);
        comprobar(sincronizados[0] == 3 * r.partes(), "3 segmentos sincronizados por parte");
        mi.limpiarTrabajo(r.jobId());
        cola.close();
        System.out.println("PASS A06: " + sincronizados[0] + " segmentos sincronizados con su tarea aún RUNNING");
    }

    // ------------------------------------------------------------ INDEX de punta a punta

    static void indexRealEquivalenteConHilos() throws Exception {
        final int registros = 20_000;
        File d = dir("index-real");
        File dat = new File(d, "ventas-d0001.dat");
        GeneradorVentas.generar(dat.toPath(), registros, 42L);
        long eliminados = eliminarCadaQuinto(dat);
        long activos = registros - eliminados;
        long generacion;
        try (RandomAccessFile raf = new RandomAccessFile(dat, "r")) {
            CodecDat.Cabecera cab = CodecDat.leerCabecera(raf);
            generacion = cab.generacion();
            comprobar(cab.activos() == activos && cab.eliminados() == eliminados, "cabecera DAT tras bajas");
        }

        String[] referencia = null;
        for (int h : HILOS) {
            File tmp = dir("index-real/tmp-h" + h);
            File salida = dir("index-real/out-h" + h);
            ManejadorIndex mi = new ManejadorIndex(dat, tmp);
            DespachadorTareas desp = new DespachadorTareas(mi, null);
            ColaTareas cola = ColaTareas.abrir(new File(salida, "tasks.queue"), desp);
            GrupoTrabajadores g = new GrupoTrabajadores(cola, h, desp);
            g.iniciar();
            long t0 = System.nanoTime();
            ResumenTrabajo r = CoordinadorTrabajos.ejecutarTrabajo(g, INDEX, dat, h);
            double msSegmentos = (System.nanoTime() - t0) / 1e6;
            comprobar(r.exitoso() && r.partes() == h, "INDEX exitoso con " + h + " partes");
            long sumaRegistros = 0;
            for (long id = r.jobId(); id < r.jobId() + r.partes(); id++)
                sumaRegistros += cola.leer(id).getOutputRecords();
            comprobar(sumaRegistros == activos, "outputRecords suma los activos");
            String[] hashes = fusionarYHash(mi, r, generacion, salida, activos);
            mi.limpiarTrabajo(r.jobId());
            String[] restos = tmp.list();
            comprobar(restos != null && restos.length == 0, "sin temporales tras el trabajo");
            g.detenerYEsperar();
            cola.close();
            if (referencia == null) referencia = hashes;
            for (int k = 0; k < 3; k++)
                comprobar(hashes[k].equals(referencia[k]), "índice " + NOMBRES_IDX[k] + " distinto con " + h + " hilos");
            System.out.printf("PASS INDEX real %d hilo(s): %d segmentos, %d entradas, idx-id sha256=%s… (segmentos %.1f ms)%n",
                    h, r.partes(), activos, hashes[0].substring(0, 12), msSegmentos);
        }

        // Reanudación: un trabajador "muere" con la parte 0 en RUNNING y deja un parcial.
        File tmp = dir("index-real/tmp-reanudar");
        File salida = dir("index-real/out-reanudar");
        File q = new File(salida, "tasks.queue");
        ManejadorIndex mi = new ManejadorIndex(dat, tmp);
        DespachadorTareas desp = new DespachadorTareas(mi, null);
        long[] ini = new long[4], fin = new long[4];
        comprobar(Particionador.particionar(dat, 4, ini, fin) == 4, "4 segmentos");
        long job;
        try (ColaTareas cola = ColaTareas.abrir(q, desp)) {
            job = cola.encolarTrabajo(INDEX, ini, fin);
            Tarea muerta = cola.reservar();
            comprobar(muerta.getPartNumber() == 0, "parte 0 en RUNNING");
            Files.write(new File(tmp, "idx-j" + job + "-p0-raw-id.tmp").toPath(), new byte[40]);
            Files.write(mi.segmento(job, 0, ArchivoIndice.TIPO_ID).toPath(), new byte[7]);
        }
        try (ColaTareas cola = ColaTareas.abrir(q, desp)) {
            String[] restos = tmp.list();
            comprobar(restos != null && restos.length == 0, "parciales borrados al reabrir");
            comprobar(cola.leer(job).getEstado() == FormatoArchivo.ESTADO_TAREA_PENDIENTE, "parte 0 repuesta");
            GrupoTrabajadores g = new GrupoTrabajadores(cola, 4, desp);
            g.iniciar();
            ResumenTrabajo r = cola.esperarTrabajo(job);
            comprobar(r.exitoso(), "trabajo reanudado exitoso");
            comprobar(cola.leer(job).getAttempt() == 2, "parte 0 reintentada (attempt=2)");
            String[] hashes = fusionarYHash(mi, r, generacion, salida, activos);
            for (int k = 0; k < 3; k++)
                comprobar(hashes[k].equals(referencia[k]), "índice reanudado " + NOMBRES_IDX[k] + " distinto");
            mi.limpiarTrabajo(job);
            g.detenerYEsperar();
        }
        System.out.println("PASS reanudación: RUNNING + parcial tras caída -> limpieza, reintento e índices idénticos");
    }

    static long eliminarCadaQuinto(File dat) throws IOException {
        long eliminados = 0;
        try (RandomAccessFile raf = new RandomAccessFile(dat, "rw")) {
            for (long off = 64; off < raf.length(); ) {
                RegistroLeido r = CodecDat.leerEn(raf, off);
                long id = r.getRegistro().getVentaLineaId();
                if (id % 5 == 0 && CodecDat.eliminar(raf, off, id)) eliminados++;
                off += r.getRecordBytes();
            }
        }
        return eliminados;
    }

    static String[] fusionarYHash(ManejadorIndex mi, ResumenTrabajo r, long generacion, File salida, long activos)
            throws Exception {
        String[] hashes = new String[3];
        for (int k = 0; k < 3; k++) {
            File idx = new File(salida, "ventas-i0001-" + NOMBRES_IDX[k] + ".idx");
            long entradas = mi.fusionar(r.jobId(), r.partes(), TIPOS_IDX[k], generacion, idx);
            comprobar(entradas == activos, "entradas " + NOMBRES_IDX[k] + " = activos");
            hashes[k] = sha256(idx);
        }
        return hashes;
    }

    static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[16 * 1024];
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            int n;
            while ((n = raf.read(buf)) != -1) md.update(buf, 0, n);
        }
        return HexFormat.of().formatHex(md.digest());
    }

    static void borrarRecursivo(File f) {
        File[] hijos = f.listFiles();
        if (hijos != null) for (File h : hijos) borrarRecursivo(h);
        f.delete();
    }
}
