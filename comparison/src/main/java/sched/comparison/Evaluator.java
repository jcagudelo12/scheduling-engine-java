package sched.comparison;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import sched.domain.CourseId;
import sched.domain.Criterion;
import sched.domain.Section;
import sched.domain.TimeSlot;
import sched.domain.WeekSpans;
import sched.solver.Problem;
import sched.solver.Ranking;

/**
 * Revisa un horario y calcula sus criterios sin usar nada de ningún buscador: ni el del motor ni los modelos de los
 * externos. Así un error de un modelo no se valida a sí mismo.
 */
final class Evaluator {

    private static final int MINUTES_PER_DAY = 24 * 60;

    private record Interval(int start, int end, String campus) {
    }

    private Evaluator() {
    }

    /** Lanza {@link IllegalStateException} si el horario no cumple el problema. */
    static void validate(Problem problem, List<Section> schedule) {
        Set<CourseId> seen = new HashSet<>();
        for (Section section : schedule) {
            if (!seen.add(section.course())) {
                throw new IllegalStateException("dos grupos del curso " + section.course() + ": " + schedule);
            }
            if (!problem.candidates().contains(section)) {
                throw new IllegalStateException("grupo que no estaba entre los candidatos: " + section);
            }
        }
        if (!seen.equals(new HashSet<>(problem.courses()))) {
            throw new IllegalStateException("faltan o sobran cursos: " + schedule);
        }
        List<TimeSlot> taken = new ArrayList<>();
        int[] minutes = new int[7];
        for (Section section : schedule) {
            for (TimeSlot slot : section.slots()) {
                for (TimeSlot other : taken) {
                    if (slot.overlaps(other)) {
                        throw new IllegalStateException("cruce de horario: " + schedule);
                    }
                }
            }
            taken.addAll(section.slots());
            WeekSpans spans = section.weekSpans();
            for (int i = 0; i < spans.count(); i++) {
                minutes[spans.start(i) / MINUTES_PER_DAY] += spans.end(i) - spans.start(i);
            }
        }
        for (int day : minutes) {
            if (problem.maxDayMinutes() > 0 && day > problem.maxDayMinutes()) {
                throw new IllegalStateException("se pasa del tope diario: " + schedule);
            }
        }
    }

    /** Suma de {@code cost} de los grupos (ruta sin criterios). */
    static long cost(Problem problem, List<Section> schedule) {
        return schedule.stream().mapToLong(problem.cost()::of).sum();
    }

    /** Valor natural de cada criterio de {@code ranking.order()}, como los informa {@code SearchResult.scores}. */
    static List<Long> scores(Ranking ranking, List<Section> schedule) {
        List<Interval> intervals = new ArrayList<>();
        for (Section section : schedule) {
            WeekSpans spans = section.weekSpans();
            for (int i = 0; i < spans.count(); i++) {
                intervals.add(new Interval(spans.start(i), spans.end(i), section.campus()));
            }
        }
        intervals.sort(Comparator.comparingInt(Interval::start));
        Set<Integer> days = new HashSet<>();
        long gaps = 0;
        long changes = 0;
        Interval previous = null;
        for (Interval now : intervals) {
            int day = now.start() / MINUTES_PER_DAY;
            days.add(day);
            if (previous != null && previous.start() / MINUTES_PER_DAY == day) {
                gaps += now.start() - previous.end();
                changes += previous.campus().equals(now.campus()) ? 0 : 1;
            }
            previous = now;
        }
        List<Long> values = new ArrayList<>();
        for (Criterion criterion : ranking.order()) {
            values.add(switch (criterion) {
                case DAYS -> (long) days.size();
                case GAPS -> gaps;
                case AVOID -> schedule.stream().mapToLong(ranking.avoid()::of).sum();
                case SEATS -> schedule.stream().mapToLong(ranking.seats()::applyAsInt).min().orElse(0);
                case CAMPUS_CHANGES -> changes;
            });
        }
        return values;
    }
}
