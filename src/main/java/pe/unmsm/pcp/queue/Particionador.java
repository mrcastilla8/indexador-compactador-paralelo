package pe.unmsm.pcp.queue;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import pe.unmsm.pcp.contracts.FormatoArchivo;
import pe.unmsm.pcp.storage.CodecDat;

/**
 * Divide un {@code .dat} en segmentos {@code [inicio, fin)} alineados a registros reales.
 *
 * <p>Un único recorrido secuencial lee solo el campo {@code recordBytes} de cada registro
 * (búfer de 16 KiB) y corta en el primer límite de registro que alcanza
 * {@code 64 + k * bytesDatos / partes}. Además corta en cuanto los registros restantes
 * (según el total de la cabecera) son justo los necesarios para los segmentos que faltan,
 * de modo que siempre resultan {@code min(partes, registros)} segmentos aunque los
 * registros tengan tamaños muy distintos. No se guarda ninguna lista de offsets: solo los
 * límites resultantes.
 */
public final class Particionador {
    private static final int TAM_BUFFER = 16 * 1024;

    private Particionador() { }

    /**
     * @param partes   máximo de segmentos deseados (&ge; 1)
     * @param inicios  destino de los offsets iniciales (longitud &ge; partes)
     * @param fines    destino de los offsets finales exclusivos (longitud &ge; partes)
     * @return número de segmentos escritos: {@code min(partes, registros)}; 0 si el DAT
     *         no tiene registros
     */
    public static int particionar(File dat, int partes, long[] inicios, long[] fines) throws IOException {
        if (partes < 1 || inicios == null || fines == null
                || inicios.length < partes || fines.length < partes)
            throw new IllegalArgumentException("partes o arreglos destino inválidos");
        try (RandomAccessFile raf = new RandomAccessFile(dat, "r")) {
            CodecDat.Cabecera cab = CodecDat.leerCabecera(raf);
            final long base = FormatoArchivo.CABECERA_DAT_BYTES;
            final long largo = raf.length();
            final long bytesDatos = largo - base;
            if (bytesDatos < 0) throw new IOException("DAT más corto que su cabecera");
            if (bytesDatos == 0) {
                if (cab.total() != 0) throw new IOException("DAT truncado: cabecera declara " + cab.total());
                return 0;
            }

            byte[] buf = new byte[TAM_BUFFER];
            long bufInicio = 0;
            int bufLargo = 0;
            final long total = cab.total();
            final int segmentos = (int) Math.min(partes, Math.max(total, 1));
            int n = 0;
            long registros = 0, inicioActual = base;
            long objetivo = base + bytesDatos / segmentos;
            for (long off = base; off < largo; ) {
                if (off + Integer.BYTES > bufInicio + bufLargo) {
                    bufLargo = (int) Math.min(TAM_BUFFER, largo - off);
                    if (bufLargo < Integer.BYTES)
                        throw new IOException("DAT truncado en offset " + off);
                    raf.seek(off);
                    raf.readFully(buf, 0, bufLargo);
                    bufInicio = off;
                }
                int p = (int) (off - bufInicio);
                int recordBytes = ((buf[p] & 0xFF) << 24) | ((buf[p + 1] & 0xFF) << 16)
                        | ((buf[p + 2] & 0xFF) << 8) | (buf[p + 3] & 0xFF);
                if (recordBytes < FormatoArchivo.REGISTRO_DAT_MIN_BYTES
                        || recordBytes > FormatoArchivo.REGISTRO_DAT_MAX_BYTES
                        || off + recordBytes > largo)
                    throw new IOException("recordBytes inválido (" + recordBytes + ") en offset " + off);
                off += recordBytes;
                registros++;
                long faltanSegmentos = segmentos - n - 1;
                boolean justos = total - registros <= faltanSegmentos; // un registro por segmento
                if (faltanSegmentos > 0 && off < largo && (off >= objetivo || justos)) {
                    inicios[n] = inicioActual;
                    fines[n] = off;
                    n++;
                    inicioActual = off;
                    objetivo = base + bytesDatos * (n + 1) / segmentos;
                }
            }
            inicios[n] = inicioActual;
            fines[n] = largo;
            n++;
            if (registros != total)
                throw new IOException("El recorrido encontró " + registros
                        + " registros y la cabecera declara " + total);
            return n;
        }
    }
}
