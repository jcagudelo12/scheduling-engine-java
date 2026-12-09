package sched.application;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;
import sched.domain.Catalog;
import sched.domain.Criterion;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.solver.SearchResult;

/** Utilidades de los casos de uso para los criterios de orden del estudiante (cupos y puntajes). */
final class Ranks {

    private Ranks() {
    }

    /** Cupo disponible de cada candidato según el catálogo (un grupo que no esté cuenta 0). */
    static Map<SectionId, Integer> seatsOf(Catalog catalog, List<Section> candidates) {
        Map<SectionId, Integer> seats = new HashMap<>(candidates.size() * 2);
        for (Section section : candidates) {
            seats.put(section.id(), catalog.available(section.id()).orElse(0));
        }
        return seats;
    }

    /** El cupo de un grupo a partir de {@link #seatsOf}. */
    static ToIntFunction<Section> seatsFunction(Map<SectionId, Integer> seats) {
        return section -> seats.getOrDefault(section.id(), 0);
    }

    /** Los valores de la combinación {@code index} que devolvió el solver, con el nombre de cada criterio, en el orden pedido. */
    static Map<Criterion, Long> scores(List<Criterion> criteria, SearchResult found, int index) {
        Map<Criterion, Long> scores = new LinkedHashMap<>();
        List<Long> values = found.scores().get(index);
        for (int i = 0; i < criteria.size(); i++) {
            scores.put(criteria.get(i), values.get(i));
        }
        return scores;
    }
}
