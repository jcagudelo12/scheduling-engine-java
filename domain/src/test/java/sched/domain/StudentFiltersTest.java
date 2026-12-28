package sched.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class StudentFiltersTest {

    private static TimeSlot slot(Weekday day, int start, int end) {
        return TimeSlot.of(day, start, end).orElseThrow();
    }

    private static Section section(String shift, String campus, TimeSlot... slots) {
        return new Section(new SectionId("S"), new CourseId("C"), List.of(slots), 30, shift, campus);
    }

    @Test
    void sectionWithoutShiftAndCampusUsesEmptyStrings() {
        Section compat = new Section(new SectionId("S"), new CourseId("C"), List.of(), 30);
        assertEquals("", compat.shift());
        assertEquals("", compat.campus());
        Section nulls = new Section(new SectionId("S"), new CourseId("C"), List.of(), 30, null, "  Norte ");
        assertEquals("", nulls.shift());
        assertEquals("Norte", nulls.campus());
    }

    @Test
    void noneAdmitsEverything() {
        assertTrue(StudentFilters.NONE.isEmpty());
        assertTrue(StudentFilters.NONE.admits(section("", "", slot(Weekday.MONDAY, 0, 1440))));
    }

    @Test
    void shiftMatchesIgnoringCaseAndSurroundingSpaces() {
        StudentFilters filters = new StudentFilters(Set.of(" Diurna "), Set.of(), List.of());
        assertTrue(filters.admits(section("diurna", "")));
        assertTrue(filters.admits(section("DIURNA", "")));
        assertFalse(filters.admits(section("nocturna", "")));
    }

    @Test
    void sectionsWithoutTheFieldAreExcludedWhenFiltering() {
        TimeSlot monday = slot(Weekday.MONDAY, 360, 480);
        assertFalse(new StudentFilters(Set.of("diurna"), Set.of(), List.of()).admits(section("", "Norte", monday)));
        assertFalse(new StudentFilters(Set.of(), Set.of("Norte"), List.of()).admits(section("diurna", "", monday)));
    }

    @Test
    void shiftFilterOnASectionWithoutSlotsOnlyAppliesIfItDeclaresOne() {
        StudentFilters filters = new StudentFilters(Set.of("diurna"), Set.of(), List.of());
        assertTrue(filters.admits(section("", "")));
        assertTrue(filters.admits(section("   ", "")));
        assertTrue(filters.admits(section("Diurna", "")));
        assertFalse(filters.admits(section("virtual", "")));
        // Con franjas, la falta de jornada sigue descartando.
        assertFalse(filters.admits(section("", "", slot(Weekday.MONDAY, 360, 480))));
    }

    @Test
    void campusFilterOnASectionWithoutSlotsOnlyAppliesIfItDeclaresOne() {
        StudentFilters north = new StudentFilters(Set.of(), Set.of("Norte"), List.of());
        assertTrue(north.admits(section("", "")));
        assertTrue(north.admits(section("", "norte")));
        assertFalse(north.admits(section("", "Virtual")));
        assertTrue(new StudentFilters(Set.of(), Set.of("virtual"), List.of()).admits(section("", "Virtual")));
        assertFalse(north.admits(section("", "", slot(Weekday.MONDAY, 360, 480))));
    }

    @Test
    void shiftAndCampusAreCheckedSeparatelyOnASectionWithoutSlots() {
        StudentFilters filters = new StudentFilters(Set.of("diurna"), Set.of("Norte"), List.of());
        assertTrue(filters.admits(section("", "")));
        assertTrue(filters.admits(section("diurna", "")));
        assertTrue(filters.admits(section("", "Norte")));
        assertFalse(filters.admits(section("", "Virtual")));
        assertFalse(filters.admits(section("nocturna", "")));
    }

    @Test
    void aSectionWithoutSlotsTakesNoTimeSoTimeFiltersAdmitIt() {
        Section empty = section("", "");
        assertTrue(new StudentFilters(Set.of(), Set.of(), List.of(slot(Weekday.MONDAY, 360, 480))).admits(empty));
        assertTrue(new StudentFilters(Set.of(), Set.of(), List.of(), Set.of(Weekday.values()), 0, 0).admits(empty));
        assertTrue(new StudentFilters(Set.of(), Set.of(), List.of(), Set.of(), 1, 0).admits(empty));
    }

    @Test
    void campusAndShiftCombineWithAnd() {
        StudentFilters filters = new StudentFilters(Set.of("diurna"), Set.of("sede norte"), List.of());
        assertTrue(filters.admits(section("diurna", "Sede Norte")));
        assertFalse(filters.admits(section("diurna", "Sede Centro")));
        assertFalse(filters.admits(section("nocturna", "Sede Norte")));
    }

    @Test
    void blankValuesAreIgnored() {
        assertTrue(new StudentFilters(Set.of(" "), Set.of(""), List.of()).isEmpty());
    }

    @Test
    void classMustBeEntirelyInsideAnAllowedWindow() {
        StudentFilters filters = new StudentFilters(Set.of(), Set.of(), List.of(slot(Weekday.MONDAY, 360, 480)));
        assertTrue(filters.admits(section("", "", slot(Weekday.MONDAY, 360, 480))));
        assertTrue(filters.admits(section("", "", slot(Weekday.MONDAY, 400, 450))));
        // Se sale por un extremo: rechazada aunque se solape.
        assertFalse(filters.admits(section("", "", slot(Weekday.MONDAY, 420, 540))));
        assertFalse(filters.admits(section("", "", slot(Weekday.MONDAY, 300, 400))));
        // Otro día.
        assertFalse(filters.admits(section("", "", slot(Weekday.TUESDAY, 360, 480))));
    }

    @Test
    void touchingWindowsOfTheSameDayAreMerged() {
        StudentFilters filters = new StudentFilters(Set.of(), Set.of(), List.of(
                slot(Weekday.MONDAY, 420, 480), slot(Weekday.MONDAY, 360, 420), slot(Weekday.MONDAY, 470, 500)));
        assertEquals(List.of(slot(Weekday.MONDAY, 360, 500)), filters.allowed());
        assertTrue(filters.admits(section("", "", slot(Weekday.MONDAY, 360, 480))));
    }

    @Test
    void windowsWithAGapOrOnDifferentDaysAreNotMerged() {
        StudentFilters filters = new StudentFilters(Set.of(), Set.of(), List.of(
                slot(Weekday.MONDAY, 360, 420), slot(Weekday.MONDAY, 421, 480), slot(Weekday.TUESDAY, 420, 500)));
        assertEquals(3, filters.allowed().size());
        assertFalse(filters.admits(section("", "", slot(Weekday.MONDAY, 400, 450))));
    }

    @Test
    void everySlotOfAMultiSlotSectionMustFit() {
        StudentFilters filters = new StudentFilters(Set.of(), Set.of(), List.of(
                slot(Weekday.MONDAY, 360, 480), slot(Weekday.WEDNESDAY, 360, 480)));
        assertTrue(filters.admits(section("", "",
                slot(Weekday.MONDAY, 360, 420), slot(Weekday.WEDNESDAY, 420, 480))));
        assertFalse(filters.admits(section("", "",
                slot(Weekday.MONDAY, 360, 420), slot(Weekday.FRIDAY, 360, 420))));
    }

    @Test
    void shiftAndAllowedWindowsAreMutuallyExclusive() {
        assertThrows(IllegalArgumentException.class, () -> new StudentFilters(
                Set.of("diurna"), Set.of(), List.of(slot(Weekday.MONDAY, 360, 480))));
        // La sede sí se combina con las franjas.
        StudentFilters ok = new StudentFilters(Set.of(), Set.of("Norte"), List.of(slot(Weekday.MONDAY, 360, 480)));
        assertTrue(ok.admits(section("", "norte", slot(Weekday.MONDAY, 360, 420))));
        assertFalse(ok.admits(section("", "centro", slot(Weekday.MONDAY, 360, 420))));
    }

    @Test
    void slotContainmentIsHalfOpen() {
        assertTrue(slot(Weekday.MONDAY, 360, 480).contains(slot(Weekday.MONDAY, 360, 480)));
        assertFalse(slot(Weekday.MONDAY, 360, 480).contains(slot(Weekday.MONDAY, 359, 480)));
        assertFalse(slot(Weekday.MONDAY, 360, 480).contains(slot(Weekday.TUESDAY, 360, 480)));
    }

    @Test
    void studentContextDefaultsToNoFilters() {
        StudentContext student = new StudentContext(new StudentId("s"), List.of(new CourseId("C")));
        assertEquals(StudentFilters.NONE, student.filters());
        assertEquals(StudentFilters.NONE, new StudentContext(new StudentId("s"), List.of(), null, null).filters());
    }
}
