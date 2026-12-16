package pe.unmsm.pcp.recovery;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import pe.unmsm.pcp.contracts.RegistroVenta;
import pe.unmsm.pcp.index.Buscador;
import pe.unmsm.pcp.index.Indexador;
import pe.unmsm.pcp.pack.Compactador;
import pe.unmsm.pcp.storage.CodecDat;
import pe.unmsm.pcp.storage.GeneradorVentas;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static pe.unmsm.pcp.contracts.FormatoArchivo.*;
import static pe.unmsm.pcp.index.ArchivoIndice.*;

public final class PruebaRecuperacion {
    private static void comprobar(boolean condicion, String mensaje) {
        if (!condicion) throw new AssertionError(mensaje);
    }

    public static void main(String[] args) throws Exception {
        Path repo = Files.createTempDirectory("prueba-current-");
        try {
            probar(Files.createDirectory(repo.resolve("publicacion")));
            probarIdentidad(Files.createDirectory(repo.resolve("identidad")));
            probarOffsetInterior(Files.createDirectory(repo.resolve("offset-fisico")));
        } finally {
            try (var rutas = Files.walk(repo)) {
                for (Path ruta : rutas.sorted(Comparator.reverseOrder()).toList()) Files.delete(ruta);
            }
        }
    }

    private static void probar(Path repo) throws Exception {
        var origen = new Manifiesto(1, 1);
        File dat = origen.datos(repo);
        GeneradorVentas.generar(dat.toPath(), 25, 42);
        File tmp = Files.createDirectory(repo.resolve("tmp")).toFile();
        indexar(repo, origen, tmp);
        origen.publicar(repo);
        comprobar(Manifiesto.recuperar(repo).equals(origen), "Publicación inicial");

        long anterior;
        byte[] cabeceraIncorrecta;
        try (RandomAccessFile raf = new RandomAccessFile(dat, "rw")) {
            anterior = CABECERA_DAT_BYTES + CodecDat.leerEn(raf, CABECERA_DAT_BYTES).getRecordBytes();
            raf.seek(CABECERA_DAT_BYTES + Integer.BYTES);
            raf.writeByte(ESTADO_ELIMINADO);
            raf.seek(32); // La baja se interrumpe tras actualizar activos y antes de actualizar eliminados.
            raf.writeLong(24);
            raf.seek(16);
            raf.writeLong(9);
            raf.getFD().sync();
            cabeceraIncorrecta = leerCabeceraCruda(raf);
        }
        try {
            Manifiesto.recuperar(repo);
            throw new AssertionError("Se aceptó un DAT de otra generación");
        } catch (IOException esperado) {
            try (RandomAccessFile raf = new RandomAccessFile(dat, "rw")) {
                comprobar(Arrays.equals(cabeceraIncorrecta, leerCabeceraCruda(raf)), "Se reparó el DAT equivocado");
                raf.seek(16);
                raf.writeLong(origen.generacionDatos());
            }
        }
        comprobar(Manifiesto.recuperar(repo).equals(origen), "Reapertura tras baja interrumpida");
        try (RandomAccessFile raf = new RandomAccessFile(dat, "r")) {
            comprobar(CodecDat.leerCabecera(raf).equals(new CodecDat.Cabecera(1, 25, 24, 1)), "Reparación DAT");
        }
        comprobar(Buscador.buscarPorId(origen.indice(repo, TIPO_ID), dat, 1, 1, CodecDat::leerEn) == null,
                "Una entrada histórica devolvió una baja");
        System.out.println("PASS D03 generación incorrecta rechazada con cabecera intacta y baja legítima reparada");

        File[] partes = {new File(tmp, "primera.part"), new File(tmp, "segunda.part")};
        Compactador.compactarSegmento(dat, CABECERA_DAT_BYTES, anterior, partes[0]);
        Compactador.compactarSegmento(dat, anterior, dat.length(), partes[1]);
        Manifiesto interrumpido = Compactador.prepararPack(repo, origen, partes);
        Path currentTmp = repo.resolve("CURRENT.tmp");
        Path current = repo.resolve("CURRENT");
        byte[] currentOriginal = Files.readAllBytes(current);
        var fallo = new IllegalStateException("Fallo de prueba previo al reemplazo atómico");
        try {
            interrumpido.publicar(repo, () -> { throw fallo; });
            throw new AssertionError("Se publicó pese al fallo inmediatamente anterior al reemplazo");
        } catch (IllegalStateException recibido) {
            if (recibido != fallo) throw recibido;
        }
        comprobar(Files.readString(currentTmp, US_ASCII).contains("dataGeneration=2\n"),
                "El fallo debía dejar escrito el manifiesto temporal de la generación nueva");
        comprobar(Arrays.equals(currentOriginal, Files.readAllBytes(current)), "Cambió un byte de CURRENT");
        comprobar(Manifiesto.recuperar(repo).equals(origen), "Se abrió una generación sin comprometer");
        comprobar(Buscador.buscarPorId(origen.indice(repo, TIPO_ID), dat, 1, 2, CodecDat::leerEn)
                .getOffset() == anterior, "Se perdió la búsqueda en la generación anterior");

        File indiceCorrupto = interrumpido.indice(repo, TIPO_ID);
        try (RandomAccessFile raf = new RandomAccessFile(indiceCorrupto, "rw");
             RandomAccessFile datos = new RandomAccessFile(interrumpido.datos(repo), "r")) {
            long offsetAjeno = CABECERA_DAT_BYTES + CodecDat.leerEn(datos, CABECERA_DAT_BYTES).getRecordBytes();
            raf.seek(CABECERA_IDX_BYTES + Long.BYTES);
            raf.writeLong(offsetAjeno);
        }
        try {
            interrumpido.publicar(repo);
            throw new AssertionError("Se publicó un índice con un offset de otro registro");
        } catch (IOException esperado) {
            comprobar(Manifiesto.recuperar(repo).equals(origen), "Cambió CURRENT tras detectar corrupción");
        }

        Manifiesto nuevo = Compactador.prepararPack(repo, origen, partes);
        comprobar(nuevo.equals(new Manifiesto(3, 3)), "El reintento reutilizó archivos huérfanos");
        nuevo.publicar(repo);
        comprobar(Manifiesto.recuperar(repo).equals(nuevo) && !Files.exists(currentTmp) && dat.isFile(),
                "Publicación o reapertura de PACK incorrecta");
        File compacto = nuevo.datos(repo);
        var actual = Buscador.buscarPorId(nuevo.indice(repo, TIPO_ID), compacto, 3, 2, CodecDat::leerEn);
        comprobar(actual != null && actual.getOffset() == CABECERA_DAT_BYTES, "Offset nuevo de ID incorrecto");
        var venta = actual.getRegistro();
        for (int tipo : new int[]{TIPO_FECHA, TIPO_SKU}) {
            boolean[] encontrado = {false};
            Buscador.ReceptorResultado verificar = leido -> {
                if (leido.getRegistro().getVentaLineaId() == 2) {
                    comprobar(leido.getOffset() == actual.getOffset(), "Offset nuevo secundario incorrecto");
                    encontrado[0] = true;
                }
            };
            if (tipo == TIPO_FECHA) {
                Buscador.buscarPorFechaExacta(nuevo.indice(repo, tipo), compacto, 3, venta.getFechaEpochMillis(),
                        CodecDat::leerEn, verificar);
            } else {
                Buscador.buscarPorSku(nuevo.indice(repo, tipo), compacto, 3, venta.getSku(), CodecDat::leerEn,
                        verificar);
            }
            comprobar(encontrado[0], "Registro perdido en índice secundario");
        }
        System.out.printf("PASS CURRENT, baja interrumpida y reapertura; offset ID 2: %d -> %d%n",
                anterior, actual.getOffset());
        System.out.println("PASS D04 fallo tras sincronizar CURRENT.tmp, bytes de CURRENT intactos y reintento con generación libre");
    }

    private static byte[] leerCabeceraCruda(RandomAccessFile dat) throws IOException {
        byte[] bytes = new byte[CABECERA_DAT_BYTES];
        dat.seek(0);
        dat.readFully(bytes);
        return bytes;
    }

    private static void indexar(Path repo, Manifiesto manifiesto, File tmp) throws IOException, InterruptedException {
        File dat = manifiesto.datos(repo);
        File[] segmentos = {new File(tmp, "id.seg"), new File(tmp, "fecha.seg"), new File(tmp, "sku.seg")};
        Indexador.indexarSegmento(dat, CABECERA_DAT_BYTES, dat.length(), CodecDat::leerEn, tmp,
                "original", segmentos[0], segmentos[1], segmentos[2]);
        for (int tipo = TIPO_ID; tipo <= TIPO_SKU; tipo++) {
            Indexador.fusionarSegmentos(tipo, new File[]{segmentos[tipo - TIPO_ID]}, manifiesto.generacionDatos(),
                    manifiesto.indice(repo, tipo), tmp, "fusion-original");
        }
    }

    private static void probarIdentidad(Path repo) throws Exception {
        var origen = new Manifiesto(1, 1);
        File dat = origen.datos(repo);
        File tmp = Files.createDirectory(repo.resolve("tmp")).toFile();
        GeneradorVentas.generar(dat.toPath(), 8, 42);
        indexar(repo, origen, tmp);
        origen.publicar(repo);

        var original = Buscador.buscarPorId(origen.indice(repo, TIPO_ID), dat, 1, 1, CodecDat::leerEn);
        long corte = CABECERA_DAT_BYTES + original.getRecordBytes();
        File primera = new File(tmp, "primera.part"), resto = new File(tmp, "resto.part");
        Compactador.compactarSegmento(dat, CABECERA_DAT_BYTES, corte, primera);
        Compactador.compactarSegmento(dat, corte, dat.length(), resto);
        comprobarIdentidadRechazada(repo, origen, resto, primera, "partes en orden incorrecto");

        RegistroVenta venta = original.getRegistro();
        File variante = new File(tmp, "variante.part");
        try (RandomAccessFile parte = new RandomAccessFile(variante, "rw")) {
            CodecDat.escribir(parte, new RegistroVenta(100, venta.getFechaEpochMillis(), venta.getCantidad(),
                    venta.getTotalCentavos(), venta.getSku(), venta.getCliente(), ESTADO_ACTIVO));
        }
        comprobar(variante.length() == primera.length(), "La sustitución debe conservar la longitud");
        comprobarIdentidadRechazada(repo, origen, variante, resto, "sustitución por un registro válido");
        try (RandomAccessFile parte = new RandomAccessFile(variante, "rw")) {
            CodecDat.escribir(parte, new RegistroVenta(venta.getVentaLineaId(), venta.getFechaEpochMillis(),
                    venta.getCantidad() + 1, venta.getTotalCentavos(), venta.getSku(), venta.getCliente(), ESTADO_ACTIVO));
        }
        comprobar(variante.length() == primera.length(), "El campo alterado debe conservar la longitud");
        comprobarIdentidadRechazada(repo, origen, variante, resto, "campo alterado con longitud intacta");

        try (RandomAccessFile raf = new RandomAccessFile(dat, "rw")) {
            for (long offset = CABECERA_DAT_BYTES, fin = raf.length(); offset < fin; ) {
                var registro = CodecDat.leerEn(raf, offset);
                comprobar(CodecDat.eliminar(raf, offset, registro.getRegistro().getVentaLineaId()), "Baja de prueba");
                offset += registro.getRecordBytes();
            }
        }
        comprobar(Manifiesto.recuperar(repo).equals(origen), "Reapertura con ocho entradas históricas");
        File vacia = new File(tmp, "vacia.part");
        comprobar(Compactador.compactarSegmento(dat, CABECERA_DAT_BYTES, dat.length(), vacia)
                .equals(new Compactador.Salida(0, 0)), "Parte de un DAT de solo bajas");
        Manifiesto nuevo = Compactador.prepararPack(repo, origen, new File[]{vacia});
        nuevo.publicar(repo);
        comprobar(Manifiesto.recuperar(repo).equals(nuevo), "Reapertura del PACK de solo bajas");
        try (RandomAccessFile raf = new RandomAccessFile(nuevo.datos(repo), "r")) {
            comprobar(raf.length() == CABECERA_DAT_BYTES
                    && CodecDat.leerCabecera(raf).equals(new CodecDat.Cabecera(nuevo.generacionDatos(), 0, 0, 0)),
                    "DAT compactado sin activos");
        }
        for (int tipo = TIPO_ID; tipo <= TIPO_SKU; tipo++) {
            comprobar(nuevo.indice(repo, tipo).length() == CABECERA_IDX_BYTES, "Índice del PACK sin activos");
        }
        System.out.println("PASS D01 PACK con 8/8 bajas, DAT de 64 bytes y tres IDX de 32 bytes");
    }

    private static void comprobarIdentidadRechazada(Path repo, Manifiesto origen, File primera, File segunda,
            String caso) throws Exception {
        try {
            Compactador.prepararPack(repo, origen, new File[]{primera, segunda});
            throw new AssertionError("Se aceptó " + caso);
        } catch (IOException esperado) {
            comprobar(esperado.getMessage().contains("en DAT compactado"), "Fallo ajeno a la comparación: " + esperado);
            comprobar(Manifiesto.recuperar(repo).equals(origen), "Cambió CURRENT por " + caso);
        }
        System.out.println("PASS D01 rechazo de " + caso);
    }

    private static void probarOffsetInterior(Path repo) throws Exception {
        var origen = new Manifiesto(1, 1);
        File dat = origen.datos(repo);
        File tmp = Files.createDirectory(repo.resolve("tmp")).toFile();
        String cliente;
        try (RandomAccessFile muestra = new RandomAccessFile(new File(tmp, "registro.bin"), "rw")) {
            int tam = CodecDat.escribir(muestra, new RegistroVenta(7, 10, 1, 20, "A", "B", ESTADO_ACTIVO));
            byte[] contenido = new byte[tam];
            muestra.seek(0);
            muestra.readFully(contenido);
            cliente = new String(contenido, US_ASCII);
        }
        // Los bytes del cliente contienen otro registro decodificable con el mismo ID, fecha y SKU.
        long interior = CABECERA_DAT_BYTES + REGISTRO_DAT_BYTES_BASE + 1;
        try (RandomAccessFile raf = new RandomAccessFile(dat, "rw")) {
            CodecDat.escribirCabecera(raf, new CodecDat.Cabecera(1, 1, 1, 0));
            CodecDat.escribir(raf, new RegistroVenta(7, 10, 1, 20, "A", cliente, ESTADO_ACTIVO));
            var aparente = CodecDat.leerEn(raf, interior).getRegistro();
            comprobar(aparente.getVentaLineaId() == 7 && aparente.getFechaEpochMillis() == 10
                    && aparente.getSku().equals("A"), "El offset interior debe decodificarse con las claves esperadas");
        }
        indexar(repo, origen, tmp);
        for (int tipo = TIPO_ID; tipo <= TIPO_SKU; tipo++) {
            File idx = origen.indice(repo, tipo);
            cambiarOffset(idx, tipo, interior);
            comprobar(Indexador.validarIndice(tipo, idx, 1) == 1, "El índice debe superar la validación estructural");
            try {
                origen.publicar(repo);
                throw new AssertionError("Se publicó el índice " + tipo + " con un offset interior");
            } catch (IOException esperado) {
                comprobar(esperado.getMessage().contains("índice primario") && !Files.exists(repo.resolve("CURRENT")),
                        "No se rechazó la correspondencia física de IDX " + tipo);
            }
            cambiarOffset(idx, tipo, CABECERA_DAT_BYTES);
        }
        origen.publicar(repo);
        try (RandomAccessFile raf = new RandomAccessFile(dat, "rw")) {
            comprobar(CodecDat.eliminar(raf, CABECERA_DAT_BYTES, 7), "Baja del registro físico");
            raf.seek(interior + Integer.BYTES);
            raf.writeByte(ESTADO_ELIMINADO);
        }
        comprobar(Manifiesto.recuperar(repo).equals(origen), "Rechazó una entrada histórica físicamente válida");
        cambiarOffset(origen.indice(repo, TIPO_ID), TIPO_ID, interior);
        try {
            Manifiesto.recuperar(repo);
            throw new AssertionError("Se recuperó una entrada histórica con un offset interior");
        } catch (IOException esperado) {
            comprobar(esperado.getMessage().contains("offset físico"), "Fallo ajeno a la correspondencia histórica");
        }
        System.out.printf("PASS D02 offset interior %d rechazado en los tres IDX y en una entrada histórica%n", interior);
    }

    private static void cambiarOffset(File archivo, int tipo, long offset) throws IOException {
        try (RandomAccessFile idx = new RandomAccessFile(archivo, "rw")) {
            idx.seek(CABECERA_IDX_BYTES + bytesPorEntrada(tipo) - Long.BYTES);
            idx.writeLong(offset);
        }
    }
}
