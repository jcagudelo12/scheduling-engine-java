package sched.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import sched.domain.Course;
import sched.domain.CourseId;
import sched.domain.EnrollmentRules;
import sched.domain.Preferences;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.domain.SectionSeats;
import sched.domain.StudentContext;
import sched.domain.StudentFilters;
import sched.domain.StudentId;
import sched.domain.TimeSlot;
import sched.domain.Weekday;
import sched.solver.ForwardCheckingSolver;
import sched.solver.Problem;
import sched.solver.SearchResult;
import sched.solver.Solver;

/**
 * Prioridad por materia ({@code drop_order}) en {@code /alternatives}: si no hay alternativas con todas las materias
 * se quitan las menos importantes, salvo las de grupos ya inscritos.
 *
 * <p>Mismo catálogo que {@link PriorityByCourseTest}: P (miércoles), Q y R (ambos el lunes a las 7:00, se cruzan) y
 * S (jueves), un solo grupo por curso.
 */
class PriorityAlternativesTest {

    private final CatalogReplica replica = new CatalogReplica();

    private static Section section(String course, Weekday day) {
        return new Section(new SectionId(course + "-01"), new CourseId(course),
                List.of(TimeSlot.of(day, 420, 480).orElseThrow()), 30);
    }

    private PriorityAlternativesTest() throws Exception {
        new ApplyLogEntry(replica).execute(new CatalogLogEntry.Snapshot(3, List.of(
                new SectionSeats(section("P", Weekday.WEDNESDAY), 5),
                new SectionSeats(section("Q", Weekday.MONDAY), 5),
                new SectionSeats(section("R", Weekday.MONDAY), 5),
                new SectionSeats(section("S", Weekday.THURSDAY), 5)),
                List.of(new Course(new CourseId("P"), 2), new Course(new CourseId("Q"), 3),
                        new Course(new CourseId("R"), 4), new Course(new CourseId("S"), 5)),
                new EnrollmentRules(0)));
    }

    private static List<CourseId> ids(String... courses) {
        return Arrays.stream(courses).map(CourseId::new).toList();
    }

    private static StudentContext student(StudentFilters filters, String... courses) {
        return new StudentContext(new StudentId("est-1"), ids(courses), Preferences.NONE, filters);
    }

    private static StudentContext student(String... courses) {
        return student(StudentFilters.NONE, courses);
    }

    /** Selección con el único grupo de cada curso ({@code X-01}). */
    private static Map<CourseId, SectionId> selection(String... courses) {
        Map<CourseId, SectionId> selection = new LinkedHashMap<>();
        for (String course : courses) {
            selection.put(new CourseId(course), new SectionId(course + "-01"));
        }
        return selection;
    }

    private static Set<SectionId> enrolled(String... sections) {
        return Arrays.stream(sections).map(SectionId::new).collect(java.util.stream.Collectors.toSet());
    }

    private SuggestAlternatives suggest(Solver solver, Duration timeout) {
        return new SuggestAlternatives(solver, replica, 10, timeout);
    }

    private SuggestAlternatives suggest() {
        return suggest(new ForwardCheckingSolver(), null);
    }

    private static List<String> sectionIds(Alternatives.Alternative alternative) {
        return alternative.schedule().sections().stream().map(s -> s.id().value()).sorted().toList();
    }

    @Test
    void theFastPathIsIdenticalWhenAnAlternativeExistsOrNothingCanBeDropped() throws Exception {
        StudentContext fits = student("P", "Q", "S");
        Map<CourseId, SectionId> selection = selection("P", "Q", "S");
        Alternatives today = suggest().execute(fits, selection, Set.of());

        assertEquals(today, suggest().execute(fits, selection, Set.of(), ids("S", "P")));
        assertEquals(today, suggest().execute(fits, selection, Set.of(), List.of()));
        assertTrue(today.droppedCourses().isEmpty());

        // Sin nada quitable, la solicitud que no cabe sigue vacía, como hoy.
        StudentContext impossible = student("P", "Q", "R");
        Alternatives empty = suggest().execute(impossible, selection("P", "Q", "R"), Set.of(), List.of());
        assertTrue(empty.alternatives().isEmpty());
        assertTrue(empty.droppedCourses().isEmpty());
        assertEquals(suggest().execute(impossible, selection("P", "Q", "R"), Set.of()), empty);
    }

    @Test
    void theLeastImportantCourseIsDroppedAndDisappearsFromTheAlternatives() throws Exception {
        // Q y R se cruzan; Q es la menos importante: se quita Q aunque estaba en la selección.
        Alternatives result = suggest().execute(
                student("P", "Q", "R"), selection("P", "Q", "R"), enrolled(), ids("Q"));

        assertEquals(ids("Q"), result.droppedCourses());
        assertEquals(2 + 4, result.totalCredits());
        assertTrue(result.complete());
        assertEquals(1, result.alternatives().size());
        Alternatives.Alternative only = result.alternatives().getFirst();
        assertEquals(List.of("P-01", "R-01"), sectionIds(only));
        assertEquals(0, only.distance());
        assertTrue(only.changes().isEmpty(), "el curso quitado no aparece en los cambios");
        // La selección original sigue describiéndose completa: Q y R se cruzan.
        assertFalse(result.selectionValid());
        assertEquals(1, result.conflicts().clashes().size());
    }

    @Test
    void theGreedyPassKeepsTheMostImportantCourses() throws Exception {
        // P es la menos importante pero no estorba: se conservan P y R, y solo se quita Q.
        Alternatives result = suggest().execute(
                student("P", "Q", "R", "S"), selection("P", "Q", "R", "S"), enrolled(), ids("P", "Q", "R"));

        assertEquals(ids("Q"), result.droppedCourses());
        assertEquals(2 + 4 + 5, result.totalCredits());
        assertEquals(1, result.alternatives().size());
        assertEquals(List.of("P-01", "R-01", "S-01"), sectionIds(result.alternatives().getFirst()));
    }

    @Test
    void enrolledCoursesAreNeverDropped() throws Exception {
        StudentContext all = student("P", "Q", "R");
        Map<CourseId, SectionId> selection = selection("P", "Q", "R");

        // Q inscrito: aunque se cruza con R, es R la que se quita; Q es obligatoria aunque R sea más importante.
        Alternatives result = suggest().execute(all, selection, enrolled("Q-01"), ids("R", "P"));
        assertEquals(ids("R"), result.droppedCourses());
        assertEquals(List.of("P-01", "Q-01"), sectionIds(result.alternatives().getFirst()));

        // Pedir quitar un curso inscrito es un error.
        assertThrows(IllegalArgumentException.class,
                () -> suggest().execute(all, selection, enrolled("Q-01"), ids("Q")));
    }

    @Test
    void anIncompleteEmptySearchDoesNotDropAnything() throws Exception {
        Alternatives result = suggest(new ForwardCheckingSolver(), Duration.ZERO).execute(
                student("P", "Q", "R"), selection("P", "Q", "R"), Set.of(), ids("P", "Q", "R"));

        assertTrue(result.alternatives().isEmpty());
        assertTrue(result.droppedCourses().isEmpty());
        assertFalse(result.complete());
    }

    @Test
    void theMinimumOfCreditsIsEvaluatedOverWhatIsKept() throws Exception {
        // Con P, Q y R suman 9; se quita Q (3): quedan 6. Con mínimo 6 hay alternativa; con 7 no.
        Map<CourseId, SectionId> selection = selection("P", "Q", "R");
        Alternatives enough = suggest().execute(
                student(minCredits(6), "P", "Q", "R"), selection, enrolled(), ids("Q"));
        assertEquals(ids("Q"), enough.droppedCourses());
        assertFalse(enough.alternatives().isEmpty());

        Alternatives notEnough = suggest().execute(
                student(minCredits(7), "P", "Q", "R"), selection, enrolled(), ids("Q"));
        assertTrue(notEnough.alternatives().isEmpty());
        assertEquals(EmptyReason.MIN_CREDITS_NOT_MET, notEnough.emptyReason());
        assertEquals(ids("Q"), notEnough.droppedCourses());
        assertEquals(6, notEnough.totalCredits());

        // Si ni con todas se llega al mínimo, no se quita nada.
        Alternatives never = suggest().execute(
                student(minCredits(10), "P", "Q", "R"), selection, enrolled(), ids("Q"));
        assertEquals(EmptyReason.MIN_CREDITS_NOT_MET, never.emptyReason());
        assertTrue(never.droppedCourses().isEmpty());
    }

    private static StudentFilters minCredits(int min) {
        return new StudentFilters(Set.of(), Set.of(), List.of(), Set.of(), 0, min);
    }

    /** Guarda el tiempo máximo de cada búsqueda y deja pasar el reloj tras la primera. */
    private static final class RecordingSolver implements Solver {
        final List<Duration> limits = new ArrayList<>();
        final long sleepAfterFirstMillis;

        RecordingSolver(long sleepAfterFirstMillis) {
            this.sleepAfterFirstMillis = sleepAfterFirstMillis;
        }

        @Override
        public SearchResult search(Problem problem) {
            limits.add(problem.timeLimit());
            SearchResult result = new ForwardCheckingSolver().search(problem);
            if (limits.size() == 1) {
                try {
                    Thread.sleep(sleepAfterFirstMillis);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return result;
        }
    }

    @Test
    void allTheSearchesShareASingleTimeBudget() throws Exception {
        Duration budget = Duration.ofSeconds(30);
        RecordingSolver solver = new RecordingSolver(80);

        Alternatives result = suggest(solver, budget).execute(
                student("P", "Q", "R", "S"), selection("P", "Q", "R", "S"), enrolled(), ids("P", "Q", "R"));

        assertEquals(ids("Q"), result.droppedCourses());
        // Completa, obligatorias, tres comprobaciones y la final.
        assertEquals(6, solver.limits.size());
        assertTrue(solver.limits.getFirst().compareTo(budget) <= 0);
        for (int i = 1; i < solver.limits.size(); i++) {
            assertTrue(solver.limits.get(i).compareTo(solver.limits.get(i - 1)) <= 0, "el presupuesto no crece");
        }
        assertTrue(solver.limits.get(1).compareTo(budget.minusMillis(70)) <= 0, solver.limits.toString());
    }

    @Test
    void whenTheBudgetRunsOutNothingIsProvenAndTheAnswerIsIncomplete() throws Exception {
        RecordingSolver solver = new RecordingSolver(120);

        Alternatives result = suggest(solver, Duration.ofMillis(60)).execute(
                student("P", "Q", "R", "S"), selection("P", "Q", "R", "S"), enrolled(), ids("P", "Q", "R"));

        assertEquals(1, solver.limits.size());
        assertFalse(result.complete());
        assertTrue(result.alternatives().isEmpty());
        assertTrue(result.droppedCourses().isEmpty());
    }

    @Test
    void aDropOrderOutsideTheRequestOrWithRepeatsIsRejected() {
        StudentContext two = student("P", "Q");
        Map<CourseId, SectionId> selection = selection("P", "Q");
        assertThrows(IllegalArgumentException.class, () -> suggest().execute(two, selection, Set.of(), ids("Z")));
        assertThrows(IllegalArgumentException.class, () -> suggest().execute(two, selection, Set.of(), ids("P", "P")));
    }
}
