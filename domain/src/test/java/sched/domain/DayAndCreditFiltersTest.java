package sched.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Días libres, tope diario de minutos de clase y mínimo de créditos de {@link StudentFilters}. */
class DayAndCreditFiltersTest {

    private static TimeSlot slot(Weekday day, int start, int end) {
        return TimeSlot.of(day, start, end).orElseThrow();
    }

    private static Section section(TimeSlot... slots) {
        return new Section(new SectionId("S"), new CourseId("C"), List.of(slots), 30);
    }

    private static StudentFilters free(Weekday... days) {
        return new StudentFilters(Set.of(), Set.of(), List.of(), Set.of(days), 0, 0);
    }

    private static StudentFilters maxDaily(int minutes) {
        return new StudentFilters(Set.of(), Set.of(), List.of(), Set.of(), minutes, 0);
    }

    @Test
    void freeDaysRejectAnySectionWithAClassOnThoseDays() {
        StudentFilters filters = free(Weekday.SATURDAY, Weekday.FRIDAY);
        assertTrue(filters.admits(section(slot(Weekday.MONDAY, 360, 480), slot(Weekday.THURSDAY, 360, 480))));
        assertFalse(filters.admits(section(slot(Weekday.MONDAY, 360, 480), slot(Weekday.SATURDAY, 360, 480))));
        assertFalse(filters.admits(section(slot(Weekday.FRIDAY, 0, 60))));
    }

    @Test
    void aSectionWithoutSlotsAlwaysPassesTheFreeDays() {
        assertTrue(free(Weekday.MONDAY).admits(section()));
    }

    @Test
    void aSectionThatAloneExceedsTheDailyMaximumIsDiscarded() {
        // 2 + 2 horas el lunes = 240 minutos.
        Section monday = section(slot(Weekday.MONDAY, 360, 480), slot(Weekday.MONDAY, 600, 720));
        assertTrue(maxDaily(240).admits(monday));
        assertFalse(maxDaily(239).admits(monday));
        // Repartidas en dos días, cada día solo tiene 120.
        Section split = section(slot(Weekday.MONDAY, 360, 480), slot(Weekday.TUESDAY, 600, 720));
        assertTrue(maxDaily(120).admits(split));
    }

    @Test
    void maxDayMinutesOfWeekSpansCountsEachDaySeparately() {
        assertEquals(0, section().weekSpans().maxDayMinutes());
        assertEquals(180, section(slot(Weekday.MONDAY, 60, 120), slot(Weekday.TUESDAY, 0, 90),
                slot(Weekday.TUESDAY, 600, 690)).weekSpans().maxDayMinutes());
    }

    @Test
    void minCreditsIsEvaluatedOnTheTotal() {
        StudentFilters filters = new StudentFilters(Set.of(), Set.of(), List.of(), Set.of(), 0, 12);
        assertTrue(filters.meetsMinCredits(12));
        assertTrue(filters.meetsMinCredits(15));
        assertFalse(filters.meetsMinCredits(11));
        assertTrue(StudentFilters.NONE.meetsMinCredits(0));
    }

    @Test
    void theNewFiltersMakeTheFiltersNonEmptyAndCombineWithTheOthers() {
        assertTrue(StudentFilters.NONE.isEmpty());
        assertFalse(free(Weekday.SUNDAY).isEmpty());
        assertFalse(maxDaily(60).isEmpty());
        assertFalse(new StudentFilters(Set.of(), Set.of(), List.of(), Set.of(), 0, 1).isEmpty());
        StudentFilters both = new StudentFilters(Set.of(), Set.of("norte"), List.of(), Set.of(Weekday.MONDAY), 0, 0);
        assertFalse(both.admits(new Section(new SectionId("S"), new CourseId("C"),
                List.of(slot(Weekday.TUESDAY, 0, 60)), 30, "", "Sur")));
        assertTrue(both.admits(new Section(new SectionId("S"), new CourseId("C"),
                List.of(slot(Weekday.TUESDAY, 0, 60)), 30, "", "Norte")));
    }

    @Test
    void negativeValuesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> maxDaily(-1));
        assertThrows(IllegalArgumentException.class,
                () -> new StudentFilters(Set.of(), Set.of(), List.of(), Set.of(), 0, -3));
    }
}
