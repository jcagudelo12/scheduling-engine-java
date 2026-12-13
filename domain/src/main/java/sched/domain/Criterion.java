package sched.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Un criterio con el que el estudiante ordena sus combinaciones (ADR 0006). El estudiante elige cuáles
 * usar y en qué orden de importancia: se comparan en orden lexicográfico (gana la mejor en el primero;
 * si empatan, decide el segundo, y así). En todos, un valor menor es mejor.
 *
 * <ul>
 *   <li>{@link #DAYS}: días de la semana con al menos una clase.
 *   <li>{@link #GAPS}: minutos libres entre clases consecutivas de un mismo día (huecos), sumados
 *       en toda la semana.
 *   <li>{@link #AVOID}: la penalización por las franjas a evitar ({@link Preferences}).
 *   <li>{@link #SEATS}: más cupo: se maximiza el menor cupo disponible entre los grupos elegidos (el
 *       riesgo lo marca el grupo más escaso).
 *   <li>{@link #CAMPUS_CHANGES}: pares de clases consecutivas de un mismo día en sedes distintas.
 *       Un grupo sin sede cuenta como una sede propia ("sin sede").
 * </ul>
 */
public enum Criterion {
    DAYS("days"),
    GAPS("gaps"),
    AVOID("avoid"),
    SEATS("seats"),
    CAMPUS_CHANGES("campus_changes");

    private final String wireName;

    Criterion(String wireName) {
        this.wireName = wireName;
    }

    /** Nombre en la API HTTP (minúsculas con guion bajo). */
    public String wireName() {
        return wireName;
    }

    /** El criterio con ese nombre de la API; vacío si no existe (se distinguen mayúsculas). */
    public static Optional<Criterion> fromWireName(String name) {
        for (Criterion c : values()) {
            if (c.wireName.equals(name)) {
                return Optional.of(c);
            }
        }
        return Optional.empty();
    }

    /**
     * Los criterios con que se ordena una solicitud que no trae {@code criteria}: {@code defaults} (los de la
     * configuración, ADR 0019). Si el estudiante pidió evitar franjas ({@code hasAvoid}) y {@link #AVOID} no está
     * entre ellos, va primero: lo que el estudiante dijo expresamente pesa más que el valor por defecto, y sin esto
     * "más cupo primero" ignoraría su penalización. Sin criterios por defecto, la lista sigue vacía.
     */
    public static List<Criterion> whenAbsent(List<Criterion> defaults, boolean hasAvoid) {
        if (defaults.isEmpty() || !hasAvoid || defaults.contains(AVOID)) {
            return defaults;
        }
        List<Criterion> withAvoid = new ArrayList<>(defaults.size() + 1);
        withAvoid.add(AVOID);
        withAvoid.addAll(defaults);
        return withAvoid;
    }
}
