package sched.comparison;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import sched.domain.CourseId;
import sched.domain.Criterion;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.domain.TimeSlot;
import sched.domain.Weekday;
import sched.solver.Problem;
import sched.solver.Ranking;
import sched.solver.SectionCost;

/** Los problemas sintéticos: los del estudio de solvers que ya existía y tamaños crecientes, con semilla fija. */
final class Cases {

    private static final Weekday[][] DAY_PAIRS = {
        {Weekday.MONDAY, Weekday.WEDNESDAY},
        {Weekday.TUESDAY, Weekday.THURSDAY},
        {Weekday.WEDNESDAY, Weekday.FRIDAY},
        {Weekday.MONDAY, Weekday.THURSDAY},
        {Weekday.TUESDAY, Weekday.FRIDAY},
        {Weekday.THURSDAY, Weekday.SATURDAY},
    };

    private static final String[] CAMPUSES = {"Fraternidad", "Robledo", "Castilla"};

    private Cases() {
    }

    /**
     * El caso tipo matrícula de {@code SolverComparisonBenchmark} (7 cursos × 6 grupos, semilla 42) con su costo. Es una
     * copia: ese módulo se empaqueta en un jar sombreado y no se puede usar como dependencia.
     */
    static Problem enrollment(int maxResults) {
        Random random = new Random(42);
        List<Section> candidates = new ArrayList<>();
        List<CourseId> courses = new ArrayList<>();
        for (int c = 0; c < 7; c++) {
            courses.add(new CourseId("M" + c));
            for (int s = 0; s < 6; s++) {
                Weekday[] days = DAY_PAIRS[random.nextInt(DAY_PAIRS.length)];
                int start = 360 + random.nextInt(15) * 60;
                List<TimeSlot> slots = new ArrayList<>();
                for (Weekday d : days) {
                    slots.add(TimeSlot.of(d, start, start + 120).orElseThrow());
                }
                candidates.add(new Section(new SectionId("M" + c + "-" + s), new CourseId("M" + c), slots, 30));
            }
        }
        SectionCost cost = section -> {
            long value = Math.floorMod(section.id().value().hashCode(), 7);
            for (TimeSlot t : section.slots()) {
                value += t.start() < 8 * 60 ? 100 : 0;
                value += t.end() > 18 * 60 ? 100 : 0;
            }
            return value;
        };
        return new Problem(courses, candidates, maxResults, cost);
    }

    /** El caso sin solución de {@code SolverComparisonBenchmark}: el séptimo curso choca con todo. */
    static Problem noSolution(int maxResults) {
        List<Section> candidates = new ArrayList<>();
        List<CourseId> courses = new ArrayList<>();
        for (int c = 0; c < 7; c++) {
            courses.add(new CourseId("C" + c));
            for (int s = 0; s < 8; s++) {
                List<TimeSlot> slots = c < 6
                        ? List.of(TimeSlot.of(Weekday.values()[s % 7], 360 + c * 60, 420 + c * 60).orElseThrow())
                        : Arrays.stream(Weekday.values()).map(d -> TimeSlot.of(d, 360, 1320).orElseThrow()).toList();
                candidates.add(new Section(new SectionId("C" + c + "-" + s), new CourseId("C" + c), slots, 30));
            }
        }
        return new Problem(courses, candidates, maxResults);
    }

    /**
     * {@code courses} cursos con {@code groups} grupos de dos clases de 2 h (bloques de 2 h entre 06:00 y 22:00), cupo
     * entre 1 y 40 y una de tres sedes; ordenados por {@code criteria}.
     */
    static Problem scaled(int courses, int groups, long seed, int maxResults, List<Criterion> criteria) {
        Random random = new Random(seed);
        List<Section> candidates = new ArrayList<>();
        List<CourseId> ids = new ArrayList<>();
        java.util.Map<SectionId, Integer> seats = new java.util.HashMap<>();
        for (int c = 0; c < courses; c++) {
            CourseId course = new CourseId(String.format("K%02d", c));
            ids.add(course);
            for (int s = 0; s < groups; s++) {
                Weekday[] days = DAY_PAIRS[random.nextInt(DAY_PAIRS.length)];
                int start = 360 + random.nextInt(8) * 120;
                List<TimeSlot> slots = new ArrayList<>();
                for (Weekday d : days) {
                    slots.add(TimeSlot.of(d, start, start + 120).orElseThrow());
                }
                SectionId id = new SectionId(String.format("K%02d-%02d", c, s));
                seats.put(id, 1 + random.nextInt(40));
                candidates.add(new Section(id, course, slots, 40, "", CAMPUSES[random.nextInt(CAMPUSES.length)]));
            }
        }
        Ranking ranking = new Ranking(null, criteria, null, s -> seats.get(s.id()));
        return new Problem(ids, candidates, maxResults, SectionCost.ZERO, null, true, ranking);
    }
}
