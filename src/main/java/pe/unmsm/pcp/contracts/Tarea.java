package pe.unmsm.pcp.contracts;

/** Descriptor de una tarea persistida en la cola. No contiene datos masivos. */
public class Tarea {
    private final long taskId;
    private final long parentJobId;
    private final byte tipo;
    private final byte estado;
    private final short partNumber;
    private final long startOffset;
    private final long endOffset;
    private final int attempt;
    private final long outputBytes;
    private final long outputRecords;
    private final int errorCode;

    public Tarea(long taskId, long parentJobId, byte tipo, byte estado,
            short partNumber, long startOffset, long endOffset, int attempt,
            long outputBytes, long outputRecords, int errorCode) {
        this.taskId = taskId;
        this.parentJobId = parentJobId;
        this.tipo = tipo;
        this.estado = estado;
        this.partNumber = partNumber;
        this.startOffset = startOffset;
        this.endOffset = endOffset;
        this.attempt = attempt;
        this.outputBytes = outputBytes;
        this.outputRecords = outputRecords;
        this.errorCode = errorCode;
    }

    public long getTaskId() { return taskId; }
    public long getParentJobId() { return parentJobId; }
    public byte getTipo() { return tipo; }
    public byte getEstado() { return estado; }
    public short getPartNumber() { return partNumber; }
    public long getStartOffset() { return startOffset; }
    public long getEndOffset() { return endOffset; }
    public int getAttempt() { return attempt; }
    public long getOutputBytes() { return outputBytes; }
    public long getOutputRecords() { return outputRecords; }
    public int getErrorCode() { return errorCode; }
}
