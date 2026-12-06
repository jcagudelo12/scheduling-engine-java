package sched.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class CatalogTest {

    private static Section section(String id, String course) {
        TimeSlot slot = TimeSlot.of(Weekday.MONDAY, 420, 540).orElseThrow();
        return new Section(new SectionId(id), new CourseId(course), List.of(slot), 30);
    }

    private static CatalogEvent seats(long seq, String id, int available) {
        return new CatalogEvent(seq, new CatalogChange.SeatsChanged(new SectionId(id), available));
    }

    private static List<String> openIds(Catalog catalog, String... courses) {
        List<CourseId> ids = Arrays.stream(courses).map(CourseId::new).toList();
        return catalog.openSectionsOf(ids).stream().map(s -> s.id().value()).toList();
    }

    @Test
    void courseIdsListsCoursesWithSectionsSortedById() throws Exception {
        Catalog catalog = Catalog.load(1, List.of(
                new SectionSeats(section("QUI-01", "QUI"), 5),
                new SectionSeats(section("MAT-01", "MAT"), 0),
                new SectionSeats(section("MAT-02", "MAT"), 5)));
        assertEquals(List.of(new CourseId("MAT"), new CourseId("QUI")), catalog.courseIds());

        catalog.apply(new CatalogEvent(2, new CatalogChange.SectionRemoved(new SectionId("QUI-01"))));
        assertEquals(List.of(new CourseId("MAT")), catalog.courseIds(), "un curso sin grupos ya no figura");
        assertTrue(Catalog.load(1, List.of()).courseIds().isEmpty());
    }

    @Test
    void appliesEventsInOrder() throws Exception {
        Catalog catalog = Catalog.load(10, List.of(new SectionSeats(section("MAT-01", "MAT"), 5)));

        assertEquals(ApplyOutcome.APPLIED, catalog.apply(seats(11, "MAT-01", 0)));
        assertEquals(11, catalog.seq());
        assertEquals(0, catalog.available(new SectionId("MAT-01")).orElseThrow());
    }

    @Test
    void repeatedEventsAreIgnored() throws Exception {
        Catalog catalog = Catalog.load(10, List.of(new SectionSeats(section("MAT-01", "MAT"), 5)));

        assertEquals(ApplyOutcome.DUPLICATE, catalog.apply(seats(10, "MAT-01", 0)));
        assertEquals(5, catalog.available(new SectionId("MAT-01")).orElseThrow());
    }

    @Test
    void gapsAreRejectedWithoutChanges() {
        Catalog catalog = Catalog.load(10, List.of(new SectionSeats(section("MAT-01", "MAT"), 5)));

        SequenceGapException gap = assertThrows(SequenceGapException.class,
                () -> catalog.apply(seats(12, "MAT-01", 0)));
        assertEquals(11, gap.expected());
        assertEquals(12, gap.received());
        assertEquals(10, catalog.seq());
    }

    @Test
    void onlySectionsOfRequestedCoursesAreReturned() {
        Catalog catalog = Catalog.load(1, List.of(
                new SectionSeats(section("MAT-02", "MAT"), 5),
                new SectionSeats(section("ART-01", "ART"), 5),
                new SectionSeats(section("MAT-01", "MAT"), 5),
                new SectionSeats(section("FIS-01", "FIS"), 5)));

        assertEquals(List.of("FIS-01", "MAT-01", "MAT-02"), openIds(catalog, "FIS", "MAT"));
    }

    @Test
    void repeatedCoursesDoNotRepeatSections() {
        Catalog catalog = Catalog.load(1, List.of(new SectionSeats(section("MAT-01", "MAT"), 5)));
        assertEquals(List.of("MAT-01"), openIds(catalog, "MAT", "MAT"));
    }

    @Test
    void indexFollowsUpsertsAndRemovals() throws Exception {
        Catalog catalog = Catalog.load(1, List.of(new SectionSeats(section("X-01", "MAT"), 5)));

        // El grupo se reasigna a otro curso: debe salir del índice de MAT.
        catalog.apply(new CatalogEvent(2, new CatalogChange.SectionUpserted(section("X-01", "FIS"), 5)));
        assertTrue(openIds(catalog, "MAT").isEmpty());
        assertEquals(List.of("X-01"), openIds(catalog, "FIS"));

        catalog.apply(new CatalogEvent(3, new CatalogChange.SectionRemoved(new SectionId("X-01"))));
        assertTrue(openIds(catalog, "FIS").isEmpty());
        assertEquals(0, catalog.indexedCourses());
    }

    @Test
    void fullSectionsAreNotOffered() {
        Catalog catalog = Catalog.load(1, List.of(
                new SectionSeats(section("MAT-01", "MAT"), 0),
                new SectionSeats(section("MAT-02", "MAT"), 3)));

        assertEquals(List.of("MAT-02"), openIds(catalog, "MAT"));
    }

    @Test
    void creditsAndRulesComeFromTheFullLoad() {
        Catalog catalog = Catalog.load(1,
                List.of(new SectionSeats(section("MAT-01", "MAT"), 5)),
                List.of(new Course(new CourseId("MAT"), 4), new Course(new CourseId("FIS"), 3)),
                new EnrollmentRules(12));

        assertEquals(4, catalog.creditsOf(new CourseId("MAT")));
        assertEquals(12, catalog.rules().maxCredits());
        assertEquals(7, catalog.totalCredits(List.of(new CourseId("MAT"), new CourseId("FIS"))));
    }

    @Test
    void courseWithoutKnownCreditsCountsZeroAndRepeatedCountOnce() {
        Catalog catalog = Catalog.load(1, List.of(), List.of(new Course(new CourseId("MAT"), 4)),
                EnrollmentRules.NONE);

        assertEquals(0, catalog.creditsOf(new CourseId("ART")));
        assertEquals(4, catalog.totalCredits(List.of(new CourseId("MAT"), new CourseId("ART"), new CourseId("MAT"))));
    }

    @Test
    void loadWithoutRulesHasNoCreditLimit() {
        Catalog catalog = Catalog.load(1, List.of());

        assertEquals(EnrollmentRules.NONE, catalog.rules());
        assertFalse(catalog.rules().exceedsCreditLimit(1_000));
    }

    @Test
    void eventsDoNotChangeCreditsOrRules() throws Exception {
        Catalog catalog = Catalog.load(1, List.of(new SectionSeats(section("MAT-01", "MAT"), 5)),
                List.of(new Course(new CourseId("MAT"), 4)), new EnrollmentRules(10));

        catalog.apply(seats(2, "MAT-01", 0));
        catalog.apply(new CatalogEvent(3, new CatalogChange.SectionRemoved(new SectionId("MAT-01"))));

        assertEquals(4, catalog.creditsOf(new CourseId("MAT")));
        assertEquals(10, catalog.rules().maxCredits());
    }

    @Test
    void rulesAndCoursesRejectNegativeValues() {
        assertThrows(IllegalArgumentException.class, () -> new EnrollmentRules(-1));
        assertThrows(IllegalArgumentException.class, () -> new Course(new CourseId("MAT"), -1));
    }

    @Test
    void creditLimitIsInclusive() {
        EnrollmentRules rules = new EnrollmentRules(10);

        assertFalse(rules.exceedsCreditLimit(10));
        assertTrue(rules.exceedsCreditLimit(11));
    }

    @Test
    void openSectionsOfAppliesTheFilterOnTopOfSeats() throws Exception {
        TimeSlot slot = TimeSlot.of(Weekday.MONDAY, 420, 540).orElseThrow();
        Section day = new Section(new SectionId("MAT-01"), new CourseId("MAT"), List.of(slot), 30, "diurna", "Norte");
        Section dayFull = new Section(new SectionId("MAT-02"), new CourseId("MAT"), List.of(slot), 30, "diurna", "Norte");
        Section night = new Section(new SectionId("MAT-03"), new CourseId("MAT"), List.of(slot), 30, "nocturna", "Norte");
        Section none = new Section(new SectionId("MAT-04"), new CourseId("MAT"), List.of(slot), 30);
        Catalog catalog = Catalog.load(1, List.of(
                new SectionSeats(day, 5), new SectionSeats(dayFull, 0), new SectionSeats(night, 5),
                new SectionSeats(none, 5)));
        List<CourseId> mat = List.of(new CourseId("MAT"));

        StudentFilters diurna = new StudentFilters(java.util.Set.of("Diurna"), java.util.Set.of(), List.of());
        assertEquals(List.of("MAT-01"),
                catalog.openSectionsOf(mat, diurna::admits).stream().map(s -> s.id().value()).toList(),
                "pasa el filtro y tiene cupo; el lleno y los de otra jornada o sin jornada quedan fuera");
        assertEquals(List.of("MAT-01", "MAT-03", "MAT-04"),
                catalog.openSectionsOf(mat, StudentFilters.NONE::admits).stream().map(s -> s.id().value()).toList());
        assertEquals(catalog.openSectionsOf(mat), catalog.openSectionsOf(mat, s -> true));
    }

    private static Section section(String id, String course, Weekday day, int start, int end) {
        TimeSlot slot = TimeSlot.of(day, start, end).orElseThrow();
        return new Section(new SectionId(id), new CourseId(course), List.of(slot), 30);
    }

    @Test
    void precomputedSpansFollowAnUpsertThatChangesTheSlots() throws Exception {
        Catalog catalog = Catalog.load(1, List.of(
                new SectionSeats(section("MAT-01", "MAT", Weekday.MONDAY, 480, 600), 5),
                new SectionSeats(section("QUI-01", "QUI", Weekday.MONDAY, 540, 660), 5)));
        Section probe = section("P", "P", Weekday.TUESDAY, 480, 600);
        Section mat = catalog.openSectionsOf(List.of(new CourseId("MAT"))).getFirst();
        Section qui = catalog.openSectionsOf(List.of(new CourseId("QUI"))).getFirst();
        assertTrue(mat.weekSpans().overlaps(qui.weekSpans()));
        assertFalse(mat.weekSpans().overlaps(probe.weekSpans()));

        // Un evento mueve MAT-01 al martes: las franjas precalculadas del grupo nuevo ya no cruzan con QUI-01.
        catalog.apply(new CatalogEvent(2,
                new CatalogChange.SectionUpserted(section("MAT-01", "MAT", Weekday.TUESDAY, 480, 600), 5)));
        Section moved = catalog.openSectionsOf(List.of(new CourseId("MAT"))).getFirst();
        assertFalse(moved.weekSpans().overlaps(qui.weekSpans()));
        assertTrue(moved.weekSpans().overlaps(probe.weekSpans()));
        // El grupo anterior, que alguien pudo haber leído antes, no cambia: es inmutable.
        assertTrue(mat.weekSpans().overlaps(qui.weekSpans()));
    }

    @Test
    void sectionsOfACourseStayOrderedByIdAcrossInsertsAndRemovals() throws Exception {
        Catalog catalog = Catalog.load(1, List.of(
                new SectionSeats(section("MAT-10", "MAT"), 5),
                new SectionSeats(section("MAT-02", "MAT"), 5)));
        assertEquals(List.of("MAT-02", "MAT-10"), openIds(catalog, "MAT"));

        catalog.apply(new CatalogEvent(2, new CatalogChange.SectionUpserted(section("MAT-05", "MAT"), 5)));
        assertEquals(List.of("MAT-02", "MAT-05", "MAT-10"), openIds(catalog, "MAT"));

        catalog.apply(new CatalogEvent(3, new CatalogChange.SectionRemoved(new SectionId("MAT-02"))));
        catalog.apply(new CatalogEvent(4, new CatalogChange.SectionUpserted(section("MAT-01", "MAT"), 5)));
        assertEquals(List.of("MAT-01", "MAT-05", "MAT-10"), openIds(catalog, "MAT"));

        // Orden de texto, no numérico: "MAT-10" < "MAT-9"; el solver depende de este orden (Problem#idOrdered).
        catalog.apply(new CatalogEvent(5, new CatalogChange.SectionUpserted(section("MAT-9", "MAT"), 5)));
        assertEquals(List.of("MAT-01", "MAT-05", "MAT-10", "MAT-9"), openIds(catalog, "MAT"));
    }
}
