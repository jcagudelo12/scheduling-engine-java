package sched.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sched.application.Alternatives.Reason;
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

/** Filtros estrictos del estudiante en {@link GenerateCombinations} y {@link SuggestAlternatives}. */
class StudentFiltersUseCasesTest {

    private static final CourseId MAT = new CourseId("MAT");
    private static final CourseId FIS = new CourseId("FIS");

    private final CatalogReplica replica = new CatalogReplica();
    private GenerateCombinations generate;
    private SuggestAlternatives suggest;

    private static Section section(String id, CourseId course, Weekday day, int start, String shift, String campus) {
        return new Section(new SectionId(id), course,
                List.of(TimeSlot.of(day, start, start + 120).orElseThrow()), 30, shift, campus);
    }

    @BeforeEach
    void loadCatalog() throws Exception {
        // Mañana 06:00-08:00 y noche 18:00-20:00 por curso, en dos sedes, más un grupo sin jornada ni sede.
        new ApplyLogEntry(replica).execute(new CatalogLogEntry.Snapshot(3, List.of(
                new SectionSeats(section("MAT-AM", MAT, Weekday.MONDAY, 360, "diurna", "Norte"), 5),
                new SectionSeats(section("MAT-PM", MAT, Weekday.MONDAY, 1080, "nocturna", "Centro"), 5),
                new SectionSeats(section("FIS-AM", FIS, Weekday.TUESDAY, 360, "diurna", "Centro"), 5),
                new SectionSeats(section("FIS-PM", FIS, Weekday.TUESDAY, 1080, "nocturna", "Norte"), 5),
                new SectionSeats(new Section(new SectionId("FIS-X"), FIS,
                        List.of(TimeSlot.of(Weekday.FRIDAY, 600, 720).orElseThrow()), 30), 5)),
                List.of(new Course(MAT, 3), new Course(FIS, 3)),
                EnrollmentRules.NONE));
        generate = new GenerateCombinations(new ForwardCheckingSolver(), replica, 50);
        suggest = new SuggestAlternatives(new ForwardCheckingSolver(), replica, 50);
    }

    private static StudentContext student(StudentFilters filters, CourseId... courses) {
        return new StudentContext(new StudentId("s1"), Arrays.asList(courses), Preferences.NONE, filters);
    }

    private static StudentFilters shifts(String... values) {
        return new StudentFilters(Set.of(values), Set.of(), List.of());
    }

    private static List<List<String>> ids(Combinations result) {
        return result.schedules().stream()
                .map(s -> s.schedule().sections().stream().map(x -> x.id().value()).toList()).toList();
    }

    @Test
    void withoutFiltersEveryClashFreeCombinationIsReturned() throws Exception {
        Combinations result = generate.execute(student(StudentFilters.NONE, MAT, FIS));
        assertEquals(6, result.schedules().size());
        assertTrue(result.coursesWithoutOptions().isEmpty());
    }

    @Test
    void shiftFilterKeepsOnlyThatShift() throws Exception {
        Combinations result = generate.execute(student(shifts("Diurna"), MAT, FIS));
        assertEquals(List.of(List.of("MAT-AM", "FIS-AM")), ids(result));
        assertTrue(result.coursesWithoutOptions().isEmpty());
    }

    @Test
    void allowedWindowsAcceptOnlyClassesFullyInside() throws Exception {
        TimeSlot morning = TimeSlot.of(Weekday.MONDAY, 360, 480).orElseThrow();
        TimeSlot tuesdayMorning = TimeSlot.of(Weekday.TUESDAY, 360, 420).orElseThrow(); // solo la primera hora
        TimeSlot tuesdayNext = TimeSlot.of(Weekday.TUESDAY, 420, 480).orElseThrow(); // une con la anterior
        StudentFilters allowed = new StudentFilters(Set.of(), Set.of(), List.of(morning, tuesdayMorning, tuesdayNext));
        Combinations result = generate.execute(student(allowed, MAT, FIS));
        assertEquals(List.of(List.of("MAT-AM", "FIS-AM")), ids(result));

        StudentFilters tooShort = new StudentFilters(Set.of(), Set.of(), List.of(morning, tuesdayMorning));
        Combinations none = generate.execute(student(tooShort, MAT, FIS));
        assertTrue(none.schedules().isEmpty());
        assertEquals(List.of(FIS), none.coursesWithoutOptions());
    }

    @Test
    void campusCombinesWithShiftAndGroupsWithoutCampusAreExcluded() throws Exception {
        StudentFilters filters = new StudentFilters(Set.of("diurna", "nocturna"), Set.of("norte"), List.of());
        Combinations result = generate.execute(student(filters, MAT, FIS));
        // Sede Norte: MAT-AM (diurna) y FIS-PM (nocturna); FIS-X no tiene sede ni jornada.
        assertEquals(List.of(List.of("MAT-AM", "FIS-PM")), ids(result));
    }

    @Test
    void courseLeftWithoutGroupsIsReported() throws Exception {
        Combinations result = generate.execute(student(shifts("sabatina"), MAT, FIS));
        assertTrue(result.schedules().isEmpty());
        assertEquals(List.of(MAT, FIS), result.coursesWithoutOptions());
        assertTrue(result.complete());
    }

    @Test
    void courseWithoutSeatsOrUnknownIsAlsoReported() throws Exception {
        Combinations result = generate.execute(student(StudentFilters.NONE, MAT, new CourseId("QUI")));
        assertEquals(List.of(new CourseId("QUI")), result.coursesWithoutOptions());
    }

    @Test
    void alternativesRespectTheFilters() throws Exception {
        Alternatives result = suggest.execute(student(shifts("nocturna"), MAT, FIS),
                Map.of(MAT, new SectionId("MAT-AM"), FIS, new SectionId("FIS-AM")));
        // La selección actual es diurna: no cumple el filtro, así que no es válida y se cambia.
        assertFalse(result.selectionValid());
        assertEquals(1, result.alternatives().size());
        Alternatives.Alternative best = result.alternatives().getFirst();
        assertEquals(2, best.distance());
        assertEquals(List.of(Reason.FILTERED, Reason.FILTERED), best.changes().stream().map(Alternatives.Change::reason).toList());
        assertTrue(result.coursesWithoutOptions().isEmpty());
    }

    @Test
    void aChosenGroupWithoutSlotsOrCampusIsNotFilteredByCampus() throws Exception {
        new ApplyLogEntry(replica).execute(new CatalogLogEntry.Snapshot(4, List.of(
                new SectionSeats(section("MAT-AM", MAT, Weekday.MONDAY, 360, "diurna", "Norte"), 5),
                new SectionSeats(new Section(new SectionId("FIS-V"), FIS, List.of(), 30), 5)),
                List.of(new Course(MAT, 3), new Course(FIS, 3)), EnrollmentRules.NONE));
        StudentFilters north = new StudentFilters(Set.of(), Set.of("norte"), List.of());

        Alternatives result = suggest.execute(student(north, MAT, FIS),
                Map.of(MAT, new SectionId("MAT-AM"), FIS, new SectionId("FIS-V")));

        assertTrue(result.selectionValid());
        assertEquals(0, result.alternatives().getFirst().distance());
        assertTrue(result.alternatives().getFirst().changes().isEmpty());
        assertEquals(List.of(List.of("MAT-AM", "FIS-V")), ids(generate.execute(student(north, MAT, FIS))));
    }

    @Test
    void enrolledGroupIsExemptFromTheFilters() throws Exception {
        Alternatives result = suggest.execute(student(shifts("nocturna"), MAT, FIS),
                Map.of(MAT, new SectionId("MAT-AM"), FIS, new SectionId("FIS-AM")),
                Set.of(new SectionId("MAT-AM")));
        assertFalse(result.selectionValid(), "FIS-AM no está inscrito y no cumple el filtro");
        // MAT-AM (inscrito) se conserva; FIS pasa a su grupo nocturno.
        Alternatives.Alternative best = result.alternatives().getFirst();
        assertEquals(List.of("MAT-AM", "FIS-PM"),
                best.schedule().sections().stream().map(s -> s.id().value()).toList());
        assertEquals(1, best.distance());
        assertEquals(Reason.FILTERED, best.changes().getFirst().reason());
        // Las opciones de MAT son el inscrito (exento) y el nocturno que sí cumple el filtro.
        assertEquals(2, result.alternatives().size());
    }

    @Test
    void selectionThatPassesTheFiltersIsStillValid() throws Exception {
        Alternatives result = suggest.execute(student(shifts("diurna"), MAT, FIS),
                Map.of(MAT, new SectionId("MAT-AM"), FIS, new SectionId("FIS-AM")));
        assertTrue(result.selectionValid());
        assertEquals(0, result.alternatives().getFirst().distance());
    }

    @Test
    void alternativesReportCoursesWithoutOptions() throws Exception {
        Alternatives result = suggest.execute(student(shifts("sabatina"), MAT, FIS), Map.of());
        assertTrue(result.alternatives().isEmpty());
        assertEquals(List.of(MAT, FIS), result.coursesWithoutOptions());
    }

    @Test
    void enrolledGroupKeepsItsCourseOutOfCoursesWithoutOptions() throws Exception {
        Alternatives result = suggest.execute(student(shifts("sabatina"), MAT), Map.of(MAT, new SectionId("MAT-AM")),
                Set.of(new SectionId("MAT-AM")));
        assertTrue(result.coursesWithoutOptions().isEmpty());
        assertEquals(1, result.alternatives().size());
        assertEquals(0, result.alternatives().getFirst().distance());
    }
}
