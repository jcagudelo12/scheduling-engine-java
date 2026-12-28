package sched.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * Lo mismo que {@link PriorityByCoursePropertiesTest} para {@code /alternatives}: el conjunto de materias que se
 * conserva es el lexicográficamente máximo por importancia según una enumeración exhaustiva, los cursos de grupos
 * inscritos nunca se quitan, y la mejor alternativa tiene la distancia mínima posible sobre lo conservado.
 */
class PriorityAlternativesPropertiesTest {

    /** 2 a 5 cursos con 1 a 3 grupos cada uno en pocos bloques (hay muchos cruces;
     * un bloque negativo es un grupo sin franjas), y una semilla para lo aleatorio. */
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

    /** Distancia mínima a la selección entre las elecciones sin cruces de {@code courses}; -1 si no hay ninguna. */
    private static int minDistance(
            List<Integer> courses, int index, List<Section> chosen, List<List<Section>> sections, int[] selection) {
        if (index == courses.size()) {
            return 0;
        }
        int course = courses.get(index);
        int best = -1;
        for (int g = 0; g < sections.get(course).size(); g++) {
            Section candidate = sections.get(course).get(g);
            if (chosen.stream().noneMatch(candidate::clashesWith)) {
                chosen.add(candidate);
                int rest = minDistance(courses, index + 1, chosen, sections, selection);
                chosen.removeLast();
                if (rest >= 0) {
                    int total = rest + (selection[course] >= 0 && selection[course] != g ? 1 : 0);
                    best = best < 0 ? total : Math.min(best, total);
                }
            }
        }
        return best;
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

        Random random = new Random(scenario.seed());
        // Selección: a cada curso, ninguno (-1) o uno de sus grupos; algunos de los elegidos están inscritos.
        int[] selection = new int[n];
        Map<CourseId, SectionId> selected = new LinkedHashMap<>();
        Set<SectionId> enrolled = new HashSet<>();
        Set<Integer> enrolledCourses = new HashSet<>();
        for (int c = 0; c < n; c++) {
            selection[c] = random.nextInt(sections.get(c).size() + 1) - 1;
            if (selection[c] >= 0) {
                SectionId id = sections.get(c).get(selection[c]).id();
                selected.put(new CourseId("C" + c), id);
                if (random.nextInt(4) == 0) {
                    enrolled.add(id);
                    enrolledCourses.add(c);
                }
            }
        }

        // Prioridad aleatoria: los cursos inscritos nunca son quitables; de los demás, los primeros k lo son.
        List<Integer> order = new ArrayList<>();
        for (int c = 0; c < n; c++) {
            if (!enrolledCourses.contains(c)) {
                order.add(c);
            }
        }
        Collections.shuffle(order, random);
        int k = random.nextInt(order.size() + 1);
        List<Integer> dropOrder = order.subList(0, k);
        Set<Integer> mandatory = new HashSet<>(enrolledCourses);
        mandatory.addAll(order.subList(k, order.size()));

        List<Integer> importance = new ArrayList<>(dropOrder.reversed());
        List<Integer> bestKept = null;
        for (int mask = 0; mask < (1 << n); mask++) {
            List<Integer> subset = new ArrayList<>();
            for (int c = 0; c < n; c++) {
                if ((mask & (1 << c)) != 0) {
                    subset.add(c);
                }
            }
            if (!subset.containsAll(mandatory)
                    || minDistance(subset, 0, new ArrayList<>(), sections, selection) < 0) {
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
        var suggest = new SuggestAlternatives(new ForwardCheckingSolver(), replica, 5);
        Alternatives result = suggest.execute(
                new StudentContext(new StudentId("e"), all, Preferences.NONE), selected, enrolled,
                dropOrder.stream().map(c -> new CourseId("C" + c)).toList());

        List<Integer> best = bestKept;
        if (best == null) {
            // Ni las obligatorias caben: vacío y sin quitar nada.
            assertTrue(result.alternatives().isEmpty());
            assertTrue(result.droppedCourses().isEmpty());
            return;
        }
        List<CourseId> expectedDropped = dropOrder.stream().filter(c -> !best.contains(c))
                .map(c -> new CourseId("C" + c)).toList();
        assertEquals(expectedDropped, result.droppedCourses());
        // Los inscritos nunca se quitan.
        for (int c : enrolledCourses) {
            assertTrue(!result.droppedCourses().contains(new CourseId("C" + c)));
        }
        Set<CourseId> kept = new HashSet<>(all);
        kept.removeAll(expectedDropped);
        if (!kept.isEmpty()) {
            assertTrue(!result.alternatives().isEmpty());
            // La primera alternativa es la de distancia mínima sobre lo conservado.
            assertEquals(minDistance(best, 0, new ArrayList<>(), sections, selection),
                    result.alternatives().getFirst().distance());
        }
        for (Alternatives.Alternative alternative : result.alternatives()) {
            Set<CourseId> courses = new HashSet<>();
            alternative.schedule().sections().forEach(s -> courses.add(s.course()));
            assertEquals(kept, courses);
            alternative.changes().forEach(change -> assertTrue(kept.contains(change.course())));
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
