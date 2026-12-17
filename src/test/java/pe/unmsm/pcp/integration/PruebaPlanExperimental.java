package pe.unmsm.pcp.integration;

import pe.unmsm.pcp.benchmark.PlanExperimental;

public final class PruebaPlanExperimental {
    public static void main(String[] args) {
        for (boolean pack:new boolean[]{false,true}) {
            int[][] oficiales=new int[4][4];
            for (int k=0;k<4;k++) {
                var plan=new PlanExperimental(k,pack);
                var copia=new PlanExperimental(k,pack);
                boolean[][] visto=new boolean[4][4];
                boolean[][] pares=new boolean[4][4];
                boolean[] caliente=new boolean[4];
                System.out.print((pack?"PACK ":"INDEX ")+k);
                for (int ronda=0;ronda<4;ronda++) {
                    int anterior=-1, mascara=0;
                    System.out.print(" | ");
                    for (int p=0;p<4;p++) {
                        int h=plan.hilos(ronda,p);
                        System.out.print(h);
                        if (h!=copia.hilos(ronda,p) || h<1 || h>8 || Integer.bitCount(h)!=1)
                            throw new AssertionError("Plan inválido");
                        int i=Integer.numberOfTrailingZeros(h);
                        if (visto[i][p] || (mascara & h)!=0) throw new AssertionError("Posición repetida");
                        visto[i][p]=true;
                        mascara|=h;
                        if (ronda==0) caliente[i]=true;
                        else {
                            if (!caliente[i]) throw new AssertionError("Falta calentamiento");
                            oficiales[i][p]++;
                        }
                        if (anterior>=0) {
                            if (pares[anterior][i]) throw new AssertionError("Par repetido");
                            pares[anterior][i]=true;
                        }
                        anterior=i;
                    }
                    if (mascara!=15) throw new AssertionError("Ronda incompleta");
                }
                System.out.println();
            }
            for (int[] posiciones:oficiales)
                for (int n:posiciones) if (n!=3) throw new AssertionError("Sesgo de posición");
        }
        System.out.println("PASS 32 calentamientos y 96 turnos oficiales equilibrados");
    }
}
