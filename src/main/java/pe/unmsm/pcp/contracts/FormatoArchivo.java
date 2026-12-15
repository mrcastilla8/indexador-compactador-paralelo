package pe.unmsm.pcp.contracts;

/** Constantes compartidas de los formatos especificados en la versión 1.0. */
public final class FormatoArchivo {
    public static final int VERSION = 1;

    public static final int CABECERA_DAT_BYTES = 64;
    public static final int REGISTRO_DAT_BYTES_BASE = 36;
    public static final int SKU_MIN_BYTES = 1;
    public static final int SKU_MAX_BYTES = 32;
    public static final int CLIENTE_MIN_BYTES = 1;
    public static final int CLIENTE_MAX_BYTES = 255;
    public static final int REGISTRO_DAT_MIN_BYTES = 38;
    public static final int REGISTRO_DAT_MAX_BYTES = 323;

    public static final int CABECERA_IDX_BYTES = 32;
    public static final int ENTRADA_IDX_ID_BYTES = 16;
    public static final int ENTRADA_IDX_FECHA_BYTES = 24;
    public static final int ENTRADA_IDX_SKU_BYTES = 48;

    public static final int CABECERA_COLA_BYTES = 32;
    public static final int ENTRADA_COLA_BYTES = 64;

    public static final byte ESTADO_ACTIVO = 0;
    public static final byte ESTADO_ELIMINADO = 1;
    public static final byte TIPO_TAREA_INDEX = 1;
    public static final byte TIPO_TAREA_PACK = 2;
    public static final byte ESTADO_TAREA_PENDIENTE = 0;
    public static final byte ESTADO_TAREA_EN_EJECUCION = 1;
    public static final byte ESTADO_TAREA_TERMINADA = 2;
    public static final byte ESTADO_TAREA_FALLIDA = 3;

    private FormatoArchivo() { }
}
