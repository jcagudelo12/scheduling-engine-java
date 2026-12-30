package sched.solver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import sched.domain.Section;

/**
 * El mínimo de días con clase de todo el problema y los conjuntos de días por los que {@link RankedSearch} sigue la
 * búsqueda cuando lo prueba (ver ADR 0021). Trabaja aparte: tiene sus propios dominios y su propio estado del tope
 * diario, no cuenta nodos y no toca los de la búsqueda principal.
 */
final class DaySets {

    private final int n;
    private final int words;
    private final int[] dayMask;
    private final ConflictRows conflicts;
    private final Budget budget;
    private final long[][][] floorDomains;
    private final DailyLimit floorDaily;
    private final boolean[] floorAssigned;

    DaySets(int n, int words, int[] dayMask, ConflictRows conflicts, Section[] sections, int dailyCap,
            Segments segments, Budget budget) {
        this.n = n;
        this.words = words;
        this.dayMask = dayMask;
        this.conflicts = conflicts;
        this.budget = budget;
        this.floorDomains = new long[n + 1][n][words];
        this.floorDaily = dailyCap > 0 ? DailyLimit.of(dailyCap, sections, n, segments) : null;
        this.floorAssigned = new boolean[n];
    }

    /**
     * Prueba, desde la raíz (los dominios {@code root}), que ninguna combinación usa menos de {@code w} días: para cada
     * conjunto de {@code w - 1} días (de los que alguna clase usa) se busca una combinación con todos los grupos dentro de
     * él (verificación hacia adelante con el tope diario). Si ninguno la tiene, toda combinación usa al menos {@code w}
     * días. {@code false} también si el tiempo se agotó antes de decidir.
     */
    boolean proveFloor(long[][] root, int w) {
        int present = presentDays();
        if (w <= 1 || Integer.bitCount(present) <= w - 1) {
            return false;
        }
        for (int set = present; ; set = (set - 1) & present) {
            if (Integer.bitCount(set) == w - 1) {
                for (int c = 0; c < n; c++) {
                    copyWithin(root[c], floorDomains[0][c], set);
                }
                Arrays.fill(floorAssigned, false);
                if (floorSearch(0)) {
                    return false;
                }
            }
            if (set == 0) {
                return true;
            }
        }
    }

    /**
     * Los conjuntos de {@code days} días en los que todos los cursos tienen algún grupo de {@code root}, primero los que
     * reúnen más grupos: llenan la lista con combinaciones buenas y la poda empieza antes. {@code scratch} se usa para
     * contar y queda con datos sin sentido.
     */
    List<Integer> covering(long[][] root, long[][] scratch, int days) {
        List<int[]> sets = new ArrayList<>();
        int present = presentDays();
        for (int set = present; ; set = (set - 1) & present) {
            if (Integer.bitCount(set) == days) {
                int total = 0;
                boolean empty = false;
                for (int c = 0; c < n && !empty; c++) {
                    int in = copyWithin(root[c], scratch[c], set);
                    empty = in == 0;
                    total += in;
                }
                if (!empty) {
                    sets.add(new int[] {set, total});
                }
            }
            if (set == 0) {
                break;
            }
        }
        sets.sort((a, b) -> Integer.compare(b[1], a[1]));
        return sets.stream().map(entry -> entry[0]).toList();
    }

    /** Deja en {@code target}, por curso, los grupos de {@code root} cuyos días caben en {@code set}. */
    void restrict(long[][] root, long[][] target, int set) {
        for (int c = 0; c < n; c++) {
            copyWithin(root[c], target[c], set);
        }
    }

    /** Días con clase en algún grupo del problema (un bit por día). */
    private int presentDays() {
        int present = 0;
        for (int mask : dayMask) {
            present |= mask;
        }
        return present;
    }

    /** Copia en {@code to} los grupos de {@code from} cuyos días caben en {@code allowed}; devuelve cuántos son. */
    private int copyWithin(long[] from, long[] to, int allowed) {
        int count = 0;
        for (int i = 0; i < words; i++) {
            long x = from[i];
            long keep = x;
            while (x != 0) {
                int g = (i << 6) + Long.numberOfTrailingZeros(x);
                x &= x - 1;
                if ((dayMask[g] & ~allowed) != 0) {
                    keep &= ~(1L << g);
                }
            }
            to[i] = keep;
            count += Long.bitCount(keep);
        }
        return count;
    }

    /** {@code true} si hay una combinación completa con los dominios {@code floorDomains[level]} (o no se pudo decidir). */
    private boolean floorSearch(int level) {
        if (budget.expired()) {
            return true;
        }
        if (level == n) {
            return true;
        }
        boolean[] done = floorAssigned;
        int v = -1;
        int best = Integer.MAX_VALUE;
        for (int c = 0; c < n; c++) {
            if (done[c]) {
                continue;
            }
            int card = 0;
            for (long x : floorDomains[level][c]) {
                card += Long.bitCount(x);
            }
            if (card == 0) {
                return false;
            }
            if (card < best) {
                best = card;
                v = c;
            }
        }
        long[] dv = floorDomains[level][v];
        for (int i = 0; i < words; i++) {
            long x = dv[i];
            while (x != 0) {
                int g = (i << 6) + Long.numberOfTrailingZeros(x);
                x &= x - 1;
                if (floorDaily != null && !floorDaily.fits(level, g)) {
                    continue;
                }
                if (!conflicts.forwardCheck(floorDomains[level], floorDomains[level + 1], done, v, g, floorDaily, level)) {
                    continue;
                }
                done[v] = true;
                boolean found = floorSearch(level + 1);
                done[v] = false;
                if (found) {
                    return true;
                }
            }
        }
        return false;
    }
}
