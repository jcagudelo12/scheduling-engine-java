package sched.solver;

import java.util.Arrays;

/**
 * Lo que aún aportarán, como mínimo o como máximo, los cursos sin asignar de un nodo de {@link RankedSearch}: la parte
 * de las cotas que sale de los dominios. Se llama en cada nodo: no asigna memoria.
 */
final class UnassignedCourses {

    private final int n;
    private final int words;
    private final long[][] cost;
    private final int[] seats;
    private final int[] dayMask;
    private final long[][] maxDayMinutes;
    private final int[] additive;
    private final int daysAt;
    private final int gapsAt;
    private final int seatsAt;
    private final boolean needRemaining;
    private final long[][][] domains;
    private final boolean[] assigned;

    /** Por curso, el menor costo de cada componente aditivo en su dominio. */
    final long[][] minAdd;
    private final long[] bestSeats;
    private final long[] fewestDays;
    /** Por nivel y componente, lo que aportarán juntos (ver {@link #aggregate}). */
    final long[][] remaining;
    /** Por nivel y día, los minutos de clase que aún pueden agregar (solo con huecos). */
    final long[][] fill;

    UnassignedCourses(RankingTables tables, long[][][] domains, boolean[] assigned) {
        this.n = assigned.length;
        this.words = tables.groups.words;
        this.cost = tables.cost;
        this.seats = tables.seats;
        this.dayMask = tables.dayMask;
        this.maxDayMinutes = tables.maxDayMinutes;
        this.additive = tables.additive;
        this.daysAt = tables.daysAt;
        this.gapsAt = tables.gapsAt;
        this.seatsAt = tables.seatsAt;
        this.needRemaining = tables.needRemaining;
        this.domains = domains;
        this.assigned = assigned;
        this.minAdd = new long[n][additive.length];
        this.bestSeats = new long[n];
        this.fewestDays = new long[n];
        this.remaining = new long[n + 1][tables.nv];
        this.fill = new long[n + 1][RankingTables.DAYS];
    }

    /**
     * Para cada curso sin asignar, lo mínimo (o máximo) que sus grupos del dominio actual aportan a cada
     * componente: menor costo aditivo, mayor cupo y menos días. Una pasada por los dominios por nodo.
     */
    void scan(int level) {
        if (!needRemaining) {
            return;
        }
        for (int c = 0; c < n; c++) {
            if (assigned[c]) {
                continue;
            }
            long[] mins = minAdd[c];
            for (int a = 0; a < additive.length; a++) {
                mins[a] = Long.MAX_VALUE;
            }
            long maxSeat = Long.MIN_VALUE;
            long minDays = Long.MAX_VALUE;
            long[] d = domains[level][c];
            for (int w = 0; w < words; w++) {
                long bits = d[w];
                while (bits != 0) {
                    int g = (w << 6) + Long.numberOfTrailingZeros(bits);
                    bits &= bits - 1;
                    for (int a = 0; a < additive.length; a++) {
                        mins[a] = Math.min(mins[a], cost[additive[a]][g]);
                    }
                    if (seatsAt >= 0) {
                        maxSeat = Math.max(maxSeat, seats[g]);
                    }
                    if (daysAt >= 0) {
                        minDays = Math.min(minDays, Integer.bitCount(dayMask[g]));
                    }
                }
            }
            bestSeats[c] = maxSeat;
            fewestDays[c] = minDays;
        }
    }

    /**
     * Lo que los cursos sin asignar, salvo {@code v}, aportarán como mínimo a cada componente (ver la
     * documentación de {@link RankedSearch}), en {@link #remaining} y {@link #fill}; a partir de {@link #scan}.
     */
    void aggregate(int level, int v) {
        long[] rem = remaining[level];
        Arrays.fill(rem, 0);
        Arrays.fill(fill[level], 0);
        if (seatsAt >= 0) {
            rem[seatsAt] = Long.MAX_VALUE;
        }
        if (!needRemaining) {
            return;
        }
        for (int c = 0; c < n; c++) {
            if (assigned[c] || c == v) {
                continue;
            }
            for (int a = 0; a < additive.length; a++) {
                rem[additive[a]] += minAdd[c][a];
            }
            if (seatsAt >= 0) {
                rem[seatsAt] = Math.min(rem[seatsAt], bestSeats[c]);
            }
            if (daysAt >= 0) {
                rem[daysAt] = Math.max(rem[daysAt], fewestDays[c]);
            }
            if (gapsAt >= 0) {
                for (int day = 0; day < RankingTables.DAYS; day++) {
                    fill[level][day] += maxDayMinutes[c][day];
                }
            }
        }
    }
}
