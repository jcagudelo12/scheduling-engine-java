package sched.application;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import sched.application.ports.EngineMetrics;
import sched.domain.Criterion;
import sched.domain.EnrollmentRules;
import sched.domain.Preferences;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.domain.StudentContext;
import sched.solver.Problem;
import sched.solver.Ranking;
import sched.solver.Scored;
import sched.solver.SearchResult;
import sched.solver.SectionCost;
import sched.solver.Solver;

/**
 * Caso de uso: el estudiante pide combinaciones de horario para sus cursos habilitados.
 *
 * <p>Solo lee la réplica en memoria y ejecuta el solver. Antes de buscar verifica el tope de
 * créditos del periodo: depende de los cursos y no de los grupos, así que si la suma lo supera
 * no se hace la búsqueda y se lanza {@link AppException.CreditLimitExceeded}. Un curso sin
 * créditos informados cuenta 0, y sin tope ({@code max_credits = 0}) no se verifica nada.
 *
 * <p>Los filtros del estudiante ({@link sched.domain.StudentFilters}) sí descartan: se aplican a
 * los grupos antes de buscar, junto con el cupo, y la búsqueda solo arma combinaciones sin cruces
 * con los grupos que quedan. Si un curso se queda sin ningún grupo, no hay combinaciones y se
 * informa en {@link Combinations#coursesWithoutOptions()}.
 *
 * <p>Dos filtros no son por grupo. El tope de minutos de clase por día ({@code max_daily_minutes}) es una restricción
 * entre cursos y la comprueba el solver ({@link Problem#maxDayMinutes()}); el grupo que él solo ya lo supera se
 * descarta antes, con los demás filtros. El mínimo de créditos ({@code min_credits}) no depende de los grupos: como
 * toda combinación incluye todos los cursos pedidos, se compara una vez con la suma de sus créditos y, si no se
 * alcanza, no se busca y la respuesta es vacía con {@link Combinations#emptyReason()}.
 *
 * <p>Las preferencias del estudiante no descartan combinaciones: las ordenan por penalización
 * (ver {@link Preferences}) y se devuelven las {@code maxResults} de menor penalización.
 *
 * <p>Si el estudiante eligió criterios de orden ({@link sched.domain.Criterion}, de más a menos importante),
 * las combinaciones se comparan por ellos en orden lexicográfico (días con clase, huecos, cupo, cambios de sede
 * y la propia penalización de {@code avoid}) y el empate se rompe por ids de grupo. Sin criterios se ordena solo
 * por la penalización, exactamente como antes.
 *
 * <p>La búsqueda tiene un tiempo máximo opcional ({@code SCHED_SEARCH_TIMEOUT_MS}). Si vence, se
 * responde con lo encontrado y {@link Combinations#complete()} en {@code false}: las
 * combinaciones son válidas, pero con preferencias pueden no ser las de menor penalización.
 */
public final class GenerateCombinations {

    private record Snapshot(
            long seq,
            boolean stale,
            int totalCredits,
            int maxCredits,
            List<Section> candidates,
            Map<SectionId, Integer> seats,
            boolean belowMinCredits) {
    }

    private final Solver solver;
    private final CatalogReplica replica;
    private final int maxResults;
    private final Duration searchTimeout;
    private final EngineMetrics metrics;

    /** Sin tiempo máximo de búsqueda. */
    public GenerateCombinations(Solver solver, CatalogReplica replica, int maxResults) {
        this(solver, replica, maxResults, null);
    }

    /** @param searchTimeout tiempo máximo de la búsqueda; {@code null} = sin límite */
    public GenerateCombinations(Solver solver, CatalogReplica replica, int maxResults, Duration searchTimeout) {
        this(solver, replica, maxResults, searchTimeout, EngineMetrics.NOOP);
    }

    /** @param metrics recibe la duración y el resultado de cada búsqueda */
    public GenerateCombinations(
            Solver solver, CatalogReplica replica, int maxResults, Duration searchTimeout, EngineMetrics metrics) {
        this.metrics = metrics;
        this.solver = solver;
        this.replica = replica;
        this.maxResults = maxResults;
        this.searchTimeout = searchTimeout;
    }

    public Combinations execute(StudentContext student) throws AppException {
        // Llegan curso por curso y ordenados por id: resultados reproducibles.
        Snapshot snapshot = replica.read((catalog, stale) -> {
            int total = catalog.totalCredits(student.eligibleCourses());
            EnrollmentRules rules = catalog.rules();
            // Toda combinación incluye todos los cursos pedidos: el mínimo de créditos se decide una vez, aquí.
            boolean below = !student.filters().meetsMinCredits(total);
            // Si se excede el tope (o no se llega al mínimo) no se leen los grupos: la búsqueda no se va a hacer.
            List<Section> candidates = below || CreditCheck.exceeds(total, rules.maxCredits())
                    ? List.of()
                    : catalog.openSectionsOf(student.eligibleCourses(), student.filters()::admits);
            // Solo si el estudiante pidió ordenar por cupo: el cupo de cada candidato (el solver recibe grupos, no cupos).
            Map<SectionId, Integer> seats = student.criteria().contains(Criterion.SEATS)
                    ? Ranks.seatsOf(catalog, candidates)
                    : Map.of();
            return new Snapshot(catalog.seq(), stale, total, rules.maxCredits(), candidates, seats, below);
        });

        CreditCheck.verify(snapshot.totalCredits(), snapshot.maxCredits());
        if (snapshot.belowMinCredits()) {
            return new Combinations(snapshot.seq(), snapshot.stale(), snapshot.totalCredits(), snapshot.maxCredits(),
                    List.of(), true, List.of(), EmptyReason.MIN_CREDITS_NOT_MET);
        }

        // Las preferencias son restricciones suaves: solo ordenan. Sin ellas el costo es cero y el
        // solver corta en cuanto reúne maxResults; con ellas devuelve las de menor penalización.
        Preferences preferences = student.preferences();
        SectionCost cost = preferences.isEmpty() ? SectionCost.ZERO : preferences::penaltyOf;
        // idOrdered: openSectionsOf entrega los grupos de cada curso ordenados por id (ver Problem#idOrdered).
        // Con criterios del estudiante el orden lo da el vector de criterios (ver Ranking); sin ellos, todo igual que siempre.
        Ranking ranking = student.criteria().isEmpty()
                ? null
                : new Ranking(null, student.criteria(), cost, Ranks.seatsFunction(snapshot.seats()));
        Problem problem = new Problem(
                student.eligibleCourses(), snapshot.candidates(), maxResults, ranking == null ? cost : SectionCost.ZERO,
                searchTimeout, true, ranking, student.filters().maxDailyMinutes());
        long started = System.nanoTime();
        SearchResult found = solver.search(problem);
        metrics.searchFinished(EngineMetrics.Operation.COMBINATIONS, Duration.ofNanos(System.nanoTime() - started),
                found.results().size(), found.complete(), found.nodes());
        List<ScoredSchedule> schedules = new ArrayList<>(found.results().size());
        for (int i = 0; i < found.results().size(); i++) {
            Scored scored = found.results().get(i);
            schedules.add(ranking == null
                    ? new ScoredSchedule(scored.schedule(), scored.cost())
                    : new ScoredSchedule(scored.schedule(), scored.cost(), Ranks.scores(student.criteria(), found, i)));
        }
        return new Combinations(snapshot.seq(), snapshot.stale(), snapshot.totalCredits(), snapshot.maxCredits(),
                schedules, found.complete(), CoursesWithoutOptions.of(student.eligibleCourses(), snapshot.candidates()));
    }
}
