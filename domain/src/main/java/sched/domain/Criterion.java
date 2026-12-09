package sched.domain;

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
}
