package sched.solver;

import sched.domain.WeekSpans;

/**
 * Grupos equivalentes de un mismo curso: los que tienen exactamente las mismas franjas y los mismos valores en todo
 * lo que la búsqueda mira (sede, cupo, costos...; el solver de un solo costo solo mira las franjas, ver allí). Intercambiar uno por otro no cambia ningún cruce, ningún tope ni
 * ningún puntaje, así que si la búsqueda ya exploró uno sin conseguir nada, explorar su equivalente tampoco
 * consigue nada (ver {@code ForwardCheckingSolver} y {@code RankedSearch}).
 *
 * <p>Se calcula solo cuando una búsqueda lleva muchos nodos seguidos sin conseguir nada: el caso común (decenas de
 * nodos) y las búsquedas que avanzan no pagan nada.
 */
final class Equivalence {

    /**
     * Nodos seguidos sin guardar ninguna combinación a partir de los cuales una búsqueda activa las podas de la cola
     * larga. Una búsqueda que avanza (que sigue encontrando combinaciones) y el caso común no llegan.
     */
    static final long AFTER_NODES = 200;

    /**
     * Tras estas revisiones de soporte, si cortaron menos de una por cada {@link #USEFUL_RATIO}, la búsqueda deja de
     * hacerlas: en ese problema no compensan (las equivalencias siguen).
     */
    static final int USEFUL_AFTER = 256;

    static final int USEFUL_RATIO = 4;

    /**
     * Candidatos mínimos para activar las podas de la cola larga: con menos (dominios de pocos grupos) cuestan más de
     * lo que recortan (medido en el escenario sintético, de 34 a 49 candidatos en la cola: hasta +16 % de tiempo sin
     * recortar nodos).
     */
    static final int MIN_SECTIONS = 64;

    private Equivalence() {
    }

    /**
     * Clase de cada grupo (los grupos equivalentes comparten número; números distintos entre cursos), o {@code null} si
     * ningún grupo tiene un equivalente. {@code keys} son los valores adicionales que deben coincidir.
     */
    static int[] classes(int[][] order, WeekSpans[] spans, long[]... keys) {
        int[] of = new int[spans.length];
        int next = 0;
        boolean duplicates = false;
        for (int[] groups : order) {
            int[] reps = new int[groups.length];
            int count = 0;
            for (int g : groups) {
                int found = -1;
                for (int r = 0; r < count && found < 0; r++) {
                    if (same(reps[r], g, spans, keys)) {
                        found = r;
                    }
                }
                if (found >= 0) {
                    of[g] = of[reps[found]];
                    duplicates = true;
                } else {
                    reps[count++] = g;
                    of[g] = next++;
                }
            }
        }
        return duplicates ? of : null;
    }

    private static boolean same(int a, int b, WeekSpans[] spans, long[][] keys) {
        for (long[] key : keys) {
            if (key[a] != key[b]) {
                return false;
            }
        }
        return spans[a].equals(spans[b]);
    }
}
