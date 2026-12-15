package pe.unmsm.pcp.index;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.Random;
import pe.unmsm.pcp.contracts.FormatoArchivo;
import pe.unmsm.pcp.contracts.RegistroLeido;
import pe.unmsm.pcp.contracts.RegistroVenta;

/**
 * Pruebas autoejecutables del Issue #6 (indexación externa, formatos binarios,
 * 100 000 registros en disco y equivalencia con 1, 2, 4 y 8 hilos Thread).
 */
public class PruebaIndexacion {

    public static void main(String[] args) throws Exception {
        File raizTemp = crearDirTemporal("pcp-test-i06-");
        try {
            probarCabeceraYFormato(raizTemp);
            probarIndiceVacioYUnaEntrada(raizTemp);
            probarDesordenadosRepetidosYTombstones(raizTemp);
            probarIdsDuplicados(raizTemp);
            probarArchivosCorruptosYLimites(raizTemp);
            probarCienMilEntradasEnDisco(raizTemp);
            probarParalelismoHilos(raizTemp);
            probarInterrupcionYPropagacionError(raizTemp);
            probarReintentoFallidoYLimpiezaRonda(raizTemp);
            System.out.println("PruebaIndexacion (Issue #6): OK");
        } finally {
            borrarRecursivo(raizTemp);
            if (raizTemp.exists()) {
                throw new AssertionError("Quedaron archivos bloqueados/sin cerrar en " + raizTemp);
            }
        }
    }

    private static void probarCabeceraYFormato(File base) throws Exception {
        File dir = new File(base, "formato");
        dir.mkdirs();

        // Validar codificación de SKU: 1 char, 32 chars, relleno con 0x00 y prefijos
        byte[] sku1 = new byte[32];
        byte[] skuPref = new byte[32];
        byte[] skuExt = new byte[32];
        byte[] sku32 = new byte[32];
        ArchivoIndice.codificarSku("A", sku1, 0);
        ArchivoIndice.codificarSku("SKU-1", skuPref, 0);
        ArchivoIndice.codificarSku("SKU-10", skuExt, 0);
        ArchivoIndice.codificarSku("ABCDEFGHIJKLMNOPQRSTUVWXYZ012345", sku32, 0);

        afirmar(sku1[0] == 'A' && sku1[1] == 0 && sku1[31] == 0, "Relleno 0x00 en SKU de 1 char");
        afirmar(skuPref[5] == 0, "Relleno debe ser 0x00, no '0'");
        afirmar(ArchivoIndice.compararBytesSinSigno(skuPref, 0, skuExt, 0, 32) < 0,
                "SKU prefijo debe ordenarse antes que su extensión");
        afirmar(sku32[31] == '5', "SKU de 32 chars completo");

        // Rechazar SKUs inválidos
        String[] skusInvalidos = { "", "a-1", "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456" };
        for (int i = 0; i < skusInvalidos.length; i++) {
            boolean fallo = false;
            try {
                ArchivoIndice.codificarSku(skusInvalidos[i], sku1, 0);
            } catch (IllegalArgumentException e) {
                fallo = true;
            }
            afirmar(fallo, "SKU inválido debía fallar: " + skusInvalidos[i]);
        }

        // Validar cabecera de 32 bytes y tamaños de entrada 16, 24, 48
        int[] tipos = { ArchivoIndice.TIPO_ID, ArchivoIndice.TIPO_FECHA, ArchivoIndice.TIPO_SKU };
        int[] tamanios = { 16, 24, 48 };
        for (int i = 0; i < tipos.length; i++) {
            File f = new File(dir, "cab-" + tipos[i] + ".idx");
            try (RandomAccessFile raf = new RandomAccessFile(f, "rw")) {
                ArchivoIndice.escribirCabecera(raf, tipos[i], 3L, 0L);
            }
            afirmar(f.length() == 32L, "Cabecera debe medir exactamente 32 bytes");
            try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
                ArchivoIndice.Cabecera cab = ArchivoIndice.leerYValidarCabecera(raf, tipos[i]);
                afirmar(cab.version == 1 && cab.bytesPorEntrada == tamanios[i]
                        && cab.generacionDat == 3L && cab.cantidadEntradas == 0L,
                        "Metadatos de cabecera incorrectos");
            }
        }
    }

    private static void probarIndiceVacioYUnaEntrada(File base) throws Exception {
        File dir = new File(base, "vacio-uno");
        dir.mkdirs();

        // Caso 0 registros
        File datVacio = new File(dir, "vacio.dat");
        escribirCabeceraDatFixture(datVacio, 1L);
        File[] idxsVacio = indexarCompletoSerial(datVacio, 1L, dir, "vacio");
        afirmar(idxsVacio[0].length() == 32L, "IDX ID vacío = 32 bytes");
        afirmar(idxsVacio[1].length() == 32L, "IDX FECHA vacío = 32 bytes");
        afirmar(idxsVacio[2].length() == 32L, "IDX SKU vacío = 32 bytes");

        // Caso 1 registro
        File datUno = new File(dir, "uno.dat");
        escribirCabeceraDatFixture(datUno, 2L);
        long offUnico = agregarRegistroDatFixture(datUno,
                new RegistroVenta(99L, 1_700_000_000_000L, 1, 500L, "Z", "Cliente-1",
                        FormatoArchivo.ESTADO_ACTIVO));
        File[] idxsUno = indexarCompletoSerial(datUno, 2L, dir, "uno");
        afirmar(idxsUno[0].length() == 32L + 16L, "IDX ID 1 entrada = 48 bytes");
        afirmar(idxsUno[1].length() == 32L + 24L, "IDX FECHA 1 entrada = 56 bytes");
        afirmar(idxsUno[2].length() == 32L + 48L, "IDX SKU 1 entrada = 80 bytes");
        afirmar(leerOffsetPorIdDirecto(idxsUno[0], 99L) == offUnico,
                "Offset conservado para 1 entrada");
    }

    private static void probarDesordenadosRepetidosYTombstones(File base) throws Exception {
        File dir = new File(base, "desordenados");
        dir.mkdirs();
        File dat = new File(dir, "ventas.dat");
        escribirCabeceraDatFixture(dat, 1L);

        // Registros con longitudes variables, fechas/SKUs repetidos, prefijos SKU y 2 tombstones
        long off1 = agregarRegistroDatFixture(dat, new RegistroVenta(
                50L, 2000L, 1, 100L, "SKU-10", "Cliente corto", FormatoArchivo.ESTADO_ACTIVO));
        agregarRegistroDatFixture(dat, new RegistroVenta(
                40L, 1000L, 2, 200L, "SKU-1", "Cliente eliminado", FormatoArchivo.ESTADO_ELIMINADO));
        long off3 = agregarRegistroDatFixture(dat, new RegistroVenta(
                10L, 2000L, 3, 300L, "SKU-1", "Cliente mediano con UTF-8 áéíóú", FormatoArchivo.ESTADO_ACTIVO));
        long off4 = agregarRegistroDatFixture(dat, new RegistroVenta(
                30L, 1000L, 4, 400L, "SKU-1", "Otro cliente", FormatoArchivo.ESTADO_ACTIVO));
        long off5 = agregarRegistroDatFixture(dat, new RegistroVenta(
                20L, 1000L, 5, 500L, "A", "Cliente con SKU mínimo", FormatoArchivo.ESTADO_ACTIVO));
        agregarRegistroDatFixture(dat, new RegistroVenta(
                60L, 3000L, 1, 600L, "SKU-10", "Eliminado 2", FormatoArchivo.ESTADO_ELIMINADO));

        File[] idxs = indexarCompletoSerial(dat, 1L, dir, "des");
        // Solo 4 activos deben estar en los índices
        afirmar(idxs[0].length() == 32L + 4L * 16L, "4 entradas activas en IDX ID");
        afirmar(idxs[1].length() == 32L + 4L * 24L, "4 entradas activas en IDX FECHA");
        afirmar(idxs[2].length() == 32L + 4L * 48L, "4 entradas activas en IDX SKU");

        // Verificar conservación de offsets reales
        afirmar(leerOffsetPorIdDirecto(idxs[0], 10L) == off3, "Offset ID 10");
        afirmar(leerOffsetPorIdDirecto(idxs[0], 20L) == off5, "Offset ID 20");
        afirmar(leerOffsetPorIdDirecto(idxs[0], 30L) == off4, "Offset ID 30");
        afirmar(leerOffsetPorIdDirecto(idxs[0], 50L) == off1, "Offset ID 50");
        afirmar(leerOffsetPorIdDirecto(idxs[0], 40L) == -1L, "Tombstone 40 excluido");
        afirmar(leerOffsetPorIdDirecto(idxs[0], 60L) == -1L, "Tombstone 60 excluido");

        // Verificar orden exacto en SKU: "A"(20), "SKU-1"(10), "SKU-1"(30), "SKU-10"(50)
        long[] idsEsperadosSku = { 20L, 10L, 30L, 50L };
        try (RandomAccessFile raf = new RandomAccessFile(idxs[2], "r")) {
            ArchivoIndice.Cabecera cab = ArchivoIndice.leerYValidarCabecera(raf, ArchivoIndice.TIPO_SKU);
            byte[] ent = new byte[48];
            for (int i = 0; i < 4; i++) {
                ArchivoIndice.leerEntrada(raf, cab, i, ent);
                long idLeido = ArchivoIndice.leerLong(ent, 32);
                afirmar(idLeido == idsEsperadosSku[i],
                        "Orden SKU incorrecto en pos " + i + ": " + idLeido);
            }
        }
    }

    private static void probarIdsDuplicados(File base) throws Exception {
        File dir = new File(base, "duplicados");
        dir.mkdirs();

        // 1) Duplicado dentro del mismo segmento
        File datDup1 = new File(dir, "dup-seg.dat");
        escribirCabeceraDatFixture(datDup1, 1L);
        agregarRegistroDatFixture(datDup1, new RegistroVenta(
                100L, 1000L, 1, 100L, "SKU-A", "C1", FormatoArchivo.ESTADO_ACTIVO));
        agregarRegistroDatFixture(datDup1, new RegistroVenta(
                100L, 2000L, 1, 200L, "SKU-B", "C2", FormatoArchivo.ESTADO_ACTIVO));

        boolean falloDup1 = false;
        try {
            indexarCompletoSerial(datDup1, 1L, dir, "dup1");
        } catch (IOException e) {
            falloDup1 = true;
        }
        afirmar(falloDup1, "ID duplicado dentro de segmento debe fallar");

        // 2) Duplicado entre segmentos diferentes
        File datDup2 = new File(dir, "dup-entre-seg.dat");
        escribirCabeceraDatFixture(datDup2, 1L);
        agregarRegistroDatFixture(datDup2, new RegistroVenta(
                5L, 1000L, 1, 100L, "SKU-A", "C1", FormatoArchivo.ESTADO_ACTIVO));
        long corte = datDup2.length();
        agregarRegistroDatFixture(datDup2, new RegistroVenta(
                5L, 2000L, 1, 200L, "SKU-B", "C2", FormatoArchivo.ESTADO_ACTIVO));

        File seg0Id = new File(dir, "s0-id.tmp");
        File seg0Fe = new File(dir, "s0-fe.tmp");
        File seg0Sk = new File(dir, "s0-sk.tmp");
        File seg1Id = new File(dir, "s1-id.tmp");
        File seg1Fe = new File(dir, "s1-fe.tmp");
        File seg1Sk = new File(dir, "s1-sk.tmp");

        Indexador.indexarSegmento(datDup2, 64L, corte, LECTOR_FIXTURE, dir, "s0",
                seg0Id, seg0Fe, seg0Sk);
        Indexador.indexarSegmento(datDup2, corte, datDup2.length(), LECTOR_FIXTURE, dir, "s1",
                seg1Id, seg1Fe, seg1Sk);

        File salidaFinal = new File(dir, "final-dup.idx");
        boolean falloDup2 = false;
        try {
            Indexador.fusionarSegmentos(ArchivoIndice.TIPO_ID,
                    new File[] { seg0Id, seg1Id }, 1L, salidaFinal, dir, "fdup");
        } catch (IOException e) {
            falloDup2 = true;
        }
        afirmar(falloDup2, "ID duplicado entre segmentos debe fallar");
        afirmar(!salidaFinal.exists(), "No debe quedar archivo final parcial tras fallo por duplicado");
    }

    private static void probarArchivosCorruptosYLimites(File base) throws Exception {
        File dir = new File(base, "corruptos");
        dir.mkdirs();

        // Archivo truncado (< 32 bytes)
        File truncado = new File(dir, "trunc.idx");
        try (RandomAccessFile raf = new RandomAccessFile(truncado, "rw")) {
            raf.write(new byte[10]);
        }
        afirmarFallaValidacion(ArchivoIndice.TIPO_ID, truncado, 1L, "truncado");

        // Archivo con magia equivocada (leer IDX_ID como IDX_SKU)
        File malTipo = new File(dir, "mal-tipo.idx");
        try (RandomAccessFile raf = new RandomAccessFile(malTipo, "rw")) {
            ArchivoIndice.escribirCabecera(raf, ArchivoIndice.TIPO_ID, 1L, 0L);
        }
        afirmarFallaValidacion(ArchivoIndice.TIPO_SKU, malTipo, 1L, "magia equivocada");

        // Generación incompatible
        afirmarFallaValidacion(ArchivoIndice.TIPO_ID, malTipo, 9L, "generación incompatible");

        // Archivo con bytes extra (longitud inconsistente)
        try (RandomAccessFile raf = new RandomAccessFile(malTipo, "rw")) {
            raf.seek(32L);
            raf.writeByte(0x7F);
        }
        afirmarFallaValidacion(ArchivoIndice.TIPO_ID, malTipo, 1L, "bytes extra");

        // Desbordamiento aritmético y posición negativa
        boolean falloOverflow = false;
        try {
            ArchivoIndice.offsetDePosicion(Long.MAX_VALUE / 8L, 16);
        } catch (IOException e) {
            falloOverflow = true;
        }
        afirmar(falloOverflow, "Desbordamiento aritmético debe fallar");

        boolean falloNeg = false;
        try {
            ArchivoIndice.offsetDePosicion(-1L, 16);
        } catch (IOException e) {
            falloNeg = true;
        }
        afirmar(falloNeg, "Posición negativa debe fallar");
    }

    private static void afirmarFallaValidacion(int tipo, File idx, long gen, String caso) {
        boolean fallo = false;
        try {
            Indexador.validarIndice(tipo, idx, gen);
        } catch (IOException e) {
            fallo = true;
        }
        afirmar(fallo, "Se esperaba IOException en caso: " + caso);
    }

    private static void probarCienMilEntradasEnDisco(File base) throws Exception {
        File dir = new File(base, "cienmil");
        dir.mkdirs();
        File dat = new File(dir, "ventas-100k.dat");
        int n = 100_000;
        generarDatEnDisco(dat, 1L, n, 2026L, 0);

        long t0 = System.nanoTime();
        File[] idxs = indexarCompletoSerial(dat, 1L, dir, "100k");
        long t1 = System.nanoTime();

        long tamId = idxs[0].length();
        long tamFecha = idxs[1].length();
        long tamSku = idxs[2].length();
        long total = tamId + tamFecha + tamSku;

        afirmar(tamId == 1_600_032L, "ID 100k esperado 1600032, real=" + tamId);
        afirmar(tamFecha == 2_400_032L, "FECHA 100k esperado 2400032, real=" + tamFecha);
        afirmar(tamSku == 4_800_032L, "SKU 100k esperado 4800032, real=" + tamSku);
        afirmar(total == 8_800_096L, "TOTAL 100k esperado 8800096, real=" + total);

        double ms = (t1 - t0) / 1_000_000.0;
        System.out.printf("100 000 entradas indexadas en disco (1 hilo): %.1f ms | "
                + "ID=%d B, FECHA=%d B, SKU=%d B, TOTAL=%d B%n",
                ms, tamId, tamFecha, tamSku, total);
    }

    private static void probarParalelismoHilos(File base) throws Exception {
        File dir = new File(base, "paralelo");
        dir.mkdirs();
        File dat = new File(dir, "ventas-par.dat");
        int n = 20_000;
        generarDatEnDisco(dat, 4L, n, 777L, 5); // 20% tombstones (1 de cada 5)
        verificarCabeceraDatFixture(dat, 20_000L, 16_000L, 4_000L);

        int[] configuraciones = { 1, 2, 4, 8 };
        File[] referencia = null;

        for (int h : configuraciones) {
            File sub = new File(dir, "h" + h);
            sub.mkdirs();
            long[] limites = calcularLimitesSegmentos(dat, h);
            long t0 = System.nanoTime();
            File[] resultado = indexarConHilosExplicitos(dat, limites, 4L, sub);
            long t1 = System.nanoTime();

            if (referencia == null) {
                referencia = resultado;
                afirmar(resultado[0].length() == 32L + 16_000L * 16L, "16 000 activos en IDX ID");
            } else {
                afirmar(archivosIgualesEnDisco(referencia[0], resultado[0]),
                        "IDX ID difiere con " + h + " hilos");
                afirmar(archivosIgualesEnDisco(referencia[1], resultado[1]),
                        "IDX FECHA difiere con " + h + " hilos");
                afirmar(archivosIgualesEnDisco(referencia[2], resultado[2]),
                        "IDX SKU difiere con " + h + " hilos");
            }
            System.out.printf("Paralelismo %d hilo(s) (20k regs, 16k activos): %.1f ms -> equivalente OK%n",
                    h, (t1 - t0) / 1_000_000.0);
        }
    }

    private static void probarInterrupcionYPropagacionError(File base) throws Exception {
        File dir = new File(base, "interrupcion");
        dir.mkdirs();
        File dat = new File(dir, "ventas-int.dat");
        generarDatEnDisco(dat, 1L, 5_000, 123L, 0);

        final Throwable[] errorCapturado = new Throwable[1];
        Thread hilo = new Thread(new Runnable() {
            @Override
            public void run() {
                Thread.currentThread().interrupt();
                try {
                    Indexador.indexarSegmento(dat, 64L, dat.length(), LECTOR_FIXTURE, dir, "int",
                            new File(dir, "i-id.tmp"), new File(dir, "i-fe.tmp"), new File(dir, "i-sk.tmp"));
                } catch (Throwable t) {
                    errorCapturado[0] = t;
                }
            }
        });
        hilo.start();
        hilo.join();
        afirmar(errorCapturado[0] instanceof InterruptedException,
                "Se esperaba InterruptedException ante interrupción");
    }

    private static void probarReintentoFallidoYLimpiezaRonda(File base) throws Exception {
        File dir = new File(base, "limpieza");
        dir.mkdirs();

        // P1-02: reintento fallido tras ejecución exitosa con las mismas rutas de salida
        File datOk = new File(dir, "ok.dat");
        escribirCabeceraDatFixture(datOk, 1L);
        agregarRegistroDatFixture(datOk, new RegistroVenta(
                1L, 1000L, 1, 100L, "SKU-1", "C1", FormatoArchivo.ESTADO_ACTIVO));
        verificarCabeceraDatFixture(datOk, 1L, 1L, 0L);

        File segId = new File(dir, "seg-reintento-id.tmp");
        File segFe = new File(dir, "seg-reintento-fe.tmp");
        File segSk = new File(dir, "seg-reintento-sk.tmp");
        Indexador.indexarSegmento(datOk, 64L, datOk.length(), LECTOR_FIXTURE, dir, "ok",
                segId, segFe, segSk);
        afirmar(segId.exists() && segFe.exists() && segSk.exists(),
                "Salidas iniciales deben existir tras ejecución exitosa");

        // Reintento con mismas rutas sobre DAT con ID duplicado -> debe borrar las 3 salidas obsoletas
        File datMal = new File(dir, "mal.dat");
        escribirCabeceraDatFixture(datMal, 1L);
        agregarRegistroDatFixture(datMal, new RegistroVenta(
                9L, 1000L, 1, 100L, "SKU-1", "C1", FormatoArchivo.ESTADO_ACTIVO));
        agregarRegistroDatFixture(datMal, new RegistroVenta(
                9L, 2000L, 1, 200L, "SKU-2", "C2", FormatoArchivo.ESTADO_ACTIVO));
        boolean falloReintento = false;
        try {
            Indexador.indexarSegmento(datMal, 64L, datMal.length(), LECTOR_FIXTURE, dir, "mal",
                    segId, segFe, segSk);
        } catch (IOException e) {
            falloReintento = true;
        }
        afirmar(falloReintento, "Reintento con ID duplicado debe fallar");
        afirmar(!segId.exists() && !segFe.exists() && !segSk.exists(),
                "P1-02: las tres salidas obsoletas deben eliminarse ante fallo");

        // P2-03 (a): no sobrescribir ni borrar archivo final preexistente
        File preexistente = new File(dir, "publicado-previo.idx");
        try (RandomAccessFile raf = new RandomAccessFile(preexistente, "rw")) {
            raf.writeBytes("INTACTO");
        }
        boolean falloPre = false;
        try {
            Indexador.fusionarSegmentos(ArchivoIndice.TIPO_ID, new File[0], 1L,
                    preexistente, dir, "pre");
        } catch (IOException e) {
            falloPre = true;
        }
        afirmar(falloPre && preexistente.exists() && preexistente.length() == 7L,
                "P2-03: no debe eliminar ni alterar una salida preexistente");

        // P2-03 (b): fallo a mitad de ronda debe eliminar temporales creados en esa misma ronda
        File dirRonda = new File(dir, "ronda-fallo");
        dirRonda.mkdirs();
        File[] segs = new File[4];
        long[] idsPorSeg = { 1L, 2L, 3L, 3L }; // (0,1) fusiona OK en tmp; (2,3) falla por duplicado
        for (int i = 0; i < 4; i++) {
            File d = new File(dir, "ds-" + i + ".dat");
            escribirCabeceraDatFixture(d, 1L);
            agregarRegistroDatFixture(d, new RegistroVenta(
                    idsPorSeg[i], 1000L + i, 1, 100L, "SKU-R", "C", FormatoArchivo.ESTADO_ACTIVO));
            segs[i] = new File(dir, "rs-" + i + "-id.tmp");
            Indexador.indexarSegmento(d, 64L, d.length(), LECTOR_FIXTURE, dir, "rs" + i,
                    segs[i], new File(dir, "rs-" + i + "-fe.tmp"),
                    new File(dir, "rs-" + i + "-sk.tmp"));
        }
        File salidaNueva = new File(dir, "salida-fallo-ronda.idx");
        boolean falloRonda = false;
        try {
            Indexador.fusionarSegmentos(ArchivoIndice.TIPO_ID, segs, 1L,
                    salidaNueva, dirRonda, "rf");
        } catch (IOException e) {
            falloRonda = true;
        }
        File[] restantes = dirRonda.listFiles();
        afirmar(falloRonda && !salidaNueva.exists()
                && (restantes == null || restantes.length == 0),
                "P2-03: temporales de ronda fallida deben eliminarse");
    }

    static void verificarCabeceraDatFixture(File dat, long espTotal, long espActivos,
            long espEliminados) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(dat, "r")) {
            raf.seek(24L);
            long total = raf.readLong();
            long activos = raf.readLong();
            long eliminados = raf.readLong();
            afirmar(total == espTotal && activos == espActivos && eliminados == espEliminados
                    && total == activos + eliminados,
                    "Contadores DAT inválidos: total=" + total + ", activos=" + activos
                            + ", eliminados=" + eliminados);
        }
    }

    // === Helpers compartidos con PruebaBusquedas (solo en pruebas) ===

    static final Indexador.LectorDat LECTOR_FIXTURE = new Indexador.LectorDat() {
        @Override
        public RegistroLeido leerEn(RandomAccessFile rafDat, long offset) throws IOException {
            rafDat.seek(offset);
            int recordBytes = rafDat.readInt();
            byte estado = rafDat.readByte();
            long id = rafDat.readLong();
            long fecha = rafDat.readLong();
            int cantidad = rafDat.readInt();
            long totalCentavos = rafDat.readLong();
            int lSku = rafDat.readUnsignedByte();
            byte[] bSku = new byte[lSku];
            rafDat.readFully(bSku);
            int lCli = rafDat.readUnsignedShort();
            byte[] bCli = new byte[lCli];
            rafDat.readFully(bCli);
            RegistroVenta venta = new RegistroVenta(id, fecha, cantidad, totalCentavos,
                    new String(bSku, StandardCharsets.US_ASCII),
                    new String(bCli, StandardCharsets.UTF_8), estado);
            return new RegistroLeido(venta, offset, recordBytes);
        }
    };

    static void escribirCabeceraDatFixture(File dat, long generacion) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(dat, "rw")) {
            raf.setLength(0L);
            raf.writeBytes("LSDFDAT1");
            raf.writeInt(FormatoArchivo.VERSION);
            raf.writeInt(FormatoArchivo.CABECERA_DAT_BYTES);
            raf.writeLong(generacion);
            raf.writeLong(0L);
            raf.writeLong(0L);
            raf.writeLong(0L);
            raf.write(new byte[16]);
        }
    }

    static long agregarRegistroDatFixture(File dat, RegistroVenta reg) throws IOException {
        byte[] bSku = reg.getSku().getBytes(StandardCharsets.US_ASCII);
        byte[] bCli = reg.getCliente().getBytes(StandardCharsets.UTF_8);
        int recordBytes = FormatoArchivo.REGISTRO_DAT_BYTES_BASE + bSku.length + bCli.length;
        try (RandomAccessFile raf = new RandomAccessFile(dat, "rw")) {
            long offset = raf.length();
            raf.seek(offset);
            raf.writeInt(recordBytes);
            raf.writeByte(reg.getEstado());
            raf.writeLong(reg.getVentaLineaId());
            raf.writeLong(reg.getFechaEpochMillis());
            raf.writeInt(reg.getCantidad());
            raf.writeLong(reg.getTotalCentavos());
            raf.writeByte(bSku.length);
            raf.write(bSku);
            raf.writeShort(bCli.length);
            raf.write(bCli);

            // Actualizar contadores de cabecera (total, activos, eliminados)
            raf.seek(24L);
            long total = raf.readLong() + 1L;
            long activos = raf.readLong();
            long eliminados = raf.readLong();
            if (reg.getEstado() == FormatoArchivo.ESTADO_ACTIVO) {
                activos++;
            } else {
                eliminados++;
            }
            raf.seek(24L);
            raf.writeLong(total);
            raf.writeLong(activos);
            raf.writeLong(eliminados);
            return offset;
        }
    }

    static void marcarTombstoneFixture(File dat, long offset) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(dat, "rw")) {
            raf.seek(offset + 4L);
            byte estadoActual = raf.readByte();
            if (estadoActual == FormatoArchivo.ESTADO_ACTIVO) {
                raf.seek(offset + 4L);
                raf.writeByte(FormatoArchivo.ESTADO_ELIMINADO);
                raf.seek(32L);
                long activos = raf.readLong() - 1L;
                long eliminados = raf.readLong() + 1L;
                raf.seek(32L);
                raf.writeLong(activos);
                raf.writeLong(eliminados);
                raf.getFD().sync();
            }
        }
    }

    /** Genera N registros directamente en disco (sin cargar arreglo de N en RAM). */
    static void generarDatEnDisco(File dat, long generacion, int n, long semilla,
            int cadaCuantosEliminar) throws IOException {
        escribirCabeceraDatFixture(dat, generacion);
        Random rnd = new Random(semilla);
        // Permutación afín coprima para generar IDs 1..N desordenados sin arreglos en RAM
        long paso = 104_729L;
        while (mcd(paso, n) != 1L) {
            paso++;
        }
        long activos = 0;
        long eliminados = 0;
        try (RandomAccessFile raf = new RandomAccessFile(dat, "rw")) {
            raf.seek(FormatoArchivo.CABECERA_DAT_BYTES);
            for (int i = 0; i < n; i++) {
                long id = ((i * paso + 17L) % n) + 1L;
                long fecha = 1_700_000_000_000L + (rnd.nextInt(500) * 86_400_000L);
                String sku = "SKU-" + rnd.nextInt(2_000);
                String cliente = "CLI-" + (i % 97) + "-DATA-" + (i % 13);
                byte estado = (cadaCuantosEliminar > 0 && (i % cadaCuantosEliminar == 0))
                        ? FormatoArchivo.ESTADO_ELIMINADO
                        : FormatoArchivo.ESTADO_ACTIVO;
                if (estado == FormatoArchivo.ESTADO_ACTIVO) {
                    activos++;
                } else {
                    eliminados++;
                }

                byte[] bSku = sku.getBytes(StandardCharsets.US_ASCII);
                byte[] bCli = cliente.getBytes(StandardCharsets.UTF_8);
                int recordBytes = FormatoArchivo.REGISTRO_DAT_BYTES_BASE + bSku.length + bCli.length;

                raf.writeInt(recordBytes);
                raf.writeByte(estado);
                raf.writeLong(id);
                raf.writeLong(fecha);
                raf.writeInt(1 + (i % 9));
                raf.writeLong(100L + (i % 5000));
                raf.writeByte(bSku.length);
                raf.write(bSku);
                raf.writeShort(bCli.length);
                raf.write(bCli);
            }
            raf.seek(24L);
            raf.writeLong(n);
            raf.writeLong(activos);
            raf.writeLong(eliminados);
        }
    }

    static File[] indexarCompletoSerial(File dat, long generacion, File dir, String prefijo)
            throws IOException, InterruptedException {
        long[] limites = { FormatoArchivo.CABECERA_DAT_BYTES, dat.length() };
        return indexarConHilosExplicitos(dat, limites, generacion, new File(dir, prefijo));
    }

    static long[] calcularLimitesSegmentos(File dat, int partes) throws IOException {
        long longitud = dat.length();
        long datos = longitud - FormatoArchivo.CABECERA_DAT_BYTES;
        long[] limites = new long[partes + 1];
        limites[0] = FormatoArchivo.CABECERA_DAT_BYTES;
        limites[partes] = longitud;

        try (RandomAccessFile raf = new RandomAccessFile(dat, "r")) {
            long offset = FormatoArchivo.CABECERA_DAT_BYTES;
            int actual = 1;
            while (actual < partes) {
                long objetivo = FormatoArchivo.CABECERA_DAT_BYTES + (datos * actual) / partes;
                while (offset < objetivo && offset < longitud) {
                    raf.seek(offset);
                    int recBytes = raf.readInt();
                    offset += recBytes;
                }
                limites[actual] = offset;
                actual++;
            }
        }
        return limites;
    }

    /** Ejecuta el mismo algoritmo con H hilos Thread explícitos y join(). */
    static File[] indexarConHilosExplicitos(File dat, long[] limites, long generacion, File dir)
            throws IOException, InterruptedException {
        dir.mkdirs();
        int segmentos = limites.length - 1;
        File[] segIds = new File[segmentos];
        File[] segFechas = new File[segmentos];
        File[] segSkus = new File[segmentos];
        Thread[] hilos = new Thread[segmentos];
        final Throwable[] errores = new Throwable[segmentos];

        for (int s = 0; s < segmentos; s++) {
            final int idx = s;
            segIds[s] = new File(dir, "seg-" + s + "-id.tmp");
            segFechas[s] = new File(dir, "seg-" + s + "-fecha.tmp");
            segSkus[s] = new File(dir, "seg-" + s + "-sku.tmp");
            hilos[s] = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Indexador.indexarSegmento(dat, limites[idx], limites[idx + 1],
                                LECTOR_FIXTURE, dir, "seg-" + idx,
                                segIds[idx], segFechas[idx], segSkus[idx]);
                    } catch (Throwable t) {
                        errores[idx] = t;
                    }
                }
            }, "worker-idx-" + s);
            hilos[s].start();
        }

        for (int s = 0; s < segmentos; s++) {
            hilos[s].join();
        }
        for (int s = 0; s < segmentos; s++) {
            if (errores[s] != null) {
                if (errores[s] instanceof IOException) {
                    throw (IOException) errores[s];
                }
                if (errores[s] instanceof InterruptedException) {
                    throw (InterruptedException) errores[s];
                }
                throw new RuntimeException("Error en trabajador " + s, errores[s]);
            }
        }

        File outId = new File(dir, "ventas-id.idx");
        File outFecha = new File(dir, "ventas-fecha.idx");
        File outSku = new File(dir, "ventas-sku.idx");

        try {
            Indexador.fusionarSegmentos(ArchivoIndice.TIPO_ID, segIds, generacion, outId, dir, "mid");
            Indexador.fusionarSegmentos(ArchivoIndice.TIPO_FECHA, segFechas, generacion, outFecha, dir, "mfe");
            Indexador.fusionarSegmentos(ArchivoIndice.TIPO_SKU, segSkus, generacion, outSku, dir, "msk");
        } finally {
            for (int s = 0; s < segmentos; s++) {
                segIds[s].delete();
                segFechas[s].delete();
                segSkus[s].delete();
            }
        }
        return new File[] { outId, outFecha, outSku };
    }

    static boolean archivosIgualesEnDisco(File a, File b) throws IOException {
        if (a.length() != b.length()) {
            return false;
        }
        byte[] bufA = new byte[16 * 1024];
        byte[] bufB = new byte[16 * 1024];
        try (RandomAccessFile ra = new RandomAccessFile(a, "r");
             RandomAccessFile rb = new RandomAccessFile(b, "r")) {
            long rest = a.length();
            while (rest > 0) {
                int leer = (int) Math.min(rest, bufA.length);
                ra.readFully(bufA, 0, leer);
                rb.readFully(bufB, 0, leer);
                for (int i = 0; i < leer; i++) {
                    if (bufA[i] != bufB[i]) {
                        return false;
                    }
                }
                rest -= leer;
            }
            return true;
        }
    }

    static File crearDirTemporal(String prefijo) throws IOException {
        File dir = new File(System.getProperty("java.io.tmpdir"),
                prefijo + System.nanoTime());
        if (!dir.mkdirs()) {
            throw new IOException("No se pudo crear directorio temporal: " + dir);
        }
        return dir;
    }

    static void borrarRecursivo(File archivo) {
        if (archivo == null || !archivo.exists()) {
            return;
        }
        if (archivo.isDirectory()) {
            File[] hijos = archivo.listFiles();
            if (hijos != null) {
                for (int i = 0; i < hijos.length; i++) {
                    borrarRecursivo(hijos[i]);
                }
            }
        }
        archivo.delete();
    }

    static void afirmar(boolean condicion, String mensaje) {
        if (!condicion) {
            throw new AssertionError("Fallo de verificación: " + mensaje);
        }
    }

    private static long leerOffsetPorIdDirecto(File idxId, long idBuscado) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(idxId, "r")) {
            ArchivoIndice.Cabecera cab = ArchivoIndice.leerYValidarCabecera(raf, ArchivoIndice.TIPO_ID);
            byte[] ent = new byte[FormatoArchivo.ENTRADA_IDX_ID_BYTES];
            for (long i = 0; i < cab.cantidadEntradas; i++) {
                ArchivoIndice.leerEntrada(raf, cab, i, ent);
                if (ArchivoIndice.leerLong(ent, 0) == idBuscado) {
                    return ArchivoIndice.leerLong(ent, 8);
                }
            }
            return -1L;
        }
    }

    private static long mcd(long a, long b) {
        while (b != 0) {
            long t = a % b;
            a = b;
            b = t;
        }
        return a;
    }
}
