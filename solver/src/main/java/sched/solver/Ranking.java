package sched.solver;

import java.util.HashSet;
import java.util.List;
import java.util.function.ToIntFunction;
import sched.domain.Criterion;
import sched.domain.Section;

/**
 * Cómo ordenar las combinaciones cuando el estudiante eligió criterios (ADR 0006): una lista ordenada de
 * {@link Criterion criterios} que se comparan en orden lexicográfico (gana la mejor en el primero; si
 * empatan, decide el segundo, y así), y a igual puntaje en todos, el orden por ids de grupo en el orden de
 * los cursos de la solicitud. A diferencia del orden por un solo costo, este desempate es exacto: el
 * resultado no depende del orden de búsqueda.
 *
 * <p>{@code lead} es un criterio opcional que va antes que todos los demás (las alternativas lo usan para
 * la distancia a la selección original): un costo no negativo por grupo, que se suma. {@code avoid} es la
 * penalización por grupo del criterio {@link Criterion#AVOID} (suma). {@code seats} da el cupo disponible
 * de un grupo y solo se usa si {@link Criterion#SEATS} está en {@code order}.
 *
 * @param lead costo aditivo previo a los criterios, o {@code null} si no hay
 * @param order criterios del estudiante de más a menos importante, sin repetir
 * @param avoid penalización de cada grupo; {@code null} equivale a cero
 * @param seats cupo disponible de cada grupo; obligatorio si {@code order} contiene {@code SEATS}
 */
public record Ranking(SectionCost lead, List<Criterion> order, SectionCost avoid, ToIntFunction<Section> seats) {

    public Ranking {
        order = List.copyOf(order);
        if (new HashSet<>(order).size() != order.size()) {
            throw new IllegalArgumentException("los criterios no pueden repetirse: " + order);
        }
        avoid = avoid == null ? SectionCost.ZERO : avoid;
        if (order.contains(Criterion.SEATS) && seats == null) {
            throw new IllegalArgumentException("el criterio SEATS necesita el cupo de cada grupo");
        }
    }

    /** Cantidad de componentes del vector de comparación: el criterio previo (si hay) y los del estudiante. */
    int size() {
        return (lead == null ? 0 : 1) + order.size();
    }
}
