package sched.domain;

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
 */
public record StudentContext(
        StudentId id, List<CourseId> eligibleCourses, Preferences preferences, StudentFilters filters) {

    public StudentContext {
        // Sin repetidos, conservando el orden de primera aparición.
        eligibleCourses = List.copyOf(new LinkedHashSet<>(eligibleCourses));
        preferences = preferences == null ? Preferences.NONE : preferences;
        filters = filters == null ? StudentFilters.NONE : filters;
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
