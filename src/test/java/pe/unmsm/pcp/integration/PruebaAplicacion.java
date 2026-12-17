package pe.unmsm.pcp.integration;

import java.io.*;
import java.nio.file.*;
import pe.unmsm.pcp.app.*;
import pe.unmsm.pcp.queue.ColaTareas;
import pe.unmsm.pcp.recovery.Manifiesto;
import pe.unmsm.pcp.storage.CodecDat;
import static pe.unmsm.pcp.contracts.FormatoArchivo.*;

public final class PruebaAplicacion {
    private static void exigir(boolean bien) {
        if (!bien) throw new AssertionError();
    }

    private interface Accion { void ejecutar() throws Exception; }

    private static void falla(Accion a) throws Exception {
        try { a.ejecutar(); }
        catch (IOException | InterruptedException esperada) { return; }
        throw new AssertionError("Debió fallar");
    }

    private static Path prefijo(Path original, Path base, int n) throws IOException {
        Path dat=base.resolve("ventas-d0001.dat");
        try (var in=new RandomAccessFile(original.toFile(),"r");
             var out=new RandomAccessFile(dat.toFile(),"rw")) {
            CodecDat.escribirCabecera(out,new CodecDat.Cabecera(1,n,n,0));
            long offset=CABECERA_DAT_BYTES;
            for (int i=0;i<n;i++) {
                var r=CodecDat.leerEn(in,offset);
                offset+=CodecDat.escribir(out,r.getRegistro());
            }
        }
        return dat;
    }

    private static String huella(Path base) throws Exception {
        var m=Manifiesto.recuperar(base);
        String s=Importador.hash(m.datos(base).toPath());
        for (int t=1;t<=3;t++) s+=Importador.hash(m.indice(base,t).toPath());
        return s;
    }

    private static void pendiente(Path base,Path dat) throws Exception {
        Path q=base.resolve("tasks.queue");
        Files.deleteIfExists(q);
        try (var cola=ColaTareas.abrir(q.toFile(), t->{})) {
            cola.encolarTrabajo(TIPO_TAREA_INDEX,new long[]{64},new long[]{Files.size(dat)});
            cola.reservar();
        }
        Files.writeString(base.resolve("tasks.meta"),"1 1 "+Importador.hash(dat)+" 1 1");
    }

    public static void main(String[] args) throws Exception {
        Path excel=Path.of(args[0]);
        Path root=Files.createTempDirectory(Files.createDirectories(Path.of("out")),"integración real ");
        var inicial=new Repositorio(root);
        falla(()->inicial.importar(root.resolve("ausente"),1));
        falla(()->inicial.importar(Files.writeString(root.resolve("corrupto.xlsx"),"dañado"),1));
        Thread.currentThread().interrupt();
        try { falla(()->inicial.importar(excel,1)); }
        finally { Thread.interrupted(); }
        exigir(Files.notExists(root.resolve("CURRENT")));
        Path original=Files.createDirectory(root.resolve("fuente")).resolve("original.dat");
        Importador.convertir(excel,original,1);
        exigir(Importador.hash(original).equals("a18e823307bc50e598fc9d21ede029eba18775cdc153a25a48acccd7e53fa1bf"));
        String informe=Files.readString(original.resolveSibling("importacion-1.txt"));
        for (String dato:new String[]{"leidas=1067371","aceptadas=805588","rechazadas=261783",
                "Year 2009-2010=407675","Year 2010-2011=397913","cantidad=22950","clienteAusente=238795","sku=32"})
            exigir(informe.contains(dato));
        String index=null, pack=null;
        for (int h:new int[]{1,2,4,8}) {
            Path base=Files.createDirectory(root.resolve("h"+h));
            Path dat=prefijo(original,base,1000);
            var repo=new Repositorio(base);
            repo.inicializar(h);
            falla(()->repo.importar(excel,1));
            repo.ejecutar(false,h);
            String actual=huella(base);
            if (index==null) index=actual;
            exigir(index.equals(actual));
            var primero=repo.buscar(1);
            var r=primero.getRegistro();
            exigir(primero.getOffset()==64 && r.getTotalCentavos()==8340 && r.getFechaEpochMillis()==1259653500000L);
            exigir(repo.buscar(1001)==null && repo.buscar(701).getRegistro().getSku().equals(repo.buscar(702).getRegistro().getSku()));
            exigir(repo.consultar("22086",0,0,x->{})==14);
            exigir(repo.consultar(null,r.getFechaEpochMillis(),r.getFechaEpochMillis(),x->{})>1);
            exigir(repo.consultar(null,0,Long.MAX_VALUE,x->{})==1000);
            long longitud=Files.size(dat),offset=repo.buscar(6).getOffset();
            for (int i=5;i<=1000;i+=5) exigir(repo.eliminar(i));
            exigir(!repo.eliminar(5) && !repo.eliminar(1001) && repo.buscar(5)==null && Files.size(dat)==longitud);
            try (var f=new RandomAccessFile(dat.toFile(),"r")) { exigir(CodecDat.leerCabecera(f).eliminados()==200); }
            Thread.currentThread().interrupt();
            try { falla(()->repo.ejecutar(true,h)); }
            finally { Thread.interrupted(); }
            exigir(Manifiesto.leer(base).equals(new Manifiesto(1,2)));
            repo.ejecutar(true,h);
            exigir(repo.buscar(5)==null && repo.buscar(6).getOffset()<offset);
            exigir(repo.consultar(null,0,Long.MAX_VALUE,x->{})==800);
            actual=huella(base);
            if (pack==null) pack=actual;
            exigir(pack.equals(actual));
            pendiente(base,dat);
            exigir(new Repositorio(base).buscar(6)!=null && Manifiesto.leer(base).equals(new Manifiesto(2,3)));
            System.out.println("PASS INDEX y PACK H="+h);
        }
        Path base=Files.createDirectory(root.resolve("corte"));
        Path dat=prefijo(original,base,10);
        new Repositorio(base).inicializar(1);
        pendiente(base,dat);
        Files.createFile(base.resolve("ventas-i0002-id.idx"));
        new Repositorio(base);
        exigir(Manifiesto.leer(base).equals(new Manifiesto(1,3)));
        Files.writeString(base.resolve("tasks.meta"),"1 3 "+Importador.hash(dat)+" 1 1");
        Files.writeString(base.resolve("tasks.queue"),"!");
        falla(()->new Repositorio(base));
        Files.delete(base.resolve("tasks.queue"));
        Files.writeString(base.resolve("ventas-i0003-id.idx"),"!");
        falla(()->new Repositorio(base));
        Files.writeString(dat,"!");
        falla(()->new Repositorio(base));
        Path vacio=Files.createDirectory(root.resolve("vacio"));
        prefijo(original,vacio,0);
        var cero=new Repositorio(vacio);
        cero.inicializar(8);
        exigir(cero.buscar(1)==null);
        System.out.println("PASS integración real");
    }
}
