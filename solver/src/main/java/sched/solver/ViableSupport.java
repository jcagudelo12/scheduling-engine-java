package sched.solver;

/**
 * Poda por soporte de la cola larga de {@link RankedSearch}: un nodo no sirve si, contando solo los grupos que aún
 * pueden mejorar (o igualar) a la peor en el primer criterio y que conviven con alguno así en cada otro curso, algún
 * curso se queda sin ninguno. Lee el estado de la búsqueda; solo escribe en sus conjuntos de trabajo.
 */
final class ViableSupport {

    private final int n;
    private final int words;
    private final int[] kind;
    private final long[][] cost;
    private final int[] seats;
    private final int[] dayMask;
    private final long[][] value;
    private final int[] mask;
    private final int[] minSeats;
    private final long[][] minAdd;
    private final long[][][] domains;
    private final boolean[] assigned;
    private final ConflictRows conflicts;
    private final DailyLimit daily;
    private final RankedTop best;
    /** Por curso, los grupos viables del nodo que se está revisando. */
    private final long[][] viable;

    ViableSupport(
            RankingTables tables,
            long[][] value,
            int[] mask,
            int[] minSeats,
            long[][] minAdd,
            long[][][] domains,
            boolean[] assigned,
            ConflictRows conflicts,
            DailyLimit daily,
            RankedTop best) {
        this.n = assigned.length;
        this.words = tables.groups.words;
        this.kind = tables.kind;
        this.cost = tables.cost;
        this.seats = tables.seats;
        this.dayMask = tables.dayMask;
        this.value = value;
        this.mask = mask;
        this.minSeats = minSeats;
        this.minAdd = minAdd;
        this.domains = domains;
        this.assigned = assigned;
        this.conflicts = conflicts;
        this.daily = daily;
        this.best = best;
        this.viable = new long[n][words];
    }

    /**
     * Con la lista llena ({@code full}), {@code false} si ninguna combinación de este nodo puede mejorar a la peor (o
     * igualarla en el primer criterio). Se arma, por curso sin asignar, el conjunto de grupos "viables" para el primer
     * criterio (los que aún caben en la cota: costo aditivo, días o cupo) y se descartan los que no tienen un grupo
     * viable compatible en cada otro curso (una pasada) o que no caben en el tope diario con lo que aportan los demás.
     * Si un curso se queda sin ninguno, o el costo mínimo que suman los viables ya pasa de la peor, el nodo no sirve.
     * No toca los dominios de la búsqueda: el resultado y el orden de exploración son los de siempre.
     */
    boolean improvable(int level, boolean full) {
        // Sin la lista llena cualquier combinación sirve: solo se comprueba que el nodo pueda completarse.
        long worst = full ? best.worst().vector[0] : Long.MAX_VALUE / 4;
        int first = full ? kind[0] : -1;
        boolean additiveFirst = first == RankingTables.LEAD || first == RankingTables.AVOID;
        long slack = 0;
        if (additiveFirst) {
            long sum = 0;
            for (int c = 0; c < n; c++) {
                if (!assigned[c]) {
                    sum += minAdd[c][0];
                }
            }
            slack = worst - value[level][0] - sum;
            if (slack < 0) {
                return false;
            }
        }
        for (int c = 0; c < n; c++) {
            if (assigned[c]) {
                continue;
            }
            long[] bits = viable[c];
            long[] d = domains[level][c];
            for (int w = 0; w < words; w++) {
                long x = d[w];
                long keep = x;
                while (x != 0) {
                    int g = (w << 6) + Long.numberOfTrailingZeros(x);
                    x &= x - 1;
                    boolean ok = switch (first) {
                        case RankingTables.LEAD, RankingTables.AVOID -> cost[0][g] - minAdd[c][0] <= slack;
                        case RankingTables.DAYS_KIND -> Integer.bitCount(mask[level] | dayMask[g]) <= worst;
                        case RankingTables.SEATS -> -(long) Math.min(minSeats[level], seats[g]) <= worst;
                        default -> true;
                    };
                    if (!ok) {
                        keep &= ~(1L << g);
                    }
                }
                bits[w] = keep;
            }
        }
        if (daily != null) {
            daily.begin();
            for (int c = 0; c < n; c++) {
                if (!assigned[c] && !daily.restrictAt(level, viable[c])) {
                    return false;
                }
            }
            if (!daily.feasibleAt(level)) {
                return false;
            }
        }
        long total = 0;
        for (int c = 0; c < n; c++) {
            if (assigned[c]) {
                continue;
            }
            long[] bits = viable[c];
            long min = Long.MAX_VALUE;
            for (int w = 0; w < words; w++) {
                long b = bits[w];
                while (b != 0) {
                    int g = (w << 6) + Long.numberOfTrailingZeros(b);
                    b &= b - 1;
                    if (!conflicts.hasSupport(c, conflicts.of(g), assigned, viable)) {
                        bits[w] &= ~(1L << g);
                    } else if (additiveFirst && cost[0][g] < min) {
                        min = cost[0][g];
                    } else if (!additiveFirst) {
                        min = 0;
                    }
                }
            }
            if (min == Long.MAX_VALUE) {
                return false;
            }
            total += min;
        }
        return !additiveFirst || value[level][0] + total <= worst;
    }
}
