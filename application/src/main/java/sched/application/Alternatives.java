package sched.application;

import java.util.List;
import java.util.Map;
import sched.domain.CourseId;
import sched.domain.Criterion;
import sched.domain.Schedule;
import sched.domain.SectionId;

/**
 * Resultado de {@link SuggestAlternatives}, junto con el estado del catálogo con que se calculó.
 *
 * @param catalogSeq {@code seq} del catálogo usado
 * @param stale {@code true} si la réplica podía no estar al día (ADR 0003)
 * @param totalCredits suma de créditos de los cursos pedidos
 * @param maxCredits tope de créditos aplicado al estudiante (el suyo o el del periodo); {@code 0} si no hay tope
 * @param selectionValid {@code true} si la selección original cubre todos los cursos, todos sus
 *     grupos tienen cupo y no se cruzan; entonces la primera alternativa es la propia selección
 *     (distancia 0)
 * @param conflicts conflictos detectados en la selección original
 * @param alternatives de menor a mayor distancia y, a igual distancia, de menor a mayor
 *     penalización (empates por ids de grupo); si el estudiante pidió criterios de orden, en lugar de
 *     la penalización se comparan esos criterios, en su orden
 * @param complete {@code false} si la búsqueda se cortó por el tiempo máximo: las alternativas
 *     son válidas pero no está garantizado que sean las mejores
 * @param coursesWithoutOptions cursos pedidos sin ningún grupo candidato (sin cupo, sin grupos o
 *     descartados por los filtros del estudiante); vacía si todos tienen al menos uno. El grupo ya
 *     inscrito de un curso cuenta como candidato aunque no pase los filtros
 * @param emptyReason por qué no hay alternativas aunque los cursos tienen grupos (por ejemplo, no se alcanza el
 *     mínimo de créditos pedido); {@code null} en los demás casos
 * @param seatsLeft cupo disponible, según el catálogo con que se calculó, de los grupos que aparecen en las
 *     alternativas devueltas (calculado después de la búsqueda; no la influye). Los grupos ya inscritos no
 *     figuran: el cupo que falta es el del propio estudiante
 * @param droppedCourses cursos que se quitaron de la solicitud por la prioridad del estudiante ({@code drop_order}), en
 *     el orden en que los listó; vacía si no se quitó ninguno. Cuando no está vacía, {@code totalCredits} y las
 *     alternativas son las de los cursos que quedaron; {@code selectionValid} y {@code conflicts} siguen describiendo
 *     la selección original completa
 */
public record Alternatives(
        long catalogSeq,
        boolean stale,
        int totalCredits,
        int maxCredits,
        boolean selectionValid,
        Conflicts conflicts,
        List<Alternative> alternatives,
        boolean complete,
        List<CourseId> coursesWithoutOptions,
        EmptyReason emptyReason,
        Map<SectionId, Integer> seatsLeft,
        List<CourseId> droppedCourses) {

    public Alternatives {
        seatsLeft = Map.copyOf(seatsLeft);
        droppedCourses = List.copyOf(droppedCourses);
    }

    /** Sin cursos quitados. */
    public Alternatives(
            long catalogSeq,
            boolean stale,
            int totalCredits,
            int maxCredits,
            boolean selectionValid,
            Conflicts conflicts,
            List<Alternative> alternatives,
            boolean complete,
            List<CourseId> coursesWithoutOptions,
            EmptyReason emptyReason,
            Map<SectionId, Integer> seatsLeft) {
        this(catalogSeq, stale, totalCredits, maxCredits, selectionValid, conflicts,
                alternatives, complete, coursesWithoutOptions, emptyReason, seatsLeft, List.of());
    }

    /** Sin cupos por grupo. */
    public Alternatives(
            long catalogSeq,
            boolean stale,
            int totalCredits,
            int maxCredits,
            boolean selectionValid,
            Conflicts conflicts,
            List<Alternative> alternatives,
            boolean complete,
            List<CourseId> coursesWithoutOptions,
            EmptyReason emptyReason) {
        this(catalogSeq, stale, totalCredits, maxCredits, selectionValid, conflicts,
                alternatives, complete, coursesWithoutOptions, emptyReason, Map.of());
    }

    /** Sin motivo de respuesta vacía. */
    public Alternatives(
            long catalogSeq,
            boolean stale,
            int totalCredits,
            int maxCredits,
            boolean selectionValid,
            Conflicts conflicts,
            List<Alternative> alternatives,
            boolean complete,
            List<CourseId> coursesWithoutOptions) {
        this(catalogSeq, stale, totalCredits, maxCredits, selectionValid, conflicts, alternatives, complete,
                coursesWithoutOptions, null);
    }

    /** Por qué cambia el grupo de un curso respecto de la selección original. */
    public enum Reason {
        /** El grupo elegido no tiene cupo o ya no existe en el catálogo. */
        NO_SEATS,
        /** El grupo elegido tiene cupo pero se cruza con otro grupo de la selección original. */
        CLASH,
        /** El curso no tenía grupo elegido. */
        NOT_SELECTED,
        /**
         * El grupo elegido tiene cupo pero no cumple los filtros del estudiante (jornada, sede o
         * franjas permitidas), así que no puede ser candidato. No aplica a los grupos ya inscritos.
         */
        FILTERED,
        /** El grupo elegido era válido; cambia para acomodar el cambio de otros cursos. */
        REARRANGED
    }

    /** Un grupo elegido para un curso. */
    public record Choice(CourseId course, SectionId section) {
    }

    /** Dos grupos de la selección original que se cruzan. */
    public record Clash(Choice first, Choice second) {
    }

    /**
     * Conflictos de la selección original.
     *
     * @param withoutSeats grupos elegidos sin cupo o inexistentes
     * @param clashes pares de grupos elegidos con cupo que se cruzan entre sí
     */
    public record Conflicts(List<Choice> withoutSeats, List<Clash> clashes) {
    }

    /**
     * Cambio de un curso respecto de la selección original.
     *
     * @param from grupo originalmente elegido; {@code null} si el curso no tenía elección
     */
    public record Change(CourseId course, SectionId from, SectionId to, Reason reason) {
    }

    /**
     * Una combinación alternativa.
     *
     * @param distance cursos con elección cuyo grupo difiere de la selección original
     * @param penalty penalización por las preferencias del estudiante
     * @param changes un elemento por curso cuyo grupo difiere de la selección (incluye los cursos
     *     sin elección, que no suman a {@code distance})
     * @param scores valor de cada criterio de orden que pidió el estudiante, en su orden; vacío si no pidió
     */
    public record Alternative(
            Schedule schedule, int distance, long penalty, List<Change> changes, Map<Criterion, Long> scores) {

        public Alternative {
            scores = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(scores));
        }

        /** Sin criterios de orden del estudiante. */
        public Alternative(Schedule schedule, int distance, long penalty, List<Change> changes) {
            this(schedule, distance, penalty, changes, Map.of());
        }
    }
}
