package sched.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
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
 * Prioridad por materia ({@code drop_order}): cuando no caben todas las materias se quitan las menos importantes y
 * se conserva el conjunto más valioso que sí cabe.
 *
 * <p>Catálogo: cada curso tiene un solo grupo, así que los cruces son entre pares: P (miércoles), Q y R (ambos el
 * lunes a las 7:00, se cruzan), S (jueves).
 */
class PriorityByCourseTest {

    private final CatalogReplica replica = new CatalogReplica();

    private static Section section(String course, Weekday day) {
        return new Section(new SectionId(course + "-01"), new CourseId(course),
                List.of(TimeSlot.of(day, 420, 480).orElseThrow()), 30);
    }

    private PriorityByCourseTest() throws Exception {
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

    private GenerateCombinations generate(Solver solver, Duration timeout) {
        return new GenerateCombinations(solver, replica, 10, timeout);
    }

    private GenerateCombinations generate() {
        return generate(new ForwardCheckingSolver(), null);
    }

    private static List<String> sectionIds(Combinations result) {
        return result.schedules().getFirst().schedule().sections().stream().map(s -> s.id().value()).toList();
    }

    @Test
    void theFastPathIsIdenticalWhenEverythingFitsOrNothingCanBeDropped() throws Exception {
        StudentContext fits = student("P", "Q", "S");
        Combinations today = generate().execute(fits);

        assertEquals(today, generate().execute(fits, ids("S", "P")));
        assertEquals(today, generate().execute(fits, List.of()));

        // Sin nada quitable, la solicitud que no cabe sigue vacía, como hoy.
        Combinations impossible = generate().execute(student("P", "Q", "R"), List.of());
        assertTrue(impossible.schedules().isEmpty());
        assertTrue(impossible.droppedCourses().isEmpty());
    }

    @Test
    void theLeastImportantCourseIsDroppedWhenThatIsEnough() throws Exception {
        // Q y R se cruzan; Q es la menos importante: se quita Q y R se conserva.
        Combinations result = generate().execute(student("P", "Q", "R"), ids("Q"));

        assertEquals(ids("Q"), result.droppedCourses());
        assertEquals(List.of("P-01", "R-01"), sectionIds(result).stream().sorted().toList());
        assertEquals(2 + 4, result.totalCredits());
        assertTrue(result.complete());
        assertTrue(result.emptyReason() == null);
    }

    @Test
    void whenDroppingTheLeastImportantIsNotEnoughTheGreedyPassKeepsTheMostImportant() throws Exception {
        // P es la menos importante pero no estorba: quitarla primero no resuelve el cruce Q-R. Lo correcto es conservar
        // P y R (R es más importante que Q) y quitar solo Q.
        Combinations result = generate().execute(student("P", "Q", "R", "S"), ids("P", "Q", "R"));

        assertEquals(ids("Q"), result.droppedCourses());
        assertEquals(List.of("P-01", "R-01", "S-01"), sectionIds(result).stream().sorted().toList());
        assertEquals(2 + 4 + 5, result.totalCredits());

        // Si el orden fuera otro (R menos importante que Q), se conserva Q.
        Combinations flipped = generate().execute(student("P", "Q", "R", "S"), ids("P", "R", "Q"));
        assertEquals(ids("R"), flipped.droppedCourses());
        assertEquals(List.of("P-01", "Q-01", "S-01"), sectionIds(flipped).stream().sorted().toList());
    }

    @Test
    void droppedCoursesFollowTheOrderOfDropOrder() throws Exception {
        // Se puede quitar todo lo que se cruza con otra cosa: Q-R cruzan; se conserva la más importante (R).
        Combinations result = generate().execute(student("R", "Q"), ids("S", "R", "Q").subList(1, 3));
        assertEquals(ids("R"), result.droppedCourses());
    }

    @Test
    void mandatoryCoursesThatDoNotFitGiveTheEmptyResponseWithoutDroppingAnything() throws Exception {
        // Q y R obligatorias y cruzadas; S se podría quitar, pero no arregla nada.
        Combinations result = generate().execute(student("Q", "R", "S"), ids("S"));

        assertTrue(result.schedules().isEmpty());
        assertTrue(result.droppedCourses().isEmpty());
        assertTrue(result.complete());
    }

    @Test
    void anIncompleteEmptySearchDoesNotDropAnything() throws Exception {
        Combinations result = generate(new ForwardCheckingSolver(), Duration.ZERO)
                .execute(student("P", "Q", "R"), ids("P", "Q", "R"));

        assertTrue(result.schedules().isEmpty());
        assertTrue(result.droppedCourses().isEmpty());
        assertFalse(result.complete());
    }

    @Test
    void theMinimumOfCreditsIsEvaluatedOverWhatIsKept() throws Exception {
        // Con P, Q y R suman 9; se quita Q (3): quedan 6. Con mínimo 6 hay horario; con 7 no.
        Combinations enough = generate().execute(student(minCredits(6), "P", "Q", "R"), ids("Q"));
        assertEquals(ids("Q"), enough.droppedCourses());
        assertFalse(enough.schedules().isEmpty());

        Combinations notEnough = generate().execute(student(minCredits(7), "P", "Q", "R"), ids("Q"));
        assertTrue(notEnough.schedules().isEmpty());
        assertEquals(EmptyReason.MIN_CREDITS_NOT_MET, notEnough.emptyReason());
        assertEquals(ids("Q"), notEnough.droppedCourses());
        assertEquals(6, notEnough.totalCredits());

        // Si ni con todas se llega al mínimo, no se quita nada.
        Combinations never = generate().execute(student(minCredits(10), "P", "Q", "R"), ids("Q"));
        assertEquals(EmptyReason.MIN_CREDITS_NOT_MET, never.emptyReason());
        assertTrue(never.droppedCourses().isEmpty());
    }

    private static StudentFilters minCredits(int min) {
        return new StudentFilters(Set.of(), Set.of(), List.of(), Set.of(), 0, min);
    }

    @Test
    void coursesWithoutOptionsKeepTheirMeaningOverTheWholeRequest() throws Exception {
        // Z no existe en el catálogo: sin grupos. Si es quitable, se quita y se sigue informando.
        Combinations result = generate().execute(student("P", "Z"), ids("Z"));

        assertEquals(ids("Z"), result.droppedCourses());
        assertEquals(ids("Z"), result.coursesWithoutOptions());
        assertFalse(result.schedules().isEmpty());

        // Si es obligatoria, no hay nada que hacer.
        Combinations mandatory = generate().execute(student("P", "Z"), ids("P"));
        assertTrue(mandatory.schedules().isEmpty());
        assertTrue(mandatory.droppedCourses().isEmpty());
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

        Combinations result = generate(solver, budget).execute(student("P", "Q", "R", "S"), ids("P", "Q", "R"));

        assertEquals(ids("Q"), result.droppedCourses());
        // Completa, obligatorias, tres comprobaciones y la final.
        assertEquals(6, solver.limits.size());
        assertTrue(solver.limits.getFirst().compareTo(budget) <= 0);
        for (int i = 1; i < solver.limits.size(); i++) {
            assertTrue(solver.limits.get(i).compareTo(solver.limits.get(i - 1)) <= 0, "el presupuesto no crece");
        }
        // La pausa de 80 ms de la primera búsqueda ya se descontó de lo que queda.
        assertTrue(solver.limits.get(1).compareTo(budget.minusMillis(70)) <= 0, solver.limits.toString());
    }

    @Test
    void whenTheBudgetRunsOutNothingIsProvenAndTheAnswerIsIncomplete() throws Exception {
        RecordingSolver solver = new RecordingSolver(120);

        Combinations result = generate(solver, Duration.ofMillis(60)).execute(student("P", "Q", "R", "S"), ids("P", "Q", "R"));

        // Primera búsqueda completa y vacía, luego el tiempo se acabó: no se pudo probar nada más.
        assertEquals(1, solver.limits.size());
        assertFalse(result.complete());
        assertTrue(result.schedules().isEmpty());
        assertTrue(result.droppedCourses().isEmpty(), "con obligatorias sin probar no se quita nada");

        // Con todo quitable y sin tiempo, ningún curso se pudo probar: no se agrega ninguno y no es exacto.
        RecordingSolver again = new RecordingSolver(120);
        Combinations nothing = generate(again, Duration.ofMillis(60)).execute(student("Q", "R"), ids("Q", "R"));
        assertEquals(1, again.limits.size());
        assertFalse(nothing.complete());
        assertEquals(ids("Q", "R"), nothing.droppedCourses());
    }

    @Test
    void aDropOrderOutsideTheRequestOrWithRepeatsIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> generate().execute(student("P", "Q"), ids("Z")));
        assertThrows(IllegalArgumentException.class, () -> generate().execute(student("P", "Q"), ids("P", "P")));
    }
}
