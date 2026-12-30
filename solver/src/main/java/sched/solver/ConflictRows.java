package sched.solver;

import sched.domain.DateRange;
import sched.domain.WeekSpans;

/**
 * Los cruces entre grupos de cursos distintos, y lo que las búsquedas deducen de ellos sobre sus dominios (bitsets de
 * grupos, uno por curso). Con fechas, dos grupos se cruzan solo si además coinciden en una fecha de ese día de la
 * semana (ADR 0025). La fila de un grupo se calcula la primera vez que se pide, no antes: cuesta una comparación
 * con cada candidato y la mayoría de los grupos nunca se prueban. La comparten {@link ForwardCheckingSolver} y
 * {@link RankedSearch}. Una instancia por búsqueda.
 */
final class ConflictRows {

    /** La fila {@code g} es null hasta que se pide. */
    private final long[][] rows;
    private final WeekSpans[] spans;
    private final int[] courseOf;
    private final int words;
    private final ForwardCheckingSolver.Stats stats;

    /** Las fechas de los grupos; {@code null} si ningún candidato las tiene. */
    private final Segments dates;

    ConflictRows(WeekSpans[] spans, int[] courseOf, int words, ForwardCheckingSolver.Stats stats, Segments segments) {
        this.dates = segments;
        this.rows = new long[spans.length][];
        this.spans = spans;
        this.courseOf = courseOf;
        this.words = words;
        this.stats = stats;
    }

    /** Fila de cruces de {@code g}: los grupos de otros cursos cuyas franjas se solapan con las suyas. */
    long[] of(int g) {
        long[] row = rows[g];
        return row != null ? row : build(g);
    }

    private long[] build(int g) {
        if (dates != null) {
            return buildOnDates(g);
        }
        stats.conflictRows++;
        long[] row = new long[words];
        WeekSpans mine = spans[g];
        int course = courseOf[g];
        for (int b = 0; b < spans.length; b++) {
            if (courseOf[b] != course && mine.overlaps(spans[b])) {
                row[b >>> 6] |= 1L << b;
            }
        }
        rows[g] = row;
        return row;
    }

    /** La fila de {@code g} cuando hay fechas. */
    private long[] buildOnDates(int g) {
        stats.conflictRows++;
        long[] row = new long[words];
        int course = courseOf[g];
        for (int b = 0; b < spans.length; b++) {
            if (courseOf[b] != course && clashOnDates(g, b)) {
                row[b >>> 6] |= 1L << b;
            }
        }
        rows[g] = row;
        return row;
    }

    /** Solapamiento en un día de la semana que caiga en alguna fecha común a los dos grupos. */
    private boolean clashOnDates(int a, int b) {
        int days = dates.commonDays(a, b);
        return days == DateRange.ALL_WEEKDAYS
                ? spans[a].overlaps(spans[b])
                : days != 0 && spans[a].overlaps(spans[b], days);
    }

    /**
     * Verificación hacia adelante al elegir {@code g} para el curso {@code v}: deja en {@code to} los dominios
     * {@code from} de los demás cursos sin asignar, sin los grupos que chocan con {@code g} ni, con tope diario, los
     * que ya no caben (requiere que {@code daily} ya tenga anotado {@code g} en {@code level}). {@link RankedSearch}
     * tiene su propia copia de este bucle, por velocidad: un cambio aquí va también allá.
     *
     * @return {@code false} si algún curso se queda sin grupos o lo que falta ya no cabe en el tope
     */
    boolean forwardCheck(long[][] from, long[][] to, boolean[] assigned, int v, int g, DailyLimit daily, int level) {
        long[] conf = of(g);
        if (daily != null) {
            daily.begin();
        }
        for (int c = 0; c < assigned.length; c++) {
            if (assigned[c] || c == v) {
                continue;
            }
            long[] source = from[c];
            long[] target = to[c];
            long any = 0;
            for (int w = 0; w < words; w++) {
                long x = source[w] & ~conf[w];
                target[w] = x;
                any |= x;
            }
            if (any == 0) {
                return false;
            }
            if (daily != null && !daily.restrict(level, target)) {
                return false;
            }
        }
        return daily == null || daily.feasible(level);
    }

    /**
     * {@code true} si el grupo de fila {@code conf}, del curso {@code c}, convive con al menos un grupo de
     * {@code sets} en cada otro curso sin asignar.
     */
    boolean hasSupport(int c, long[] conf, boolean[] assigned, long[][] sets) {
        for (int o = 0; o < assigned.length; o++) {
            if (assigned[o] || o == c) {
                continue;
            }
            long[] other = sets[o];
            long any = 0;
            for (int w = 0; w < words; w++) {
                any |= other[w] & ~conf[w];
            }
            if (any == 0) {
                return false;
            }
        }
        return true;
    }
}
