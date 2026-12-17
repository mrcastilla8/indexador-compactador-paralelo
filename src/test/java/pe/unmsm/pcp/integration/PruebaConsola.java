package pe.unmsm.pcp.integration;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.zip.*;
import pe.unmsm.pcp.app.Main;
import pe.unmsm.pcp.recovery.Manifiesto;

/** Conserva encabezados y las primeras líneas reales de ambas hojas, sin cargar una hoja completa. */
public final class PruebaConsola {
    private static void muestra(Path libro, Path destino) throws Exception {
        try (var zip=new ZipFile(libro.toFile());
             var out=new ZipOutputStream(Files.newOutputStream(destino))) {
            var entradas=zip.entries();
            while (entradas.hasMoreElements()) {
                var entrada=entradas.nextElement();
                out.putNextEntry(new ZipEntry(entrada.getName()));
                try (var in=new BufferedInputStream(zip.getInputStream(entrada))) {
                    if (entrada.getName().matches("xl/worksheets/sheet[12]\\.xml")) {
                        byte[] fin="</row>".getBytes(StandardCharsets.UTF_8);
                        int pos=0;
                        for (int filas=0;filas<51;) {
                            int b=in.read();
                            if (b<0) throw new EOFException();
                            out.write(b);
                            pos=b==fin[pos]?pos+1:b=='<'?1:0;
                            if (pos==fin.length) { filas++; pos=0; }
                        }
                        out.write("</sheetData></worksheet>".getBytes(StandardCharsets.UTF_8));
                    } else in.transferTo(out);
                }
                out.closeEntry();
            }
        }
    }

    public static void main(String[] args) throws Exception {
        Path dir=Files.createTempDirectory(Files.createDirectories(Path.of("out")),"cli ");
        Path excel=dir.resolve("dos hojas.xlsx");
        muestra(Path.of(args[0]),excel);
        String comandos="""
                IMPORTAR "%s" 2
                INDEX 4
                BUSCAR_ID 1
                BUSCAR_SKU 85048 1
                BUSCAR_FECHA 2009-12-01 --limite 1
                ELIMINAR 1
                PACK 8
                BUSCAR_ID 1
                BUSCAR_ID 2
                ESTADO
                SALIR
                """.formatted(excel);
        InputStream anterior=System.in;
        PrintStream consola=System.out;
        var salida=new ByteArrayOutputStream();
        try (var captura=new PrintStream(salida,true,StandardCharsets.UTF_8)) {
            System.setIn(new ByteArrayInputStream(comandos.getBytes(StandardCharsets.UTF_8)));
            System.setOut(captura);
            Main.main(new String[]{"--repo",dir.toString()});
        } finally {
            System.setIn(anterior);
            System.setOut(consola);
        }
        String texto=salida.toString(StandardCharsets.UTF_8);
        System.out.print(texto);
        int inicio=0;
        for (String dato:new String[]{"leidas=100\n","ID=1 2009-12-01T07:45:00Z","GBP 83.40",
                "Coincidencias=","Coincidencias=","Eliminado","Sin coincidencias","ID=2 ","offset=64",
                "eliminados=0","tareas=8"}) {
            int i=texto.indexOf(dato,inicio);
            if (i<0) throw new AssertionError(dato);
            inicio=i+dato.length();
        }
        if (!Manifiesto.recuperar(dir).equals(new Manifiesto(2,3))) throw new AssertionError();
        System.out.println("PASS consola");
    }
}
