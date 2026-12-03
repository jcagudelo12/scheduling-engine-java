package sched.application;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import sched.domain.CourseId;
import sched.domain.Section;

/** Calcula qué cursos pedidos se quedaron sin ningún grupo candidato (por cupo, catálogo o filtros). */
final class CoursesWithoutOptions {

    private CoursesWithoutOptions() {
    }

    /** Cursos de {@code requested}, en su orden, que no tienen ningún grupo en {@code candidates}. */
    static List<CourseId> of(List<CourseId> requested, List<Section> candidates) {
        Set<CourseId> covered = new HashSet<>();
        for (Section section : candidates) {
            covered.add(section.course());
        }
        return requested.stream().filter(course -> !covered.contains(course)).toList();
    }
}
