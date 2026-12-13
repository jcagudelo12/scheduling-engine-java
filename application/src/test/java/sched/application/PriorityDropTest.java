package sched.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import sched.application.PriorityDrop.Outcome;
import sched.application.PriorityDrop.Verdict;
import sched.domain.CourseId;

/** El plan voraz de {@link PriorityDrop}, con una sonda de mentira. */
class PriorityDropTest {

    private static CourseId c(String id) {
        return new CourseId(id);
    }

    @Test
    void anUnknownVerdictNeverAddsTheCourseAndMarksThePlanInexact() {
        // Con las obligatorias {M} todo cabe, pero con B no se pudo probar.
        PriorityDrop.Plan plan = PriorityDrop.plan(List.of(c("M")), List.of(c("A"), c("B")),
                courses -> courses.contains(c("B")) ? Verdict.UNKNOWN : Verdict.FITS);

        assertEquals(Outcome.PLANNED, plan.outcome());
        assertEquals(Set.of(c("M"), c("A")), plan.kept());
        assertEquals(List.of(c("B")), plan.dropped());
        assertFalse(plan.exact());
    }

    @Test
    void mandatoryCoursesDecideBeforeAnythingIsDropped() {
        assertEquals(Outcome.MANDATORY_DO_NOT_FIT,
                PriorityDrop.plan(List.of(c("M")), List.of(c("A")), courses -> Verdict.DOES_NOT_FIT).outcome());
        PriorityDrop.Plan unknown = PriorityDrop.plan(List.of(c("M")), List.of(c("A")), courses -> Verdict.UNKNOWN);
        assertEquals(Outcome.MANDATORY_UNKNOWN, unknown.outcome());
        assertFalse(unknown.exact());
        assertTrue(unknown.dropped().isEmpty());
    }

    @Test
    void withoutMandatoryCoursesTheEmptySetIsNotProbed() {
        PriorityDrop.Plan plan = PriorityDrop.plan(List.of(), List.of(c("A")), courses -> {
            assertFalse(courses.isEmpty());
            return Verdict.FITS;
        });
        assertEquals(Set.of(c("A")), plan.kept());
        assertTrue(plan.exact());
    }
}
