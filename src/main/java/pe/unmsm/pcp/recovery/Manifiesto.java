package pe.unmsm.pcp.recovery;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import pe.unmsm.pcp.index.ArchivoIndice;
import pe.unmsm.pcp.storage.CodecDat;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static pe.unmsm.pcp.contracts.FormatoArchivo.*;
import static pe.unmsm.pcp.index.ArchivoIndice.*;

/** Generaciones visibles de datos e índices. El llamador coordina la exclusión del repositorio. */
public record Manifiesto(long generacionDatos, long generacionIndices) {
    private static final String CURRENT = "CURRENT";

    public Manifiesto {
        if (generacionDatos < 1 || generacionIndices < 1) {
            throw new IllegalArgumentException("Las generaciones deben ser positivas");
        }
    }

    public File datos(Path repositorio) {
        return repositorio.resolve(nombreDatos()).toFile();
    }

    public File indice(Path repositorio, int tipo) {
        return repositorio.resolve(nombreIndice(tipo)).toFile();
    }

    /** Lee los nombres y generaciones comprometidos en CURRENT. */
    public static Manifiesto leer(Path repositorio) throws IOException {
        try (RandomAccessFile raf = abrir(repositorio.resolve(CURRENT).toFile(), "r")) {
            if (raf.length() > 512) throw new IOException("CURRENT supera la longitud admitida");
            byte[] bytes = new byte[(int) raf.length()];
            raf.readFully(bytes);
            String[] lineas = new String(bytes, US_ASCII).lines().sorted().toArray(String[]::new);
            try {
                var m = new Manifiesto(generacion(lineas, "dataGeneration="),
                        generacion(lineas, "indexGeneration="));
                if (Arrays.equals(lineas, m.texto().lines().sorted().toArray(String[]::new))) return m;
            } catch (IllegalArgumentException e) {
                throw new IOException("Generaciones inválidas en CURRENT", e);
            }
            throw new IOException("Contenido inválido de CURRENT");
        }
    }

    /** Abre la generación comprometida en exclusiva y repara contadores de bajas interrumpidas. */
    public static Manifiesto recuperar(Path repositorio) throws IOException, InterruptedException {
        Manifiesto m = leer(repositorio);
        m.validar(repositorio, true);
        return m;
    }

    /** Valida y sincroniza el conjunto antes de sustituir CURRENT bajo la exclusión del llamador. */
    public void publicar(Path repositorio) throws IOException, InterruptedException {
        publicar(repositorio, () -> { });
    }

    void publicar(Path repositorio, Runnable antesDelReemplazo) throws IOException, InterruptedException {
        Path actual = repositorio.resolve(CURRENT);
        if (!Files.notExists(actual, NOFOLLOW_LINKS)) {
            Manifiesto previo = leer(repositorio);
            if (generacionDatos < previo.generacionDatos || generacionIndices <= previo.generacionIndices) {
                throw new IOException("La publicación requiere una generación de índices nueva y datos vigentes");
            }
        }
        verificarInterrupcion();
        validar(repositorio, false);
        Path temporal = repositorio.resolve("CURRENT.tmp");
        Files.deleteIfExists(temporal);
        Files.createFile(temporal);
        try (RandomAccessFile raf = new RandomAccessFile(temporal.toFile(), "rw")) {
            raf.write(texto().getBytes(US_ASCII));
            raf.getFD().sync();
        }
        verificarInterrupcion();
        antesDelReemplazo.run();
        Files.move(temporal, actual, ATOMIC_MOVE, REPLACE_EXISTING);
    }

    private void validar(Path repositorio, boolean recuperando) throws IOException, InterruptedException {
        verificarInterrupcion();
        try (RandomAccessFile dat = abrir(datos(repositorio), "rw");
             RandomAccessFile primario = abrir(indice(repositorio, TIPO_ID), recuperando ? "r" : "rw")) {
            if (recuperando) verificarGeneracionAntesDeReparar(dat);
            CodecDat.Cabecera cab = recuperando ? CodecDat.validarYReparar(dat) : CodecDat.leerCabecera(dat);
            if (cab.generacion() != generacionDatos) throw new IOException("Generación DAT distinta de CURRENT");
            var cabPrimaria = leerYValidarCabecera(primario, TIPO_ID);
            byte[] entradaId = new byte[ENTRADA_IDX_ID_BYTES];
            validarPrimario(dat, cab, primario, cabPrimaria, entradaId, recuperando);
            for (int tipo = TIPO_FECHA; tipo <= TIPO_SKU; tipo++) {
                validarSecundario(indice(repositorio, tipo), tipo, dat, primario, cabPrimaria, entradaId, recuperando);
            }
            if (!recuperando) {
                dat.getFD().sync();
                primario.getFD().sync();
            }
        }
    }

    private void verificarGeneracionAntesDeReparar(RandomAccessFile dat) throws IOException {
        byte[] firma = new byte[8];
        dat.seek(0);
        dat.readFully(firma);
        if (!"LSDFDAT1".equals(new String(firma, US_ASCII)) || dat.readInt() != VERSION
                || dat.readInt() != CABECERA_DAT_BYTES || dat.readLong() != generacionDatos) {
            throw new IOException("Cabecera DAT incompatible con la generación " + generacionDatos + " de CURRENT");
        }
    }

    private static void validarPrimario(RandomAccessFile dat, CodecDat.Cabecera datos, RandomAccessFile primario,
            ArchivoIndice.Cabecera cab, byte[] entrada, boolean recuperando)
            throws IOException, InterruptedException {
        long maximo = recuperando ? datos.total() : datos.activos();
        if (cab.generacionDat != datos.generacion() || cab.cantidadEntradas < datos.activos()
                || cab.cantidadEntradas > maximo) {
            throw new IOException("Cabecera del índice primario incompatible con el DAT");
        }
        primario.seek(CABECERA_IDX_BYTES);
        long anterior = 0;
        for (long i = 0; i < cab.cantidadEntradas; i++) {
            verificarInterrupcion();
            primario.readFully(entrada);
            long id = leerLong(entrada, 0);
            if (id <= anterior || leerLong(entrada, Long.BYTES) < CABECERA_DAT_BYTES) {
                throw new IOException("Entrada del índice primario inválida en posición " + i);
            }
            anterior = id;
        }

        long total = 0, activos = 0, enlazados = 0, fin = dat.length();
        for (long offset = CABECERA_DAT_BYTES; offset < fin; total++) {
            verificarInterrupcion();
            var leido = CodecDat.leerEn(dat, offset);
            var registro = leido.getRegistro();
            boolean activo = registro.getEstado() == ESTADO_ACTIVO;
            if (activo) activos++;
            if (activo || recuperando) {
                long id = registro.getVentaLineaId();
                long referido = buscarOffsetId(primario, cab, entrada, id);
                if (referido == offset) enlazados++;
                else if (activo || referido != -1) {
                    throw new IOException("El índice primario no apunta al offset físico " + offset + " del ID " + id);
                }
            }
            offset += leido.getRecordBytes();
        }
        if (total != datos.total() || activos != datos.activos()) throw new IOException("Conteos DAT incoherentes");
        if (enlazados != cab.cantidadEntradas) throw new IOException("El índice primario contiene entradas ajenas al DAT");
    }

    private static long buscarOffsetId(RandomAccessFile primario, ArchivoIndice.Cabecera cab, byte[] entrada, long id)
            throws IOException {
        long inicio = 0, fin = cab.cantidadEntradas - 1;
        while (inicio <= fin) {
            long medio = inicio + (fin - inicio) / 2;
            leerEntrada(primario, cab, medio, entrada);
            long encontrado = leerLong(entrada, 0);
            if (encontrado == id) return leerLong(entrada, Long.BYTES);
            if (encontrado < id) inicio = medio + 1;
            else fin = medio - 1;
        }
        return -1;
    }

    private static void validarSecundario(File archivo, int tipo, RandomAccessFile dat, RandomAccessFile primario,
            ArchivoIndice.Cabecera cabPrimaria, byte[] entradaId, boolean recuperando)
            throws IOException, InterruptedException {
        try (RandomAccessFile idx = abrir(archivo, recuperando ? "r" : "rw")) {
            var cab = leerYValidarCabecera(idx, tipo);
            if (cab.generacionDat != cabPrimaria.generacionDat || cab.cantidadEntradas != cabPrimaria.cantidadEntradas) {
                throw new IOException("Cabecera IDX incompatible en " + archivo);
            }
            int tam = cab.bytesPorEntrada;
            byte[] entrada = new byte[tam], anterior = new byte[tam], sku = new byte[SKU_MAX_BYTES];
            idx.seek(CABECERA_IDX_BYTES);
            for (long i = 0; i < cab.cantidadEntradas; i++) {
                verificarInterrupcion();
                idx.readFully(entrada);
                long id = leerLong(entrada, tam - 2 * Long.BYTES);
                long offset = leerLong(entrada, tam - Long.BYTES);
                if (offset < CABECERA_DAT_BYTES || buscarOffsetId(primario, cabPrimaria, entradaId, id) != offset) {
                    throw new IOException("ID u offset distinto del índice primario en " + archivo + " en posición " + i);
                }
                var registro = CodecDat.leerEn(dat, offset).getRegistro();
                boolean claveValida;
                if (tipo == TIPO_FECHA) {
                    claveValida = registro.getFechaEpochMillis() == leerLong(entrada, 0);
                } else {
                    codificarSku(registro.getSku(), sku, 0);
                    claveValida = Arrays.equals(entrada, 0, SKU_MAX_BYTES, sku, 0, sku.length);
                }
                if (!claveValida || (i > 0 && compararEntradas(tipo, anterior, 0, entrada, 0) >= 0)) {
                    throw new IOException("Entrada IDX incoherente en " + archivo + " en posición " + i);
                }
                System.arraycopy(entrada, 0, anterior, 0, tam);
            }
            if (!recuperando) idx.getFD().sync();
        }
    }

    private static RandomAccessFile abrir(File archivo, String modo) throws IOException {
        if (!Files.isRegularFile(archivo.toPath(), NOFOLLOW_LINKS)) {
            throw new IOException("Falta el archivo de la generación: " + archivo);
        }
        return new RandomAccessFile(archivo, modo);
    }

    private static void verificarInterrupcion() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Generación interrumpida");
    }

    private String nombreDatos() {
        return String.format(Locale.ROOT, "ventas-d%04d.dat", generacionDatos);
    }

    private String nombreIndice(int tipo) {
        String nombre = switch (tipo) {
            case TIPO_ID -> "id";
            case TIPO_FECHA -> "fecha";
            case TIPO_SKU -> "sku";
            default -> throw new IllegalArgumentException("Tipo IDX desconocido: " + tipo);
        };
        return String.format(Locale.ROOT, "ventas-i%04d-%s.idx", generacionIndices, nombre);
    }

    private String texto() {
        return String.join("\n", "magic=LSDFMAN1", "dataGeneration=" + generacionDatos,
                "indexGeneration=" + generacionIndices, "data=" + nombreDatos(),
                "indexId=" + nombreIndice(TIPO_ID), "indexFecha=" + nombreIndice(TIPO_FECHA),
                "indexSku=" + nombreIndice(TIPO_SKU), "");
    }

    private static long generacion(String[] lineas, String prefijo) {
        for (String linea : lineas) {
            if (linea.startsWith(prefijo)) return Long.parseLong(linea.substring(prefijo.length()));
        }
        throw new IllegalArgumentException("Falta " + prefijo);
    }
}
