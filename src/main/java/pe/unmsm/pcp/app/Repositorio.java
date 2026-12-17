package pe.unmsm.pcp.app;

import java.io.*;
import java.nio.file.*;
import java.util.Locale;
import pe.unmsm.pcp.contracts.RegistroLeido;
import pe.unmsm.pcp.index.Buscador;
import pe.unmsm.pcp.pack.*;
import pe.unmsm.pcp.queue.*;
import pe.unmsm.pcp.recovery.Manifiesto;
import pe.unmsm.pcp.storage.CodecDat;
import static pe.unmsm.pcp.contracts.FormatoArchivo.*;
import static pe.unmsm.pcp.index.ArchivoIndice.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Un proceso por repositorio. Las consultas mantienen el permiso hasta la última entrega. */
public final class Repositorio {
    private final Path base, cola, meta, tmp;
    private final ExclusionRepositorio acceso = new ExclusionRepositorio();
    private Manifiesto actual;
    private String recuperacion = "nuevo";

    public Repositorio(Path ruta) throws Exception {
        base = Files.createDirectories(ruta).toRealPath();
        cola = base.resolve("tasks.queue");
        meta = base.resolve("tasks.meta");
        tmp = base.resolve("tmp/trabajo");
        if (!Files.notExists(base.resolve("CURRENT"), NOFOLLOW_LINKS)) {
            System.err.println("Validando CURRENT y contadores...");
            actual = Manifiesto.recuperar(base);
            recuperacion = "CURRENT validado";
            recuperarTrabajo();
        } else System.err.println("Sin CURRENT. Use IMPORTAR.");
    }

    private Manifiesto vigente() throws IOException {
        if (actual == null) throw new IOException("Repositorio sin inicializar");
        return actual;
    }

    private String firma(Manifiesto m) throws IOException {
        return m.generacionDatos()+" "+m.generacionIndices()+" "+Importador.hash(m.datos(base).toPath());
    }

    // Se reinicia el trabajo completo. Ningún segmento antiguo se usa en una fusión.
    private void recuperarTrabajo() throws Exception {
        if (Files.notExists(cola)) return;
        if (!Files.isRegularFile(cola, NOFOLLOW_LINKS)) throw new IOException("Cola inválida");
        if (!Files.isRegularFile(meta, NOFOLLOW_LINKS) || Files.size(meta)>256
                || !Files.readString(meta).startsWith(firma(actual)+" ")) {
            recuperacion += ", cola sin vínculo vigente ignorada";
            return;
        }
        String[] campos = Files.readString(meta).split(" ");
        if (campos.length!=5 || !campos[3].matches("[12]") || !campos[4].matches("[1248]")) {
            recuperacion += ", metadatos inválidos ignorados";
            return;
        }
        boolean pack = campos[3].equals("2");
        File dat = actual.datos(base);
        var desp = new DespachadorTareas(new ManejadorIndex(dat,tmp.toFile()),new ManejadorPack(dat,tmp.toFile()));
        boolean repetir;
        try (var q = ColaTareas.abrir(cola.toFile(),desp)) {
            repetir = q.getEntradas()>0 && !q.resumenTrabajo(1).finalizado();
            if (repetir && q.leer(1).getTipo()!=Byte.parseByte(campos[3]))
                throw new IOException("Tipo de tarea incompatible");
        }
        if (repetir) {
            ejecutar(pack,Integer.parseInt(campos[4]));
            recuperacion += ", trabajo interrumpido reconstruido";
        }
    }

    private static void validarHilos(int h) {
        if (h!=1 && h!=2 && h!=4 && h!=8) throw new IllegalArgumentException("Hilos 1, 2, 4 u 8");
    }

    public void importar(Path xlsx, int h) throws Exception {
        validarHilos(h);
        acceso.entrarMutacion();
        try {
            if (actual!=null || !Files.notExists(base.resolve("CURRENT"), NOFOLLOW_LINKS))
                throw new IOException("Ya existe CURRENT");
            long g=1;
            while (!Files.notExists(new Manifiesto(g,g).datos(base).toPath(), NOFOLLOW_LINKS)
                    || Files.exists(base.resolve("origen-"+g+".csv")) || Files.exists(base.resolve("importacion-"+g+".txt")))
                g=Math.incrementExact(g);
            Manifiesto m = new Manifiesto(g,g);
            Importador.convertir(xlsx,m.datos(base).toPath(),g);
            construir(m,false,h,true);
        } finally { acceso.salirMutacion(); }
    }

    public void ejecutar(boolean pack, int h) throws Exception {
        acceso.entrarMutacion();
        try { construir(vigente(),pack,h,false); }
        finally { acceso.salirMutacion(); }
    }

    /** Preparación en directorios privados del benchmark, sin CURRENT previo. */
    public void inicializar(int h) throws Exception {
        acceso.entrarMutacion();
        try {
            if (actual!=null) throw new IOException("Ya inicializado");
            construir(new Manifiesto(1,1),false,h,true);
        } finally { acceso.salirMutacion(); }
    }

    private void construir(Manifiesto origen, boolean pack, int h, boolean primero) throws Exception {
        Manifiesto nuevo = preparar(origen,pack,h,primero);
        System.err.println("Validando "+nuevo);
        nuevo.publicar(base);
        actual=nuevo;
        System.out.println("Publicado "+actual);
    }

    /** Solo para el repositorio privado del ensayo. Nunca publica ni cambia el origen. */
    public Manifiesto ensayo(boolean pack, int h) throws Exception {
        acceso.entrarMutacion();
        try { return preparar(vigente(),pack,h,false); }
        finally { acceso.salirMutacion(); }
    }

    private Manifiesto preparar(Manifiesto origen,boolean pack,int h,boolean primero) throws Exception {
        validarHilos(h);
        File dat = origen.datos(base);
        Files.createDirectories(tmp);
        var index = new ManejadorIndex(dat,tmp.toFile());
        var compactar = new ManejadorPack(dat,tmp.toFile());
        var desp = new DespachadorTareas(index,compactar);
        byte tipo = pack ? TIPO_TAREA_PACK : TIPO_TAREA_INDEX;
        String marca = firma(origen)+" "+tipo+" "+h;
        if (Files.exists(cola,NOFOLLOW_LINKS) && !Files.isRegularFile(cola,NOFOLLOW_LINKS))
            throw new IOException("Ruta de cola inválida");
        Files.deleteIfExists(cola);
        Files.deleteIfExists(meta);
        Files.createFile(meta);
        try (var f = new RandomAccessFile(meta.toFile(),"rw")) {
            f.writeBytes(marca);
            f.getFD().sync();
        }
        limpiar();
        Manifiesto nuevo;
        System.err.println((pack?"PACK":"INDEX")+" H="+h+" "+dat.getName());
        try (var q = ColaTareas.abrir(cola.toFile(),desp)) {
            var grupo = new GrupoTrabajadores(q,h,desp);
            grupo.iniciar();
            try {
                if (pack) nuevo = Compactador.prepararPack(base,origen,grupo,compactar);
                else {
                    var job = CoordinadorTrabajos.ejecutarTrabajo(grupo,tipo,dat,h);
                    if (!job.exitoso()) throw new IOException("INDEX falló "+job,grupo.getErrorFatal());
                    long i = origen.generacionIndices();
                    if (!primero) i=Math.incrementExact(i);
                    nuevo = libre(origen.generacionDatos(),i);
                    for (int t=TIPO_ID;t<=TIPO_SKU;t++)
                        index.fusionar(job.jobId(),job.partes(),t,nuevo.generacionDatos(),nuevo.indice(base,t));
                }
            } finally { grupo.detenerYEsperar(); }
            if (grupo.getErrorFatal()!=null) throw new IOException(grupo.getErrorFatal());
        }
        limpiar();
        return nuevo;
    }

    private void limpiar() throws IOException {
        try (var archivos=Files.newDirectoryStream(tmp)) {
            for (Path p:archivos) {
                String nombre=p.getFileName().toString();
                if (nombre.startsWith("idx-j1-") || nombre.matches("pack-j1-p[0-7]\\.part"))
                    Files.delete(p);
            }
        }
    }

    private Manifiesto libre(long g,long i) {
        for (;;i=Math.incrementExact(i)) {
            var m=new Manifiesto(g,i);
            boolean libre=true;
            for (int t=TIPO_ID;t<=TIPO_SKU;t++)
                libre &= Files.notExists(m.indice(base,t).toPath(),NOFOLLOW_LINKS);
            if (libre) return m;
        }
    }

    public RegistroLeido buscar(long id) throws Exception {
        acceso.entrarLectura();
        try {
            var m=vigente();
            return Buscador.buscarPorId(m.indice(base,TIPO_ID),m.datos(base),m.generacionDatos(),id,CodecDat::leerEn);
        } finally { acceso.salirLectura(); }
    }

    public long consultar(String sku,long desde,long hasta,Buscador.ReceptorResultado receptor) throws Exception {
        acceso.entrarLectura();
        try {
            var m=vigente();
            if (sku!=null) return Buscador.buscarPorSku(m.indice(base,TIPO_SKU),m.datos(base),
                    m.generacionDatos(),sku,CodecDat::leerEn,receptor);
            return Buscador.buscarPorRangoFecha(m.indice(base,TIPO_FECHA),m.datos(base),
                    m.generacionDatos(),desde,hasta,CodecDat::leerEn,receptor);
        } finally { acceso.salirLectura(); }
    }

    public boolean eliminar(long id) throws Exception {
        acceso.entrarMutacion();
        try {
            var m=vigente();
            long offset=Buscador.buscarOffsetPorId(m.indice(base,TIPO_ID),m.generacionDatos(),id);
            if (offset<0) return false;
            try (var dat=new RandomAccessFile(m.datos(base),"rw")) {
                return CodecDat.eliminar(dat,offset,id);
            }
        } finally { acceso.salirMutacion(); }
    }

    public void estado() throws Exception {
        acceso.entrarLectura();
        try {
            System.out.println(base+" "+recuperacion);
            if (actual==null) return;
            System.out.println(actual);
            try (var f=new RandomAccessFile(actual.datos(base),"r")) {
                var c=CodecDat.leerCabecera(f);
                System.out.printf(Locale.ROOT,"%s %d bytes %s %.6f%% eliminados%n",actual.datos(base).getName(),
                        f.length(),c,c.total()==0?0:100.0*c.eliminados()/c.total());
            }
            for (int t=TIPO_ID;t<=TIPO_SKU;t++) {
                var f=actual.indice(base,t);
                System.out.println(f.getName()+" "+f.length()+" bytes");
            }
            if (Files.exists(cola)) {
                if (!Files.isRegularFile(cola,NOFOLLOW_LINKS)) throw new IOException("Cola inválida");
                try (var f=new RandomAccessFile(cola.toFile(),"r")) {
                    long bytes=f.length()-CABECERA_COLA_BYTES;
                    if (bytes<0 || bytes%ENTRADA_COLA_BYTES!=0) throw new IOException("Tamaño de cola inválido");
                    long n=bytes/ENTRADA_COLA_BYTES;
                    System.out.println("Última cola, tareas="+n);
                    for (long i=0;i<n;i++) {
                        f.seek(CABECERA_COLA_BYTES+i*ENTRADA_COLA_BYTES+17);
                        String estado=switch (f.readUnsignedByte()) {
                            case 0 -> "PENDING";
                            case 1 -> "RUNNING";
                            case 2 -> "DONE";
                            case 3 -> "FAILED";
                            default -> "INVÁLIDO";
                        };
                        System.out.println("Parte "+i+" estado="+estado);
                    }
                }
            } else System.out.println("Sin cola");
        } finally { acceso.salirLectura(); }
    }
}
