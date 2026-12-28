package sched.application;

import java.util.List;
import java.util.Map;
import sched.domain.CourseId;
import sched.domain.SectionId;

/**
 * Resultado junto con el estado del catálogo con que se calculó.
 *
 * @param catalogSeq {@code seq} del catálogo usado, definido por la institución
 * @param stale {@code true} si la réplica podía no estar al día (ADR 0003)
 * @param totalCredits suma de créditos de los cursos pedidos (los de crédito desconocido cuentan 0)
 * @param maxCredits tope de créditos aplicado al estudiante (el suyo o el del periodo); {@code 0} si no hay tope
 * @param schedules combinaciones de menor a mayor penalización (empates por ids de grupo)
 * @param complete {@code false} si la búsqueda se cortó por el tiempo máximo: las combinaciones
 *     son válidas pero no está garantizado que sean las mejores (ni todas las pedidas)
 * @param coursesWithoutOptions cursos pedidos que quedaron sin ningún grupo candidato (sin cupo, sin
 *     grupos en el catálogo o descartados por los filtros del estudiante); vacía si todos tienen
 *     al menos uno. Mientras no esté vacía no puede haber combinaciones
 * @param emptyReason por qué no hay combinaciones aunque los cursos tienen grupos (por ejemplo, no se alcanza el
 *     mínimo de créditos pedido); {@code null} en los demás casos
 * @param seatsLeft cupo disponible, según el catálogo con que se calculó, de los grupos que aparecen en las
 *     combinaciones devueltas (calculado después de la búsqueda; no la influye); vacío si no hay combinaciones
 * @param droppedCourses cursos que se quitaron de la solicitud por la prioridad del estudiante ({@code drop_order}), en
 *     el orden en que los listó; vacía si no se quitó ninguno. Cuando no está vacía, {@code totalCredits} y las
 *     combinaciones son las de los cursos que quedaron
 */
public record Combinations(
        long catalogSeq,
        boolean stale,
        int totalCredits,
        int maxCredits,
        List<ScoredSchedule> schedules,
        boolean complete,
        List<CourseId> coursesWithoutOptions,
        EmptyReason emptyReason,
        Map<SectionId, Integer> seatsLeft,
        List<CourseId> droppedCourses) {

    /**
     * Copias defensivas: las listas del registro no cambian aunque quien lo creó siga con la suya. Una lista ya
     * inmutable (como la de {@code coursesWithoutOptions}) no se copia; la de combinaciones tiene a lo sumo
     * {@code maxResults} elementos (unidades o decenas de referencias), nada frente a la búsqueda que la produjo.
     */
    public Combinations {
        schedules = List.copyOf(schedules);
        coursesWithoutOptions = List.copyOf(coursesWithoutOptions);
        seatsLeft = Map.copyOf(seatsLeft);
        droppedCourses = List.copyOf(droppedCourses);
    }

    /** Sin cursos quitados. */
    public Combinations(
            long catalogSeq,
            boolean stale,
            int totalCredits,
            int maxCredits,
            List<ScoredSchedule> schedules,
            boolean complete,
            List<CourseId> coursesWithoutOptions,
            EmptyReason emptyReason,
            Map<SectionId, Integer> seatsLeft) {
        this(catalogSeq, stale, totalCredits, maxCredits, schedules, complete, coursesWithoutOptions, emptyReason,
                seatsLeft, List.of());
    }

    /** Sin cupos por grupo. */
    public Combinations(
            long catalogSeq,
            boolean stale,
            int totalCredits,
            int maxCredits,
            List<ScoredSchedule> schedules,
            boolean complete,
            List<CourseId> coursesWithoutOptions,
            EmptyReason emptyReason) {
        this(catalogSeq, stale, totalCredits, maxCredits, schedules, complete, coursesWithoutOptions, emptyReason,
                Map.of());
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
