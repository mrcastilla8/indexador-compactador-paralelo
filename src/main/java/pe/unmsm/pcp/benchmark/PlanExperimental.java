package pe.unmsm.pcp.benchmark;

import java.util.Arrays;
import java.util.Collections;
import java.util.Random;

/** Cuadrado latino balanceado, con etiquetas permutadas de forma reproducible. */
public final class PlanExperimental {
    public static final long SEMILLA = 20261216L;
    private static final int[] PASOS = {0, 1, 3, 2};
    private final Integer[] etiquetas = {1, 2, 4, 8};
    private final int inicio;

    public PlanExperimental(int tamano, boolean pack) {
        if (tamano < 0 || tamano >= 4) throw new IllegalArgumentException("Tamaño fuera del plan");
        Collections.shuffle(Arrays.asList(etiquetas), new Random(SEMILLA));
        inicio = tamano + (pack ? 2 : 0);
    }

    /** Ronda cero para calentamientos. Posiciones de cero a tres. */
    public int hilos(int ronda, int posicion) {
        if (ronda < 0 || ronda > 3 || posicion < 0 || posicion > 3)
            throw new IllegalArgumentException("Ronda o posición inválida");
        return etiquetas[(inicio + ronda + PASOS[posicion]) % 4];
    }
}
