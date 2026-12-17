package pe.unmsm.pcp.integration;

import java.io.*;
import java.nio.file.*;
import java.util.Arrays;
import pe.unmsm.pcp.benchmark.PlanExperimental;

/** Valida los CSV en orden de ejecución con memoria constante. */
public final class PruebaBenchmark {
    private static final String COLUMNAS = "operacion,registros,eliminados,hilos,repeticion,tiempo_ns,"
            +"bytes_entrada,bytes_salida,correcto,bytes_idx,sha_entrada,sha_dat,sha_id,sha_fecha,sha_sku,consultas,error";
    private static final String RESUMEN = "operacion,registros,hilos,mediana_ns,speedup,eficiencia";

    private static void exigir(boolean ok, String detalle) {
        if (!ok) throw new AssertionError(detalle);
    }

    private static String[] fila(BufferedReader archivo,String prefijo,int columnas) throws IOException {
        String linea=archivo.readLine();
        exigir(linea!=null && linea.startsWith(prefijo),"Falta o está fuera de orden "+prefijo+" Se recibió "+linea);
        String[] campos=linea.split(",",-1);
        exigir(campos.length==columnas,"Cantidad de columnas incorrecta en "+linea);
        return campos;
    }

    private static long positivo(String texto) {
        exigir(texto.matches("[1-9][0-9]*"),"Entero positivo esperado en "+texto);
        return Long.parseLong(texto);
    }

    private static void razon(String texto,double esperado) {
        exigir(texto.matches("[0-9]+\\.[0-9]{6}"),"Formato decimal incorrecto "+texto);
        exigir(Math.abs(esperado-Double.parseDouble(texto))<=0.00000051,"Razón incorrecta "+texto);
    }

    private static void auditar(BufferedReader previas,BufferedReader serie,BufferedReader tabla,
                                long n,int k,boolean pack) throws IOException {
        String op=pack?"PACK":"INDEX";
        long bajas=pack?n/5:0;
        var plan=new PlanExperimental(k,pack);
        long[][] tiempos=new long[4][3];
        String[] referencia=null;
        for (int ronda=0;ronda<=3;ronda++) {
            for (int p=0;p<4;p++) {
                int h=plan.hilos(ronda,p);
                String prefijo=op+","+n+","+bajas+","+h+","+ronda+",";
                String[] c=fila(ronda==0?previas:serie,prefijo,17);
                exigir(c[8].equals("true") && c[16].isEmpty(),"Error registrado en "+prefijo);
                long ns=positivo(c[5]);
                if (ronda!=0) {
                    int i=Integer.numberOfTrailingZeros(h);
                    exigir(tiempos[i][ronda-1]==0,"Repetición duplicada "+prefijo);
                    tiempos[i][ronda-1]=ns;
                }
                exigir(positivo(c[9])==96+88*(n-bajas),prefijo);
                long entrada=positivo(c[6]),salida=positivo(c[7]);
                exigir(pack?salida<entrada && !c[10].equals(c[11]):entrada==salida && c[10].equals(c[11]),prefijo);
                for (int i=10;i<=14;i++) exigir(c[i].matches("[0-9a-f]{64}"),prefijo);
                exigir(c[15].matches("[1-9][0-9]*/[1-9][0-9]*/-?[0-9]+"),prefijo);
                if (referencia==null) referencia=c;
                exigir(Arrays.equals(c,6,16,referencia,6,16),"Cambio de artefactos o consultas "+prefijo);
            }
        }
        for (int i=0;i<4;i++) {
            int h=1<<i;
            long[] ns=tiempos[i];
            Arrays.sort(ns);
            exigir(ns[0]>0,"Falta repetición");
            String[] campos=fila(tabla,op+","+n+","+h+",",6);
            exigir(positivo(campos[3])==ns[1],"Mediana incorrecta "+op+" "+n+" "+h);
            double s=(double)tiempos[0][1]/ns[1];
            razon(campos[4],s);
            razon(campos[5],s/h);
        }
    }

    public static void main(String[] args) throws Exception {
        Path ruta=Path.of(args[0]);
        try (var previas=Files.newBufferedReader(ruta.resolve("calentamientos.csv"));
             var serie=Files.newBufferedReader(ruta.resolve("resultados.csv"));
             var tabla=Files.newBufferedReader(ruta.resolve("resumen.csv"))) {
            exigir(COLUMNAS.equals(serie.readLine()) && COLUMNAS.equals(previas.readLine()),"Cabecera de mediciones");
            exigir(RESUMEN.equals(tabla.readLine()),"Cabecera de resumen");
            long[] tamanos={100000,250000,500000,805588};
            for (int k=0;k<tamanos.length;k++) {
                auditar(previas,serie,tabla,tamanos[k],k,false);
                auditar(previas,serie,tabla,tamanos[k],k,true);
            }
            exigir(serie.readLine()==null && previas.readLine()==null && tabla.readLine()==null,"Filas sobrantes");
        }
        System.out.println("PASS 32 calentamientos, 96 mediciones, 32 medianas, SHA-256 y consultas equivalentes");
    }
}
