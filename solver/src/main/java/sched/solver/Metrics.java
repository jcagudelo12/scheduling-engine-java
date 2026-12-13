package sched.solver;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import sched.domain.Criterion;
import sched.domain.Section;
import sched.domain.WeekSpans;

/**
 * Calcula los criterios de una combinación completa, de forma directa y sin estado: ordena las clases del
 * día y las recorre. Es la definición de referencia de cada criterio; {@link BacktrackingSolver} la usa para
 * puntuar y las pruebas la comparan con el cálculo incremental de {@link ForwardCheckingSolver}.
 *
 * <p>Un "día" es {@code inicio / 1440} (lunes = 0), acotado a domingo; las clases del día se ordenan por inicio
 * y, como no se cruzan, cada hueco es el inicio de una clase menos el fin de la anterior.
 */
final class Metrics {

    private static final int MINUTES_PER_DAY = 24 * 60;
    private static final int DAYS = 7;

    private record Interval(int day, int start, int end, String campus) {
    }

    private Metrics() {
    }

    /** Día (0 a 6) de un minuto absoluto de la semana. */
    static int dayOf(int minute) {
        return Math.min(Math.max(minute, 0) / MINUTES_PER_DAY, DAYS - 1);
    }

    /**
     * Valor natural de cada criterio de {@code ranking.order()}, en ese orden: días con clase, minutos de
     * huecos, penalización, menor cupo disponible (0 si no hay grupos) y cambios de sede.
     */
    static long[] natural(List<Section> sections, Ranking ranking) {
        List<Interval> intervals = new ArrayList<>();
        long avoid = 0;
        long minSeats = Long.MAX_VALUE;
        for (Section s : sections) {
            WeekSpans spans = s.weekSpans();
            for (int i = 0; i < spans.count(); i++) {
                intervals.add(new Interval(dayOf(spans.start(i)), spans.start(i), spans.end(i), s.campus()));
            }
            avoid += ranking.avoid().of(s);
            if (ranking.seats() != null) {
                minSeats = Math.min(minSeats, ranking.seats().applyAsInt(s));
            }
        }
        intervals.sort(Comparator.comparingInt(Interval::day).thenComparingInt(Interval::start));
        boolean[] used = new boolean[DAYS];
        long gaps = 0;
        long changes = 0;
        Interval previous = null;
        for (Interval now : intervals) {
            used[now.day()] = true;
            if (previous != null && previous.day() == now.day()) {
                gaps += now.start() - previous.end();
                if (!previous.campus().equals(now.campus())) {
                    changes++;
                }
            }
            previous = now;
        }
        long days = 0;
        for (boolean u : used) {
            days += u ? 1 : 0;
        }
        long[] values = new long[ranking.order().size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = switch (ranking.order().get(i)) {
                case DAYS -> days;
                case GAPS -> gaps;
                case AVOID -> avoid;
                case SEATS -> minSeats == Long.MAX_VALUE ? 0 : minSeats;
                case CAMPUS_CHANGES -> changes;
            };
        }
        return values;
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
