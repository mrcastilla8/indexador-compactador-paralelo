package pe.unmsm.pcp.recovery;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import pe.unmsm.pcp.index.Buscador;
import pe.unmsm.pcp.index.Indexador;
import pe.unmsm.pcp.pack.Compactador;
import pe.unmsm.pcp.storage.CodecDat;
import pe.unmsm.pcp.storage.GeneradorVentas;

import static pe.unmsm.pcp.contracts.FormatoArchivo.*;
import static pe.unmsm.pcp.index.ArchivoIndice.*;

public final class PruebaRecuperacion {
    private static void comprobar(boolean condicion, String mensaje) {
        if (!condicion) throw new AssertionError(mensaje);
    }

    public static void main(String[] args) throws Exception {
        Path repo = Files.createTempDirectory("prueba-current-");
        try {
            probar(repo);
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
        File[] segmentos = {new File(tmp, "id.seg"), new File(tmp, "fecha.seg"), new File(tmp, "sku.seg")};
        Indexador.indexarSegmento(dat, CABECERA_DAT_BYTES, dat.length(), CodecDat::leerEn, tmp,
                "original", segmentos[0], segmentos[1], segmentos[2]);
        for (int tipo = TIPO_ID; tipo <= TIPO_SKU; tipo++) {
            Indexador.fusionarSegmentos(tipo, new File[]{segmentos[tipo - TIPO_ID]}, origen.generacionDatos(),
                    origen.indice(repo, tipo), tmp, "fusion-original");
        }
        origen.publicar(repo);
        comprobar(Manifiesto.recuperar(repo).equals(origen), "Publicación inicial");

        long anterior;
        try (RandomAccessFile raf = new RandomAccessFile(dat, "rw")) {
            anterior = CABECERA_DAT_BYTES + CodecDat.leerEn(raf, CABECERA_DAT_BYTES).getRecordBytes();
            raf.seek(CABECERA_DAT_BYTES + Integer.BYTES);
            raf.writeByte(ESTADO_ELIMINADO);
            raf.getFD().sync();
        }
        comprobar(Manifiesto.recuperar(repo).equals(origen), "Reapertura tras baja interrumpida");
        try (RandomAccessFile raf = new RandomAccessFile(dat, "r")) {
            comprobar(CodecDat.leerCabecera(raf).equals(new CodecDat.Cabecera(1, 25, 24, 1)), "Reparación DAT");
        }
        comprobar(Buscador.buscarPorId(origen.indice(repo, TIPO_ID), dat, 1, 1, CodecDat::leerEn) == null,
                "Una entrada histórica devolvió una baja");

        File[] partes = {new File(tmp, "primera.part"), new File(tmp, "segunda.part")};
        Compactador.compactarSegmento(dat, CABECERA_DAT_BYTES, anterior, partes[0]);
        Compactador.compactarSegmento(dat, anterior, dat.length(), partes[1]);
        Manifiesto interrumpido = Compactador.prepararPack(repo, origen, partes);
        Path currentTmp = repo.resolve("CURRENT.tmp");
        try (RandomAccessFile raf = new RandomAccessFile(currentTmp.toFile(), "rw")) {
            raf.writeBytes("magic=LSDFMAN1\ndataGeneration=2\nindexGeneration=2\ndata=ventas-d0002.dat\n"
                    + "indexId=ventas-i0002-id.idx\nindexFecha=ventas-i0002-fecha.idx\nindexSku=ventas-i0002-sku.idx\n");
            raf.getFD().sync();
        }
        Thread.currentThread().interrupt();
        try {
            interrumpido.publicar(repo);
            throw new AssertionError("Se publicó con una interrupción pendiente");
        } catch (InterruptedException esperado) {
            Thread.interrupted();
        }
        comprobar(Files.exists(currentTmp) && Manifiesto.recuperar(repo).equals(origen),
                "Se abrió una generación sin comprometer");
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
        System.out.println("PASS interrupción pre-commit, rechazo de offset obsoleto y reintento");
    }
}
