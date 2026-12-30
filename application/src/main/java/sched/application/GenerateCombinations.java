package sched.application;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import sched.application.ports.EngineMetrics;
import sched.domain.CourseId;
import sched.domain.DateRange;
import sched.domain.Preferences;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.domain.StudentContext;
import sched.solver.Ranking;
import sched.solver.Scored;
import sched.solver.SearchResult;
import sched.solver.SectionCost;
import sched.solver.Solver;

/**
 * Caso de uso: el estudiante pide combinaciones de horario para sus cursos habilitados.
 *
 * <p>Solo lee la réplica en memoria y ejecuta el solver. Antes de buscar verifica el tope de
 * créditos (el propio del estudiante o el del periodo): depende de los cursos y no de los grupos, así que si la suma lo supera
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
            boolean belowMinCredits,
            Map<CourseId, Integer> dropCredits,
            DateRange period) {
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

    /** Sin prioridad por materia: todos los cursos pedidos son obligatorios. */
    public Combinations execute(StudentContext student) throws AppException {
        return execute(student, List.of());
    }

    /**
     * Con prioridad por materia. {@code dropOrder} son cursos pedidos que se pueden quitar si no caben todos, del que
     * se sacrifica primero (menos importante) al que se sacrifica al final; los demás son obligatorios. Vacía = todos
     * obligatorios, como siempre.
     *
     * <p>Se busca primero con todos los cursos; solo si no hay ninguna combinación se decide qué quitar (ver
     * {@link PriorityDrop}) y se vuelve a buscar con los que quedan. Todo comparte un único tiempo máximo y una
     * única lectura de la réplica.
     *
     * @throws IllegalArgumentException si {@code dropOrder} repite cursos o tiene alguno que no está pedido
     */
    public Combinations execute(StudentContext student, List<CourseId> dropOrder) throws AppException {
        DropSearch.requireValid(student.eligibleCourses(), dropOrder);
        // Llegan curso por curso y ordenados por id: resultados reproducibles.
        Snapshot snapshot = replica.read((catalog, stale) -> {
            int total = catalog.totalCredits(student.eligibleCourses());
            // El tope propio del estudiante o, si no tiene, el del periodo (ADR 0024).
            int maxCredits = catalog.rules().maxCreditsFor(student);
            // Toda combinación incluye todos los cursos pedidos: el mínimo de créditos se decide una vez, aquí.
            boolean below = !student.filters().meetsMinCredits(total);
            // Si se excede el tope (o no se llega al mínimo) no se leen los grupos: la búsqueda no se va a hacer.
            List<Section> candidates = Ranks.candidatesOf(
                    catalog, student, below || CreditCheck.exceeds(total, maxCredits));
            // Los cupos se leen siempre (no solo al ordenar por cupo): se informan de los grupos devueltos, ver Combinations#seatsLeft.
            Map<SectionId, Integer> seats = Ranks.seatsOf(catalog, candidates);
            Map<CourseId, Integer> credits = new HashMap<>();
            for (CourseId course : dropOrder) {
                credits.put(course, catalog.creditsOf(course));
            }
            return new Snapshot(catalog.seq(), stale, total, maxCredits, candidates, seats, below, credits,
                    catalog.datedPeriod().orElse(null));
        });

        // El tope se verifica sobre la solicitud completa, aunque luego se quiten cursos.
        CreditCheck.verify(snapshot.totalCredits(), snapshot.maxCredits());
        // Si ni con todos los cursos se llega al mínimo, tampoco con menos: nada que quitar.
        if (snapshot.belowMinCredits()) {
            return new Combinations(snapshot.seq(), snapshot.stale(), snapshot.totalCredits(), snapshot.maxCredits(),
                    List.of(), true, List.of(), EmptyReason.MIN_CREDITS_NOT_MET);
        }

        // Las preferencias son restricciones suaves: solo ordenan. Sin ellas el costo es cero y el
        // solver corta en cuanto reúne maxResults; con ellas devuelve las de menor penalización.
        Preferences preferences = student.preferences();
        SectionCost cost = preferences.isEmpty() ? SectionCost.ZERO : preferences::penaltyOf;
        // Con criterios del estudiante el orden lo da el vector de criterios (ver Ranking); sin ellos, todo igual que siempre.
        Ranking ranking = student.criteria().isEmpty()
                ? null
                : new Ranking(null, student.criteria(), cost, Ranks.seatsFunction(snapshot.seats()));
        SectionCost problemCost = ranking == null ? cost : SectionCost.ZERO;

        Deadline deadline = new Deadline(searchTimeout);
        Effort effort = new Effort();
        DropSearch.Outcome outcome = new DropSearch(solver, deadline, effort, student.eligibleCourses(),
                snapshot.candidates(), maxResults, problemCost, ranking, student.filters(),
                snapshot.period())
                .search(dropOrder, snapshot.totalCredits(), snapshot.dropCredits());
        metrics.searchFinished(EngineMetrics.Operation.COMBINATIONS, effort.elapsed(), outcome.found().results().size(),
                outcome.complete(), effort.nodes());
        return respond(student, snapshot, ranking, outcome);
    }

    private Combinations respond(
            StudentContext student, Snapshot snapshot, Ranking ranking, DropSearch.Outcome outcome) {
        SearchResult found = outcome.found();
        List<ScoredSchedule> schedules = new ArrayList<>(found.results().size());
        for (int i = 0; i < found.results().size(); i++) {
            Scored scored = found.results().get(i);
            schedules.add(ranking == null
                    ? new ScoredSchedule(scored.schedule(), scored.cost())
                    : new ScoredSchedule(scored.schedule(), scored.cost(), Ranks.scores(student.criteria(), found, i)));
        }
        // Solo puede no llegar al mínimo cuando se quitaron cursos (antes de buscar ya se verificó con todos).
        return new Combinations(snapshot.seq(), snapshot.stale(), outcome.totalCredits(), snapshot.maxCredits(),
                schedules, outcome.complete(), CoursesWithoutOptions.of(student.eligibleCourses(), snapshot.candidates()),
                student.filters().meetsMinCredits(outcome.totalCredits()) ? null : EmptyReason.MIN_CREDITS_NOT_MET,
                Ranks.seatsOfReturned(snapshot.seats(), schedules.stream().map(ScoredSchedule::schedule).toList(),
                        Set.of()), outcome.dropped());
    }
}
