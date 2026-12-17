package pe.unmsm.pcp.integration;

import java.nio.file.*;
import java.util.Arrays;

/** Auditoría independiente de las 96 mediciones del original UCI. */
public final class PruebaBenchmark {
    private static void exigir(boolean ok, String clave) {
        if (!ok) throw new AssertionError(clave);
    }

    public static void main(String[] args) throws Exception {
        var ruta=Path.of(args[0]);
        try (var serie=Files.newBufferedReader(ruta.resolve("resultados.csv"));
             var tabla=Files.newBufferedReader(ruta.resolve("resumen.csv"))) {
            exigir(serie.readLine().split(",").length==17,"cabecera");
            exigir(tabla.readLine().split(",").length==6,"resumen");
            for (long n:new long[]{100000,250000,500000,805588}) {
                for (String op:new String[]{"INDEX","PACK"}) {
                    long bajas=op.equals("PACK")?n/5:0;
                    long base=0;
                    String[] referencia=null;
                    for (int h:new int[]{1,2,4,8}) {
                        long[] ns=new long[3];
                        for (int rep=1;rep<=3;rep++) {
                            String fila=serie.readLine();
                            exigir(fila.startsWith(op+","+n+","+bajas+","+h+","+rep+","),fila);
                            String[] c=fila.split(",",-1);
                            exigir(c.length==17 && c[8].equals("true") && c[16].isEmpty(),fila);
                            ns[rep-1]=Long.parseLong(c[5]);
                            exigir(ns[rep-1]>0 && Long.parseLong(c[9])==96+88*(n-bajas),fila);
                            long entrada=Long.parseLong(c[6]),salida=Long.parseLong(c[7]);
                            exigir(bajas==0?entrada==salida && c[10].equals(c[11]):salida<entrada,fila);
                            for (int i=10;i<=14;i++) exigir(c[i].matches("[0-9a-f]{64}"),fila);
                            if (referencia==null) referencia=c;
                            exigir(Arrays.equals(c,6,16,referencia,6,16),fila);
                        }
                        Arrays.sort(ns);
                        if (h==1) base=ns[1];
                        double s=(double)base/ns[1];
                        String resumen=tabla.readLine();
                        exigir(resumen.startsWith(op+","+n+","+h+","+ns[1]+","),resumen);
                        String[] campos=resumen.split(",");
                        exigir(Math.abs(s-Double.parseDouble(campos[4]))<=0.00000051,resumen);
                        exigir(Math.abs(s/h-Double.parseDouble(campos[5]))<=0.00000051,resumen);
                    }
                }
            }
            exigir(serie.readLine()==null && tabla.readLine()==null,"filas sobrantes");
        }
        System.out.println("PASS 96 ejecuciones, 32 medianas, SHA-256 y consultas equivalentes");
    }
}
