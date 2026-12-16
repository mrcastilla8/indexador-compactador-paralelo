package pe.unmsm.pcp.pack;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import pe.unmsm.pcp.index.Buscador;
import pe.unmsm.pcp.index.Indexador;
import pe.unmsm.pcp.queue.ColaTareas;
import pe.unmsm.pcp.queue.DespachadorTareas;
import pe.unmsm.pcp.queue.ExclusionRepositorio;
import pe.unmsm.pcp.queue.GrupoTrabajadores;
import pe.unmsm.pcp.recovery.Manifiesto;
import pe.unmsm.pcp.storage.CodecDat;
import pe.unmsm.pcp.storage.GeneradorVentas;

import static pe.unmsm.pcp.contracts.FormatoArchivo.*;
import static pe.unmsm.pcp.index.ArchivoIndice.*;

public final class PruebaPackConCola {
    private static final int TOTAL = 1_000;
    private static final int ACTIVOS = TOTAL * 4 / 5;

    public static void main(String[] args) throws Exception {
        Path raiz = Files.createTempDirectory("prueba-pack-cola-");
        try {
            String[] referencia = null;
            for (int hilos : new int[]{1, 2, 4, 8}) {
                String[] resultado = probar(Files.createDirectory(raiz.resolve("hilos-" + hilos)), hilos);
                if (referencia == null) referencia = resultado;
                else comprobar(Arrays.equals(referencia, resultado), "Cambian los artefactos con " + hilos + " hilos");
            }
            System.out.println("PASS equivalencia SHA-256 de DAT, ID, fecha y SKU con 1, 2, 4 y 8 trabajadores");
            for (String archivo : referencia) System.out.println(archivo);
        } finally {
            try (var rutas = Files.walk(raiz)) {
                for (Path ruta : rutas.sorted(Comparator.reverseOrder()).toList()) Files.delete(ruta);
            }
        }
    }

    private static String[] probar(Path repo, int hilos) throws Exception {
        var origen = new Manifiesto(1, 1);
        File dat = origen.datos(repo);
        File tmp = Files.createDirectory(repo.resolve("tmp")).toFile();
        File archivoCola = repo.resolve("tasks.queue").toFile();
        var exclusion = new ExclusionRepositorio();
        long anterior;
        exclusion.entrarMutacion();
        try {
            anterior = prepararOrigen(repo, origen, tmp);
        } finally {
            exclusion.salirMutacion();
        }

        var manejador = new ManejadorPack(dat, tmp);
        var despacho = new DespachadorTareas(null, manejador);
        exclusion.entrarMutacion();
        try {
            long recuperada = hilos == 2 ? dejarParteEnEjecucion(archivoCola, dat, despacho) : 0;
            try (ColaTareas cola = ColaTareas.abrir(archivoCola, despacho)) {
                var grupo = new GrupoTrabajadores(cola, hilos, despacho);
                Manifiesto compactado;
                grupo.iniciar();
                try {
                    if (recuperada != 0) {
                        comprobar(cola.esperarTrabajo(recuperada).exitoso(), "No se reanudó PACK sobre el mismo DAT");
                        var tarea = cola.leer(recuperada);
                        comprobar(tarea.getAttempt() == 2 && tarea.getOutputRecords() == ACTIVOS,
                                "Contadores del PACK reanudado");
                        System.out.println("PASS cola reanuda la parte PACK interrumpida sobre su mismo DAT de origen");
                    }
                    if (hilos == 4) comprobarTrabajoFallido(repo, origen, grupo, manejador);
                    long job = cola.getEntradas() + 1;
                    compactado = Compactador.prepararPack(repo, origen, grupo, manejador);
                    var trabajo = cola.resumenTrabajo(job);
                    comprobar(trabajo.exitoso() && trabajo.terminadas() == hilos, "Tareas PACK incompletas");
                } finally {
                    grupo.detenerYEsperar();
                }
                compactado.publicar(repo);
                comprobar(Manifiesto.recuperar(repo).equals(compactado), "CURRENT no reabre el resultado de PACK");
                long nuevo = verificarConsultas(repo, compactado);
                File salida = compactado.datos(repo);
                try (RandomAccessFile raf = new RandomAccessFile(salida, "r")) {
                    comprobar(CodecDat.leerCabecera(raf).equals(new CodecDat.Cabecera(2, ACTIVOS, ACTIVOS, 0)),
                            "Conteos del DAT compactado");
                }
                comprobar(salida.length() < dat.length() && nuevo < anterior, "PACK no redujo tamaño u offset");
                System.out.printf("PASS PACK con cola, %d trabajadores y %d tareas DONE, %d/%d activos, "
                                + "%d -> %d bytes, ID 2 en %d -> %d%n",
                        hilos, hilos, ACTIVOS, TOTAL, dat.length(), salida.length(), anterior, nuevo);
                return new String[]{huella(salida), huella(compactado.indice(repo, TIPO_ID)),
                        huella(compactado.indice(repo, TIPO_FECHA)), huella(compactado.indice(repo, TIPO_SKU))};
            }
        } finally {
            exclusion.salirMutacion();
        }
    }

    private static long prepararOrigen(Path repo, Manifiesto origen, File tmp) throws Exception {
        File dat = origen.datos(repo);
        GeneradorVentas.generar(dat.toPath(), TOTAL, 42);
        File[] segmentos = {new File(tmp, "id.seg"), new File(tmp, "fecha.seg"), new File(tmp, "sku.seg")};
        Indexador.indexarSegmento(dat, CABECERA_DAT_BYTES, dat.length(), CodecDat::leerEn, tmp,
                "inicial", segmentos[0], segmentos[1], segmentos[2]);
        for (int tipo = TIPO_ID; tipo <= TIPO_SKU; tipo++) {
            File segmento = segmentos[tipo - TIPO_ID];
            Indexador.fusionarSegmentos(tipo, new File[]{segmento}, 1, origen.indice(repo, tipo), tmp, "fusion-inicial");
            Files.delete(segmento.toPath());
        }
        origen.publicar(repo);
        File indice = origen.indice(repo, TIPO_ID);
        try (RandomAccessFile raf = new RandomAccessFile(dat, "rw")) {
            for (long id = 1; id <= TOTAL; id += 5) {
                long offset = Buscador.buscarOffsetPorId(indice, 1, id);
                comprobar(CodecDat.eliminar(raf, offset, id), "Baja determinista del ID " + id);
            }
            comprobar(CodecDat.leerCabecera(raf).equals(new CodecDat.Cabecera(1, TOTAL, ACTIVOS, TOTAL - ACTIVOS)),
                    "Conteos de origen después de aplicar bajas");
        }
        return Buscador.buscarOffsetPorId(indice, 1, 2);
    }

    private static long dejarParteEnEjecucion(File archivoCola, File dat, DespachadorTareas despacho) throws Exception {
        try (ColaTareas cola = ColaTareas.abrir(archivoCola, despacho)) {
            long job = cola.encolarTrabajo(TIPO_TAREA_PACK, new long[]{CABECERA_DAT_BYTES}, new long[]{dat.length()});
            var tarea = cola.reservar();
            comprobar(tarea.getParentJobId() == job && despacho.ejecutar(tarea).registros() == ACTIVOS,
                    "No se preparó la parte interrumpida");
            return job; // El corte se simula al cerrar la cola antes de registrar DONE.
        }
    }

    private static void comprobarTrabajoFallido(Path repo, Manifiesto origen, GrupoTrabajadores grupo,
            ManejadorPack manejador) throws Exception {
        var cola = grupo.getCola();
        long job = cola.getEntradas() + 1;
        Path parteBloqueada = manejador.parte(job, 0).toPath();
        Files.createFile(parteBloqueada);
        Path current = repo.resolve("CURRENT");
        byte[] anterior = Files.readAllBytes(current);
        try {
            Compactador.prepararPack(repo, origen, grupo, manejador);
            throw new AssertionError("Se preparó una generación con una tarea PACK fallida");
        } catch (IOException esperado) {
            var tarea = cola.leer(job);
            comprobar(tarea.getEstado() == ESTADO_TAREA_FALLIDA && tarea.getErrorCode() == GrupoTrabajadores.ERROR_IO,
                    "La primera tarea debía fallar al crear su parte exclusiva");
            comprobar(cola.resumenTrabajo(job).finalizado() && !Files.exists(parteBloqueada), "Limpieza del PACK fallido");
            manejador.limpiar(tarea);
            comprobar(Arrays.equals(anterior, Files.readAllBytes(current)) && Manifiesto.recuperar(repo).equals(origen),
                    "Cambió CURRENT tras una tarea fallida");
            comprobar(!new Manifiesto(2, 2).datos(repo).exists(), "Se materializó un DAT de un job fallido");
        }
        System.out.println("PASS tarea PACK fallida en la cola real, limpieza idempotente y CURRENT intacto");
    }

    private static long verificarConsultas(Path repo, Manifiesto m) throws IOException {
        File dat = m.datos(repo), primario = m.indice(repo, TIPO_ID);
        long generacion = m.generacionDatos();
        var id = Buscador.buscarPorId(primario, dat, generacion, 2, CodecDat::leerEn);
        comprobar(id != null && id.getOffset() == CABECERA_DAT_BYTES, "Offset compactado del ID 2");
        comprobar(Buscador.buscarPorId(primario, dat, generacion, 1, CodecDat::leerEn) == null, "Se devolvió una baja");
        boolean[] encontrado = {false};
        Buscador.ReceptorResultado comprobarOffset = registro -> {
            long idRegistro = registro.getRegistro().getVentaLineaId();
            comprobar(Buscador.buscarOffsetPorId(primario, generacion, idRegistro) == registro.getOffset(),
                    "Offset secundario incompatible para " + idRegistro);
            if (idRegistro == 2) encontrado[0] = true;
        };
        Buscador.buscarPorFechaExacta(m.indice(repo, TIPO_FECHA), dat, generacion, id.getRegistro().getFechaEpochMillis(),
                CodecDat::leerEn, comprobarOffset);
        comprobar(encontrado[0], "El índice de fecha no devolvió el ID 2");
        encontrado[0] = false;
        Buscador.buscarPorSku(m.indice(repo, TIPO_SKU), dat, generacion, id.getRegistro().getSku(),
                CodecDat::leerEn, comprobarOffset);
        comprobar(encontrado[0], "El índice SKU no devolvió el ID 2");
        return id.getOffset();
    }

    private static String huella(File archivo) throws Exception {
        var sha = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[8192];
        try (RandomAccessFile raf = new RandomAccessFile(archivo, "r")) {
            for (int n; (n = raf.read(buffer)) != -1; ) sha.update(buffer, 0, n);
            return archivo.getName() + " " + raf.length() + " bytes SHA-256 " + HexFormat.of().formatHex(sha.digest());
        }
    }

    private static void comprobar(boolean condicion, String mensaje) {
        if (!condicion) throw new AssertionError(mensaje);
    }
}
