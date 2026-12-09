package sched.domain;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Datos del estudiante que entrega la institución en cada solicitud (ADR 0004), más sus
 * preferencias y filtros de horario.
 *
 * <p>Las preferencias ({@link Preferences}, suaves: ordenan) y los filtros ({@link StudentFilters},
 * estrictos: descartan grupos) viajan aquí porque son parte de lo que se sabe del estudiante en la
 * consulta, igual que sus cursos: los casos de uso que los necesitan (combinaciones y alternativas)
 * los leen del mismo contexto y solo agregan lo propio (por ejemplo, la selección actual).
 *
 * <p>{@code criteria} son los {@link Criterion criterios de orden} que eligió el estudiante, de más a menos
 * importante y sin repetir. Vacía significa que no eligió ninguno: las combinaciones se ordenan solo por la
 * penalización de {@code avoid}, como siempre.
 */
public record StudentContext(
        StudentId id,
        List<CourseId> eligibleCourses,
        Preferences preferences,
        StudentFilters filters,
        List<Criterion> criteria) {

    public StudentContext {
        // Sin repetidos, conservando el orden de primera aparición.
        eligibleCourses = List.copyOf(new LinkedHashSet<>(eligibleCourses));
        preferences = preferences == null ? Preferences.NONE : preferences;
        filters = filters == null ? StudentFilters.NONE : filters;
        criteria = criteria == null ? List.of() : List.copyOf(criteria);
        if (new HashSet<>(criteria).size() != criteria.size()) {
            throw new IllegalArgumentException("los criterios de orden no pueden repetirse: " + criteria);
        }
    }

    /** Estudiante con preferencias y filtros, y sin criterios de orden (solo la penalización por {@code avoid}). */
    public StudentContext(
            StudentId id, List<CourseId> eligibleCourses, Preferences preferences, StudentFilters filters) {
        this(id, eligibleCourses, preferences, filters, List.of());
    }

    /** Estudiante con preferencias y sin filtros. */
    public StudentContext(StudentId id, List<CourseId> eligibleCourses, Preferences preferences) {
        this(id, eligibleCourses, preferences, StudentFilters.NONE);
    }

    /** Estudiante sin preferencias ni filtros. */
    public StudentContext(StudentId id, List<CourseId> eligibleCourses) {
        this(id, eligibleCourses, Preferences.NONE, StudentFilters.NONE);
    }
}
