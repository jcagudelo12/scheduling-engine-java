package sched.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sched.domain.Course;
import sched.domain.CourseId;
import sched.domain.Criterion;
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
import sched.solver.BacktrackingSolver;
import sched.solver.ForwardCheckingSolver;
import sched.solver.Solver;

/** Días libres, tope diario de minutos y mínimo de créditos en {@link GenerateCombinations} y {@link SuggestAlternatives}. */
class DayAndCreditFiltersUseCasesTest {

    private static final CourseId MAT = new CourseId("MAT");
    private static final CourseId FIS = new CourseId("FIS");

    private final CatalogReplica replica = new CatalogReplica();

    private static Section section(String id, CourseId course, TimeSlot... slots) {
        return new Section(new SectionId(id), course, List.of(slots), 30);
    }

    private static TimeSlot slot(Weekday day, int fromHour, int toHour) {
        return TimeSlot.of(day, fromHour * 60, toHour * 60).orElseThrow();
    }

    @BeforeEach
    void loadCatalog() throws Exception {
        new ApplyLogEntry(replica).execute(new CatalogLogEntry.Snapshot(1, List.of(
                new SectionSeats(section("MAT-LU", MAT, slot(Weekday.MONDAY, 8, 11)), 5),
                new SectionSeats(section("MAT-SA", MAT, slot(Weekday.SATURDAY, 8, 11)), 5),
                new SectionSeats(section("FIS-LU", FIS, slot(Weekday.MONDAY, 12, 14)), 5),
                new SectionSeats(section("FIS-MA", FIS, slot(Weekday.TUESDAY, 12, 14)), 5)),
                List.of(new Course(MAT, 4), new Course(FIS, 3)), EnrollmentRules.NONE));
    }

    private static StudentContext student(StudentFilters filters, List<Criterion> criteria, CourseId... courses) {
        return new StudentContext(new StudentId("s1"), Arrays.asList(courses), Preferences.NONE, filters, criteria);
    }

    private static StudentFilters filters(Set<Weekday> freeDays, int maxDailyMinutes, int minCredits) {
        return new StudentFilters(Set.of(), Set.of(), List.of(), freeDays, maxDailyMinutes, minCredits);
    }

    private static List<List<String>> ids(Combinations result) {
        return result.schedules().stream()
                .map(s -> s.schedule().sections().stream().map(x -> x.id().value()).toList()).toList();
    }

    private GenerateCombinations generate(Solver solver) {
        return new GenerateCombinations(solver, replica, 50);
    }

    @Test
    void freeDaysDropTheGroupsOfThoseDays() throws Exception {
        Combinations result = generate(new ForwardCheckingSolver())
                .execute(student(filters(Set.of(Weekday.SATURDAY), 0, 0), List.of(), MAT, FIS));
        assertEquals(List.of(List.of("MAT-LU", "FIS-LU"), List.of("MAT-LU", "FIS-MA")), ids(result));
        assertNull(result.emptyReason());
    }

    @Test
    void freeDaysThatLeaveACourseWithoutGroupsReportIt() throws Exception {
        Combinations result = generate(new ForwardCheckingSolver())
                .execute(student(filters(Set.of(Weekday.MONDAY, Weekday.SATURDAY), 0, 0), List.of(), MAT, FIS));
        assertTrue(result.schedules().isEmpty());
        assertEquals(List.of(MAT), result.coursesWithoutOptions());
    }

    @Test
    void dailyMaximumLimitsTheSumAcrossCoursesInEverySolver() throws Exception {
        // MAT-LU (3 h) + FIS-LU (2 h) = 5 h el lunes: con 4 h no pueden ir juntos.
        for (Solver solver : List.of(new ForwardCheckingSolver(), new BacktrackingSolver())) {
            for (List<Criterion> criteria : List.of(List.<Criterion>of(), List.of(Criterion.DAYS, Criterion.GAPS))) {
                Combinations result = generate(solver)
                        .execute(student(filters(Set.of(), 240, 0), criteria, MAT, FIS));
                assertEquals(3, result.schedules().size(), solver + " " + criteria);
                assertTrue(ids(result).stream().noneMatch(c -> c.equals(List.of("MAT-LU", "FIS-LU"))));
            }
        }
    }

    @Test
    void aGroupThatAloneExceedsTheDailyMaximumIsDroppedFromTheDomain() throws Exception {
        Combinations result = generate(new ForwardCheckingSolver())
                .execute(student(filters(Set.of(), 170, 0), List.of(), MAT, FIS));
        assertTrue(result.schedules().isEmpty());
        assertEquals(List.of(MAT), result.coursesWithoutOptions());
    }

    @Test
    void minCreditsAboveTheTotalGivesAnEmptyAnswerWithAReason() throws Exception {
        Combinations result = generate(new ForwardCheckingSolver())
                .execute(student(filters(Set.of(), 0, 8), List.of(), MAT, FIS));
        assertTrue(result.schedules().isEmpty());
        assertEquals(7, result.totalCredits());
        assertEquals(EmptyReason.MIN_CREDITS_NOT_MET, result.emptyReason());
        assertTrue(result.coursesWithoutOptions().isEmpty());
        assertTrue(result.complete());
    }

    @Test
    void minCreditsReachedChangesNothing() throws Exception {
        Combinations plain = generate(new ForwardCheckingSolver()).execute(student(StudentFilters.NONE, List.of(), MAT, FIS));
        Combinations exact = generate(new ForwardCheckingSolver())
                .execute(student(filters(Set.of(), 0, 7), List.of(), MAT, FIS));
        assertEquals(ids(plain), ids(exact));
        assertNull(exact.emptyReason());
        assertNull(plain.emptyReason());
    }

    @Test
    void minCreditsCountsOnlyTheRequestedCourses() throws Exception {
        assertEquals(EmptyReason.MIN_CREDITS_NOT_MET, generate(new ForwardCheckingSolver())
                .execute(student(filters(Set.of(), 0, 5), List.of(), MAT)).emptyReason());
    }

    @Test
    void alternativesApplyTheNewFiltersToo() throws Exception {
        SuggestAlternatives suggest = new SuggestAlternatives(new ForwardCheckingSolver(), replica, 50);
        Map<CourseId, SectionId> selection = Map.of(MAT, new SectionId("MAT-SA"), FIS, new SectionId("FIS-LU"));
        Alternatives free = suggest.execute(student(filters(Set.of(Weekday.SATURDAY), 0, 0), List.of(), MAT, FIS), selection);
        assertEquals(List.of("MAT-LU", "FIS-LU"),
                free.alternatives().getFirst().schedule().sections().stream().map(s -> s.id().value()).toList());
        Alternatives limited = suggest.execute(student(filters(Set.of(), 240, 0), List.of(), MAT, FIS), selection);
        assertEquals(List.of("MAT-SA", "FIS-LU"),
                limited.alternatives().getFirst().schedule().sections().stream().map(s -> s.id().value()).toList());
        assertEquals(0, limited.alternatives().getFirst().distance());

        Alternatives below = suggest.execute(student(filters(Set.of(), 0, 9), List.of(), MAT, FIS), selection);
        assertTrue(below.alternatives().isEmpty());
        assertEquals(EmptyReason.MIN_CREDITS_NOT_MET, below.emptyReason());
        assertTrue(below.coursesWithoutOptions().isEmpty());
        assertNull(free.emptyReason());
    }
}
