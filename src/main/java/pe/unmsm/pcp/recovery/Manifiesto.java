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
        Files.move(temporal, actual, ATOMIC_MOVE, REPLACE_EXISTING);
    }

    private void validar(Path repositorio, boolean recuperando) throws IOException, InterruptedException {
        verificarInterrupcion();
        try (RandomAccessFile dat = abrir(datos(repositorio), "rw")) {
            CodecDat.Cabecera cab = recuperando ? CodecDat.validarYReparar(dat) : verificarConteos(dat);
            if (cab.generacion() != generacionDatos) throw new IOException("Generación DAT distinta de CURRENT");
            long entradas = -1;
            for (int tipo = TIPO_ID; tipo <= TIPO_SKU; tipo++) {
                long cantidad = validarIndice(indice(repositorio, tipo), tipo, dat, cab, recuperando);
                if (entradas >= 0 && entradas != cantidad) throw new IOException("Conteos IDX distintos");
                entradas = cantidad;
            }
            if (!recuperando) dat.getFD().sync();
        }
    }

    private static CodecDat.Cabecera verificarConteos(RandomAccessFile dat)
            throws IOException, InterruptedException {
        CodecDat.Cabecera cab = CodecDat.leerCabecera(dat);
        long total = 0, activos = 0, fin = dat.length();
        for (long offset = CABECERA_DAT_BYTES; offset < fin; total++) {
            verificarInterrupcion();
            var leido = CodecDat.leerEn(dat, offset);
            if (leido.getRegistro().getEstado() == ESTADO_ACTIVO) activos++;
            offset += leido.getRecordBytes();
        }
        if (total != cab.total() || activos != cab.activos()) throw new IOException("Conteos DAT incoherentes");
        return cab;
    }

    private static long validarIndice(File archivo, int tipo, RandomAccessFile dat, CodecDat.Cabecera datos,
            boolean recuperando) throws IOException, InterruptedException {
        try (RandomAccessFile idx = abrir(archivo, recuperando ? "r" : "rw")) {
            var cab = ArchivoIndice.leerYValidarCabecera(idx, tipo);
            long maximo = recuperando ? datos.total() : datos.activos();
            if (cab.generacionDat != datos.generacion() || cab.cantidadEntradas < datos.activos()
                    || cab.cantidadEntradas > maximo) {
                throw new IOException("Cabecera IDX incompatible en " + archivo);
            }
            int tam = cab.bytesPorEntrada;
            byte[] entrada = new byte[tam], anterior = new byte[tam], sku = new byte[SKU_MAX_BYTES];
            long activos = 0;
            idx.seek(CABECERA_IDX_BYTES);
            for (long i = 0; i < cab.cantidadEntradas; i++) {
                verificarInterrupcion();
                idx.readFully(entrada);
                long offset = leerLong(entrada, tam - Long.BYTES);
                var registro = CodecDat.leerEn(dat, offset).getRegistro();
                boolean claveValida = switch (tipo) {
                    case TIPO_FECHA -> registro.getFechaEpochMillis() == leerLong(entrada, 0);
                    case TIPO_SKU -> {
                        codificarSku(registro.getSku(), sku, 0);
                        yield Arrays.equals(entrada, 0, SKU_MAX_BYTES, sku, 0, sku.length);
                    }
                    default -> true;
                };
                if (!claveValida || registro.getVentaLineaId() != leerLong(entrada, tam - 2 * Long.BYTES)
                        || (i > 0 && compararEntradas(tipo, anterior, 0, entrada, 0) >= 0)) {
                    throw new IOException("Entrada IDX incoherente en " + archivo + " en posición " + i);
                }
                if (registro.getEstado() == ESTADO_ACTIVO) activos++;
                System.arraycopy(entrada, 0, anterior, 0, tam);
            }
            if (activos != datos.activos()) throw new IOException("Faltan registros activos en " + archivo);
            if (!recuperando) idx.getFD().sync();
            return cab.cantidadEntradas;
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
