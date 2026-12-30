package sched.proto;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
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
import sched.proto.institution.v1.SectionRemoved;
import sched.proto.institution.v1.SectionUpserted;
import sched.proto.institution.v1.SeatsChanged;

/**
 * Conversión entre mensajes protobuf y tipos del dominio. Al convertir hacia el dominio se
 * validan los datos recibidos.
 */
public final class Convert {

    /** Datos recibidos que no cumplen el contrato. */
    public static final class ConversionException extends Exception {
        private static final long serialVersionUID = 1L;

        public ConversionException(String message) {
            super(message);
        }
    }

    private Convert() {
    }

    /** Grupo con sus cupos disponibles. */
    public static SectionSeats section(sched.proto.institution.v1.Section pb) throws ConversionException {
        if (pb.getSectionId().isEmpty() || pb.getCourseId().isEmpty()) {
            throw new ConversionException("grupo sin identificador de grupo o de curso");
        }
        List<TimeSlot> slots = new ArrayList<>(pb.getSlotsCount());
        for (var slot : pb.getSlotsList()) {
            slots.add(timeSlot(slot, pb.getSectionId()));
        }
        String shift = optionalText(pb.hasShift() ? pb.getShift() : "", "jornada", pb.getSectionId());
        String campus = optionalText(pb.hasCampus() ? pb.getCampus() : "", "sede", pb.getSectionId());
        Section section = new Section(
                new SectionId(pb.getSectionId()), new CourseId(pb.getCourseId()), slots, pb.getCapacity(),
                shift, campus, dates(pb));
        return new SectionSeats(section, pb.getAvailableSeats());
    }

    private static final Pattern ISO_DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");

    /** Fechas del grupo (las dos o ninguna, AAAA-MM-DD, inicio no posterior al fin); {@code null} sin ellas. */
    private static DateRange dates(sched.proto.institution.v1.Section pb) throws ConversionException {
        if (!pb.hasStartDate() && !pb.hasEndDate()) {
            return null;
        }
        if (!pb.hasStartDate() || !pb.hasEndDate()) {
            throw new ConversionException(
                    "el grupo " + pb.getSectionId() + " tiene una sola fecha: van start_date y end_date, o ninguna");
        }
        LocalDate start = date(pb.getStartDate(), pb.getSectionId());
        LocalDate end = date(pb.getEndDate(), pb.getSectionId());
        if (start.isAfter(end)) {
            throw new ConversionException(
                    "la fecha de inicio del grupo " + pb.getSectionId() + " es posterior a la de fin");
        }
        return new DateRange(start, end);
    }

    private static LocalDate date(String text, String sectionId) throws ConversionException {
        if (ISO_DATE.matcher(text).matches()) {
            try {
                return LocalDate.parse(text);
            } catch (DateTimeException e) {
                // Cae en el error de abajo: tiene la forma, pero esa fecha no existe.
            }
        }
        throw new ConversionException("fecha inválida en el grupo " + sectionId + " (se espera AAAA-MM-DD)");
    }

    /** Longitud máxima de la jornada y de la sede de un grupo. */
    static final int MAX_TEXT_LENGTH = 64;

    /** Texto libre opcional (jornada o sede): sin espacios en los extremos, de hasta 64 caracteres y sin control. */
    private static String optionalText(String raw, String what, String sectionId) throws ConversionException {
        String text = raw.strip();
        if (text.length() > MAX_TEXT_LENGTH) {
            throw new ConversionException(
                    what + " del grupo " + sectionId + " supera los " + MAX_TEXT_LENGTH + " caracteres");
        }
        if (text.chars().anyMatch(Character::isISOControl)) {
            throw new ConversionException(what + " del grupo " + sectionId + " tiene caracteres de control");
        }
        return text;
    }

    /** Asignatura con sus créditos; los créditos no pueden ser negativos. */
    public static Course course(sched.proto.institution.v1.Course pb) throws ConversionException {
        if (pb.getCourseId().isEmpty()) {
            throw new ConversionException("asignatura sin identificador de curso");
        }
        // uint32 llega como int en Java: un valor mayor que Integer.MAX_VALUE se ve negativo.
        if (pb.getCredits() < 0) {
            throw new ConversionException("créditos fuera de rango en el curso " + pb.getCourseId());
        }
        return new Course(new CourseId(pb.getCourseId()), pb.getCredits());
    }

    /** Reglas del periodo; {@code max_credits} debe estar en el rango de un {@code int} no negativo. */
    public static EnrollmentRules rules(sched.proto.institution.v1.EnrollmentRules pb) throws ConversionException {
        if (pb.getMaxCredits() < 0) {
            throw new ConversionException("max_credits fuera de rango");
        }
        return new EnrollmentRules(pb.getMaxCredits());
    }

    public static sched.proto.institution.v1.Course courseToPb(Course course) {
        return sched.proto.institution.v1.Course.newBuilder()
                .setCourseId(course.id().value())
                .setCredits(course.credits())
                .build();
    }

    public static sched.proto.institution.v1.EnrollmentRules rulesToPb(EnrollmentRules rules) {
        return sched.proto.institution.v1.EnrollmentRules.newBuilder().setMaxCredits(rules.maxCredits()).build();
    }

    public static CatalogEvent catalogEvent(sched.proto.institution.v1.CatalogEvent pb) throws ConversionException {
        CatalogChange change = switch (pb.getChangeCase()) {
            case SEATS_CHANGED -> new CatalogChange.SeatsChanged(
                    new SectionId(pb.getSeatsChanged().getSectionId()), pb.getSeatsChanged().getAvailableSeats());
            case SECTION_UPSERTED -> {
                if (!pb.getSectionUpserted().hasSection()) {
                    throw new ConversionException("SectionUpserted sin grupo");
                }
                SectionSeats s = section(pb.getSectionUpserted().getSection());
                yield new CatalogChange.SectionUpserted(s.section(), s.available());
            }
            case SECTION_REMOVED -> new CatalogChange.SectionRemoved(
                    new SectionId(pb.getSectionRemoved().getSectionId()));
            case CHANGE_NOT_SET -> throw new ConversionException("evento " + pb.getSeq() + " sin cambio");
        };
        return new CatalogEvent(pb.getSeq(), change);
    }

    public static sched.proto.institution.v1.Section sectionToPb(Section section, int available) {
        var builder = sched.proto.institution.v1.Section.newBuilder()
                .setSectionId(section.id().value())
                .setCourseId(section.course().value())
                .setCapacity(section.capacity())
                .setAvailableSeats(available);
        if (!section.shift().isEmpty()) {
            builder.setShift(section.shift());
        }
        if (!section.campus().isEmpty()) {
            builder.setCampus(section.campus());
        }
        section.dates().ifPresent(dates -> builder
                .setStartDate(dates.start().toString())
                .setEndDate(dates.end().toString()));
        for (TimeSlot slot : section.slots()) {
            builder.addSlots(sched.proto.institution.v1.TimeSlot.newBuilder()
                    .setDay(weekdayToPb(slot.day()))
                    .setStartMinute(slot.start())
                    .setEndMinute(slot.end()));
        }
        return builder.build();
    }

    public static sched.proto.institution.v1.CatalogEvent catalogEventToPb(CatalogEvent event) {
        var builder = sched.proto.institution.v1.CatalogEvent.newBuilder().setSeq(event.seq());
        switch (event.change()) {
            case CatalogChange.SeatsChanged(SectionId id, int available) -> builder.setSeatsChanged(
                    SeatsChanged.newBuilder().setSectionId(id.value()).setAvailableSeats(available));
            case CatalogChange.SectionUpserted(Section section, int available) -> builder.setSectionUpserted(
                    SectionUpserted.newBuilder().setSection(sectionToPb(section, available)));
            case CatalogChange.SectionRemoved(SectionId id) -> builder.setSectionRemoved(
                    SectionRemoved.newBuilder().setSectionId(id.value()));
        }
        return builder.build();
    }

    private static TimeSlot timeSlot(sched.proto.institution.v1.TimeSlot pb, String sectionId)
            throws ConversionException {
        Weekday day = switch (pb.getDay()) {
            case WEEKDAY_MONDAY -> Weekday.MONDAY;
            case WEEKDAY_TUESDAY -> Weekday.TUESDAY;
            case WEEKDAY_WEDNESDAY -> Weekday.WEDNESDAY;
            case WEEKDAY_THURSDAY -> Weekday.THURSDAY;
            case WEEKDAY_FRIDAY -> Weekday.FRIDAY;
            case WEEKDAY_SATURDAY -> Weekday.SATURDAY;
            case WEEKDAY_SUNDAY -> Weekday.SUNDAY;
            case WEEKDAY_UNSPECIFIED, UNRECOGNIZED -> null;
        };
        if (day == null) {
            throw new ConversionException("franja inválida en el grupo " + sectionId);
        }
        return TimeSlot.of(day, pb.getStartMinute(), pb.getEndMinute())
                .orElseThrow(() -> new ConversionException("franja inválida en el grupo " + sectionId));
    }

    private static sched.proto.institution.v1.Weekday weekdayToPb(Weekday day) {
        return switch (day) {
            case MONDAY -> sched.proto.institution.v1.Weekday.WEEKDAY_MONDAY;
            case TUESDAY -> sched.proto.institution.v1.Weekday.WEEKDAY_TUESDAY;
            case WEDNESDAY -> sched.proto.institution.v1.Weekday.WEEKDAY_WEDNESDAY;
            case THURSDAY -> sched.proto.institution.v1.Weekday.WEEKDAY_THURSDAY;
            case FRIDAY -> sched.proto.institution.v1.Weekday.WEEKDAY_FRIDAY;
            case SATURDAY -> sched.proto.institution.v1.Weekday.WEEKDAY_SATURDAY;
            case SUNDAY -> sched.proto.institution.v1.Weekday.WEEKDAY_SUNDAY;
        };
    }
}
