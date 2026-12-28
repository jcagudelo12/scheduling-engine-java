package sched.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import sched.domain.Catalog;
import sched.domain.CourseId;
import sched.domain.Preferences;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.domain.SectionSeats;
import sched.domain.StudentContext;
import sched.domain.StudentId;
import sched.domain.TimeSlot;
import sched.domain.Weekday;
import sched.solver.ForwardCheckingSolver;

/**
 * El conjunto de materias que se conserva es el lexicográficamente máximo por importancia, según una enumeración
 * exhaustiva de todos los subconjuntos (con un chequeo de cruces propio, independiente del solver).
 */
class PriorityByCoursePropertiesTest {

    /** 2 a 5 cursos con 1 a 3 grupos cada uno en pocos bloques (hay muchos cruces;
     * un bloque negativo es un grupo sin franjas), y una prioridad aleatoria. */
    record Scenario(List<List<Integer>> blocks, long seed) {
    }

    @Provide
    Arbitrary<Scenario> scenarios() {
        Arbitrary<List<Integer>> perCourse = Arbitraries.integers().between(1, 3).flatMap(n ->
                Arbitraries.integers().between(-2, 5).list().ofSize(n));
        return Arbitraries.integers().between(2, 5).flatMap(courses ->
                perCourse.list().ofSize(courses).flatMap(blocks ->
                        Arbitraries.longs().map(seed -> new Scenario(blocks, seed))));
    }

    private static Section section(int course, int group, int block) {
        int start = 420 + block * 60;
        return new Section(new SectionId("C" + course + "-" + group), new CourseId("C" + course),
                block < 0 ? List.of() : List.of(TimeSlot.of(Weekday.MONDAY, start, start + 60).orElseThrow()), 30);
    }

    /** ¿Existe una elección de un grupo por curso, sin cruces? (recursión simple, sin el solver) */
    private static boolean fits(List<Integer> courses, int index, List<Section> chosen, List<List<Section>> sections) {
        if (index == courses.size()) {
            return true;
        }
        for (Section candidate : sections.get(courses.get(index))) {
            if (chosen.stream().noneMatch(candidate::clashesWith)) {
                chosen.add(candidate);
                boolean ok = fits(courses, index + 1, chosen, sections);
                chosen.removeLast();
                if (ok) {
                    return true;
                }
            }
        }
        return false;
    }

    @Property
    void theKeptSetIsTheLexicographicMaximumByImportance(@ForAll("scenarios") Scenario scenario) throws Exception {
        int n = scenario.blocks().size();
        List<List<Section>> sections = new ArrayList<>();
        List<SectionSeats> seats = new ArrayList<>();
        for (int c = 0; c < n; c++) {
            List<Section> own = new ArrayList<>();
            for (int g = 0; g < scenario.blocks().get(c).size(); g++) {
                Section s = section(c, g, scenario.blocks().get(c).get(g));
                own.add(s);
                seats.add(new SectionSeats(s, 3));
            }
            sections.add(own);
        }
        CatalogReplica replica = new CatalogReplica();
        replica.replace(Catalog.load(1, seats));

        // Prioridad aleatoria: una permutación de los cursos; los primeros k son quitables (el resto obligatorios).
        Random random = new Random(scenario.seed());
        List<Integer> order = new ArrayList<>();
        for (int c = 0; c < n; c++) {
            order.add(c);
        }
        Collections.shuffle(order, random);
        int k = random.nextInt(n + 1);
        List<Integer> dropOrder = order.subList(0, k);
        Set<Integer> mandatory = new HashSet<>(order.subList(k, n));

        // Subconjuntos que contienen las obligatorias y caben; se compara por importancia, de la más a la menos.
        List<Integer> importance = new ArrayList<>(dropOrder.reversed());
        List<Integer> bestKept = null;
        for (int mask = 0; mask < (1 << n); mask++) {
            List<Integer> subset = new ArrayList<>();
            for (int c = 0; c < n; c++) {
                if ((mask & (1 << c)) != 0) {
                    subset.add(c);
                }
            }
            if (!subset.containsAll(mandatory) || !fits(subset, 0, new ArrayList<>(), sections)) {
                continue;
            }
            if (bestKept == null || better(subset, bestKept, importance)) {
                bestKept = subset;
            }
        }

        List<CourseId> all = new ArrayList<>();
        for (int c = 0; c < n; c++) {
            all.add(new CourseId("C" + c));
        }
        var generate = new GenerateCombinations(new ForwardCheckingSolver(), replica, 5);
        Combinations result = generate.execute(
                new StudentContext(new StudentId("e"), all, Preferences.NONE),
                dropOrder.stream().map(c -> new CourseId("C" + c)).toList());

        List<Integer> best = bestKept;
        if (best == null) {
            // Ni las obligatorias caben: vacío y sin quitar nada.
            assertTrue(result.schedules().isEmpty());
            assertTrue(result.droppedCourses().isEmpty());
            return;
        }
        List<CourseId> expectedDropped = dropOrder.stream().filter(c -> !best.contains(c))
                .map(c -> new CourseId("C" + c)).toList();
        assertEquals(expectedDropped, result.droppedCourses());
        // Combinaciones solo con los cursos conservados, y existe al menos una (conservar no es vacío si cabe).
        Set<CourseId> kept = new HashSet<>(all);
        kept.removeAll(expectedDropped);
        if (!kept.isEmpty()) {
            assertTrue(!result.schedules().isEmpty());
        }
        for (ScoredSchedule scheduled : result.schedules()) {
            Set<CourseId> courses = new HashSet<>();
            scheduled.schedule().sections().forEach(s -> courses.add(s.course()));
            assertEquals(kept, courses);
        }
    }

    /** {@code a} es mejor que {@code b}: en la primera materia (de la más a la menos importante) en que difieren, a la conserva. */
    private static boolean better(List<Integer> a, List<Integer> b, List<Integer> importance) {
        for (int course : importance) {
            boolean inA = a.contains(course);
            boolean inB = b.contains(course);
            if (inA != inB) {
                return inA;
            }
        }
        return false;
    }
}
