package pe.unmsm.pcp.app;

import java.io.*;
import java.math.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;
import javax.xml.stream.*;
import pe.unmsm.pcp.contracts.RegistroVenta;
import pe.unmsm.pcp.storage.CodecDat;
import static java.math.RoundingMode.HALF_UP;
import static pe.unmsm.pcp.contracts.FormatoArchivo.*;

/** Perfil OOXML de Online Retail II. Una fila y dos archivos de cadenas en disco. */
public final class Importador {
    private static final String[] HOJAS = {"Year 2009-2010", "Year 2010-2011"};
    private static final String[] CAMPOS = {"Invoice","StockCode","Description","Quantity",
            "InvoiceDate","Price","Customer ID","Country"};
    private static final Pattern SKU = Pattern.compile("[A-Z0-9-]{1,32}");
    private static final Pattern CLIENTE = Pattern.compile("(?=.*[1-9])[0-9]{1,255}");
    private enum Motivo {cantidad, precio, clienteAusente, clienteInvalido, sku, fecha, otros}
    private final long[] rechazos = new long[Motivo.values().length];
    private final long[] porHoja = new long[2];
    private long leidas, aceptadas;
    private boolean calendario1904;
    private final XMLInputFactory fabrica = XMLInputFactory.newDefaultFactory();

    private Importador() {
        fabrica.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        fabrica.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        fabrica.setProperty(javax.xml.XMLConstants.ACCESS_EXTERNAL_DTD, "");
    }

    public static String hash(Path ruta) throws IOException {
        MessageDigest md;
        try { md = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
        try (var f = new RandomAccessFile(ruta.toFile(), "r")) {
            byte[] bloque = new byte[16384];
            for (int n; (n = f.read(bloque)) != -1;) md.update(bloque, 0, n);
        }
        return HexFormat.of().formatHex(md.digest());
    }

    public static void convertir(Path excel, Path dat, long generacion) throws Exception {
        new Importador().importar(excel, dat, generacion);
    }

    private void importar(Path excel, Path dat, long g) throws Exception {
        long inicio = System.nanoTime();
        String sha = hash(excel);
        Path base = dat.toAbsolutePath().getParent();
        Path mapa = base.resolve("origen-" + g + ".csv");
        Path reporte = base.resolve("importacion-" + g + ".txt");
        Files.createFile(dat);
        Path tmp = Files.createTempDirectory(base, "xlsx-");
        Path offsets = tmp.resolve("offsets"), textos = tmp.resolve("textos");
        try (var zip = new ZipFile(excel.toFile());
             var pos = new RandomAccessFile(offsets.toFile(), "rw");
             var cadenas = new RandomAccessFile(textos.toFile(), "rw");
             var salida = new RandomAccessFile(dat.toFile(), "rw");
             var ids = Files.newBufferedWriter(mapa, StandardOpenOption.CREATE_NEW)) {
            ids.write("id,hoja,fila\n");
            salida.seek(CABECERA_DAT_BYTES);
            libro(zip);
            if (zip.getEntry("xl/sharedStrings.xml") != null) {
                recorrer(zip, "xl/sharedStrings.xml", r -> {
                    if (r.getLocalName().equals("si")) {
                        pos.writeLong(cadenas.getFilePointer());
                        byte[] bytes = texto(r, "si").getBytes(java.nio.charset.StandardCharsets.UTF_8);
                        cadenas.writeInt(bytes.length);
                        cadenas.write(bytes);
                    }
                });
            }
            for (int h = 0; h < 2; h++) {
                int hoja = h;
                long antes = leidas;
                int[] anterior = {0};
                recorrer(zip, "xl/worksheets/sheet" + (h+1) + ".xml", r -> {
                    if (!r.getLocalName().equals("row")) return;
                    int fila = Integer.parseInt(atributo(r,"r"));
                    if (fila<=anterior[0] || (anterior[0]==0 && fila!=1)) throw new IOException("Secuencia de filas inválida");
                    anterior[0] = fila;
                    String[] c = fila(r, pos, cadenas, fila == 1);
                    if (fila == 1) {
                        if (!Arrays.equals(c, CAMPOS)) throw new IOException("Cabecera inesperada " + Arrays.toString(c));
                        return;
                    }

                    Motivo error = guardar(c, salida);
                    if (error == null) {
                        porHoja[hoja]++;
                        ids.write(++aceptadas + "," + HOJAS[hoja] + "," + fila + "\n");
                    } else rechazos[error.ordinal()]++;
                    if (++leidas % 100000 == 0) System.err.println("Filas leídas " + leidas);
                });
                if (antes == leidas) throw new IOException("Hoja vacía");
            }
            if (aceptadas == 0 || aceptadas + Arrays.stream(rechazos).sum() != leidas)
                throw new IOException("Importación vacía o incoherente");
            CodecDat.escribirCabecera(salida, new CodecDat.Cabecera(g, aceptadas, aceptadas, 0));
            salida.getFD().sync();
        } finally {
            Files.deleteIfExists(offsets);
            Files.deleteIfExists(textos);
            Files.delete(tmp);
        }
        if (!sha.equals(hash(excel))) throw new IOException("Cambió el XLSX durante la lectura");
        StringBuilder info = new StringBuilder("dataset=Online Retail II\n");
        info.append("xlsx_sha256=").append(sha).append("\nxlsx_bytes=").append(Files.size(excel))
            .append("\ndat_sha256=").append(hash(dat)).append("\ndat_bytes=").append(Files.size(dat))
            .append("\nleidas=").append(leidas).append("\naceptadas=").append(aceptadas)
            .append("\nrechazadas=").append(leidas-aceptadas).append("\ncalendario1904=").append(calendario1904);
        for (int i=0; i<2; i++) info.append("\n").append(HOJAS[i]).append("=").append(porHoja[i]);
        for (var m : Motivo.values()) info.append("\n").append(m).append("=").append(rechazos[m.ordinal()]);
        info.append("\nimportacion_ns=").append(System.nanoTime()-inicio).append("\n");
        Files.writeString(reporte, info, StandardOpenOption.CREATE_NEW);
        System.out.print(info);
    }

    private interface Inicio { void leer(XMLStreamReader r) throws Exception; }

    private void recorrer(ZipFile z, String nombre, Inicio accion) throws Exception {
        var entrada = z.getEntry(nombre);
        if (entrada == null) throw new IOException("Falta " + nombre);
        try (var in = z.getInputStream(entrada)) {
            var r = fabrica.createXMLStreamReader(in);
            try {
                while (r.hasNext()) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Importación interrumpida");
                    if (r.next() == XMLStreamConstants.START_ELEMENT) accion.leer(r);
                }
            } finally { r.close(); }
        }
    }

    private void libro(ZipFile zip) throws Exception {
        int[] n = {0};
        recorrer(zip, "xl/workbook.xml", r -> {
            if (r.getLocalName().equals("workbookPr")) {
                String valor = atributo(r,"date1904");
                calendario1904 = "1".equals(valor) || "true".equals(valor);
            }
            if (r.getLocalName().equals("sheet")) {
                if (n[0] >= 2 || !HOJAS[n[0]].equals(atributo(r,"name"))
                        || !("rId" + (++n[0])).equals(r.getAttributeValue(
                        "http://schemas.openxmlformats.org/officeDocument/2006/relationships","id")))
                    throw new IOException("Hojas incompatibles con Online Retail II");
            }
        });
        if (n[0] != 2) throw new IOException("Se requieren las dos hojas");
        boolean[] enlaces = new boolean[2];
        recorrer(zip,"xl/_rels/workbook.xml.rels", r -> {
            if (!r.getLocalName().equals("Relationship")) return;
            for (int i=0;i<2;i++) {
                if (!("rId"+(i+1)).equals(atributo(r,"Id"))) continue;
                if (enlaces[i] || "External".equals(atributo(r,"TargetMode"))
                        || !("worksheets/sheet"+(i+1)+".xml").equals(atributo(r,"Target")))
                    throw new IOException("Relación de hoja inválida");
                enlaces[i]=true;
            }
        });
        if (!enlaces[0] || !enlaces[1]) throw new IOException("Faltan relaciones de las hojas");
    }

    private static String atributo(XMLStreamReader r, String nombre) {
        return r.getAttributeValue(null, nombre);
    }

    private static String texto(XMLStreamReader r, String fin) throws XMLStreamException, IOException {
        StringBuilder b = new StringBuilder();
        boolean capturar = false;
        while (r.hasNext()) {
            r.next();
            if (r.isStartElement()) capturar = r.getLocalName().equals("v") || r.getLocalName().equals("t");
            if (r.isEndElement()) {
                if (r.getLocalName().equals(fin)) return b.toString();
                capturar = false;
            }
            if (capturar && r.isCharacters()) {
                if (b.length()+r.getTextLength()>16000) throw new IOException("Celda demasiado larga");
                b.append(r.getText());
            }
        }
        throw new EOFException(fin);
    }

    private static String[] fila(XMLStreamReader r, RandomAccessFile pos, RandomAccessFile cadenas,
                                 boolean cabecera) throws Exception {
        String[] c = new String[8];
        Arrays.fill(c,"");
        while (r.hasNext()) {
            r.next();
            if (r.isEndElement() && r.getLocalName().equals("row")) break;
            if (!r.isStartElement() || !r.getLocalName().equals("c")) continue;
            String ref = atributo(r,"r"), tipo = atributo(r,"t");
            int k = ref.charAt(0)-'A';
            String valor = texto(r,"c");
            if (k<0 || k>=8 || !Character.isDigit(ref.charAt(1))) throw new IOException("Columna " + ref);
            if (!cabecera && (k==2 || k==7)) continue;
            if ("s".equals(tipo) && !valor.isEmpty()) {
                pos.seek(8L*Integer.parseInt(valor));
                cadenas.seek(pos.readLong());
                byte[] bytes = new byte[cadenas.readInt()];
                cadenas.readFully(bytes);
                valor = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
            }
            c[k] = "e".equals(tipo) || "b".equals(tipo) ? "" : valor;
        }
        return c;
    }

    private static BigDecimal decimal(String s) {
        if (s.length()>64) throw new NumberFormatException();
        BigDecimal d = new BigDecimal(s);
        if (d.scale() < -64 || d.scale()>64) throw new NumberFormatException();
        return d;
    }

    private Motivo guardar(String[] c, RandomAccessFile dat) throws IOException {
        Motivo motivo = Motivo.cantidad;
        try {
            int q = decimal(c[3]).intValueExact();
            if (q<=0) return motivo;
            if (c[0].isBlank() || c[0].regionMatches(true,0,"C",0,1)) return Motivo.otros;
            motivo = Motivo.precio;
            var precio = decimal(c[5]);
            if (precio.signum()<0) return motivo;
            long p = precio.multiply(BigDecimal.valueOf(q)).movePointRight(2).setScale(0, HALF_UP).longValueExact();
            if (c[6].isBlank()) return Motivo.clienteAusente;
            if (!CLIENTE.matcher(c[6]).matches()) return Motivo.clienteInvalido;
            if (!SKU.matcher(c[1]).matches()) return Motivo.sku;
            motivo = Motivo.fecha;
            var dias = decimal(c[4]);
            int dia = dias.toBigInteger().intValueExact();
            if (dias.signum()<0 || dia>2958465 || (!calendario1904 && dia==60)) return motivo;
            int base = calendario1904 ? 24107 : dia<60 ? 25568 : 25569;
            long ms = dias.subtract(BigDecimal.valueOf(base)).multiply(BigDecimal.valueOf(86400000))
                    .setScale(0, HALF_UP).longValueExact();
            CodecDat.escribir(dat, new RegistroVenta(aceptadas+1,ms,q,p,c[1],c[6],ESTADO_ACTIVO));
            return null;
        } catch (NumberFormatException | ArithmeticException e) { return motivo; }
    }
}
