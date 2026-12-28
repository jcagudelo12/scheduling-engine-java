package sched.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Qué tope de créditos se aplica: el propio del estudiante o el del periodo (ADR 0024). */
class EnrollmentRulesTest {

    private static StudentContext student(int ownMaxCredits) {
        return new StudentContext(new StudentId("s1"), List.of(), Preferences.NONE, StudentFilters.NONE, List.of(),
                ownMaxCredits);
    }

    @Test
    void withoutAnOwnLimitThePeriodOneApplies() {
        assertEquals(18, new EnrollmentRules(18).maxCreditsFor(student(0)));
        assertEquals(0, EnrollmentRules.NONE.maxCreditsFor(student(0)));
        assertEquals(18, new EnrollmentRules(18).maxCreditsFor(new StudentContext(new StudentId("s1"), List.of())));
    }

    @Test
    void theOwnLimitReplacesThePeriodOneWhetherHigherOrLower() {
        assertEquals(21, new EnrollmentRules(18).maxCreditsFor(student(21)));
        assertEquals(12, new EnrollmentRules(18).maxCreditsFor(student(12)));
        assertEquals(12, EnrollmentRules.NONE.maxCreditsFor(student(12)));
    }

    @Test
    void aNegativeOwnLimitIsInvalid() {
        assertThrows(IllegalArgumentException.class, () -> student(-1));
    }
}
