package pe.unmsm.pcp.contracts;

/** Representa una línea de venta en memoria como un solo registro. */
public class RegistroVenta {
    private final long ventaLineaId;
    private final long fechaEpochMillis;
    private final int cantidad;
    private final long totalCentavos;
    private final String sku;
    private final String cliente;
    private final byte estado;

    public RegistroVenta(long ventaLineaId, long fechaEpochMillis, int cantidad,
            long totalCentavos, String sku, String cliente, byte estado) {
        this.ventaLineaId = ventaLineaId;
        this.fechaEpochMillis = fechaEpochMillis;
        this.cantidad = cantidad;
        this.totalCentavos = totalCentavos;
        this.sku = sku;
        this.cliente = cliente;
        this.estado = estado;
    }

    public long getVentaLineaId() { return ventaLineaId; }
    public long getFechaEpochMillis() { return fechaEpochMillis; }
    public int getCantidad() { return cantidad; }
    public long getTotalCentavos() { return totalCentavos; }
    public String getSku() { return sku; }
    public String getCliente() { return cliente; }
    public byte getEstado() { return estado; }
}
