package sched.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Grupos que duran solo parte del periodo (ADR 0025). */
class DatedSectionTest {

    private static DateRange range(String start, String end) {
        return new DateRange(LocalDate.parse(start), LocalDate.parse(end));
    }

    private static Section section(String id, DateRange dates, Weekday day) {
        return new Section(new SectionId(id), new CourseId(id),
                List.of(TimeSlot.of(day, 480, 600).orElseThrow()), 30, "", "", dates);
    }

    @Test
    void weekdaysAreThoseThatFallInTheRange() {
        // 2027-02-07 es domingo.
        assertEquals(1 << Weekday.SUNDAY.ordinal(), range("2027-02-07", "2027-02-07").weekdays());
        assertEquals(0b1100001, range("2027-02-06", "2027-02-08").weekdays());
        assertEquals(DateRange.ALL_WEEKDAYS, range("2027-02-03", "2027-02-09").weekdays());
        assertEquals(0, range("2027-02-01", "2027-02-07").commonWeekdays(range("2027-02-08", "2027-02-14")));
        // Antes de 1970 el número de día es negativo: 1969-12-29 fue lunes.
        assertEquals(1, range("1969-12-29", "1969-12-29").weekdays());
        assertThrows(IllegalArgumentException.class, () -> range("2027-02-02", "2027-02-01"));
    }

    @Test
    void sectionsClashOnlyIfTheyShareADateOfThatWeekday() {
        // 2027-03-29 es lunes: es la única fecha común.
        DateRange first = range("2027-02-01", "2027-03-29");
        DateRange second = range("2027-03-29", "2027-05-23");
        assertTrue(section("A", first, Weekday.MONDAY).clashesWith(section("B", second, Weekday.MONDAY)));
        Section tuesday = section("A", first, Weekday.TUESDAY);
        assertFalse(tuesday.clashesWith(section("B", second, Weekday.TUESDAY)));
        assertTrue(tuesday.clashesWith(section("B", null, Weekday.TUESDAY)));
        assertTrue(section("B", null, Weekday.TUESDAY).clashesWith(tuesday));
        assertFalse(new Schedule(List.of(tuesday, section("B", second, Weekday.TUESDAY))).hasClashes());
    }

    @Test
    void aSlotWhoseWeekdayIsOutsideTheDatesNeverHappens() {
        Section monday = section("A", range("2027-02-01", "2027-02-01"), Weekday.FRIDAY);
        assertEquals(0, monday.weekSpans().count());
        assertEquals(1, monday.slots().size());
        assertFalse(monday.clashesWith(section("B", null, Weekday.FRIDAY)));
        assertFalse(section("B", null, Weekday.FRIDAY).clashesWith(monday));
    }

    @Test
    void datesArePartOfTheSection() {
        Section whole = section("A", null, Weekday.MONDAY);
        Section dated = section("A", range("2027-02-01", "2027-03-01"), Weekday.MONDAY);
        assertNotEquals(whole, dated);
        assertEquals(dated, section("A", range("2027-02-01", "2027-03-01"), Weekday.MONDAY));
        assertEquals(dated.hashCode(), section("A", range("2027-02-01", "2027-03-01"), Weekday.MONDAY).hashCode());
        assertTrue(dated.toString().contains("2027-03-01"));
    }

    @Test
    void theCatalogKeepsThePeriodOfItsDatedSections() throws Exception {
        Section a = section("A", range("2027-02-01", "2027-03-01"), Weekday.MONDAY);
        Section b = section("B", range("2027-03-02", "2027-05-01"), Weekday.MONDAY);
        Catalog catalog = Catalog.load(1, List.of(new SectionSeats(section("C", null, Weekday.MONDAY), 1),
                new SectionSeats(a, 1), new SectionSeats(b, 0)));
        assertEquals(Optional.of(range("2027-02-01", "2027-05-01")), catalog.datedPeriod());
        catalog.apply(new CatalogEvent(2, new CatalogChange.SeatsChanged(b.id(), 3)));
        assertEquals(Optional.of(range("2027-02-01", "2027-05-01")), catalog.datedPeriod());
        catalog.apply(new CatalogEvent(3, new CatalogChange.SectionUpserted(
                section("B", range("2027-02-15", "2027-02-20"), Weekday.MONDAY), 3)));
        assertEquals(Optional.of(range("2027-02-01", "2027-03-01")), catalog.datedPeriod());
        catalog.apply(new CatalogEvent(4, new CatalogChange.SectionRemoved(a.id())));
        assertEquals(Optional.of(range("2027-02-15", "2027-02-20")), catalog.datedPeriod());
        catalog.apply(new CatalogEvent(5, new CatalogChange.SectionUpserted(section("B", null, Weekday.MONDAY), 3)));
        assertEquals(Optional.empty(), catalog.datedPeriod());
    }
}
