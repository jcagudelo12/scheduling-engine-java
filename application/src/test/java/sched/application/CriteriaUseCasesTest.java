package sched.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
import sched.solver.ForwardCheckingSolver;

/** Criterios de orden del estudiante en {@link GenerateCombinations} y {@link SuggestAlternatives}. */
class CriteriaUseCasesTest {

    private static final CourseId MAT = new CourseId("MAT");
    private static final CourseId FIS = new CourseId("FIS");

    private final CatalogReplica replica = new CatalogReplica();
    private GenerateCombinations generate;
    private SuggestAlternatives suggest;

    private static Section section(String id, CourseId course, Weekday day, int fromHour, int toHour, String campus) {
        return new Section(new SectionId(id), course,
                List.of(TimeSlot.of(day, fromHour * 60, toHour * 60).orElseThrow()), 30, "", campus);
    }

    @BeforeEach
    void loadCatalog() throws Exception {
        // MAT-A lunes 8-10 (2 cupos), MAT-B martes 8-10 (9). FIS-A lunes 12-14 (8, Norte), FIS-B lunes 10-12 (8, Sur).
        new ApplyLogEntry(replica).execute(new CatalogLogEntry.Snapshot(1, List.of(
                new SectionSeats(section("MAT-A", MAT, Weekday.MONDAY, 8, 10, "Norte"), 2),
                new SectionSeats(section("MAT-B", MAT, Weekday.TUESDAY, 8, 10, "Norte"), 9),
                new SectionSeats(section("FIS-A", FIS, Weekday.MONDAY, 12, 14, "Norte"), 8),
                new SectionSeats(section("FIS-B", FIS, Weekday.MONDAY, 10, 12, "Sur"), 8)),
                List.of(new Course(MAT, 3), new Course(FIS, 3)), EnrollmentRules.NONE));
        generate = new GenerateCombinations(new ForwardCheckingSolver(), replica, 10);
        suggest = new SuggestAlternatives(new ForwardCheckingSolver(), replica, 10);
    }

    private static StudentContext student(Preferences preferences, Criterion... criteria) {
        return new StudentContext(new StudentId("s1"), List.of(MAT, FIS), preferences, StudentFilters.NONE,
                List.of(criteria));
    }

    private static List<String> ids(ScoredSchedule s) {
        return s.schedule().sections().stream().map(x -> x.id().value()).toList();
    }

    private static Map<Criterion, Long> scores(Object... pairs) {
        Map<Criterion, Long> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((Criterion) pairs[i], ((Number) pairs[i + 1]).longValue());
        }
        return map;
    }

    @Test
    void daysThenGapsOrderTheCombinationsAndReportTheirScores() throws Exception {
        Combinations result = generate.execute(student(Preferences.NONE, Criterion.DAYS, Criterion.GAPS));
        assertEquals(List.of(List.of("MAT-A", "FIS-B"), List.of("MAT-A", "FIS-A"), List.of("MAT-B", "FIS-A"),
                List.of("MAT-B", "FIS-B")), result.schedules().stream().map(CriteriaUseCasesTest::ids).toList());
        assertEquals(scores(Criterion.DAYS, 1, Criterion.GAPS, 0), result.schedules().get(0).scores());
        assertEquals(scores(Criterion.DAYS, 1, Criterion.GAPS, 120), result.schedules().get(1).scores());
        assertEquals(scores(Criterion.DAYS, 2, Criterion.GAPS, 0), result.schedules().get(2).scores());
        assertTrue(result.complete());
    }

    @Test
    void seatsComeFromTheCatalogAndBiggerIsBetter() throws Exception {
        Combinations result = generate.execute(student(Preferences.NONE, Criterion.SEATS, Criterion.CAMPUS_CHANGES));
        assertEquals(List.of("MAT-B", "FIS-A"), ids(result.schedules().get(0)));
        assertEquals(scores(Criterion.SEATS, 8, Criterion.CAMPUS_CHANGES, 0), result.schedules().get(0).scores());
        assertEquals(scores(Criterion.SEATS, 2, Criterion.CAMPUS_CHANGES, 0), result.schedules().get(2).scores());
        assertEquals(scores(Criterion.SEATS, 2, Criterion.CAMPUS_CHANGES, 1), result.schedules().get(3).scores());
    }

    @Test
    void penaltyIsStillReportedWhenAvoidIsNotACriterion() throws Exception {
        Preferences avoid = new Preferences(List.of(TimeSlot.of(Weekday.MONDAY, 8 * 60, 10 * 60).orElseThrow()));
        Combinations result = generate.execute(student(avoid, Criterion.DAYS));
        // MAT-A cae en la franja a evitar; MAT-B no. Por días (1) ganan las de MAT-A pese a la penalización.
        assertEquals(List.of("MAT-A", "FIS-A"), ids(result.schedules().get(0)));
        assertEquals(1, result.schedules().get(0).penalty());
        assertEquals(0, result.schedules().get(2).penalty());
        // Con avoid como primer criterio, ganan las que no lo pisan.
        Combinations byAvoid = generate.execute(student(avoid, Criterion.AVOID, Criterion.DAYS));
        assertEquals("MAT-B", ids(byAvoid.schedules().get(0)).getFirst());
        assertEquals(scores(Criterion.AVOID, 0, Criterion.DAYS, 2), byAvoid.schedules().get(0).scores());
    }

    @Test
    void withoutCriteriaTheResultIsTheUsualOneWithNoScores() throws Exception {
        Combinations result = generate.execute(student(Preferences.NONE));
        assertEquals(4, result.schedules().size());
        assertTrue(result.schedules().stream().allMatch(s -> s.scores().isEmpty()));
    }

    @Test
    void alternativesKeepDistanceFirstThenTheStudentCriteria() throws Exception {
        StudentContext student = student(Preferences.NONE, Criterion.DAYS, Criterion.SEATS);
        Alternatives result = suggest.execute(student,
                Map.of(MAT, new SectionId("MAT-A"), FIS, new SectionId("FIS-A")));
        List<Alternatives.Alternative> found = result.alternatives();
        assertEquals(List.of(0, 1, 1, 2), found.stream().map(Alternatives.Alternative::distance).toList());
        // Distancia 1: (MAT-A, FIS-B) tiene 1 día; (MAT-B, FIS-A) tiene 2.
        assertEquals(List.of("MAT-A", "FIS-B"), found.get(1).schedule().sections().stream()
                .map(s -> s.id().value()).toList());
        assertEquals(scores(Criterion.DAYS, 1, Criterion.SEATS, 2), found.get(1).scores());
        assertEquals(scores(Criterion.DAYS, 2, Criterion.SEATS, 8), found.get(2).scores());
    }

    @Test
    void alternativesWithoutCriteriaHaveNoScores() throws Exception {
        Alternatives result = suggest.execute(student(Preferences.NONE),
                Map.of(MAT, new SectionId("MAT-A"), FIS, new SectionId("FIS-A")));
        assertTrue(result.alternatives().stream().allMatch(a -> a.scores().isEmpty()));
    }
}
