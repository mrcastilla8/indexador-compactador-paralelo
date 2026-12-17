package pe.unmsm.pcp.app;

import java.io.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;
import pe.unmsm.pcp.contracts.RegistroLeido;

public final class Main {
    private static final String AYUDA = """
        Main [--repo directorio] [comando]   (sin comando abre consola)
        IMPORTAR "archivo.xlsx" [H] | INDEX [H] | PACK [H]   H=1,2,4,8 (4 por defecto)
        BUSCAR_ID id | ELIMINAR id | BUSCAR_SKU código [límite]
        BUSCAR_FECHA desde [hasta] [--limite N]   día ISO o instante UTC con Z, inclusivo
        BENCHMARK "archivo.xlsx" [salida]
        ESTADO | AYUDA | SALIR
        """;
    private final Repositorio repo;

    private Main(Path ruta) throws Exception { repo=new Repositorio(ruta); }

    public static void main(String[] args) {
        try {
            int i=args.length>0 && args[0].equals("--repo") ? 2 : 0;
            if (i>args.length) throw new IllegalArgumentException(AYUDA);
            if (args.length>i && args[i].equalsIgnoreCase("AYUDA")) {
                System.out.print(AYUDA);
                return;
            }
            Main cli=new Main(Path.of(i==0?"repositorio-ventas":args[1]));
            if (args.length>i) cli.orden(Arrays.copyOfRange(args,i,args.length));
            else cli.consola();
        } catch (Exception e) {
            System.err.println("Error de ejecución "+e);
            System.exit(1);
        }
    }

    private void consola() throws Exception {
        System.out.print(AYUDA);
        var in=new BufferedReader(new InputStreamReader(System.in));
        var token=Pattern.compile("\"([^\"]*)\"|([^\\s\"]+)");
        while (true) {
            System.out.print("> ");
            String linea=in.readLine();
            if (linea==null) return;
            try {
                if (linea.chars().filter(c->c=='"').count()%2!=0) throw new IllegalArgumentException("Falta cerrar comillas");
                String[] a=token.matcher(linea).results().map(r->r.group(1)==null?r.group(2):r.group(1)).toArray(String[]::new);
                if (a.length>0 && !orden(a)) return;
            } catch (InterruptedException e) { throw e; }
            catch (Exception e) { System.err.println("Error "+e); }
        }
    }

    private static void validar(String[] a,int min,int max) {
        if (a.length<min || a.length>max) throw new IllegalArgumentException(AYUDA);
    }

    private static int positivo(String s) {
        int n=Integer.parseInt(s);
        if (n<1) throw new IllegalArgumentException("Se requiere entero positivo");
        return n;
    }

    private static long fecha(String s,boolean fin) {
        if (s.contains("T")) return Instant.parse(s).toEpochMilli();
        return LocalDate.parse(s).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()+(fin?86399999:0);
    }

    private static void mostrar(RegistroLeido l) {
        if (l==null) { System.out.println("Sin coincidencias"); return; }
        var r=l.getRegistro();
        System.out.printf("ID=%d %s cantidad=%d GBP %s SKU=%s cliente=%s ACTIVO offset=%d%n",
                r.getVentaLineaId(),Instant.ofEpochMilli(r.getFechaEpochMillis()),r.getCantidad(),
                BigDecimal.valueOf(r.getTotalCentavos(),2),r.getSku(),r.getCliente(),l.getOffset());
    }

    private boolean orden(String[] a) throws Exception {
        String op=a[0].toUpperCase(Locale.ROOT);
        switch (op) {
            case "SALIR" -> { validar(a,1,1); return false; }
            case "AYUDA" -> System.out.print(AYUDA);
            case "BENCHMARK" -> {
                validar(a,2,3);
                pe.unmsm.pcp.benchmark.Benchmark.ejecutar(Path.of(a[1]),Path.of(a.length==3?a[2]:"out/benchmark"));
            }
            case "ESTADO" -> { validar(a,1,1); repo.estado(); }
            case "IMPORTAR" -> {
                validar(a,2,3);
                repo.importar(Path.of(a[1]),a.length==3?positivo(a[2]):4);
            }
            case "INDEX","PACK" -> {
                validar(a,1,2);
                repo.ejecutar(op.equals("PACK"),a.length==2?positivo(a[1]):4);
            }
            case "BUSCAR_ID","ELIMINAR" -> {
                validar(a,2,2);
                long id=Long.parseLong(a[1]);
                if (id<=0) throw new IllegalArgumentException("ID positivo requerido");
                if (op.equals("ELIMINAR")) System.out.println(repo.eliminar(id)?"Eliminado":"ID ausente o eliminado");
                else mostrar(repo.buscar(id));
            }
            case "BUSCAR_FECHA","BUSCAR_SKU" -> {
                boolean sku=op.equals("BUSCAR_SKU");
                boolean limite=!sku && a.length>=4 && a[a.length-2].equals("--limite");
                validar(a,limite?4:2,limite?5:3);
                int max=limite || (sku && a.length==3)?positivo(a[a.length-1]):20;
                long[] impresos={0};
                long n=repo.consultar(sku?a[1]:null,sku?0:fecha(a[1],false),
                        sku?0:fecha(a[limite?a.length-3:a.length-1],true),
                        r->{ if (impresos[0]++<max) mostrar(r); });
                System.out.println("Coincidencias="+n+" límite="+max);
            }
            default -> throw new IllegalArgumentException(AYUDA);
        }
        return true;
    }
}
