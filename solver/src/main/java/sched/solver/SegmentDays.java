package sched.solver;

import sched.domain.WeekSpans;

/**
 * Las clases elegidas de {@link RankedSearch} cuando hay tramos (ADR 0025): como su estado de huecos y cambios de sede,
 * pero uno por cada conjunto de vigentes. El valor de una combinación es el del peor tramo, donde un tramo suyo es cada
 * lapso seguido en que no cambian sus grupos vigentes.
 *
 * <p><b>Cotas.</b> Los tramos de la solicitud (los de todos los candidatos) caben cada uno dentro de un tramo de
 * cualquier combinación, con los mismos grupos de ella vigentes y los mismos días o menos. Por eso el peor de los
 * tramos de la solicitud es cota inferior del peor de la combinación, y en cada uno valen las cotas de una semana
 * (cambios de sede, monótonos; huecos, menos lo que aún se puede llenar). En una combinación completa el valor exacto
 * une los tramos seguidos en que sus grupos no cambian ({@link #exactGaps}, {@link #exactChanges}).
 *
 * <p>Un grupo solo se anota en un conjunto de vigentes y un día si ese conjunto tiene fechas de ese día: ahí dos grupos
 * elegidos coinciden en una fecha y por eso sus clases no se solapan.
 */
final class SegmentDays {

    private static final int DAYS = RankingTables.DAYS;

    private final Segments segments;
    private final WeekSpans[] spans;
    private final int[] campus;
    private final int dailyCap;
    // Por conjunto de vigentes y día: las clases ordenadas por inicio.
    private final int[][][] starts;
    private final int[][][] ends;
    private final int[][][] campuses;
    private final int[][] count;
    private final long[][] busy;
    private final long[][] changes;

    SegmentDays(Segments segments, WeekSpans[] spans, int[] campus, int capacity, int dailyCap) {
        this.segments = segments;
        this.spans = spans;
        this.campus = campus;
        this.dailyCap = dailyCap;
        int profiles = segments.active.length;
        this.starts = new int[profiles][DAYS][capacity];
        this.ends = new int[profiles][DAYS][capacity];
        this.campuses = new int[profiles][DAYS][capacity];
        this.count = new int[profiles][DAYS];
        this.busy = new long[profiles][DAYS];
        this.changes = new long[profiles][DAYS];
    }

    void apply(int g) {
        WeekSpans w = spans[g];
        for (int p = 0; p < count.length; p++) {
            if (!segments.active[p][g]) {
                continue;
            }
            for (int i = 0; i < w.count(); i++) {
                int d = WeekSpans.dayOf(w.start(i));
                if ((segments.profileDays[p] & 1 << d) != 0) {
                    insert(p, d, w.start(i), w.end(i), campus[g]);
                }
            }
        }
    }

    void undo(int g) {
        WeekSpans w = spans[g];
        for (int p = 0; p < count.length; p++) {
            if (!segments.active[p][g]) {
                continue;
            }
            for (int i = 0; i < w.count(); i++) {
                int d = WeekSpans.dayOf(w.start(i));
                if ((segments.profileDays[p] & 1 << d) != 0) {
                    remove(p, d, w.start(i), w.end(i));
                }
            }
        }
    }

    private void insert(int p, int d, int start, int end, int campusId) {
        int c = count[p][d];
        int[] st = starts[p][d];
        int at = c;
        while (at > 0 && st[at - 1] > start) {
            at--;
        }
        System.arraycopy(st, at, st, at + 1, c - at);
        System.arraycopy(ends[p][d], at, ends[p][d], at + 1, c - at);
        System.arraycopy(campuses[p][d], at, campuses[p][d], at + 1, c - at);
        st[at] = start;
        ends[p][d][at] = end;
        campuses[p][d][at] = campusId;
        count[p][d] = c + 1;
        busy[p][d] += end - start;
        changes[p][d] += changesAt(p, d, at);
    }

    private void remove(int p, int d, int start, int end) {
        int c = count[p][d];
        int[] st = starts[p][d];
        int at = 0;
        while (st[at] != start) {
            at++;
        }
        changes[p][d] -= changesAt(p, d, at);
        System.arraycopy(st, at + 1, st, at, c - at - 1);
        System.arraycopy(ends[p][d], at + 1, ends[p][d], at, c - at - 1);
        System.arraycopy(campuses[p][d], at + 1, campuses[p][d], at, c - at - 1);
        count[p][d] = c - 1;
        busy[p][d] -= end - start;
    }

    /** Cambios de sede que agrega la clase de la posición {@code at} a las que la rodean. */
    private int changesAt(int p, int d, int at) {
        int[] cp = campuses[p][d];
        boolean previous = at > 0;
        boolean next = at < count[p][d] - 1;
        int added = 0;
        if (previous && cp[at - 1] != cp[at]) {
            added++;
        }
        if (next && cp[at + 1] != cp[at]) {
            added++;
        }
        if (previous && next && cp[at - 1] != cp[at + 1]) {
            added--;
        }
        return added;
    }

    private long gapOf(int p, int d) {
        int c = count[p][d];
        return c < 2 ? 0 : ends[p][d][c - 1] - starts[p][d][0] - busy[p][d];
    }

    /** Huecos del peor tramo de la solicitud con lo elegido hasta ahora. */
    long gaps() {
        return gapBound(null);
    }

    /**
     * Cota inferior de los huecos: en cada tramo, el hueco de cada día menos lo que los cursos restantes aún pueden
     * llenar ({@code fill}, por día; {@code null} = nada), sin pasar de lo que queda del tope diario.
     */
    long gapBound(long[] fill) {
        long worst = 0;
        for (int i = 0; i < segments.boundProfile.length; i++) {
            int p = segments.boundProfile[i];
            long sum = 0;
            for (int days = segments.boundDays[i]; days != 0; days &= days - 1) {
                int d = Integer.numberOfTrailingZeros(days);
                long f = fill == null ? 0 : fill[d];
                if (dailyCap > 0) {
                    f = Math.min(f, Math.max(0, dailyCap - busy[p][d]));
                }
                sum += Math.max(0, gapOf(p, d) - f);
            }
            worst = Math.max(worst, sum);
        }
        return worst;
    }

    /** Cambios de sede del peor tramo de la solicitud con lo elegido hasta ahora. */
    long changes() {
        long worst = 0;
        for (int i = 0; i < segments.boundProfile.length; i++) {
            int p = segments.boundProfile[i];
            long sum = 0;
            for (int days = segments.boundDays[i]; days != 0; days &= days - 1) {
                sum += changes[p][Integer.numberOfTrailingZeros(days)];
            }
            worst = Math.max(worst, sum);
        }
        return worst;
    }

    long exactGaps(int[] chosen) {
        return exact(chosen, true);
    }

    long exactChanges(int[] chosen) {
        return exact(chosen, false);
    }

    /** El peor tramo de la combinación completa {@code chosen}. */
    private long exact(int[] chosen, boolean gaps) {
        long worst = 0;
        int pieces = segments.pieceProfile.length;
        int i = 0;
        while (i < pieces) {
            int seen = 0;
            long sum = 0;
            int j = i;
            do {
                int p = segments.pieceProfile[j];
                for (int days = segments.pieceDays[j] & ~seen; days != 0; days &= days - 1) {
                    int d = Integer.numberOfTrailingZeros(days);
                    sum += gaps ? gapOf(p, d) : changes[p][d];
                }
                seen |= segments.pieceDays[j];
                j++;
            } while (j < pieces && sameChosen(chosen, segments.pieceProfile[i], segments.pieceProfile[j]));
            worst = Math.max(worst, sum);
            i = j;
        }
        return worst;
    }

    private boolean sameChosen(int[] chosen, int a, int b) {
        for (int g : chosen) {
            if (segments.active[a][g] != segments.active[b][g]) {
                return false;
            }
        }
        return true;
    }
}
