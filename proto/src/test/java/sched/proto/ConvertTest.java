package sched.proto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import sched.domain.CatalogChange;
import sched.domain.CatalogEvent;
import sched.domain.Course;
import sched.domain.CourseId;
import sched.domain.DateRange;
import sched.domain.EnrollmentRules;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.domain.SectionSeats;
import sched.domain.TimeSlot;
import sched.domain.Weekday;

class ConvertTest {

    @Test
    void sectionRoundTrip() throws Exception {
        Section original = new Section(new SectionId("MAT-01"), new CourseId("MAT"),
                List.of(TimeSlot.of(Weekday.FRIDAY, 420, 540).orElseThrow()), 30);
        assertEquals(new SectionSeats(original, 7), Convert.section(Convert.sectionToPb(original, 7)));
    }

    @Test
    void sectionWithoutSlotsRoundTripsAlsoInAnEvent() throws Exception {
        Section original = new Section(new SectionId("MAT-V"), new CourseId("MAT"), List.of(), 30, "", "Virtual");
        var pb = Convert.sectionToPb(original, 7);
        assertEquals(0, pb.getSlotsCount());
        var parsed = sched.proto.institution.v1.Section.parseFrom(pb.toByteArray());
        assertEquals(new SectionSeats(original, 7), Convert.section(parsed));

        CatalogEvent event = new CatalogEvent(3, new CatalogChange.SectionUpserted(original, 7));
        var bytes = Convert.catalogEventToPb(event).toByteArray();
        assertEquals(event, Convert.catalogEvent(sched.proto.institution.v1.CatalogEvent.parseFrom(bytes)));
    }

    @Test
    void sectionWithDatesRoundTripsAlsoInAnEvent() throws Exception {
        Section original = new Section(new SectionId("MAT-M"), new CourseId("MAT"),
                List.of(TimeSlot.of(Weekday.FRIDAY, 420, 540).orElseThrow()), 30, "", "",
                new DateRange(LocalDate.parse("2027-02-01"), LocalDate.parse("2027-03-07")));
        var pb = Convert.sectionToPb(original, 7);
        assertEquals("2027-02-01", pb.getStartDate());
        assertEquals("2027-03-07", pb.getEndDate());
        var parsed = sched.proto.institution.v1.Section.parseFrom(pb.toByteArray());
        assertEquals(new SectionSeats(original, 7), Convert.section(parsed));

        CatalogEvent event = new CatalogEvent(3, new CatalogChange.SectionUpserted(original, 7));
        var bytes = Convert.catalogEventToPb(event).toByteArray();
        assertEquals(event, Convert.catalogEvent(sched.proto.institution.v1.CatalogEvent.parseFrom(bytes)));
    }

    @Test
    void sectionWithoutDatesDoesNotWriteThem() throws Exception {
        var pb = Convert.sectionToPb(new Section(new SectionId("MAT-01"), new CourseId("MAT"), List.of(), 30), 7);
        assertEquals(false, pb.hasStartDate());
        assertEquals(false, pb.hasEndDate());
        assertEquals(true, Convert.section(pb).section().dates().isEmpty());
    }

    @Test
    void invalidDatesAreRejected() {
        String[][] invalid = {
            {"2027-02-01", null}, {null, "2027-02-01"}, {"2027-03-01", "2027-02-01"}, {"", ""},
            {"2027-2-1", "2027-03-01"}, {"2027-02-30", "2027-03-01"}, {"2027-02-01", "+12027-03-01"},
            {" 2027-02-01", "2027-03-01"}, {"01/02/2027", "2027-03-01"}, {"2027-02-01T00:00", "2027-03-01"}};
        for (String[] dates : invalid) {
            var builder = sched.proto.institution.v1.Section.newBuilder().setSectionId("MAT-01").setCourseId("MAT");
            if (dates[0] != null) {
                builder.setStartDate(dates[0]);
            }
            if (dates[1] != null) {
                builder.setEndDate(dates[1]);
            }
            assertThrows(Convert.ConversionException.class, () -> Convert.section(builder.build()),
                    dates[0] + " .. " + dates[1]);
        }
    }

    @Test
    void sectionWithShiftAndCampusRoundTrip() throws Exception {
        Section original = new Section(new SectionId("MAT-01"), new CourseId("MAT"),
                List.of(TimeSlot.of(Weekday.FRIDAY, 420, 540).orElseThrow()), 30, "nocturna", "Sede Norte");
        var pb = Convert.sectionToPb(original, 7);
        assertEquals("nocturna", pb.getShift());
        assertEquals("Sede Norte", pb.getCampus());
        assertEquals(new SectionSeats(original, 7), Convert.section(pb));
    }

    @Test
    void sectionWithoutShiftAndCampusDoesNotWriteThem() {
        Section original = new Section(new SectionId("MAT-01"), new CourseId("MAT"), List.of(), 30);
        var pb = Convert.sectionToPb(original, 7);
        assertEquals(false, pb.hasShift());
        assertEquals(false, pb.hasCampus());
    }

    @Test
    void oldMessageWithoutTheNewFieldsStillReads() throws Exception {
        // Bytes de un grupo escrito antes de que existieran jornada y sede (campos 1 a 5).
        var old = sched.proto.institution.v1.Section.newBuilder()
                .setSectionId("MAT-01").setCourseId("MAT").setCapacity(30).setAvailableSeats(4).build();
        var parsed = sched.proto.institution.v1.Section.parseFrom(old.toByteArray());
        SectionSeats read = Convert.section(parsed);
        assertEquals("", read.section().shift());
        assertEquals("", read.section().campus());
        assertEquals(4, read.available());
    }

    @Test
    void shiftAndCampusAreTrimmed() throws Exception {
        var pb = sched.proto.institution.v1.Section.newBuilder()
                .setSectionId("MAT-01").setCourseId("MAT").setShift("  diurna ").setCampus("   ").build();
        Section section = Convert.section(pb).section();
        assertEquals("diurna", section.shift());
        assertEquals("", section.campus());
    }

    @Test
    void tooLongOrControlCharacterShiftAndCampusAreRejected() {
        var base = sched.proto.institution.v1.Section.newBuilder().setSectionId("MAT-01").setCourseId("MAT");
        var longShift = base.clone().setShift("x".repeat(65)).build();
        var controlCampus = base.clone().setCampus("Sede\nNorte").build();
        assertThrows(Convert.ConversionException.class, () -> Convert.section(longShift));
        assertThrows(Convert.ConversionException.class, () -> Convert.section(controlCampus));
        // Justo en el límite sí se acepta.
        var limit = base.clone().setShift("x".repeat(64)).build();
        assertEquals(64, assertDoesNotThrowShift(limit).length());
    }

    private static String assertDoesNotThrowShift(sched.proto.institution.v1.Section pb) {
        try {
            return Convert.section(pb).section().shift();
        } catch (Convert.ConversionException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void eventRoundTrip() throws Exception {
        CatalogEvent original = new CatalogEvent(42, new CatalogChange.SeatsChanged(new SectionId("MAT-01"), 3));
        assertEquals(original, Convert.catalogEvent(Convert.catalogEventToPb(original)));
    }

    @Test
    void courseRoundTrip() throws Exception {
        Course original = new Course(new CourseId("MAT101"), 4);
        assertEquals(original, Convert.course(Convert.courseToPb(original)));
    }

    @Test
    void rulesRoundTrip() throws Exception {
        assertEquals(new EnrollmentRules(18), Convert.rules(Convert.rulesToPb(new EnrollmentRules(18))));
        assertEquals(EnrollmentRules.NONE, Convert.rules(Convert.rulesToPb(EnrollmentRules.NONE)));
    }

    @Test
    void courseWithoutIdIsRejected() {
        var pb = sched.proto.institution.v1.Course.newBuilder().setCredits(3).build();
        assertThrows(Convert.ConversionException.class, () -> Convert.course(pb));
    }

    @Test
    void outOfRangeCreditsAreRejected() {
        // uint32 por encima de Integer.MAX_VALUE llega negativo a Java.
        var course = sched.proto.institution.v1.Course.newBuilder().setCourseId("MAT101").setCredits(-1).build();
        var rules = sched.proto.institution.v1.EnrollmentRules.newBuilder().setMaxCredits(-1).build();
        assertThrows(Convert.ConversionException.class, () -> Convert.course(course));
        assertThrows(Convert.ConversionException.class, () -> Convert.rules(rules));
    }
}
