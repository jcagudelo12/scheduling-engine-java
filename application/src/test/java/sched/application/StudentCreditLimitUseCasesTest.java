package sched.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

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

/** Tope de créditos propio del estudiante (ADR 0024) en los dos casos de uso que buscan horarios. */
class StudentCreditLimitUseCasesTest {

    private static final CourseId MAT = new CourseId("MAT");
    private static final CourseId FIS = new CourseId("FIS");

    private final CatalogReplica replica = new CatalogReplica();
    private final GenerateCombinations generate = new GenerateCombinations(new ForwardCheckingSolver(), replica, 10);
    private final SuggestAlternatives suggest = new SuggestAlternatives(new ForwardCheckingSolver(), replica, 5);

    private static Section section(String id, CourseId course, int fromMinute) {
        return new Section(new SectionId(id), course,
                List.of(TimeSlot.of(Weekday.MONDAY, fromMinute, fromMinute + 60).orElseThrow()), 30);
    }

    /** MAT (4) y FIS (4) suman 8. Con {@code fisStart} igual al de MAT, los dos grupos se cruzan. */
    private void load(int periodLimit, int fisStart) throws AppException {
        new ApplyLogEntry(replica).execute(new CatalogLogEntry.Snapshot(1, List.of(
                new SectionSeats(section("MAT-01", MAT, 420), 5),
                new SectionSeats(section("FIS-01", FIS, fisStart), 5)),
                List.of(new Course(MAT, 4), new Course(FIS, 4)), new EnrollmentRules(periodLimit)));
    }

    private static StudentContext student(int ownMaxCredits) {
        return new StudentContext(new StudentId("s1"), List.of(MAT, FIS), Preferences.NONE, StudentFilters.NONE,
                List.of(), ownMaxCredits);
    }

    private void assertAccepted(int periodLimit, int own, int effective) throws AppException {
        load(periodLimit, 600);

        Combinations combinations = generate.execute(student(own));
        assertEquals(effective, combinations.maxCredits());
        assertEquals(1, combinations.schedules().size());

        Alternatives alternatives = suggest.execute(student(own), Map.of());
        assertEquals(effective, alternatives.maxCredits());
        assertEquals(1, alternatives.alternatives().size());
    }

    private void assertRejected(int periodLimit, int own, int effective) throws AppException {
        load(periodLimit, 600);

        var combinations = assertThrows(AppException.CreditLimitExceeded.class, () -> generate.execute(student(own)));
        assertEquals(8, combinations.totalCredits());
        assertEquals(effective, combinations.maxCredits());
        var alternatives = assertThrows(AppException.CreditLimitExceeded.class,
                () -> suggest.execute(student(own), Map.of()));
        assertEquals(effective, alternatives.maxCredits());
    }

    @Test
    void aHigherOwnLimitAllowsWhatThePeriodWouldReject() throws Exception {
        assertRejected(6, 0, 6);
        assertAccepted(6, 12, 12);
    }

    @Test
    void aLowerOwnLimitRejectsWhatThePeriodWouldAllow() throws Exception {
        assertAccepted(18, 0, 18);
        assertRejected(18, 7, 7);
    }

    @Test
    void theOwnLimitAppliesEvenWhenThePeriodHasNone() throws Exception {
        assertRejected(0, 7, 7);
        assertAccepted(0, 20, 20);
    }

    @Test
    void exactlyTheLimitIsAccepted() throws Exception {
        assertAccepted(6, 8, 8);
    }

    @Test
    void dropOrderDoesNotLiftTheLimitButWorksUnderAHigherOne() throws Exception {
        load(6, 420); // MAT-01 y FIS-01 se cruzan: solo cabe una.

        assertThrows(AppException.CreditLimitExceeded.class,
                () -> generate.execute(student(7), List.of(FIS)));
        assertThrows(AppException.CreditLimitExceeded.class,
                () -> suggest.execute(student(7), Map.of(), Set.of(), List.of(FIS)));

        Combinations combinations = generate.execute(student(8), List.of(FIS));
        assertEquals(List.of(FIS), combinations.droppedCourses());
        assertEquals(4, combinations.totalCredits());
        assertEquals(8, combinations.maxCredits());

        Alternatives alternatives = suggest.execute(student(8), Map.of(), Set.of(), List.of(FIS));
        assertEquals(List.of(FIS), alternatives.droppedCourses());
        assertEquals(8, alternatives.maxCredits());
        assertFalse(alternatives.alternatives().isEmpty());
    }
}
