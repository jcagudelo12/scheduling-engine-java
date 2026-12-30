package sched.solver;

import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import sched.domain.CourseId;
import sched.domain.DateRange;
import sched.domain.Section;

/**
 * Entrada del solver: cursos a cubrir y grupos candidatos (ya filtrados por cupo).
 *
 * <p>{@code cost} es opcional: con {@link SectionCost#ZERO} (o {@code null}) no hay orden de
 * preferencia y basta con encontrar {@code maxResults} combinaciones.
 *
 * <p>{@code timeLimit} es opcional ({@code null} = sin límite): tiempo máximo de reloj de la
 * búsqueda, contado desde que el solver empieza. Si vence, el solver corta y devuelve lo
 * encontrado, con {@link SearchResult#complete()} en {@code false}. No puede ser negativo.
 *
 * <p>{@code idOrdered} es una promesa de quien arma el problema: dentro de cada curso, los candidatos
 * vienen en orden estrictamente creciente de {@code SectionId} (así los entrega
 * {@code Catalog.openSectionsOf}). Con ella el solver no compara ids para desempatar: usa la posición
 * del grupo. Si es {@code false} (lo normal fuera del catálogo), el solver ordena los ids él mismo. El
 * solver comprueba la promesa en una pasada al armar la búsqueda; si no se cumple, ignora la promesa y
 * ordena los ids él mismo, así que un {@code true} equivocado no cambia el resultado.
 *
 * <p>{@code ranking} es opcional ({@code null} = sin criterios del estudiante): con él, las combinaciones se
 * ordenan por los criterios en orden lexicográfico y {@code cost} se ignora (ver {@link Ranking}).
 *
 * <p>{@code maxDayMinutes} es el tope de minutos de clase de la combinación en un mismo día ({@code 0} = sin tope,
 * lo normal). Es una restricción entre cursos: el solver la comprueba de forma incremental y, con ella, descarta
 * los grupos que ya no caben. Un día es {@code inicio / 1440} (lunes = 0) y cada intervalo cuenta en el día en que
 * empieza, como en los criterios. No puede ser negativo.
 *
 * <p>{@code period} importa solo si algún candidato tiene fechas (ADR 0025); si ninguno las tiene, la solicitud se
 * resuelve con la semana completa y se ignora. Es del menor inicio al mayor fin de los grupos con
 * fechas de todo el catálogo, el tramo del periodo en que se miden los huecos y los cambios de sede. {@code null} =
 * las fechas de los candidatos; si algún candidato se sale de {@code period}, se amplía hasta cubrirlo.
 */
public record Problem(
        List<CourseId> courses,
        List<Section> candidates,
        int maxResults,
        SectionCost cost,
        Duration timeLimit,
        boolean idOrdered,
        Ranking ranking,
        int maxDayMinutes,
        DateRange period) {

    public Problem {
        if (maxDayMinutes < 0) {
            throw new IllegalArgumentException("El tope diario no puede ser negativo: " + maxDayMinutes);
        }
        // Un curso repetido no puede aportar dos grupos: se conserva la primera aparición.
        courses = List.copyOf(new LinkedHashSet<>(courses));
        candidates = List.copyOf(candidates);
        cost = cost == null ? SectionCost.ZERO : cost;
        if (timeLimit != null && timeLimit.isNegative()) {
            throw new IllegalArgumentException("El tiempo máximo no puede ser negativo: " + timeLimit);
        }
    }

    /** Problema sin periodo de catálogo: si hay grupos con fechas, se toma el de los candidatos. */
    public Problem(
            List<CourseId> courses,
            List<Section> candidates,
            int maxResults,
            SectionCost cost,
            Duration timeLimit,
            boolean idOrdered,
            Ranking ranking,
            int maxDayMinutes) {
        this(courses, candidates, maxResults, cost, timeLimit, idOrdered, ranking, maxDayMinutes, null);
    }

    /** Problema sin tope diario de minutos de clase. */
    public Problem(
            List<CourseId> courses,
            List<Section> candidates,
            int maxResults,
            SectionCost cost,
            Duration timeLimit,
            boolean idOrdered,
            Ranking ranking) {
        this(courses, candidates, maxResults, cost, timeLimit, idOrdered, ranking, 0);
    }

    /** Problema sin criterios del estudiante: se ordena por {@code cost}. */
    public Problem(
            List<CourseId> courses,
            List<Section> candidates,
            int maxResults,
            SectionCost cost,
            Duration timeLimit,
            boolean idOrdered) {
        this(courses, candidates, maxResults, cost, timeLimit, idOrdered, null);
    }

    /** Problema con costo y tiempo máximo, sin promesa de orden por id. */
    public Problem(
            List<CourseId> courses, List<Section> candidates, int maxResults, SectionCost cost, Duration timeLimit) {
        this(courses, candidates, maxResults, cost, timeLimit, false);
    }

    /** Problema con costo y sin tiempo máximo. */
    public Problem(List<CourseId> courses, List<Section> candidates, int maxResults, SectionCost cost) {
        this(courses, candidates, maxResults, cost, null);
    }

    /** Problema sin costo. */
    public Problem(List<CourseId> courses, List<Section> candidates, int maxResults) {
        this(courses, candidates, maxResults, SectionCost.ZERO);
    }

    boolean hasRanking() {
        return ranking != null && ranking.size() > 0;
    }

    boolean hasCost() {
        return cost != SectionCost.ZERO;
    }
}
