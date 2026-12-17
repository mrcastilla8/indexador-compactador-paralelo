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
        for (String nombre:new String[]{"entorno.txt","calentamientos.csv","resultados.csv","resumen.csv"})
            if (Files.exists(salida.resolve(nombre))) throw new IOException("Use una salida nueva, ya existe "+nombre);
        Path trabajo=Files.createTempDirectory(salida,"ensayo-");
        Path fuente=trabajo.resolve("fuente.dat");
        Importador.convertir(excel,fuente,1);
        long total=cabecera(fuente).total();
        String original=Importador.hash(fuente);
        if (total!=805588 || !original.equals("a18e823307bc50e598fc9d21ede029eba18775cdc153a25a48acccd7e53fa1bf"))
            throw new IOException("Importación distinta de la referencia verificada");
        String entorno="Online Retail II "+XLSX+" filas="+total+"\n"
                + System.getProperty("os.name")+" "+System.getProperty("os.version")+" "+System.getProperty("os.arch")
                +"\nJava "+Runtime.version()+" "+ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
                    .filter(s->s.startsWith("-Xm")).toList()
                +"\nCPU "+System.getenv("PROCESSOR_IDENTIFIER")+" lógicos="+Runtime.getRuntime().availableProcessors()
                +"\nsemilla="+PlanExperimental.SEMILLA+" inicioUTC="+java.time.Instant.now()
                +"\nprotocolo=4 rondas (0 calentamiento, 1 a 3 oficiales), pasos 0 1 3 2"
                +"\nfuente="+original
                +"\nheap="+Runtime.getRuntime().maxMemory()+"\n";
        Files.writeString(salida.resolve("entorno.txt"),entorno,CREATE_NEW);
        try (var csv=Files.newBufferedWriter(salida.resolve("resultados.csv"),CREATE_NEW);
             var previas=Files.newBufferedWriter(salida.resolve("calentamientos.csv"),CREATE_NEW);
             var resumen=Files.newBufferedWriter(salida.resolve("resumen.csv"),CREATE_NEW)) {
            String columnas="operacion,registros,eliminados,hilos,repeticion,tiempo_ns,bytes_entrada,bytes_salida,correcto,bytes_idx,sha_entrada,sha_dat,sha_id,sha_fecha,sha_sku,consultas,error\n";
            csv.write(columnas);
            previas.write(columnas);
            resumen.write("operacion,registros,hilos,mediana_ns,speedup,eficiencia\n");
            long[] tamanos={100000,250000,500000,total};
            for (int k=0;k<tamanos.length;k++) {
                long n=tamanos[k];
                Path dir=Files.createDirectory(trabajo.resolve(Long.toString(n)));
                Path dat=BASE.datos(dir).toPath();
                prefijo(fuente,dat,n);
                var repo=new Repositorio(dir);
                repo.inicializar(4);
                serie(false,n,k,dir,repo,csv,previas,resumen);
                // Lote privado fuera de la medición. Se conserva el índice y se sincroniza al final.
                bajas(dat,n);
                serie(true,n,k,dir,repo,csv,previas,resumen);
            }
        }
        if (!original.equals(Importador.hash(fuente)) || !XLSX.equals(Importador.hash(excel)))
            throw new IOException("Fuente alterada");
        Files.writeString(salida.resolve("entorno.txt"),"finUTC="+java.time.Instant.now()+"\n",StandardOpenOption.APPEND);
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

    // El primario sigue el orden físico de la importación. Para PACK faltan los múltiplos de cinco.
    // Verificamos todos los offsets de la referencia y exigimos identidad SHA-256 en cada ejecución.
    private static void validarOffsets(Path dir,Manifiesto m,long activos,boolean pack) throws IOException {
        byte[] id=new byte[ENTRADA_IDX_ID_BYTES], fecha=new byte[ENTRADA_IDX_FECHA_BYTES],
                sku=new byte[ENTRADA_IDX_SKU_BYTES];
        try (var dat=new RandomAccessFile(m.datos(dir),"r");
             var primario=new RandomAccessFile(m.indice(dir,TIPO_ID),"r")) {
            var cab=leerYValidarCabecera(primario,TIPO_ID);
            long offset=CABECERA_DAT_BYTES;
            for (long i=0;i<activos;i++) {
                leerEntrada(primario,cab,i,id);
                long esperado=i+1+(pack?i/4:0);
                var r=CodecDat.leerEn(dat,offset);
                if (leerLong(id,0)!=esperado || leerLong(id,8)!=offset ||
                        r.getRegistro().getVentaLineaId()!=esperado || r.getRegistro().getEstado()!=ESTADO_ACTIVO)
                    throw new IOException("Primario incoherente en "+offset);
                offset+=r.getRecordBytes();
            }
            if (offset!=dat.length()) throw new IOException("Longitud física incorrecta");
            for (int tipo=TIPO_FECHA;tipo<=TIPO_SKU;tipo++) {
                try (var indice=new RandomAccessFile(m.indice(dir,tipo),"r")) {
                    var secundaria=leerYValidarCabecera(indice,tipo);
                    byte[] entrada=new byte[secundaria.bytesPorEntrada];
                    for (long i=0;i<activos;i++) {
                        leerEntrada(indice,secundaria,i,entrada);
                        long clave=leerLong(entrada,entrada.length-16);
                        long pos=clave-1-(pack?clave/5:0);
                        leerEntrada(primario,cab,pos,id);
                        long direccion=leerLong(id,8);
                        if (leerLong(id,0)!=clave || direccion!=leerLong(entrada,entrada.length-8)
                                || !extraerEntradas(CodecDat.leerEn(dat,direccion),id,fecha,sku)
                                || !Arrays.equals(entrada,tipo==TIPO_FECHA?fecha:sku))
                            throw new IOException("Secundario incoherente en "+i);
                    }
                }
            }
        }
    }

    private static void validarCola(Path dir,int h,boolean pack,long activos,long fin) throws IOException {
        try (var q=pe.unmsm.pcp.queue.ColaTareas.abrir(dir.resolve("tasks.queue").toFile(),
                t->{ throw new IOException("Trabajador sin finalizar"); })) {
            if (q.getEntradas()!=h || !q.resumenTrabajo(1).exitoso()) throw new IOException("Cola incompleta");
            long offset=CABECERA_DAT_BYTES, registros=0;
            for (int i=0;i<h;i++) {
                var t=q.leer(i+1);
                if (t.getEstado()!=ESTADO_TAREA_TERMINADA || t.getErrorCode()!=0 || t.getPartNumber()!=i
                        || t.getTipo()!=(pack?TIPO_TAREA_PACK:TIPO_TAREA_INDEX) || t.getStartOffset()!=offset)
                    throw new IOException("Segmento inválido "+i);
                registros+=t.getOutputRecords();
                offset=t.getEndOffset();
            }
            if (offset!=fin || registros!=activos) throw new IOException("Cobertura de segmentos incompleta");
        }
    }

    private static void serie(boolean pack,long n,int k,Path dir,Repositorio repo,BufferedWriter csv,
                              BufferedWriter previas,BufferedWriter resumen) throws Exception {
        long bajas=pack?n/5:0;
        String op=pack?"PACK":"INDEX";
        Path dat=BASE.datos(dir).toPath();
        long entrada=Files.size(dat);
        String sha=Importador.hash(dat);
        if (!cabecera(dat).equals(new CodecDat.Cabecera(1,n,n-bajas,bajas))) throw new IOException("Entrada incorrecta");
        String referencia=null;
        var plan=new PlanExperimental(k,pack);
        long[][] ns=new long[4][3];
        var esperado=new Manifiesto(pack?2:1,2);
        String current=Importador.hash(dir.resolve("CURRENT"));
        for (int rep=0;rep<=3;rep++) {
            var destino=rep==0?previas:csv;
            for (int pos=0;pos<4;pos++) {
                int h=plan.hilos(rep,pos);
                String clave=op+","+n+","+bajas+","+h+","+rep+",";
                String fila;
                try {
                    if (!sha.equals(Importador.hash(dat)) || !BASE.equals(Manifiesto.leer(dir)))
                        throw new IOException("Cambió la base del ensayo");
                    long inicio=System.nanoTime();
                    Manifiesto m=repo.ensayo(pack,h);
                    long tiempo=System.nanoTime()-inicio;
                    if (tiempo<=0 || !esperado.equals(m) || !current.equals(Importador.hash(dir.resolve("CURRENT")))
                            || Files.exists(dir.resolve("CURRENT.tmp")))
                        throw new IOException("Tiempo, generación o publicación incorrectos");
                    validarCola(dir,h,pack,n-bajas,entrada);
                    String resultado=verificar(dir,m,n-bajas,pack);
                    if (referencia==null) {
                        validarOffsets(dir,m,n-bajas,pack);
                        referencia=resultado;
                    }
                    if (!referencia.equals(resultado) || !sha.equals(Importador.hash(dat)))
                        throw new IOException("Artefactos o consultas distintos");
                    int corte=resultado.indexOf(',');
                    fila=clave+tiempo+","+entrada+","+m.datos(dir).length()+",true,"
                            +resultado.substring(0,corte)+","+sha+resultado.substring(corte)+",\n";
                    for (int t=TIPO_ID;t<=TIPO_SKU;t++) Files.delete(m.indice(dir,t).toPath());
                    if (pack) Files.delete(m.datos(dir).toPath());
                    if (rep>0) ns[Integer.numberOfTrailingZeros(h)][rep-1]=tiempo;
                } catch (Exception e) {
                    destino.write(clave+",,,false,,,,,,,,\""+e.toString().replace("\"","\"\"")+"\"\n");
                    throw e;
                }
                destino.write(fila);
                destino.flush();
            }
        }
        for (long[] tiempos:ns) Arrays.sort(tiempos);
        for (int i=0;i<4;i++) {
            int h=1<<i;
            double s=(double)ns[0][1]/ns[i][1];
            String linea=String.format(Locale.ROOT,"%s,%d,%d,%d,%.6f,%.6f%n",op,n,h,ns[i][1],s,s/h);
            resumen.write(linea);
            System.out.print(linea);
        }
        resumen.flush();
    }
}
