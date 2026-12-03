package sched.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Filtros estrictos del estudiante (ADR 0013): a diferencia de {@link Preferences}, que solo
 * ordena, estos descartan grupos antes de la búsqueda.
 *
 * <ul>
 *   <li>{@code shifts}: jornadas que acepta. Solo pasan los grupos cuya jornada está en la lista
 *       (sin distinguir mayúsculas ni espacios en los extremos); un grupo sin jornada no pasa.
 *   <li>{@code campuses}: igual, con la sede.
 *   <li>{@code allowed}: ventanas en que el estudiante puede asistir. Un grupo pasa solo si
 *       <b>todas</b> sus franjas quedan contenidas por completo en las ventanas. Las ventanas del
 *       mismo día que se tocan o se solapan se unen antes (06:00-07:00 y 07:00-08:00 aceptan una
 *       clase de 06:00 a 08:00).
 * </ul>
 *
 * <p>Los filtros se combinan con "y". Jornada y franjas permitidas son excluyentes: pedir las dos
 * es un error ({@link IllegalArgumentException}); la sede sí se puede combinar con cualquiera.
 */
public record StudentFilters(Set<String> shifts, Set<String> campuses, List<TimeSlot> allowed) {

    /** Sin filtros: admite todos los grupos. */
    public static final StudentFilters NONE = new StudentFilters(Set.of(), Set.of(), List.of());

    public StudentFilters {
        shifts = normalize(shifts);
        campuses = normalize(campuses);
        allowed = merge(allowed == null ? List.of() : allowed);
        if (!shifts.isEmpty() && !allowed.isEmpty()) {
            throw new IllegalArgumentException(
                    "la jornada y las franjas permitidas son excluyentes: use una u otra, no las dos");
        }
    }

    public boolean isEmpty() {
        return shifts.isEmpty() && campuses.isEmpty() && allowed.isEmpty();
    }

    /** {@code true} si el grupo cumple todos los filtros activos. */
    public boolean admits(Section section) {
        if (!shifts.isEmpty() && !shifts.contains(key(section.shift()))) {
            return false;
        }
        if (!campuses.isEmpty() && !campuses.contains(key(section.campus()))) {
            return false;
        }
        if (!allowed.isEmpty()) {
            for (TimeSlot slot : section.slots()) {
                if (allowed.stream().noneMatch(window -> window.contains(slot))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static String key(String text) {
        return text.strip().toLowerCase(Locale.ROOT);
    }

    private static Set<String> normalize(Set<String> values) {
        if (values == null) {
            return Set.of();
        }
        Set<String> out = new HashSet<>();
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                out.add(key(value));
            }
        }
        return Set.copyOf(out);
    }

    /** Une las ventanas del mismo día que se tocan o se solapan; queda ordenada por día e inicio. */
    private static List<TimeSlot> merge(List<TimeSlot> windows) {
        List<TimeSlot> sorted = new ArrayList<>(windows);
        sorted.sort(Comparator.comparing(TimeSlot::day).thenComparingInt(TimeSlot::start));
        List<TimeSlot> merged = new ArrayList<>();
        for (TimeSlot window : sorted) {
            int last = merged.size() - 1;
            if (last >= 0 && merged.get(last).day() == window.day() && window.start() <= merged.get(last).end()) {
                TimeSlot previous = merged.get(last);
                merged.set(last, new TimeSlot(previous.day(), previous.start(), Math.max(previous.end(), window.end())));
            } else {
                merged.add(window);
            }
        }
        return List.copyOf(merged);
    }
}
