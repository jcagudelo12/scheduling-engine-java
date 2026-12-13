package sched.application;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import sched.application.ports.EngineMetrics;
import sched.domain.CourseId;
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
            boolean belowMinCredits,
            Map<CourseId, Integer> dropCredits) {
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
        requireValid(student, dropOrder);
        // Llegan curso por curso y ordenados por id: resultados reproducibles.
        Snapshot snapshot = replica.read((catalog, stale) -> {
            int total = catalog.totalCredits(student.eligibleCourses());
            EnrollmentRules rules = catalog.rules();
            // Toda combinación incluye todos los cursos pedidos: el mínimo de créditos se decide una vez, aquí.
            boolean below = !student.filters().meetsMinCredits(total);
            // Si se excede el tope (o no se llega al mínimo) no se leen los grupos: la búsqueda no se va a hacer.
            List<Section> candidates = Ranks.candidatesOf(
                    catalog, student, below || CreditCheck.exceeds(total, rules.maxCredits()));
            // Los cupos se leen siempre (no solo al ordenar por cupo): se informan de los grupos devueltos, ver Combinations#seatsLeft.
            Map<SectionId, Integer> seats = Ranks.seatsOf(catalog, candidates);
            Map<CourseId, Integer> credits = new HashMap<>();
            for (CourseId course : dropOrder) {
                credits.put(course, catalog.creditsOf(course));
            }
            return new Snapshot(catalog.seq(), stale, total, rules.maxCredits(), candidates, seats, below, credits);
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
        // idOrdered: openSectionsOf entrega los grupos de cada curso ordenados por id (ver Problem#idOrdered).
        // Con criterios del estudiante el orden lo da el vector de criterios (ver Ranking); sin ellos, todo igual que siempre.
        Ranking ranking = student.criteria().isEmpty()
                ? null
                : new Ranking(null, student.criteria(), cost, Ranks.seatsFunction(snapshot.seats()));
        SectionCost problemCost = ranking == null ? cost : SectionCost.ZERO;

        Deadline deadline = new Deadline(searchTimeout);
        Effort effort = new Effort();
        SearchResult found = effort.record(solver.search(new Problem(
                student.eligibleCourses(), snapshot.candidates(), maxResults, problemCost,
                deadline.remaining(), true, ranking, student.filters().maxDailyMinutes())));
        // Camino rápido: con combinaciones, sin cursos quitables o sin poder probar que no caben, nada cambia.
        if (!found.results().isEmpty() || dropOrder.isEmpty() || !found.complete()) {
            metrics.searchFinished(EngineMetrics.Operation.COMBINATIONS, effort.elapsed(), found.results().size(),
                    found.complete(), effort.nodes());
            return respond(student, snapshot, ranking, found, snapshot.totalCredits(), found.complete(), List.of());
        }

        Set<CourseId> withOptions = new HashSet<>();
        for (Section section : snapshot.candidates()) {
            withOptions.add(section.course());
        }
        Set<CourseId> droppable = new HashSet<>(dropOrder);
        List<CourseId> mandatory = student.eligibleCourses().stream().filter(c -> !droppable.contains(c)).toList();
        PriorityDrop.Probe probe = courses -> {
            if (!withOptions.containsAll(courses)) {
                return PriorityDrop.Verdict.DOES_NOT_FIT;
            }
            if (deadline.expired()) {
                return PriorityDrop.Verdict.UNKNOWN;
            }
            // Solo existe / no existe: una combinación, sin costo ni ranking.
            SearchResult probed = effort.record(solver.search(new Problem(
                    courses.isEmpty() ? List.of() : orderedLike(student, courses), candidatesOf(snapshot, courses), 1,
                    SectionCost.ZERO, deadline.remaining(), true, null, student.filters().maxDailyMinutes())));
            if (!probed.results().isEmpty()) {
                return PriorityDrop.Verdict.FITS;
            }
            return probed.complete() ? PriorityDrop.Verdict.DOES_NOT_FIT : PriorityDrop.Verdict.UNKNOWN;
        };
        PriorityDrop.Plan plan = PriorityDrop.plan(mandatory, dropOrder, probe);
        if (plan.outcome() != PriorityDrop.Outcome.PLANNED) {
            // Ni las obligatorias caben (o no se pudo probar): se responde vacío, sin quitar nada.
            metrics.searchFinished(EngineMetrics.Operation.COMBINATIONS, effort.elapsed(), 0, plan.exact(),
                    effort.nodes());
            return respond(student, snapshot, ranking, found, snapshot.totalCredits(), plan.exact(), List.of());
        }

        List<CourseId> kept = orderedLike(student, plan.kept());
        int keptCredits = snapshot.totalCredits();
        for (CourseId course : plan.dropped()) {
            keptCredits -= snapshot.dropCredits().get(course);
        }
        // El mínimo se evalúa sobre lo que queda: si no se alcanza, no vale la pena la búsqueda final.
        if (kept.isEmpty() || !student.filters().meetsMinCredits(keptCredits)) {
            metrics.searchFinished(EngineMetrics.Operation.COMBINATIONS, effort.elapsed(), 0, plan.exact(),
                    effort.nodes());
            return new Combinations(snapshot.seq(), snapshot.stale(), keptCredits, snapshot.maxCredits(), List.of(),
                    plan.exact(), CoursesWithoutOptions.of(student.eligibleCourses(), snapshot.candidates()),
                    student.filters().meetsMinCredits(keptCredits) ? null : EmptyReason.MIN_CREDITS_NOT_MET,
                    Map.of(), plan.dropped());
        }
        SearchResult last = effort.record(solver.search(new Problem(
                kept, candidatesOf(snapshot, plan.kept()), maxResults, problemCost, deadline.remaining(), true, ranking,
                student.filters().maxDailyMinutes())));
        metrics.searchFinished(EngineMetrics.Operation.COMBINATIONS, effort.elapsed(), last.results().size(),
                last.complete() && plan.exact(), effort.nodes());
        return respond(student, snapshot, ranking, last, keptCredits, last.complete() && plan.exact(), plan.dropped());
    }

    private static void requireValid(StudentContext student, List<CourseId> dropOrder) {
        Set<CourseId> requested = new HashSet<>(student.eligibleCourses());
        Set<CourseId> seen = new HashSet<>();
        for (CourseId course : dropOrder) {
            if (!requested.contains(course) || !seen.add(course)) {
                throw new IllegalArgumentException(
                        "drop_order debe tener cursos pedidos y sin repetir: " + dropOrder);
            }
        }
    }

    /** Los cursos de {@code courses} en el orden en que los pidió el estudiante (resultados reproducibles). */
    private static List<CourseId> orderedLike(StudentContext student, Set<CourseId> courses) {
        return student.eligibleCourses().stream().filter(courses::contains).toList();
    }

    /** Los candidatos de {@code courses}, en su orden original (por curso y por id). */
    private static List<Section> candidatesOf(Snapshot snapshot, Set<CourseId> courses) {
        return snapshot.candidates().stream().filter(s -> courses.contains(s.course())).toList();
    }

    private Combinations respond(
            StudentContext student,
            Snapshot snapshot,
            Ranking ranking,
            SearchResult found,
            int totalCredits,
            boolean complete,
            List<CourseId> dropped) {
        List<ScoredSchedule> schedules = new ArrayList<>(found.results().size());
        for (int i = 0; i < found.results().size(); i++) {
            Scored scored = found.results().get(i);
            schedules.add(ranking == null
                    ? new ScoredSchedule(scored.schedule(), scored.cost())
                    : new ScoredSchedule(scored.schedule(), scored.cost(), Ranks.scores(student.criteria(), found, i)));
        }
        return new Combinations(snapshot.seq(), snapshot.stale(), totalCredits, snapshot.maxCredits(),
                schedules, complete, CoursesWithoutOptions.of(student.eligibleCourses(), snapshot.candidates()),
                null, Ranks.seatsOfReturned(snapshot.seats(), schedules.stream().map(ScoredSchedule::schedule).toList(),
                        Set.of()), dropped);
    }

    /** El único presupuesto de tiempo de toda la solicitud: cada búsqueda recibe lo que queda. */
    private static final class Deadline {
        private final Duration limit;
        private final long start = System.nanoTime();

        Deadline(Duration limit) {
            this.limit = limit;
        }

        /** Tiempo que queda ({@code null} = sin límite); nunca negativo. */
        Duration remaining() {
            if (limit == null) {
                return null;
            }
            long left = limit.toNanos() - (System.nanoTime() - start);
            return Duration.ofNanos(Math.max(0, left));
        }

        boolean expired() {
            return limit != null && remaining().isZero();
        }
    }

    /** Suma lo que costaron todas las búsquedas de la solicitud, para informarlo como una sola. */
    private static final class Effort {
        private final long start = System.nanoTime();
        private long nodes;

        SearchResult record(SearchResult result) {
            nodes += Math.max(0, result.nodes());
            return result;
        }

        long nodes() {
            return nodes;
        }

        Duration elapsed() {
            return Duration.ofNanos(System.nanoTime() - start);
        }
    }
}
