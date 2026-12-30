package sched.solver;

/**
 * La prueba, por nodo y por hijo, de que ninguna combinación usa menos días con clase que la peor guardada (ver ADR
 * 0017), y lo que se va sabiendo con ella: los grupos que quedan por nivel y los días mínimos probados. Lee el estado de
 * {@link RankedSearch}; se crea solo cuando la búsqueda activa las podas de la cola larga.
 */
final class DayProof {

    private final int n;
    private final int words;
    private final int[] dayMask;
    private final int[] mask;
    private final long[][][] domains;
    private final boolean[] assigned;
    private final ConflictRows conflicts;
    private final DailyLimit daily;
    /** Por nivel, los grupos de cada curso que caben en menos días que la peor (ver {@link #noDaysBelow}). */
    private final long[][][] daysSets;
    /** Por nivel, si {@code daysSets} quedó calculado y con qué {@code w}. */
    private final boolean[] daysStored;
    private final int[] daysW;
    /** Por nivel, {@code W} tal que se probó que ninguna combinación del nodo usa menos de {@code W} días (0 si no se sabe). */
    private final long[] daysProven;
    /** Días mínimos que se probó que usa cualquier combinación (0 = no se sabe), ver {@link DaySets#proveFloor}. */
    private int floor;

    DayProof(
            int words,
            int[] dayMask,
            int[] mask,
            long[][][] domains,
            boolean[] assigned,
            ConflictRows conflicts,
            DailyLimit daily) {
        this.n = assigned.length;
        this.words = words;
        this.dayMask = dayMask;
        this.mask = mask;
        this.domains = domains;
        this.assigned = assigned;
        this.conflicts = conflicts;
        this.daily = daily;
        this.daysSets = new long[n + 1][n][words];
        this.daysStored = new boolean[n + 1];
        this.daysProven = new long[n + 1];
        this.daysW = new int[n + 1];
    }

    /** Olvida lo del nodo anterior de este nivel: se llama al entrar a un nodo. */
    void enter(int level) {
        daysStored[level] = false;
        daysProven[level] = 0;
    }

    /** Anota que se probó el mínimo de días de todo el problema. */
    void floor(int days) {
        floor = days;
    }

    /** Anota que ninguna combinación del nodo usa menos de {@code w} días. */
    void proven(int level, int w) {
        daysProven[level] = w;
    }

    /** Días que usa como mínimo cualquier combinación del nodo, según lo probado (0 = no se sabe). */
    long provenDays(int level) {
        return Math.max(daysProven[level], floor);
    }

    /** {@code true} si el nodo dejó sus conjuntos con una {@code w} no menor, así que sus hijos pueden partir de ellos. */
    boolean storedFor(int level, long w) {
        return daysStored[level] && w <= daysW[level];
    }

    /**
     * {@code true} si se prueba que ninguna combinación del nodo usa menos de {@code w} días con clase (la {@code w} es
     * la de la peor de las {@code k}). La cota barata de días ({@link UnassignedCourses#aggregate}) casi nunca llega a eso: un
     * grupo cualquiera siempre cabe "en menos días" si se ignoran los cruces y el tope diario. Aquí se arma, por curso
     * sin asignar, el conjunto de grupos que caben en {@code w - 1} días con los ya elegidos y en el tope diario (con lo
     * menos que aportan los demás cursos, como {@link DailyLimit}), y se descartan los que no tienen un grupo así
     * compatible en cada otro curso (una pasada, como {@link ViableSupport#improvable}). Si algún curso se queda sin
     * ninguno, no hay combinación con menos de {@code w} días. Los conjuntos que quedan ({@code daysSets}) contienen a
     * los de cualquier hijo del nodo, y {@link #childNoDaysBelow} parte de ellos.
     */
    boolean noDaysBelow(int level, int w) {
        int limit = w - 1;
        long[][] sets = daysSets[level];
        daysStored[level] = false;
        for (int c = 0; c < n; c++) {
            if (assigned[c]) {
                continue;
            }
            long[] bits = sets[c];
            long[] d = domains[level][c];
            long any = 0;
            for (int word = 0; word < words; word++) {
                long x = d[word];
                long keep = x;
                while (x != 0) {
                    int g = (word << 6) + Long.numberOfTrailingZeros(x);
                    x &= x - 1;
                    if (Integer.bitCount(mask[level] | dayMask[g]) > limit) {
                        keep &= ~(1L << g);
                    }
                }
                bits[word] = keep;
                any |= keep;
            }
            if (any == 0) {
                return true;
            }
        }
        if (daily != null) {
            daily.begin();
            for (int c = 0; c < n; c++) {
                if (!assigned[c] && !daily.restrictAt(level, sets[c])) {
                    return true;
                }
            }
            if (!daily.feasibleAt(level)) {
                return true;
            }
        }
        for (int c = 0; c < n; c++) {
            if (assigned[c]) {
                continue;
            }
            long[] bits = sets[c];
            long any = 0;
            for (int word = 0; word < words; word++) {
                long x = bits[word];
                while (x != 0) {
                    int g = (word << 6) + Long.numberOfTrailingZeros(x);
                    x &= x - 1;
                    if (!conflicts.hasSupport(c, conflicts.of(g), assigned, sets)) {
                        bits[word] &= ~(1L << g);
                    }
                }
                any |= bits[word];
            }
            if (any == 0) {
                return true;
            }
        }
        daysStored[level] = true;
        daysW[level] = w;
        return false;
    }

    /**
     * Como {@link #noDaysBelow} pero para el hijo que elige {@code g} para {@code v}, antes de crearlo: parte de los grupos
     * que el padre ya dejó como viables (que caben en menos de {@code w} días y tienen soporte), les quita los que chocan con
     * {@code g} y vuelve a exigir los días con los de {@code g}. Como esos conjuntos contienen a los del hijo, si algún
     * curso se queda sin grupos tampoco hay combinación del hijo con menos de {@code w} días. Requiere que
     * {@code apply(level, g)} ya se haya hecho (días y carga del tope) y que el padre tenga sus conjuntos
     * ({@link #storedFor}).
     */
    boolean childNoDaysBelow(int level, int v, int g, int w) {
        int limit = w - 1;
        int next = level + 1;
        long[][] sets = daysSets[next];
        long[][] parent = daysSets[level];
        long[] conf = conflicts.of(g);
        int maskNow = mask[next];
        assigned[v] = true;
        try {
            for (int c = 0; c < n; c++) {
                if (assigned[c]) {
                    continue;
                }
                long[] bits = sets[c];
                long[] up = parent[c];
                long any = 0;
                for (int word = 0; word < words; word++) {
                    long x = up[word] & ~conf[word];
                    long keep = x;
                    while (x != 0) {
                        int h = (word << 6) + Long.numberOfTrailingZeros(x);
                        x &= x - 1;
                        if (Integer.bitCount(maskNow | dayMask[h]) > limit) {
                            keep &= ~(1L << h);
                        }
                    }
                    bits[word] = keep;
                    any |= keep;
                }
                if (any == 0) {
                    return true;
                }
            }
            if (daily != null) {
                daily.begin();
                for (int c = 0; c < n; c++) {
                    if (!assigned[c] && !daily.restrictAt(next, sets[c])) {
                        return true;
                    }
                }
                if (!daily.feasibleAt(next)) {
                    return true;
                }
            }
            for (int c = 0; c < n; c++) {
                if (assigned[c]) {
                    continue;
                }
                long[] bits = sets[c];
                long any = 0;
                for (int word = 0; word < words; word++) {
                    long x = bits[word];
                    while (x != 0) {
                        int h = (word << 6) + Long.numberOfTrailingZeros(x);
                        x &= x - 1;
                        if (!conflicts.hasSupport(c, conflicts.of(h), assigned, sets)) {
                            bits[word] &= ~(1L << h);
                        }
                    }
                    any |= bits[word];
                }
                if (any == 0) {
                    return true;
                }
            }
            return false;
        } finally {
            assigned[v] = false;
        }
    }
}
