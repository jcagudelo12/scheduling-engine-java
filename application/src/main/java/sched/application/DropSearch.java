package sched.application;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import sched.domain.CourseId;
import sched.domain.Section;
import sched.solver.Problem;
import sched.solver.SearchResult;
import sched.solver.SectionCost;
import sched.solver.Solver;

/**
 * Traduce la pregunta de {@link PriorityDrop} ("¿caben estos cursos?") a una búsqueda del solver. Lo comparten
 * {@link GenerateCombinations} y {@link SuggestAlternatives}: cada caso de uso sigue siendo dueño de su búsqueda
 * principal y de su respuesta; aquí solo vive lo común de decidir qué cursos quitar.
 *
 * <p>Todas las comprobaciones comparten el {@link Deadline} y el {@link Effort} de la solicitud, y leen los mismos
 * candidatos (la misma lectura de la réplica). Una comprobación es solo "existe / no existe": una combinación, sin
 * costo ni ranking.
 */
final class DropSearch {

    private final Solver solver;
    private final Deadline deadline;
    private final Effort effort;
    private final List<CourseId> requested;
    private final List<Section> candidates;
    private final int maxDayMinutes;

    /**
     * @param requested los cursos pedidos, en el orden en que los pidió el estudiante
     * @param candidates los grupos candidatos de todos los cursos pedidos, en su orden original (por curso e id)
     */
    DropSearch(Solver solver, Deadline deadline, Effort effort, List<CourseId> requested, List<Section> candidates,
            int maxDayMinutes) {
        this.solver = solver;
        this.deadline = deadline;
        this.effort = effort;
        this.requested = requested;
        this.candidates = candidates;
        this.maxDayMinutes = maxDayMinutes;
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

    /** Decide qué cursos de {@code dropOrder} conservar; el resto de los pedidos son obligatorios. */
    PriorityDrop.Plan plan(List<CourseId> dropOrder) {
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
                    SectionCost.ZERO, deadline.remaining(), true, null, maxDayMinutes)));
            if (!probed.results().isEmpty()) {
                return PriorityDrop.Verdict.FITS;
            }
            return probed.complete() ? PriorityDrop.Verdict.DOES_NOT_FIT : PriorityDrop.Verdict.UNKNOWN;
        };
        return PriorityDrop.plan(mandatory, dropOrder, probe);
    }

    /** Los cursos de {@code courses} en el orden en que los pidió el estudiante (resultados reproducibles). */
    List<CourseId> orderedLike(Set<CourseId> courses) {
        return requested.stream().filter(courses::contains).toList();
    }

    /** Los candidatos de {@code courses}, en su orden original (por curso y por id). */
    List<Section> candidatesOf(Set<CourseId> courses) {
        return candidates.stream().filter(s -> courses.contains(s.course())).toList();
    }
}
