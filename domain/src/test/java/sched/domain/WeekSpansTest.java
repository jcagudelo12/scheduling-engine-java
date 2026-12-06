package sched.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** Las franjas precalculadas de un grupo ({@link WeekSpans}) deben cruzarse exactamente como {@link TimeSlot#overlaps}. */
class WeekSpansTest {

    private static TimeSlot slot(Weekday day, int start, int end) {
        return TimeSlot.of(day, start, end).orElseThrow();
    }

    private static Section section(String id, TimeSlot... slots) {
        return new Section(new SectionId(id), new CourseId("C"), List.of(slots), 30);
    }

    private static boolean clash(Section a, Section b) {
        return a.weekSpans().overlaps(b.weekSpans());
    }

    @Test
    void contiguousSlotsDoNotClash() {
        assertFalse(clash(section("A", slot(Weekday.MONDAY, 480, 600)), section("B", slot(Weekday.MONDAY, 600, 720))));
    }

    @Test
    void overlappingSlotsClash() {
        assertTrue(clash(section("A", slot(Weekday.MONDAY, 480, 600)), section("B", slot(Weekday.MONDAY, 599, 720))));
    }

    @Test
    void differentDaysDoNotClash() {
        assertFalse(clash(section("A", slot(Weekday.MONDAY, 480, 600)), section("B", slot(Weekday.TUESDAY, 480, 600))));
    }

    @Test
    void midnightBoundaryBetweenDaysDoesNotClash() {
        assertFalse(clash(section("A", slot(Weekday.MONDAY, 1380, 1440)), section("B", slot(Weekday.TUESDAY, 0, 60))));
    }

    @Test
    void containedSlotClashes() {
        assertTrue(clash(section("A", slot(Weekday.FRIDAY, 360, 900)), section("B", slot(Weekday.FRIDAY, 600, 660))));
    }

    @Test
    void sectionWithoutSlotsNeverClashes() {
        Section none = section("A");
        assertFalse(clash(none, section("B", slot(Weekday.MONDAY, 0, 1440))));
        assertFalse(clash(none, none));
        assertEquals(0, none.weekSpans().count());
    }

    @Test
    void overlappingAndTouchingSlotsOfTheSameSectionAreMerged() {
        Section s = section("A", slot(Weekday.MONDAY, 600, 700), slot(Weekday.MONDAY, 480, 620), slot(Weekday.MONDAY, 700, 720));
        assertEquals(1, s.weekSpans().count());
        assertTrue(clash(s, section("B", slot(Weekday.MONDAY, 710, 800))));
        assertFalse(clash(s, section("C", slot(Weekday.MONDAY, 720, 800))));
    }

    @Test
    void spansAreRecomputedWhenASectionChangesSlots() {
        Section before = section("A", slot(Weekday.MONDAY, 480, 600));
        Section after = section("A", slot(Weekday.TUESDAY, 480, 600));
        Section probe = section("P", slot(Weekday.MONDAY, 500, 520));
        assertTrue(clash(before, probe));
        assertFalse(clash(after, probe));
        assertNotEquals(before, after);
        assertNotEquals(before.weekSpans(), after.weekSpans());
        assertEquals(before, section("A", slot(Weekday.MONDAY, 480, 600)));
        assertEquals(before.hashCode(), section("A", slot(Weekday.MONDAY, 480, 600)).hashCode());
    }

    @Test
    void blockBoundariesOfTheCoarseSummaryDoNotChangeTheAnswer() {
        // Los bloques del resumen miden 160 minutos: justo en el borde, tocando y pasando por un minuto.
        assertFalse(clash(section("A", slot(Weekday.MONDAY, 0, 160)), section("B", slot(Weekday.MONDAY, 160, 200))));
        assertTrue(clash(section("A", slot(Weekday.MONDAY, 0, 161)), section("B", slot(Weekday.MONDAY, 160, 200))));
        assertTrue(clash(section("A", slot(Weekday.MONDAY, 159, 160)), section("B", slot(Weekday.MONDAY, 100, 200))));
        // Una franja que cruza varios bloques y otra al final de la semana.
        assertTrue(clash(section("A", slot(Weekday.SUNDAY, 0, 1440)), section("B", slot(Weekday.SUNDAY, 1430, 1440))));
        assertFalse(clash(section("A", slot(Weekday.SUNDAY, 0, 1430)), section("B", slot(Weekday.SUNDAY, 1430, 1440))));
    }

    @Test
    void agreesWithTimeSlotOverlapsOnRandomSections() {
        Random random = new Random(42);
        for (int round = 0; round < 400; round++) {
            List<Section> sections = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                List<TimeSlot> slots = new ArrayList<>();
                int count = random.nextInt(4);
                for (int j = 0; j < count; j++) {
                    int start = random.nextInt(24 * 60 - 1);
                    int end = start + 1 + random.nextInt(Math.min(300, 24 * 60 - start));
                    slots.add(slot(Weekday.values()[random.nextInt(Weekday.values().length)], start, end));
                }
                sections.add(new Section(new SectionId("S" + i), new CourseId("C"), slots, 30));
            }
            for (Section a : sections) {
                for (Section b : sections) {
                    assertEquals(a.clashesWith(b), clash(a, b), a + " vs " + b);
                }
            }
        }
    }
}
