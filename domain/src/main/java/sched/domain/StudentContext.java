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
 *
 * <p>{@code ownMaxCredits} es el tope de créditos propio del estudiante (ADR 0024); {@code 0} significa que no tiene
 * y vale el del periodo. Cuál se aplica lo decide {@link EnrollmentRules#maxCreditsFor}.
 */
public record StudentContext(
        StudentId id,
        List<CourseId> eligibleCourses,
        Preferences preferences,
        StudentFilters filters,
        List<Criterion> criteria,
        int ownMaxCredits) {

    public StudentContext {
        if (ownMaxCredits < 0) {
            throw new IllegalArgumentException("max_credits negativo: " + ownMaxCredits);
        }
        // Sin repetidos, conservando el orden de primera aparición.
        eligibleCourses = List.copyOf(new LinkedHashSet<>(eligibleCourses));
        preferences = preferences == null ? Preferences.NONE : preferences;
        filters = filters == null ? StudentFilters.NONE : filters;
        criteria = criteria == null ? List.of() : List.copyOf(criteria);
        if (new HashSet<>(criteria).size() != criteria.size()) {
            throw new IllegalArgumentException("los criterios de orden no pueden repetirse: " + criteria);
        }
    }

    /** Estudiante sin tope de créditos propio: vale el del periodo. */
    public StudentContext(
            StudentId id,
            List<CourseId> eligibleCourses,
            Preferences preferences,
            StudentFilters filters,
            List<Criterion> criteria) {
        this(id, eligibleCourses, preferences, filters, criteria, 0);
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
