package sched.application;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import sched.domain.CourseId;
import sched.domain.DateRange;
import sched.domain.Section;
import sched.domain.StudentFilters;
import sched.solver.Problem;
import sched.solver.Ranking;
import sched.solver.SearchResult;
import sched.solver.SectionCost;
import sched.solver.Solver;

/**
 * La búsqueda de una solicitud, quitando cursos si no caben todos. La comparten {@link GenerateCombinations} y
 * {@link SuggestAlternatives}: cada caso de uso arma su costo y su ranking, responde a su manera e informa sus
 * métricas; aquí viven la búsqueda con todos los cursos, la decisión de qué quitar (traduce la pregunta de
 * {@link PriorityDrop}, "¿caben estos cursos?", a una búsqueda del solver) y la búsqueda con los que quedan.
 *
 * <p>Todas las búsquedas comparten el {@link Deadline} y el {@link Effort} de la solicitud, y leen los mismos
 * candidatos (la misma lectura de la réplica). Una comprobación es solo "existe / no existe": una combinación, sin
 * costo ni ranking.
 */
final class DropSearch {

    /**
     * Cómo terminó la búsqueda de la solicitud.
     *
     * @param courses los cursos de las combinaciones de {@code found}: los pedidos o los que quedaron
     * @param found lo que hay que responder; sin resultados si no se hizo la búsqueda final
     * @param totalCredits los créditos de los cursos conservados
     * @param complete {@code false} si alguna búsqueda que decide la respuesta no terminó
     * @param dropped los cursos quitados, en el orden de {@code dropOrder}
     */
    record Outcome(
            List<CourseId> courses, SearchResult found, int totalCredits, boolean complete, List<CourseId> dropped) {
    }

    private final Solver solver;
    private final Deadline deadline;
    private final Effort effort;
    private final List<CourseId> requested;
    private final List<Section> candidates;
    private final int maxResults;
    private final SectionCost cost;
    private final Ranking ranking;
    private final StudentFilters filters;
    private final DateRange period;

    /**
     * @param requested los cursos pedidos, en el orden en que los pidió el estudiante
     * @param candidates los grupos candidatos de todos los cursos pedidos, en su orden original (por curso e id)
     * @param cost costo de la búsqueda principal y de la final (no de las comprobaciones)
     * @param ranking criterios de orden de esas mismas búsquedas; {@code null} = ninguno
     * @param period fechas de los grupos con fechas de todo el catálogo ({@code null} si no hay), ver {@link Problem#period()}
     */
    DropSearch(Solver solver, Deadline deadline, Effort effort, List<CourseId> requested, List<Section> candidates,
            int maxResults, SectionCost cost, Ranking ranking, StudentFilters filters,
            DateRange period) {
        this.solver = solver;
        this.deadline = deadline;
        this.effort = effort;
        this.requested = requested;
        this.candidates = candidates;
        this.maxResults = maxResults;
        this.cost = cost;
        this.ranking = ranking;
        this.filters = filters;
        this.period = period;
    }

    /**
     * @throws IllegalArgumentException si {@code dropOrder} repite cursos o tiene alguno que no está pedido
     */
    static void requireValid(List<CourseId> requested, List<CourseId> dropOrder) {
        Set<CourseId> known = new HashSet<>(requested);
        Set<CourseId> seen = new HashSet<>();
        for (CourseId course : dropOrder) {
            if (!known.contains(course) || !seen.add(course)) {
                throw new IllegalArgumentException(
                        "drop_order debe tener cursos pedidos y sin repetir: " + dropOrder);
            }
        }
    }

    /**
     * Busca con todos los cursos; solo si se probó que no hay ninguna combinación y hay cursos quitables, decide
     * cuáles quitar y vuelve a buscar con los que quedan.
     *
     * @param totalCredits los créditos de todos los cursos pedidos
     * @param dropCredits los créditos de cada curso de {@code dropOrder}
     */
    Outcome search(List<CourseId> dropOrder, int totalCredits, Map<CourseId, Integer> dropCredits) {
        SearchResult found = searchFor(requested, candidates);
        // Camino rápido: con combinaciones, sin cursos quitables o sin poder probar que no caben, nada cambia.
        if (!found.results().isEmpty() || dropOrder.isEmpty() || !found.complete()) {
            return new Outcome(requested, found, totalCredits, found.complete(), List.of());
        }

        PriorityDrop.Plan plan = plan(dropOrder);
        if (plan.outcome() != PriorityDrop.Outcome.PLANNED) {
            // Ni las obligatorias caben (o no se pudo probar): se responde vacío, sin quitar nada.
            return new Outcome(requested, found, totalCredits, plan.exact(), List.of());
        }

        List<CourseId> kept = orderedLike(plan.kept());
        int keptCredits = totalCredits;
        for (CourseId course : plan.dropped()) {
            keptCredits -= dropCredits.get(course);
        }
        // El mínimo se evalúa sobre lo que queda: si no se alcanza, no vale la pena la búsqueda final.
        if (kept.isEmpty() || !filters.meetsMinCredits(keptCredits)) {
            // "found" no tiene resultados: es la respuesta vacía.
            return new Outcome(kept, found, keptCredits, plan.exact(), plan.dropped());
        }
        SearchResult last = searchFor(kept, candidatesOf(plan.kept()));
        return new Outcome(kept, last, keptCredits, last.complete() && plan.exact(), plan.dropped());
    }

    private SearchResult searchFor(List<CourseId> courses, List<Section> sections) {
        // idOrdered: openSectionsOf entrega los grupos de cada curso ordenados por id (ver Problem#idOrdered).
        return effort.record(solver.search(new Problem(
                courses, sections, maxResults, cost, deadline.remaining(), true, ranking, filters.maxDailyMinutes(),
                period)));
    }

    /** Decide qué cursos de {@code dropOrder} conservar; el resto de los pedidos son obligatorios. */
    private PriorityDrop.Plan plan(List<CourseId> dropOrder) {
        Set<CourseId> withOptions = new HashSet<>();
        for (Section section : candidates) {
            withOptions.add(section.course());
        }
        Set<CourseId> droppable = new HashSet<>(dropOrder);
        List<CourseId> mandatory = requested.stream().filter(c -> !droppable.contains(c)).toList();
        PriorityDrop.Probe probe = courses -> {
            if (!withOptions.containsAll(courses)) {
                return PriorityDrop.Verdict.DOES_NOT_FIT;
            }
            if (deadline.expired()) {
                return PriorityDrop.Verdict.UNKNOWN;
            }
            // Solo existe / no existe: una combinación, sin costo ni ranking.
            SearchResult probed = effort.record(solver.search(new Problem(
                    courses.isEmpty() ? List.of() : orderedLike(courses), candidatesOf(courses), 1,
                    SectionCost.ZERO, deadline.remaining(), true, null, filters.maxDailyMinutes(), period)));
            if (!probed.results().isEmpty()) {
                return PriorityDrop.Verdict.FITS;
            }
            return probed.complete() ? PriorityDrop.Verdict.DOES_NOT_FIT : PriorityDrop.Verdict.UNKNOWN;
        };
        return PriorityDrop.plan(mandatory, dropOrder, probe);
    }

    /** Los cursos de {@code courses} en el orden en que los pidió el estudiante (resultados reproducibles). */
    private List<CourseId> orderedLike(Set<CourseId> courses) {
        return requested.stream().filter(courses::contains).toList();
    }

    /** Los candidatos de {@code courses}, en su orden original (por curso y por id). */
    private List<Section> candidatesOf(Set<CourseId> courses) {
        return candidates.stream().filter(s -> courses.contains(s.course())).toList();
    }
}
