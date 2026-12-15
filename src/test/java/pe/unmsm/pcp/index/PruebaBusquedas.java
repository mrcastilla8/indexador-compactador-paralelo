package pe.unmsm.pcp.index;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import pe.unmsm.pcp.contracts.FormatoArchivo;
import pe.unmsm.pcp.contracts.RegistroLeido;
import pe.unmsm.pcp.contracts.RegistroVenta;

/**
 * Pruebas autoejecutables del Issue #7 (búsqueda binaria por ID, SKU y fecha,
 * validación de tombstones, generación compatible y corrupción de archivos).
 */
public class PruebaBusquedas {

    public static void main(String[] args) throws Exception {
        File raizTemp = PruebaIndexacion.crearDirTemporal("pcp-test-i07-");
        try {
            probarBusquedaVacioYUnaEntrada(raizTemp);
            probarBusquedaIdSkuFechaYExtremos(raizTemp);
            probarExclusionTombstonesEnBusqueda(raizTemp);
            probarErroresIntegridadYGeneracion(raizTemp);
            probarBusquedasEnCienMilRegistros(raizTemp);
            System.out.println("PruebaBusquedas (Issue #7): OK");
        } finally {
            PruebaIndexacion.borrarRecursivo(raizTemp);
            if (raizTemp.exists()) {
                throw new AssertionError("Quedaron archivos bloqueados/sin cerrar en " + raizTemp);
            }
        }
    }

    private static void probarBusquedaVacioYUnaEntrada(File base) throws Exception {
        File dir = new File(base, "vacio-uno");
        dir.mkdirs();

        // Índice vacío
        File datVacio = new File(dir, "vacio.dat");
        PruebaIndexacion.escribirCabeceraDatFixture(datVacio, 1L);
        File[] idxsVacio = PruebaIndexacion.indexarCompletoSerial(datVacio, 1L, dir, "vacio");

        PruebaIndexacion.afirmar(
                Buscador.buscarPorId(idxsVacio[0], datVacio, 1L, 1L,
                        PruebaIndexacion.LECTOR_FIXTURE) == null,
                "ID en índice vacío debe ser null");
        long cSku = Buscador.buscarPorSku(idxsVacio[2], datVacio, 1L, "A",
                PruebaIndexacion.LECTOR_FIXTURE, contadorReceptor(new long[1]));
        long cFecha = Buscador.buscarPorFechaExacta(idxsVacio[1], datVacio, 1L, 1000L,
                PruebaIndexacion.LECTOR_FIXTURE, contadorReceptor(new long[1]));
        PruebaIndexacion.afirmar(cSku == 0L && cFecha == 0L, "SKU y fecha en vacío = 0");

        // Índice de 1 entrada
        File datUno = new File(dir, "uno.dat");
        PruebaIndexacion.escribirCabeceraDatFixture(datUno, 2L);
        PruebaIndexacion.agregarRegistroDatFixture(datUno, new RegistroVenta(
                42L, 5000L, 3, 999L, "X", "Unico", FormatoArchivo.ESTADO_ACTIVO));
        File[] idxsUno = PruebaIndexacion.indexarCompletoSerial(datUno, 2L, dir, "uno");

        RegistroLeido r = Buscador.buscarPorId(idxsUno[0], datUno, 2L, 42L,
                PruebaIndexacion.LECTOR_FIXTURE);
        PruebaIndexacion.afirmar(r != null && r.getRegistro().getVentaLineaId() == 42L,
                "Debe encontrar única entrada");
        PruebaIndexacion.afirmar(Buscador.buscarPorId(idxsUno[0], datUno, 2L, 41L,
                PruebaIndexacion.LECTOR_FIXTURE) == null, "ID menor inexistente");
        PruebaIndexacion.afirmar(Buscador.buscarPorId(idxsUno[0], datUno, 2L, 43L,
                PruebaIndexacion.LECTOR_FIXTURE) == null, "ID mayor inexistente");
    }

    private static void probarBusquedaIdSkuFechaYExtremos(File base) throws Exception {
        File dir = new File(base, "completo");
        dir.mkdirs();
        File dat = new File(dir, "ventas.dat");
        PruebaIndexacion.escribirCabeceraDatFixture(dat, 3L);

        String sku32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ012345";
        PruebaIndexacion.agregarRegistroDatFixture(dat, new RegistroVenta(
                10L, 1000L, 1, 100L, "A", "C1", FormatoArchivo.ESTADO_ACTIVO));
        PruebaIndexacion.agregarRegistroDatFixture(dat, new RegistroVenta(
                20L, 2000L, 2, 200L, "SKU-1", "C2", FormatoArchivo.ESTADO_ACTIVO));
        PruebaIndexacion.agregarRegistroDatFixture(dat, new RegistroVenta(
                30L, 2000L, 3, 300L, "SKU-1", "C3", FormatoArchivo.ESTADO_ACTIVO));
        PruebaIndexacion.agregarRegistroDatFixture(dat, new RegistroVenta(
                40L, 3000L, 4, 400L, "SKU-10", "C4", FormatoArchivo.ESTADO_ACTIVO));
        PruebaIndexacion.agregarRegistroDatFixture(dat, new RegistroVenta(
                50L, 4000L, 5, 500L, sku32, "C5", FormatoArchivo.ESTADO_ACTIVO));

        File[] idxs = PruebaIndexacion.indexarCompletoSerial(dat, 3L, dir, "idx");

        // ID: primera posición, última posición, intermedio e inexistente
        RegistroLeido primero = Buscador.buscarPorId(idxs[0], dat, 3L, 10L,
                PruebaIndexacion.LECTOR_FIXTURE);
        RegistroLeido ultimo = Buscador.buscarPorId(idxs[0], dat, 3L, 50L,
                PruebaIndexacion.LECTOR_FIXTURE);
        RegistroLeido medio = Buscador.buscarPorId(idxs[0], dat, 3L, 30L,
                PruebaIndexacion.LECTOR_FIXTURE);
        RegistroLeido noExiste = Buscador.buscarPorId(idxs[0], dat, 3L, 25L,
                PruebaIndexacion.LECTOR_FIXTURE);
        PruebaIndexacion.afirmar(primero != null && primero.getRegistro().getSku().equals("A"),
                "Primera posición ID");
        PruebaIndexacion.afirmar(ultimo != null && ultimo.getRegistro().getSku().equals(sku32),
                "Última posición ID");
        PruebaIndexacion.afirmar(medio != null && medio.getRegistro().getTotalCentavos() == 300L,
                "Posición media ID");
        PruebaIndexacion.afirmar(noExiste == null, "ID inexistente debe ser null");

        // SKU con múltiples coincidencias y verificación de prefijo ("SKU-1" no incluye "SKU-10")
        final long[] sumaIdsSku = new long[1];
        long cantSku1 = Buscador.buscarPorSku(idxs[2], dat, 3L, "SKU-1",
                PruebaIndexacion.LECTOR_FIXTURE, new Buscador.ReceptorResultado() {
                    @Override
                    public void aceptar(RegistroLeido reg) {
                        sumaIdsSku[0] += reg.getRegistro().getVentaLineaId();
                    }
                });
        PruebaIndexacion.afirmar(cantSku1 == 2L && sumaIdsSku[0] == 50L,
                "SKU-1 debe devolver IDs 20 y 30 (suma=50), real=" + cantSku1 + "/" + sumaIdsSku[0]);

        long cantSku10 = Buscador.buscarPorSku(idxs[2], dat, 3L, "SKU-10",
                PruebaIndexacion.LECTOR_FIXTURE, contadorReceptor(new long[1]));
        long cantSku32 = Buscador.buscarPorSku(idxs[2], dat, 3L, sku32,
                PruebaIndexacion.LECTOR_FIXTURE, contadorReceptor(new long[1]));
        long cantSkuNo = Buscador.buscarPorSku(idxs[2], dat, 3L, "SKU-999",
                PruebaIndexacion.LECTOR_FIXTURE, contadorReceptor(new long[1]));
        PruebaIndexacion.afirmar(cantSku10 == 1L && cantSku32 == 1L && cantSkuNo == 0L,
                "Coincidencias SKU-10, SKU-32 e inexistente");

        // Fecha exacta
        final long[] sumaIdsFecha = new long[1];
        long cantF2000 = Buscador.buscarPorFechaExacta(idxs[1], dat, 3L, 2000L,
                PruebaIndexacion.LECTOR_FIXTURE, new Buscador.ReceptorResultado() {
                    @Override
                    public void aceptar(RegistroLeido reg) {
                        sumaIdsFecha[0] += reg.getRegistro().getVentaLineaId();
                    }
                });
        PruebaIndexacion.afirmar(cantF2000 == 2L && sumaIdsFecha[0] == 50L,
                "Fecha exacta 2000 debe devolver IDs 20 y 30");

        // Intervalo inclusivo [2000, 4000] -> IDs 20, 30, 40, 50 (4 registros)
        final long[] conteoRango = new long[1];
        long cantRango = Buscador.buscarPorRangoFecha(idxs[1], dat, 3L, 2000L, 4000L,
                PruebaIndexacion.LECTOR_FIXTURE, contadorReceptor(conteoRango));
        PruebaIndexacion.afirmar(cantRango == 4L && conteoRango[0] == 4L,
                "Rango inclusivo [2000, 4000] debe devolver 4 registros");

        // Intervalo sin coincidencias
        long cantFuera = Buscador.buscarPorRangoFecha(idxs[1], dat, 3L, 5000L, 6000L,
                PruebaIndexacion.LECTOR_FIXTURE, contadorReceptor(new long[1]));
        PruebaIndexacion.afirmar(cantFuera == 0L, "Rango fuera de datos debe devolver 0");

        // Intervalo inválido (desde > hasta)
        boolean falloRango = false;
        try {
            Buscador.buscarPorRangoFecha(idxs[1], dat, 3L, 4000L, 2000L,
                    PruebaIndexacion.LECTOR_FIXTURE, contadorReceptor(new long[1]));
        } catch (IllegalArgumentException e) {
            falloRango = true;
        }
        PruebaIndexacion.afirmar(falloRango, "Intervalo fechaDesde > fechaHasta debe rechazarse");
    }

    private static void probarExclusionTombstonesEnBusqueda(File base) throws Exception {
        File dir = new File(base, "tombstones");
        dir.mkdirs();
        File dat = new File(dir, "ventas.dat");
        PruebaIndexacion.escribirCabeceraDatFixture(dat, 1L);

        long off1 = PruebaIndexacion.agregarRegistroDatFixture(dat, new RegistroVenta(
                101L, 7000L, 1, 100L, "SKU-T", "Activo 1", FormatoArchivo.ESTADO_ACTIVO));
        PruebaIndexacion.agregarRegistroDatFixture(dat, new RegistroVenta(
                102L, 7000L, 1, 200L, "SKU-T", "Activo 2", FormatoArchivo.ESTADO_ACTIVO));

        // Construir índices cuando ambos están activos
        File[] idxs = PruebaIndexacion.indexarCompletoSerial(dat, 1L, dir, "idx");

        // Eliminar lógicamente el registro 101 in situ en DAT SIN reconstruir índices
        PruebaIndexacion.marcarTombstoneFixture(dat, off1);
        PruebaIndexacion.verificarCabeceraDatFixture(dat, 2L, 1L, 1L);

        // Ninguna búsqueda debe devolver el registro 101 eliminado
        PruebaIndexacion.afirmar(Buscador.buscarPorId(idxs[0], dat, 1L, 101L,
                PruebaIndexacion.LECTOR_FIXTURE) == null, "buscarPorId no debe devolver tombstone");
        RegistroLeido vivo = Buscador.buscarPorId(idxs[0], dat, 1L, 102L,
                PruebaIndexacion.LECTOR_FIXTURE);
        PruebaIndexacion.afirmar(vivo != null && vivo.getRegistro().getVentaLineaId() == 102L,
                "buscarPorId debe devolver registro activo 102");

        final long[] idVistoSku = new long[1];
        long cSku = Buscador.buscarPorSku(idxs[2], dat, 1L, "SKU-T",
                PruebaIndexacion.LECTOR_FIXTURE, new Buscador.ReceptorResultado() {
                    @Override
                    public void aceptar(RegistroLeido reg) {
                        idVistoSku[0] = reg.getRegistro().getVentaLineaId();
                    }
                });
        PruebaIndexacion.afirmar(cSku == 1L && idVistoSku[0] == 102L,
                "buscarPorSku solo debe devolver registro activo 102");

        final long[] idVistoFecha = new long[1];
        long cFecha = Buscador.buscarPorFechaExacta(idxs[1], dat, 1L, 7000L,
                PruebaIndexacion.LECTOR_FIXTURE, new Buscador.ReceptorResultado() {
                    @Override
                    public void aceptar(RegistroLeido reg) {
                        idVistoFecha[0] = reg.getRegistro().getVentaLineaId();
                    }
                });
        PruebaIndexacion.afirmar(cFecha == 1L && idVistoFecha[0] == 102L,
                "buscarPorFechaExacta solo debe devolver registro activo 102");
    }

    private static void probarErroresIntegridadYGeneracion(File base) throws Exception {
        File dir = new File(base, "errores");
        dir.mkdirs();
        File dat = new File(dir, "ventas.dat");
        PruebaIndexacion.escribirCabeceraDatFixture(dat, 5L);
        PruebaIndexacion.agregarRegistroDatFixture(dat, new RegistroVenta(
                7L, 9000L, 1, 50L, "SKU-E", "C", FormatoArchivo.ESTADO_ACTIVO));
        File[] idxs = PruebaIndexacion.indexarCompletoSerial(dat, 5L, dir, "idx");

        // Generación incompatible (índice apunta a gen 5, se busca con gen 6)
        boolean falloGen = false;
        try {
            Buscador.buscarPorId(idxs[0], dat, 6L, 7L, PruebaIndexacion.LECTOR_FIXTURE);
        } catch (IOException e) {
            falloGen = true;
        }
        PruebaIndexacion.afirmar(falloGen, "Debe rechazar generación incompatible");

        // P1-01: IDX de generación 5 con archivo DAT real de generación 6 (distintas entre sí)
        File datOtraGen = new File(dir, "ventas-gen6.dat");
        PruebaIndexacion.escribirCabeceraDatFixture(datOtraGen, 6L);
        PruebaIndexacion.agregarRegistroDatFixture(datOtraGen, new RegistroVenta(
                7L, 9000L, 1, 50L, "SKU-E", "C", FormatoArchivo.ESTADO_ACTIVO));

        boolean falloDatGenId = false;
        try {
            Buscador.buscarPorId(idxs[0], datOtraGen, 5L, 7L, PruebaIndexacion.LECTOR_FIXTURE);
        } catch (IOException e) {
            falloDatGenId = true;
        }
        boolean falloDatGenSku = false;
        try {
            Buscador.buscarPorSku(idxs[2], datOtraGen, 5L, "SKU-E",
                    PruebaIndexacion.LECTOR_FIXTURE, contadorReceptor(new long[1]));
        } catch (IOException e) {
            falloDatGenSku = true;
        }
        boolean falloDatGenFecha = false;
        try {
            Buscador.buscarPorFechaExacta(idxs[1], datOtraGen, 5L, 9000L,
                    PruebaIndexacion.LECTOR_FIXTURE, contadorReceptor(new long[1]));
        } catch (IOException e) {
            falloDatGenFecha = true;
        }
        PruebaIndexacion.afirmar(falloDatGenId && falloDatGenSku && falloDatGenFecha,
                "P1-01: debe rechazar IDX gen 5 frente a DAT gen 6 en ID, SKU y fecha");

        // Corromper offset en IDX ID para apuntar fuera del DAT
        File idxCorrupto = new File(dir, "corrupto-id.idx");
        OrdenamientoExterno.copiarArchivo(idxs[0], idxCorrupto);
        try (RandomAccessFile raf = new RandomAccessFile(idxCorrupto, "rw")) {
            raf.seek(32L + 8L);
            raf.writeLong(999_999L);
        }
        boolean falloOff = false;
        try {
            Buscador.buscarPorId(idxCorrupto, dat, 5L, 7L, PruebaIndexacion.LECTOR_FIXTURE);
        } catch (IOException e) {
            falloOff = true;
        }
        PruebaIndexacion.afirmar(falloOff, "Debe rechazar offset fuera de rango físico del DAT");
    }

    private static void probarBusquedasEnCienMilRegistros(File base) throws Exception {
        File dir = new File(base, "cienmil-busq");
        dir.mkdirs();
        File dat = new File(dir, "ventas-100k.dat");
        int n = 100_000;
        PruebaIndexacion.generarDatEnDisco(dat, 1L, n, 2026L, 0);
        File[] idxs = PruebaIndexacion.indexarCompletoSerial(dat, 1L, dir, "idx");

        // Verificar primera clave (1), media (50000), última (100000) e inexistente (100001)
        long[] idsExistentes = { 1L, 50_000L, 100_000L };
        for (int i = 0; i < idsExistentes.length; i++) {
            RegistroLeido leido = Buscador.buscarPorId(idxs[0], dat, 1L, idsExistentes[i],
                    PruebaIndexacion.LECTOR_FIXTURE);
            PruebaIndexacion.afirmar(leido != null
                    && leido.getRegistro().getVentaLineaId() == idsExistentes[i],
                    "Búsqueda 100k falló para ID " + idsExistentes[i]);
        }
        PruebaIndexacion.afirmar(Buscador.buscarPorId(idxs[0], dat, 1L, 100_001L,
                PruebaIndexacion.LECTOR_FIXTURE) == null, "ID 100001 no debe existir");

        // Verificar búsqueda por SKU y rango de fecha sobre 100 000 registros
        long[] conteoSku = new long[1];
        long cSku = Buscador.buscarPorSku(idxs[2], dat, 1L, "SKU-42",
                PruebaIndexacion.LECTOR_FIXTURE, contadorReceptor(conteoSku));
        PruebaIndexacion.afirmar(cSku > 0 && cSku == conteoSku[0], "SKU-42 en 100k");

        long fechaInicio = 1_700_000_000_000L;
        long fechaFin = fechaInicio + (2L * 86_400_000L);
        long[] conteoFecha = new long[1];
        long cFecha = Buscador.buscarPorRangoFecha(idxs[1], dat, 1L, fechaInicio, fechaFin,
                PruebaIndexacion.LECTOR_FIXTURE, contadorReceptor(conteoFecha));
        PruebaIndexacion.afirmar(cFecha > 0 && cFecha == conteoFecha[0], "Rango fecha en 100k");

        System.out.printf("Búsquedas en 100 000 registros OK | SKU-42=%d coincidencias | "
                + "rango 3 días=%d coincidencias%n", cSku, cFecha);
    }

    private static Buscador.ReceptorResultado contadorReceptor(final long[] contador) {
        return new Buscador.ReceptorResultado() {
            @Override
            public void aceptar(RegistroLeido registro) {
                contador[0]++;
            }
        };
    }
}
