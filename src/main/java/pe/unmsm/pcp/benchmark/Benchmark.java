package pe.unmsm.pcp.benchmark;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.lang.management.ManagementFactory;
import pe.unmsm.pcp.app.*;
import pe.unmsm.pcp.index.*;
import pe.unmsm.pcp.recovery.Manifiesto;
import pe.unmsm.pcp.storage.CodecDat;
import static pe.unmsm.pcp.index.ArchivoIndice.*;
import static pe.unmsm.pcp.contracts.FormatoArchivo.*;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

/** Una sola instantánea inmutable por escenario. Las salidas medidas nunca se publican. */
public final class Benchmark {
    private static final String XLSX="bcbe73b35f5b7babf197fb0cb983a11f5d9ff929078d4aa53d171b1f2df2e980";
    private static final Manifiesto BASE=new Manifiesto(1,1);

    public static void ejecutar(Path excel,Path salida) throws Exception {
        if (!Importador.hash(excel).equals(XLSX)) throw new IOException("Se requiere el original Online Retail II verificado");
        Files.createDirectories(salida);
        for (String nombre:new String[]{"entorno.txt","resultados.csv","resumen.csv"})
            if (Files.exists(salida.resolve(nombre))) throw new IOException("Use una salida nueva, ya existe "+nombre);
        Path trabajo=Files.createTempDirectory(salida,"ensayo-");
        Path fuente=trabajo.resolve("fuente.dat");
        Importador.convertir(excel,fuente,1);
        long total=cabecera(fuente).total();
        String entorno="Online Retail II "+XLSX+" filas="+total+"\n"
                + System.getProperty("os.name")+" "+System.getProperty("os.version")+" "+System.getProperty("os.arch")
                +"\nJava "+Runtime.version()+" "+ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
                    .filter(s->s.startsWith("-Xm")).toList()
                +"\nCPU "+System.getenv("PROCESSOR_IDENTIFIER")+" lógicos="+Runtime.getRuntime().availableProcessors()
                +"\nheap="+Runtime.getRuntime().maxMemory()+"\n";
        Files.writeString(salida.resolve("entorno.txt"),entorno,CREATE_NEW);
        try (var csv=Files.newBufferedWriter(salida.resolve("resultados.csv"),CREATE_NEW);
             var resumen=Files.newBufferedWriter(salida.resolve("resumen.csv"),CREATE_NEW)) {
            csv.write("operacion,registros,eliminados,hilos,repeticion,tiempo_ns,bytes_entrada,bytes_salida,correcto,bytes_idx,sha_entrada,sha_dat,sha_id,sha_fecha,sha_sku,consultas,error\n");
            resumen.write("operacion,registros,hilos,mediana_ns,speedup,eficiencia\n");
            for (long n:new long[]{100000,250000,500000,total}) {
                if (n>total) continue;
                Path dir=Files.createDirectory(trabajo.resolve(Long.toString(n)));
                Path dat=BASE.datos(dir).toPath();
                prefijo(fuente,dat,n);
                var repo=new Repositorio(dir);
                repo.inicializar(4);
                serie(false,n,dir,repo,csv,resumen);
                // Lote privado fuera de la medición. Se conserva el índice y se sincroniza al final.
                bajas(dat,n);
                serie(true,n,dir,repo,csv,resumen);
            }
        }
    }

    private static CodecDat.Cabecera cabecera(Path p) throws IOException {
        try (var f=new RandomAccessFile(p.toFile(),"r")) { return CodecDat.leerCabecera(f); }
    }

    private static void prefijo(Path origen,Path dat,long n) throws IOException {
        try (var f=new RandomAccessFile(origen.toFile(),"r");var d=new RandomAccessFile(dat.toFile(),"rw")) {
            CodecDat.escribirCabecera(d,new CodecDat.Cabecera(1,n,n,0));
            long offset=CABECERA_DAT_BYTES;
            for (long id=1;id<=n;id++) {
                var r=CodecDat.leerEn(f,offset);
                if (r.getRegistro().getVentaLineaId()!=id) throw new IOException("ID inesperado");
                offset+=CodecDat.escribir(d,r.getRegistro());
            }
            d.getFD().sync();
        }
    }

    private static void bajas(Path dat,long n) throws IOException {
        try (var f=new RandomAccessFile(dat.toFile(),"rw")) {
            long offset=CABECERA_DAT_BYTES;
            for (long i=1;i<=n;i++) {
                var r=CodecDat.leerEn(f,offset);
                if (i%5==0) {
                    f.seek(offset+Integer.BYTES);
                    f.writeByte(ESTADO_ELIMINADO);
                }
                offset+=r.getRecordBytes();
            }
            CodecDat.escribirCabecera(f,new CodecDat.Cabecera(1,n,n-n/5,n/5));
            f.getFD().sync();
        }
    }

    private static String verificar(Path dir,Manifiesto m,long activos,boolean pack) throws Exception {
        File dat=m.datos(dir);
        var c=cabecera(dat.toPath());
        if (c.total()!=activos || c.activos()!=activos || c.eliminados()!=0 || c.generacion()!=m.generacionDatos())
            throw new IOException("Contadores de salida");
        String huella=Importador.hash(dat.toPath());
        long bytes=0;
        for (int t=TIPO_ID;t<=TIPO_SKU;t++) {
            File idx=m.indice(dir,t);
            if (Indexador.validarIndice(t,idx,m.generacionDatos())!=activos) throw new IOException("Índice incompleto");
            bytes+=idx.length();
            huella+=","+Importador.hash(idx.toPath());
        }
        long g=m.generacionDatos();
        File id=m.indice(dir,TIPO_ID);
        var primero=Buscador.buscarPorId(id,dat,g,1,CodecDat::leerEn);
        if (primero==null || primero.getOffset()!=64 || (Buscador.buscarPorId(id,dat,g,5,CodecDat::leerEn)==null)!=pack)
            throw new IOException("Búsqueda ID");
        long[] suma={0};
        Buscador.ReceptorResultado recibir=r->suma[0]=31*suma[0]+r.getRegistro().getVentaLineaId()+r.getOffset();
        var r=primero.getRegistro();
        long sku=Buscador.buscarPorSku(m.indice(dir,TIPO_SKU),dat,g,r.getSku(),CodecDat::leerEn,recibir);
        long fecha=Buscador.buscarPorFechaExacta(m.indice(dir,TIPO_FECHA),dat,g,r.getFechaEpochMillis(),CodecDat::leerEn,recibir);
        if (sku==0 || fecha==0) throw new IOException("Búsqueda secundaria");
        return bytes+","+huella+","+sku+"/"+fecha+"/"+suma[0];
    }

    private static void serie(boolean pack,long n,Path dir,Repositorio repo,BufferedWriter csv,BufferedWriter resumen)
            throws Exception {
        long bajas=pack?n/5:0;
        String op=pack?"PACK":"INDEX";
        Path dat=BASE.datos(dir).toPath();
        long entrada=Files.size(dat);
        String sha=Importador.hash(dat);
        if (cabecera(dat).eliminados()!=bajas) throw new IOException("Bajas de entrada");
        String referencia=null;
        long t1=0;
        for (int h:new int[]{1,2,4,8}) {
            long[] ns=new long[3];
            for (int rep=h==1?0:1;rep<=3;rep++) {
                String clave=op+","+n+","+bajas+","+h+","+rep+",";
                try {
                    long inicio=System.nanoTime();
                    Manifiesto m=repo.ensayo(pack,h);
                    long tiempo=System.nanoTime()-inicio;
                    String resultado=verificar(dir,m,n-bajas,pack);
                    if (referencia==null) referencia=resultado;
                    if (!referencia.equals(resultado) || !sha.equals(Importador.hash(dat)))
                        throw new IOException("Artefactos o consultas distintos");
                    if (rep>0) {
                        ns[rep-1]=tiempo;
                        int corte=resultado.indexOf(',');
                        csv.write(clave+tiempo+","+entrada+","+m.datos(dir).length()+",true,"
                                +resultado.substring(0,corte)+","+sha+resultado.substring(corte)+",\n");
                        csv.flush();
                    }
                    for (int t=TIPO_ID;t<=TIPO_SKU;t++) Files.delete(m.indice(dir,t).toPath());
                    if (pack) Files.delete(m.datos(dir).toPath());
                } catch (Exception e) {
                    csv.write(clave+",,,false,,,,,,,,\""+e.toString().replace("\"","''")+"\"\n");
                    throw e;
                }
            }
            Arrays.sort(ns);
            if (h==1) t1=ns[1];
            double s=(double)t1/ns[1];
            String linea=String.format(Locale.ROOT,"%s,%d,%d,%d,%.6f,%.6f%n",op,n,h,ns[1],s,s/h);
            resumen.write(linea);
            resumen.flush();
            System.out.print(linea);
        }
    }
}
