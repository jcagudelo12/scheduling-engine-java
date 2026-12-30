package sched.domain;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Un grupo concreto de un curso, con sus franjas y su cupo total.
 *
 * <p>{@code shift} (jornada) y {@code campus} (sede) son datos opcionales que entrega la
 * institución por grupo, como texto libre (por ejemplo "diurna" o "Sede Norte"). Ausente se
 * representa con la cadena vacía, nunca con {@code null}; el texto se guarda sin espacios en los
 * extremos. Sirven a los filtros estrictos del estudiante ({@link StudentFilters}).
 *
 * <p>{@code dates} son las fechas de clase de un grupo que dura solo parte del periodo (ADR 0025); vacío =
 * todo el periodo.
 */
public final class Section {

    private final SectionId id;
    private final CourseId course;
    private final List<TimeSlot> slots;
    private final int capacity;
    private final String shift;
    private final String campus;
    private final Optional<DateRange> dates;
    /** Franjas como intervalos ordenados, calculadas una vez al crear el grupo (no entra en {@code equals}). */
    private final WeekSpans spans;

    public Section(SectionId id, CourseId course, List<TimeSlot> slots, int capacity, String shift, String campus) {
        this(id, course, slots, capacity, shift, campus, null);
    }

    /** @param dates fechas de clase, o {@code null} si el grupo dura todo el periodo */
    public Section(SectionId id, CourseId course, List<TimeSlot> slots, int capacity, String shift, String campus,
            DateRange dates) {
        this.id = id;
        this.course = course;
        this.slots = List.copyOf(slots);
        this.capacity = capacity;
        this.shift = shift == null ? "" : shift.strip();
        this.campus = campus == null ? "" : campus.strip();
        this.dates = Optional.ofNullable(dates);
        this.spans = WeekSpans.of(dates == null ? this.slots : occurring(this.slots, dates.weekdays()));
    }

    /** Grupo sin jornada ni sede informadas. */
    public Section(SectionId id, CourseId course, List<TimeSlot> slots, int capacity) {
        this(id, course, slots, capacity, "", "");
    }

    /** Las franjas cuyo día de la semana cae alguna vez en las fechas del grupo: las otras nunca ocurren. */
    private static List<TimeSlot> occurring(List<TimeSlot> slots, int weekdays) {
        return slots.stream().filter(slot -> (weekdays & 1 << slot.day().ordinal()) != 0).toList();
    }

    /**
     * Dos grupos se cruzan si dos de sus franjas se solapan en día y hora y, además, hay una fecha común a los dos
     * grupos que cae en ese día de la semana.
     */
    public boolean clashesWith(Section other) {
        int days = commonWeekdays(other);
        for (TimeSlot a : slots) {
            for (TimeSlot b : other.slots) {
                if ((days & 1 << a.day().ordinal()) != 0 && a.overlaps(b)) {
                    return true;
                }
            }
        }
        return false;
    }

    private int commonWeekdays(Section other) {
        if (dates.isPresent()) {
            return other.dates.isPresent()
                    ? dates.get().commonWeekdays(other.dates.get())
                    : dates.get().weekdays();
        }
        return other.dates.isPresent() ? other.dates.get().weekdays() : DateRange.ALL_WEEKDAYS;
    }

    public SectionId id() {
        return id;
    }

    public CourseId course() {
        return course;
    }

    public List<TimeSlot> slots() {
        return slots;
    }

    public int capacity() {
        return capacity;
    }

    public String shift() {
        return shift;
    }

    public String campus() {
        return campus;
    }

    /** Fechas de clase; vacío si el grupo dura todo el periodo. */
    public Optional<DateRange> dates() {
        return dates;
    }

    /**
     * Franjas precalculadas para comparar cruces rápido; las usa el solver. Se calculan al crear el
     * grupo (sin las que sus fechas nunca alcanzan), así que el catálogo las tiene hechas desde que el grupo entra (carga o evento).
     */
    public WeekSpans weekSpans() {
        return spans;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Section s
                && capacity == s.capacity
                && Objects.equals(id, s.id)
                && Objects.equals(course, s.course)
                && slots.equals(s.slots)
                && shift.equals(s.shift)
                && campus.equals(s.campus)
                && dates.equals(s.dates);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, course, slots, capacity, shift, campus, dates);
    }

    @Override
    public String toString() {
        return "Section[id=" + id + ", course=" + course + ", slots=" + slots + ", capacity=" + capacity
                + ", shift=" + shift + ", campus=" + campus + dates.map(d -> ", dates=" + d).orElse("") + "]";
    }
}
