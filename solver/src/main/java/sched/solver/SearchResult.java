package sched.solver;

import java.util.List;

/**
 * Resultado de una búsqueda: las combinaciones encontradas y si la búsqueda terminó.
 *
 * <p>Con {@code complete = true} los resultados son exactos: sin costo, las {@code maxResults}
 * pedidas (o todas las que existen); con costo, las de menor costo total. Con
 * {@code complete = false} el tiempo máximo ({@link Problem#timeLimit()}) venció antes de
 * terminar: toda combinación devuelta es válida, pero son las mejores encontradas hasta ese
 * momento, no un top-K garantizado (puede haber otras de menor costo, o más de las devueltas).
 *
 * @param results combinaciones por costo creciente y luego por ids de grupo
 * @param complete {@code false} si la búsqueda se cortó por el tiempo máximo
 * @param nodes nodos explorados, solo para medir; negativo si el solver no lo informa
 * @param scores solo con {@link Problem#ranking()}: para cada combinación de {@code results} (misma posición), el valor de
 *     cada criterio de {@link Ranking#order()}, en ese orden y en su unidad natural: días, minutos de huecos,
 *     penalización, cupo mínimo disponible (0 si no hay cursos) y cambios de sede. Vacía sin criterios. Va aparte
 *     de {@link Scored} para que la ruta sin criterios no pague nada por ella
 */
public record SearchResult(List<Scored> results, boolean complete, long nodes, List<List<Long>> scores) {

    public SearchResult {
        results = List.copyOf(results);
        scores = scores.isEmpty() ? List.of() : List.copyOf(scores);
        if (!scores.isEmpty() && scores.size() != results.size()) {
            throw new IllegalArgumentException("los puntajes no coinciden con las combinaciones");
        }
    }

    /** Sin puntajes por criterio. */
    public SearchResult(List<Scored> results, boolean complete, long nodes) {
        this(results, complete, nodes, List.of());
    }

    /** Sin información de los nodos explorados. */
    public SearchResult(List<Scored> results, boolean complete) {
        this(results, complete, -1);
    }
}
