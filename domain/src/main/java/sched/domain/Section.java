package sched.domain;

import java.util.List;

/**
 * Un grupo concreto de un curso, con sus franjas y su cupo total.
 *
 * <p>{@code shift} (jornada) y {@code campus} (sede) son datos opcionales que entrega la
 * institución por grupo, como texto libre (por ejemplo "diurna" o "Sede Norte"). Ausente se
 * representa con la cadena vacía, nunca con {@code null}; el texto se guarda sin espacios en los
 * extremos. Sirven a los filtros estrictos del estudiante ({@link StudentFilters}).
 */
public record Section(
        SectionId id, CourseId course, List<TimeSlot> slots, int capacity, String shift, String campus) {

    public Section {
        slots = List.copyOf(slots);
        shift = shift == null ? "" : shift.strip();
        campus = campus == null ? "" : campus.strip();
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
}
