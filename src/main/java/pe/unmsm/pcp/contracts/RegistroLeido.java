package pe.unmsm.pcp.contracts;

/** Un registro leído junto a su posición y tamaño físico en el archivo. */
public class RegistroLeido {
    private final RegistroVenta registro;
    private final long offset;
    private final int recordBytes;

    public RegistroLeido(RegistroVenta registro, long offset, int recordBytes) {
        this.registro = registro;
        this.offset = offset;
        this.recordBytes = recordBytes;
    }

    public RegistroVenta getRegistro() { return registro; }
    public long getOffset() { return offset; }
    public int getRecordBytes() { return recordBytes; }
}
