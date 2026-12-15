package pe.unmsm.pcp.contracts;

/** Prueba pequeña ejecutable sin dependencias externas. */
public class PruebaContratos {
    public static void main(String[] args) {
        RegistroVenta venta = new RegistroVenta(7L, 1_700_000_000_000L,
                2, 1599L, "SKU-7", "Cliente", FormatoArchivo.ESTADO_ACTIVO);
        RegistroLeido leido = new RegistroLeido(venta, 64L, 48);
        Tarea tarea = new Tarea(1L, 0L, FormatoArchivo.TIPO_TAREA_INDEX,
                FormatoArchivo.ESTADO_TAREA_PENDIENTE, (short) 0,
                64L, 109L, 0, 0L, 0L, 0);

        if (leido.getRegistro().getVentaLineaId() != 7L
                || leido.getOffset() != 64L
                || leido.getRecordBytes() != 48
                || venta.getTotalCentavos() != 1599L
                || tarea.getEndOffset() != 109L
                || FormatoArchivo.CABECERA_DAT_BYTES != 64
                || FormatoArchivo.ENTRADA_COLA_BYTES != 64) {
            throw new AssertionError("Falló la prueba de los contratos compartidos");
        }

        System.out.println("Prueba de contratos compartidos: OK");
    }
}
