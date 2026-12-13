package sched.application;

import java.util.List;
import sched.domain.CourseId;

/**
 * Resultado junto con el estado del catálogo con que se calculó.
 *
 * @param catalogSeq {@code seq} del catálogo usado, definido por la institución
 * @param stale {@code true} si la réplica podía no estar al día (ADR 0003)
 * @param totalCredits suma de créditos de los cursos pedidos (los de crédito desconocido cuentan 0)
 * @param maxCredits tope de créditos del periodo; {@code 0} si no hay tope
 * @param schedules combinaciones de menor a mayor penalización (empates por ids de grupo)
 * @param complete {@code false} si la búsqueda se cortó por el tiempo máximo: las combinaciones
 *     son válidas pero no está garantizado que sean las mejores (ni todas las pedidas)
 * @param coursesWithoutOptions cursos pedidos que quedaron sin ningún grupo candidato (sin cupo, sin
 *     grupos en el catálogo o descartados por los filtros del estudiante); vacía si todos tienen
 *     al menos uno. Mientras no esté vacía no puede haber combinaciones
 * @param emptyReason por qué no hay combinaciones aunque los cursos tienen grupos (por ejemplo, no se alcanza el
 *     mínimo de créditos pedido); {@code null} en los demás casos
 */
public record Combinations(
        long catalogSeq,
        boolean stale,
        int totalCredits,
        int maxCredits,
        List<ScoredSchedule> schedules,
        boolean complete,
        List<CourseId> coursesWithoutOptions,
        EmptyReason emptyReason) {

    /**
     * Copias defensivas: las listas del registro no cambian aunque quien lo creó siga con la suya. Una lista ya
     * inmutable (como la de {@code coursesWithoutOptions}) no se copia; la de combinaciones tiene a lo sumo
     * {@code maxResults} elementos (unidades o decenas de referencias), nada frente a la búsqueda que la produjo.
     */
    public Combinations {
        schedules = List.copyOf(schedules);
        coursesWithoutOptions = List.copyOf(coursesWithoutOptions);
    }

    /** Sin motivo de respuesta vacía. */
    public Combinations(
            long catalogSeq,
            boolean stale,
            int totalCredits,
            int maxCredits,
            List<ScoredSchedule> schedules,
            boolean complete,
            List<CourseId> coursesWithoutOptions) {
        this(catalogSeq, stale, totalCredits, maxCredits, schedules, complete, coursesWithoutOptions, null);
    }
}
