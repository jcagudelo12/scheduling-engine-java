package sched.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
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
 *       (sin distinguir mayúsculas ni espacios en los extremos); un grupo con franjas pero sin jornada no pasa.
 *   <li>{@code campuses}: igual, con la sede.
 *   <li>{@code allowed}: ventanas en que el estudiante puede asistir. Un grupo pasa solo si
 *       <b>todas</b> sus franjas quedan contenidas por completo en las ventanas. Las ventanas del
 *       mismo día que se tocan o se solapan se unen antes (06:00-07:00 y 07:00-08:00 aceptan una
 *       clase de 06:00 a 08:00).
 *   <li>{@code freeDays}: días en que el estudiante no quiere clase. Un grupo con alguna franja en esos días no
 *       pasa. Se decide por grupo, antes de la búsqueda.
 *   <li>{@code maxDailyMinutes}: tope de minutos de clase en un mismo día ({@code 0} = sin tope). Un grupo que por
 *       sí solo ya lo supera en algún día no pasa; el resto es una restricción entre cursos (la suma de los grupos
 *       elegidos en cada día) que comprueba el solver ({@code Problem#maxDayMinutes}).
 *   <li>{@code minCredits}: créditos mínimos que debe sumar lo que pide el estudiante ({@code 0} = sin mínimo). Toda
 *       combinación incluye todos los cursos pedidos, así que no depende de los grupos: se evalúa una vez con
 *       {@link #meetsMinCredits}.
 * </ul>
 *
 * <p><b>Grupos sin franjas</b> (sin horario fijo, por ejemplo un virtual asincrónico; ADR 0022): no ocupan tiempo,
 * así que las ventanas permitidas, los días libres y el tope diario no los descartan. La jornada y la sede solo se les
 * exigen si las declaran: sin jornada pasan el filtro de jornada y sin sede el de sede; si las declaran (por ejemplo
 * la sede "Virtual"), deben estar en la lista, como en cualquier grupo.
 *
 * <p>Los filtros se combinan con "y". Jornada y franjas permitidas son excluyentes: pedir las dos
 * es un error ({@link IllegalArgumentException}); la sede sí se puede combinar con cualquiera.
 */
public record StudentFilters(
        Set<String> shifts,
        Set<String> campuses,
        List<TimeSlot> allowed,
        Set<Weekday> freeDays,
        int maxDailyMinutes,
        int minCredits) {

    /** Sin filtros: admite todos los grupos. */
    public static final StudentFilters NONE = new StudentFilters(Set.of(), Set.of(), List.of());

    /** Jornadas, sedes y franjas permitidas, sin días libres, tope diario ni mínimo de créditos. */
    public StudentFilters(Set<String> shifts, Set<String> campuses, List<TimeSlot> allowed) {
        this(shifts, campuses, allowed, Set.of(), 0, 0);
    }

    public StudentFilters {
        shifts = normalize(shifts);
        campuses = normalize(campuses);
        allowed = merge(allowed == null ? List.of() : allowed);
        freeDays = freeDays == null || freeDays.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(freeDays));
        if (maxDailyMinutes < 0 || minCredits < 0) {
            throw new IllegalArgumentException("el tope diario y el mínimo de créditos no pueden ser negativos");
        }
        if (!shifts.isEmpty() && !allowed.isEmpty()) {
            throw new IllegalArgumentException(
                    "la jornada y las franjas permitidas son excluyentes: use una u otra, no las dos");
        }
    }

    public boolean isEmpty() {
        return shifts.isEmpty() && campuses.isEmpty() && allowed.isEmpty() && freeDays.isEmpty()
                && maxDailyMinutes == 0 && minCredits == 0;
    }

    /** {@code true} si {@code totalCredits} alcanza el mínimo pedido (siempre, si no hay mínimo). */
    public boolean meetsMinCredits(int totalCredits) {
        return totalCredits >= minCredits;
    }

    /** {@code true} si el grupo cumple todos los filtros activos. */
    public boolean admits(Section section) {
        if (!shifts.isEmpty() && !accepts(shifts, section.shift(), section)) {
            return false;
        }
        if (!campuses.isEmpty() && !accepts(campuses, section.campus(), section)) {
            return false;
        }
        if (!allowed.isEmpty()) {
            for (TimeSlot slot : section.slots()) {
                if (allowed.stream().noneMatch(window -> window.contains(slot))) {
                    return false;
                }
            }
        }
        if (!freeDays.isEmpty()) {
            for (TimeSlot slot : section.slots()) {
                if (freeDays.contains(slot.day())) {
                    return false;
                }
            }
        }
        // Un grupo que él solo ya pasa del tope de un día no cabe en ninguna combinación.
        return maxDailyMinutes == 0 || section.weekSpans().maxDayMinutes() <= maxDailyMinutes;
    }

    /** Jornada o sede: está en la lista, o el grupo no tiene franjas y tampoco declara ese dato. */
    private static boolean accepts(Set<String> wanted, String value, Section section) {
        return value.isEmpty() && section.slots().isEmpty() || wanted.contains(key(value));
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
