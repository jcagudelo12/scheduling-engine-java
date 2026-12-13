package sched.solver;

import sched.domain.WeekSpans;

/** Construcción de la fila de cruces de un grupo, compartida por {@link RankedSearch} y {@link ForwardCheckingSolver}. */
final class ConflictRows {

    private ConflictRows() {}

    /** Fila de cruces de {@code g}: los grupos de otros cursos cuyas franjas se solapan con las suyas. */
    static long[] of(int g, WeekSpans[] spans, int[] courseOf, int words, ForwardCheckingSolver.Stats stats) {
        stats.conflictRows++;
        long[] row = new long[words];
        WeekSpans mine = spans[g];
        int course = courseOf[g];
        for (int b = 0; b < spans.length; b++) {
            if (courseOf[b] != course && mine.overlaps(spans[b])) {
                row[b >>> 6] |= 1L << b;
            }
        }
        return row;
    }
}
