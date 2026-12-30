package sched.solver;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import sched.domain.Criterion;
import sched.domain.DateRange;
import sched.domain.Section;
import sched.domain.WeekSpans;

/**
 * Calcula los criterios de una combinación completa, de forma directa y sin estado: ordena las clases del
 * día y las recorre. Es la definición de referencia de cada criterio; {@link BacktrackingSolver} la usa para
 * puntuar y las pruebas la comparan con el cálculo incremental de {@link ForwardCheckingSolver}.
 *
 * <p>Un "día" es el de {@link WeekSpans#dayOf} (lunes = 0, acotado a domingo); las clases del día se ordenan por inicio
 * y, como no se cruzan, cada hueco es el inicio de una clase menos el fin de la anterior.
 */
final class Metrics {

    private static final int DAYS = 7;

    private record Interval(int day, int start, int end, String campus) {
    }

    private Metrics() {
    }

    /** Valores de {@link #natural(List, Ranking, DateRange)} sin fechas: la semana de siempre. */
    static long[] natural(List<Section> sections, Ranking ranking) {
        return natural(sections, ranking, null);
    }

    /**
     * Valor natural de cada criterio de {@code ranking.order()}, en ese orden: días con clase, minutos de
     * huecos, penalización, menor cupo disponible (0 si no hay grupos) y cambios de sede.
     *
     * @param period las fechas de los grupos con fechas (ADR 0025); {@code null} si ningún candidato las tiene. Con él, huecos y
     *     cambios de sede valen lo del peor tramo: se recorre el periodo fecha por fecha, cada lapso seguido con los
     *     mismos grupos vigentes es un tramo y en él cuentan los días de la semana que contiene
     */
    static long[] natural(List<Section> sections, Ranking ranking, DateRange period) {
        long avoid = 0;
        long minSeats = Long.MAX_VALUE;
        boolean[] used = new boolean[DAYS];
        for (Section s : sections) {
            WeekSpans spans = s.weekSpans();
            for (int i = 0; i < spans.count(); i++) {
                used[WeekSpans.dayOf(spans.start(i))] = true;
            }
            avoid += ranking.avoid().of(s);
            if (ranking.seats() != null) {
                minSeats = Math.min(minSeats, ranking.seats().applyAsInt(s));
            }
        }
        long[] gapsAndChanges = period == null ? week(sections, DateRange.ALL_WEEKDAYS) : worstStretch(sections, period);
        long days = 0;
        for (boolean u : used) {
            days += u ? 1 : 0;
        }
        long[] values = new long[ranking.order().size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = switch (ranking.order().get(i)) {
                case DAYS -> days;
                case GAPS -> gapsAndChanges[0];
                case AVOID -> avoid;
                case SEATS -> minSeats == Long.MAX_VALUE ? 0 : minSeats;
                case CAMPUS_CHANGES -> gapsAndChanges[1];
            };
        }
        return values;
    }

    /** El mayor hueco semanal y el mayor número de cambios de sede entre los tramos de {@code period}. */
    private static long[] worstStretch(List<Section> sections, DateRange period) {
        long[] worst = new long[2];
        List<Section> current = null;
        int weekdays = 0;
        for (LocalDate date = period.start(); !date.isAfter(period.end()); date = date.plusDays(1)) {
            LocalDate day = date;
            List<Section> active = sections.stream()
                    .filter(s -> s.dates().map(d -> d.contains(day)).orElse(true))
                    .toList();
            if (current != null && !current.equals(active)) {
                keepWorst(worst, week(current, weekdays));
                weekdays = 0;
            }
            current = active;
            weekdays |= 1 << date.getDayOfWeek().getValue() - 1;
        }
        keepWorst(worst, week(current, weekdays));
        return worst;
    }

    private static void keepWorst(long[] worst, long[] values) {
        worst[0] = Math.max(worst[0], values[0]);
        worst[1] = Math.max(worst[1], values[1]);
    }

    /** Huecos y cambios de sede de una semana con las clases de {@code sections} en los días de {@code weekdays}. */
    private static long[] week(List<Section> sections, int weekdays) {
        List<Interval> intervals = new ArrayList<>();
        for (Section s : sections) {
            WeekSpans spans = s.weekSpans();
            for (int i = 0; i < spans.count(); i++) {
                int day = WeekSpans.dayOf(spans.start(i));
                if ((weekdays & 1 << day) != 0) {
                    intervals.add(new Interval(day, spans.start(i), spans.end(i), s.campus()));
                }
            }
        }
        intervals.sort(Comparator.comparingInt(Interval::day).thenComparingInt(Interval::start));
        long gaps = 0;
        long changes = 0;
        Interval previous = null;
        for (Interval now : intervals) {
            if (previous != null && previous.day() == now.day()) {
                gaps += now.start() - previous.end();
                if (!previous.campus().equals(now.campus())) {
                    changes++;
                }
            }
            previous = now;
        }
        return new long[] {gaps, changes};
    }

    /**
     * Vector de comparación (menor es mejor): el criterio previo, si hay, y los criterios del estudiante con
     * el cupo negado (más cupo es mejor).
     */
    static long[] vector(List<Section> sections, Ranking ranking, long[] natural) {
        long[] vector = new long[ranking.size()];
        int at = 0;
        if (ranking.lead() != null) {
            long lead = 0;
            for (Section s : sections) {
                lead += ranking.lead().of(s);
            }
            vector[at++] = lead;
        }
        for (int i = 0; i < natural.length; i++) {
            vector[at++] = signed(ranking.order().get(i), natural[i]);
        }
        return vector;
    }

    /**
     * Convierte entre el valor natural de un criterio y su componente en el vector de comparación (menor es
     * mejor): el cupo se niega (más cupo es mejor) y los demás quedan igual. Es su propia inversa.
     */
    static long signed(Criterion criterion, long value) {
        return criterion == Criterion.SEATS ? -value : value;
    }

    /** Orden lexicográfico de dos vectores de igual largo. */
    static int compare(long[] a, long[] b) {
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) {
                return a[i] < b[i] ? -1 : 1;
            }
        }
        return 0;
    }
}
