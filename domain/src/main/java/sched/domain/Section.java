package sched.domain;

import java.util.List;
import java.util.Objects;

/**
 * Un grupo concreto de un curso, con sus franjas y su cupo total.
 *
 * <p>{@code shift} (jornada) y {@code campus} (sede) son datos opcionales que entrega la
 * institución por grupo, como texto libre (por ejemplo "diurna" o "Sede Norte"). Ausente se
 * representa con la cadena vacía, nunca con {@code null}; el texto se guarda sin espacios en los
 * extremos. Sirven a los filtros estrictos del estudiante ({@link StudentFilters}).
 */
public final class Section {

    private final SectionId id;
    private final CourseId course;
    private final List<TimeSlot> slots;
    private final int capacity;
    private final String shift;
    private final String campus;
    /** Franjas como intervalos ordenados, calculadas una vez al crear el grupo (no entra en {@code equals}). */
    private final WeekSpans spans;

    public Section(SectionId id, CourseId course, List<TimeSlot> slots, int capacity, String shift, String campus) {
        this.id = id;
        this.course = course;
        this.slots = List.copyOf(slots);
        this.capacity = capacity;
        this.shift = shift == null ? "" : shift.strip();
        this.campus = campus == null ? "" : campus.strip();
        this.spans = WeekSpans.of(this.slots);
    }

    /** Grupo sin jornada ni sede informadas. */
    public Section(SectionId id, CourseId course, List<TimeSlot> slots, int capacity) {
        this(id, course, slots, capacity, "", "");
    }

    public boolean clashesWith(Section other) {
        for (TimeSlot a : slots) {
            for (TimeSlot b : other.slots) {
                if (a.overlaps(b)) {
                    return true;
                }
            }
        }
        return false;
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

    /**
     * Franjas precalculadas para comparar cruces rápido; las usa el solver. Se calculan al crear el
     * grupo, así que el catálogo las tiene hechas desde que el grupo entra (carga o evento).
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
                && campus.equals(s.campus);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, course, slots, capacity, shift, campus);
    }

    @Override
    public String toString() {
        return "Section[id=" + id + ", course=" + course + ", slots=" + slots + ", capacity=" + capacity
                + ", shift=" + shift + ", campus=" + campus + "]";
    }
}
