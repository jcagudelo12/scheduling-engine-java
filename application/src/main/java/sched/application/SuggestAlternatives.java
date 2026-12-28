package sched.application;

import static sched.application.Alternatives.Alternative;
import static sched.application.Alternatives.Change;
import static sched.application.Alternatives.Choice;
import static sched.application.Alternatives.Clash;
import static sched.application.Alternatives.Conflicts;
import static sched.application.Alternatives.Reason;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import sched.application.ports.EngineMetrics;
import sched.domain.CourseId;
import sched.domain.Criterion;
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
 * Caso de uso: la selección actual del estudiante dejó de servir (un grupo se quedó sin cupo o
 * hay un cruce) y se proponen combinaciones que conservan la mayor cantidad posible de sus
 * elecciones, filtradas por cupo.
 *
 * <p><b>Distancia.</b> Si {@code s} es la selección y {@code a} una alternativa, la distancia es
 * d(a, s) = |{ i : aᵢ ≠ sᵢ }|, contando solo los cursos con elección. Un curso sin elección
 * aporta distancia 0 con cualquier grupo (se elige libremente) y aparece en {@code changes} con
 * la razón {@link Reason#NOT_SELECTED}. Una elección para un curso que el estudiante no pidió, o
 * un grupo que existe pero es de otro curso, es una {@link AppException.InvalidSelection}.
 *
 * <p><b>Orden lexicográfico.</b> Primero menor distancia y, a igual distancia, menor penalización
 * p(a) (ver {@link Preferences}); no es una suma ponderada: conservar los grupos elegidos tiene
 * prioridad absoluta sobre las preferencias. Para que el solver lo resuelva con su costo aditivo,
 * se codifica en un solo {@code long}: cost(g) = (g ≠ s[curso(g)] ? W : 0) + penalización(g), con
 * W = 1 + Σ cursos max penalización de sus candidatos. Como la penalización total de cualquier
 * combinación es a lo sumo W - 1, una unidad más de distancia (W) siempre pesa más que cualquier
 * diferencia de penalización. W se calcula con aritmética exacta; las penalizaciones son conteos
 * de franjas (decenas como mucho), así que el costo total, a lo sumo n·(W + máxima penalización),
 * queda muy lejos de desbordar un {@code long}. La distancia y la penalización que se devuelven
 * se recalculan de la combinación, no se decodifican del costo.
 *
 * <p><b>Criterios del estudiante.</b> Si el estudiante eligió criterios de orden
 * ({@link sched.domain.Criterion}), el orden pasa a ser: primero la distancia (siempre manda, para conservar su
 * selección), luego esos criterios en el orden que dio (la penalización de {@code avoid} solo cuenta si la pidió)
 * y, a igual puntaje, los ids de grupo. Se comparan como un vector, sin la codificación en un solo número de
 * arriba. Sin criterios, todo funciona como se describe arriba.
 *
 * <p><b>Razones del cambio</b> (por curso con elección cuyo grupo cambia): {@code NO_SEATS} si el
 * grupo elegido no tiene cupo o no existe; {@code CLASH} si tiene cupo pero se cruza con otro
 * grupo con cupo de la selección; {@code REARRANGED} si era válido y cambia para acomodar otros.
 * Los cruces con un grupo sin cupo no se reportan: ese grupo se va a cambiar de todos modos.
 * {@code FILTERED} si tiene cupo pero no cumple los filtros del estudiante (y no está inscrito);
 * tiene prioridad sobre {@code CLASH}.
 *
 * <p><b>Grupos ya inscritos.</b> El estudiante puede indicar cuáles de sus elecciones ya tiene
 * inscritas ({@code enrolled}); esos grupos cuentan como con cupo aunque la réplica marque 0,
 * porque el cupo que falta es el suyo.
 *
 * <p>Verifica el tope de créditos igual que {@link GenerateCombinations}. Devuelve a lo sumo
 * {@code maxAlternatives} alternativas (parámetro propio, {@code SCHED_MAX_ALTERNATIVES}).
 *
 * <p>La búsqueda tiene un tiempo máximo opcional ({@code SCHED_SEARCH_TIMEOUT_MS}). Si vence, se
 * responde con lo encontrado y {@link Alternatives#complete()} en {@code false}.
 *
 * <p><b>Prioridad por materia</b> ({@code drop_order}, ADR 0020). Si no existe ninguna combinación con todos los
 * cursos pedidos, se pueden quitar los que el estudiante marcó como quitables, empezando por el menos importante
 * (ver {@link PriorityDrop}): se buscan alternativas con los cursos que quedan y la respuesta informa los quitados
 * en {@link Alternatives#droppedCourses()}. Un curso quitado que tenía elección en la selección simplemente no
 * aparece en las alternativas ni en sus cambios (la distancia solo cuenta los cursos que quedan). Los cursos de
 * grupos ya inscritos ({@code enrolled}) no se pueden quitar. {@code selectionValid} y {@code conflicts} describen la
 * selección original completa. Sin {@code drop_order} todo sigue exactamente igual.
 */
public final class SuggestAlternatives {

    /** Lo que se lee del catálogo de un grupo elegido; {@code section} es null si no existe. */
    private record Selected(CourseId course, SectionId id, Section section, boolean hasSeats, boolean admitted) {
    }

    private record Snapshot(
            long seq,
            boolean stale,
            int totalCredits,
            int maxCredits,
            List<Section> candidates,
            Map<CourseId, Selected> selected,
            Map<SectionId, Integer> seats,
            boolean belowMinCredits,
            Map<CourseId, Integer> dropCredits) {
    }

    private final Solver solver;
    private final CatalogReplica replica;
    private final int maxAlternatives;
    private final Duration searchTimeout;
    private final EngineMetrics metrics;

    /** Sin tiempo máximo de búsqueda. */
    public SuggestAlternatives(Solver solver, CatalogReplica replica, int maxAlternatives) {
        this(solver, replica, maxAlternatives, null);
    }

    /** @param searchTimeout tiempo máximo de la búsqueda; {@code null} = sin límite */
    public SuggestAlternatives(Solver solver, CatalogReplica replica, int maxAlternatives, Duration searchTimeout) {
        this(solver, replica, maxAlternatives, searchTimeout, EngineMetrics.NOOP);
    }

    /** @param metrics recibe la duración y el resultado de cada búsqueda */
    public SuggestAlternatives(
            Solver solver, CatalogReplica replica, int maxAlternatives, Duration searchTimeout, EngineMetrics metrics) {
        this.metrics = metrics;
        this.solver = solver;
        this.replica = replica;
        this.maxAlternatives = maxAlternatives;
        this.searchTimeout = searchTimeout;
    }

    /** Sin grupos ya inscritos: todo grupo de la selección sin cupo en la réplica es {@code NO_SEATS}. */
    public Alternatives execute(StudentContext student, Map<CourseId, SectionId> selection) throws AppException {
        return execute(student, selection, Set.of());
    }

    /**
     * @param enrolled grupos de la selección que el estudiante ya tiene inscritos. Ya tienen su
     *     cupo, así que cuentan como disponibles aunque la réplica marque 0 (quizá el último cupo
     *     lo tomó él): se agregan a los candidatos y no generan {@code NO_SEATS}. Tampoco se les
     *     aplican los filtros del estudiante: ya están inscritos, así que siguen siendo candidatos
     *     aunque no cumplan la jornada, la sede o las franjas permitidas. Cada uno debe
     *     estar en {@code selection}, o es {@link AppException.InvalidSelection}.
     */
    public Alternatives execute(StudentContext student, Map<CourseId, SectionId> selection, Set<SectionId> enrolled)
            throws AppException {
        return execute(student, selection, enrolled, List.of());
    }

    /**
     * Con prioridad por materia. {@code dropOrder} son cursos pedidos que se pueden quitar si no caben todos, del que
     * se sacrifica primero (menos importante) al que se sacrifica al final; los demás son obligatorios. Vacía = todos
     * obligatorios, como siempre. Se busca primero con todos los cursos; solo si no hay ninguna combinación se decide
     * qué quitar. Todo comparte un único tiempo máximo y una única lectura de la réplica.
     *
     * @throws IllegalArgumentException si {@code dropOrder} repite cursos, tiene alguno que no está pedido o alguno
     *     cuyo grupo elegido está inscrito (esos no se pueden quitar)
     */
    public Alternatives execute(
            StudentContext student, Map<CourseId, SectionId> selection, Set<SectionId> enrolled,
            List<CourseId> dropOrder) throws AppException {
        DropSearch.requireValid(student.eligibleCourses(), dropOrder);
        for (CourseId course : dropOrder) {
            SectionId chosen = selection.get(course);
            if (chosen != null && enrolled.contains(chosen)) {
                throw new IllegalArgumentException(
                        "drop_order no puede incluir " + course + ": su grupo " + chosen + " ya está inscrito");
            }
        }
        for (SectionId id : enrolled) {
            if (!selection.containsValue(id)) {
                throw new AppException.InvalidSelection(
                        "el grupo inscrito " + id + " no está en la selección");
            }
        }
        Set<CourseId> eligible = new HashSet<>(student.eligibleCourses());
        for (CourseId course : selection.keySet()) {
            if (!eligible.contains(course)) {
                throw new AppException.InvalidSelection(
                        "la selección incluye el curso " + course + ", que no está entre los pedidos");
            }
        }

        Snapshot snapshot = replica.read((catalog, stale) -> {
            int total = catalog.totalCredits(student.eligibleCourses());
            // El tope propio del estudiante o, si no tiene, el del periodo (ADR 0024).
            int maxCredits = catalog.rules().maxCreditsFor(student);
            // Si no se llega al mínimo de créditos pedido no hay nada que buscar (igual que con el tope).
            boolean below = !student.filters().meetsMinCredits(total);
            boolean exceeds = below || CreditCheck.exceeds(total, maxCredits);
            List<Section> candidates = new ArrayList<>(Ranks.candidatesOf(catalog, student, exceeds));
            boolean ownAdded = false;
            Map<CourseId, Selected> selected = new LinkedHashMap<>();
            if (!exceeds) {
                for (CourseId course : student.eligibleCourses()) {
                    SectionId id = selection.get(course);
                    if (id != null) {
                        Section section = catalog.sectionOf(id).orElse(null);
                        boolean own = section != null && section.course().equals(course) && enrolled.contains(id);
                        boolean seats = own || catalog.available(id).orElse(0) > 0;
                        if (own && candidates.stream().noneMatch(c -> c.id().equals(id))) {
                            candidates.add(section);
                            ownAdded = true;
                        }
                        // El grupo inscrito está exento de los filtros; los demás deben pasarlos.
                        boolean admitted = own || section == null || student.filters().admits(section);
                        selected.put(course, new Selected(course, id, section, seats, admitted));
                    }
                }
            }
            if (ownAdded) {
                // Mismo orden que openSectionsOf: por curso (como se pidieron) y luego por id.
                List<CourseId> order = student.eligibleCourses();
                candidates.sort(Comparator.<Section>comparingInt(c -> order.indexOf(c.course()))
                        .thenComparing(Section::id));
            }
            // Los cupos se leen siempre: se informan de los grupos devueltos, ver Alternatives#seatsLeft.
            Map<SectionId, Integer> seats = Ranks.seatsOf(catalog, candidates);
            Map<CourseId, Integer> credits = new HashMap<>();
            for (CourseId course : dropOrder) {
                credits.put(course, catalog.creditsOf(course));
            }
            return new Snapshot(catalog.seq(), stale, total, maxCredits, candidates, selected, seats, below,
                    credits);
        });

        CreditCheck.verify(snapshot.totalCredits(), snapshot.maxCredits());
        if (snapshot.belowMinCredits()) {
            return new Alternatives(snapshot.seq(), snapshot.stale(), snapshot.totalCredits(), snapshot.maxCredits(),
                    false, new Conflicts(List.of(), List.of()), List.of(), true, List.of(),
                    EmptyReason.MIN_CREDITS_NOT_MET);
        }

        for (Selected s : snapshot.selected().values()) {
            if (s.section() != null && !s.section().course().equals(s.course())) {
                throw new AppException.InvalidSelection(
                        "el grupo " + s.id() + " es del curso " + s.section().course() + ", no de " + s.course());
            }
        }

        Conflicts conflicts = conflictsOf(student.eligibleCourses(), snapshot.selected());
        Map<CourseId, Reason> reasons = reasonsOf(conflicts, snapshot.selected());
        boolean selectionValid = snapshot.selected().size() == student.eligibleCourses().size()
                && reasons.isEmpty();

        Map<CourseId, SectionId> chosen = new HashMap<>();
        snapshot.selected().forEach((course, s) -> chosen.put(course, s.id()));
        Preferences preferences = student.preferences();
        Penalties penalties = new Penalties(snapshot.candidates(), preferences);
        boolean ranked = !student.criteria().isEmpty();
        // Sin criterios del estudiante: un solo costo aditivo (distancia y penalización), como siempre.
        SectionCost cost = ranked ? SectionCost.ZERO : lexicographicCost(snapshot.candidates(), chosen, penalties);
        // Con criterios: primero la distancia (criterio previo, 1 por grupo cambiado) y luego los del estudiante.
        Ranking ranking = !ranked
                ? null
                : new Ranking(
                        section -> {
                            SectionId own = chosen.get(section.course());
                            return own != null && !own.equals(section.id()) ? 1L : 0L;
                        },
                        student.criteria(),
                        penalties::of,
                        Ranks.seatsFunction(snapshot.seats()));
        // idOrdered: los candidatos salen de openSectionsOf (y de su reordenamiento por curso e id): ver Problem#idOrdered.
        // Un único presupuesto de tiempo para toda la solicitud: cada búsqueda recibe lo que queda.
        Deadline deadline = new Deadline(searchTimeout);
        Effort effort = new Effort();
        SearchResult found = effort.record(solver.search(new Problem(
                student.eligibleCourses(), snapshot.candidates(), maxAlternatives, cost, deadline.remaining(), true,
                ranking, student.filters().maxDailyMinutes())));
        // Camino rápido: con alternativas, sin cursos quitables o sin poder probar que no caben, nada cambia.
        if (!found.results().isEmpty() || dropOrder.isEmpty() || !found.complete()) {
            return respond(student, snapshot, student.eligibleCourses(), found, effort, snapshot.totalCredits(),
                    found.complete(), List.of(), selectionValid, conflicts, chosen, reasons, penalties, enrolled);
        }

        DropSearch dropSearch = new DropSearch(solver, deadline, effort, student.eligibleCourses(),
                snapshot.candidates(), student.filters().maxDailyMinutes());
        PriorityDrop.Plan plan = dropSearch.plan(dropOrder);
        if (plan.outcome() != PriorityDrop.Outcome.PLANNED) {
            // Ni las obligatorias caben (o no se pudo probar): se responde vacío, sin quitar nada.
            return respond(student, snapshot, student.eligibleCourses(), found, effort, snapshot.totalCredits(),
                    plan.exact(), List.of(), selectionValid, conflicts, chosen, reasons, penalties, enrolled);
        }

        List<CourseId> kept = dropSearch.orderedLike(plan.kept());
        int keptCredits = snapshot.totalCredits();
        for (CourseId course : plan.dropped()) {
            keptCredits -= snapshot.dropCredits().get(course);
        }
        // El mínimo se evalúa sobre lo que queda: si no se alcanza, no vale la pena la búsqueda final.
        if (kept.isEmpty() || !student.filters().meetsMinCredits(keptCredits)) {
            metrics.searchFinished(EngineMetrics.Operation.ALTERNATIVES, effort.elapsed(), 0, plan.exact(),
                    effort.nodes());
            return new Alternatives(snapshot.seq(), snapshot.stale(), keptCredits, snapshot.maxCredits(),
                    selectionValid, conflicts, List.of(), plan.exact(),
                    CoursesWithoutOptions.of(student.eligibleCourses(), snapshot.candidates()),
                    student.filters().meetsMinCredits(keptCredits) ? null : EmptyReason.MIN_CREDITS_NOT_MET,
                    Map.of(), plan.dropped());
        }
        SearchResult last = effort.record(solver.search(new Problem(
                kept, dropSearch.candidatesOf(plan.kept()), maxAlternatives, cost, deadline.remaining(), true, ranking,
                student.filters().maxDailyMinutes())));
        return respond(student, snapshot, kept, last, effort, keptCredits, last.complete() && plan.exact(),
                plan.dropped(), selectionValid, conflicts, chosen, reasons, penalties, enrolled);
    }

    private Alternatives respond(
            StudentContext student,
            Snapshot snapshot,
            List<CourseId> courses,
            SearchResult found,
            Effort effort,
            int totalCredits,
            boolean complete,
            List<CourseId> dropped,
            boolean selectionValid,
            Conflicts conflicts,
            Map<CourseId, SectionId> chosen,
            Map<CourseId, Reason> reasons,
            Penalties penalties,
            Set<SectionId> enrolled) {
        metrics.searchFinished(EngineMetrics.Operation.ALTERNATIVES, effort.elapsed(), found.results().size(),
                complete, effort.nodes());
        List<Alternative> alternatives = new ArrayList<>();
        for (int i = 0; i < found.results().size(); i++) {
            alternatives.add(describe(found.results().get(i), courses, chosen, reasons, penalties,
                    student.criteria().isEmpty() ? Map.of() : Ranks.scores(student.criteria(), found, i)));
        }
        return new Alternatives(snapshot.seq(), snapshot.stale(), totalCredits, snapshot.maxCredits(),
                selectionValid, conflicts, alternatives, complete,
                CoursesWithoutOptions.of(student.eligibleCourses(), snapshot.candidates()), null,
                Ranks.seatsOfReturned(snapshot.seats(),
                        alternatives.stream().map(Alternatives.Alternative::schedule).toList(), enrolled),
                dropped);
    }

    /**
     * Penalización de cada candidato, calculada una sola vez por solicitud y reutilizada en el costo (para W y
     * para el solver) y en {@code describe}. Se indexa por identidad: el solver devuelve las mismas instancias de
     * {@link Section} que recibió. Una sección que no esté en el mapa se calcula en el momento (mismo valor).
     */
    private static final class Penalties {
        private final Preferences preferences;
        private final IdentityHashMap<Section, Long> byCandidate;

        Penalties(List<Section> candidates, Preferences preferences) {
            this.preferences = preferences;
            if (preferences.isEmpty()) {
                byCandidate = null;
            } else {
                byCandidate = new IdentityHashMap<>(candidates.size() * 2);
                for (Section section : candidates) {
                    byCandidate.put(section, preferences.penaltyOf(section));
                }
            }
        }

        long of(Section section) {
            if (byCandidate == null) {
                return 0;
            }
            Long known = byCandidate.get(section);
            return known != null ? known : preferences.penaltyOf(section);
        }
    }

    /** cost(g) = (g ≠ elección del curso ? W : 0) + penalización(g); ver la documentación de la clase. */
    private static SectionCost lexicographicCost(
            List<Section> candidates, Map<CourseId, SectionId> chosen, Penalties penalties) {
        Map<CourseId, Long> maxPenalty = new HashMap<>();
        for (Section section : candidates) {
            maxPenalty.merge(section.course(), penalties.of(section), Math::max);
        }
        long w = 1;
        for (long max : maxPenalty.values()) {
            w = Math.addExact(w, max);
        }
        long weight = w;
        return section -> {
            long penalty = penalties.of(section);
            SectionId own = chosen.get(section.course());
            return own != null && !own.equals(section.id()) ? Math.addExact(weight, penalty) : penalty;
        };
    }

    private static Conflicts conflictsOf(List<CourseId> courses, Map<CourseId, Selected> selected) {
        List<Choice> withoutSeats = new ArrayList<>();
        List<Selected> seated = new ArrayList<>();
        for (CourseId course : courses) {
            Selected s = selected.get(course);
            if (s == null) {
                continue;
            }
            if (s.section() == null || !s.hasSeats()) {
                withoutSeats.add(new Choice(course, s.id()));
            } else {
                seated.add(s);
            }
        }
        List<Clash> clashes = new ArrayList<>();
        for (int i = 0; i < seated.size(); i++) {
            for (int j = i + 1; j < seated.size(); j++) {
                Selected a = seated.get(i);
                Selected b = seated.get(j);
                if (a.section().clashesWith(b.section())) {
                    clashes.add(new Clash(new Choice(a.course(), a.id()), new Choice(b.course(), b.id())));
                }
            }
        }
        return new Conflicts(withoutSeats, clashes);
    }

    /** Razón por la que el grupo elegido de cada curso con problema debe cambiar. */
    private static Map<CourseId, Reason> reasonsOf(Conflicts conflicts, Map<CourseId, Selected> selected) {
        Map<CourseId, Reason> reasons = new HashMap<>();
        conflicts.withoutSeats().forEach(c -> reasons.put(c.course(), Reason.NO_SEATS));
        // Con cupo pero fuera de los filtros: no es candidato, así que cambia aunque no se cruce.
        selected.forEach((course, s) -> {
            if (!s.admitted()) {
                reasons.putIfAbsent(course, Reason.FILTERED);
            }
        });
        for (Clash clash : conflicts.clashes()) {
            reasons.putIfAbsent(clash.first().course(), Reason.CLASH);
            reasons.putIfAbsent(clash.second().course(), Reason.CLASH);
        }
        return reasons;
    }

    private static Alternative describe(
            Scored scored,
            List<CourseId> courses,
            Map<CourseId, SectionId> chosen,
            Map<CourseId, Reason> reasons,
            Penalties penalties,
            Map<Criterion, Long> scores) {
        Map<CourseId, Section> byCourse = new HashMap<>();
        long penalty = 0;
        for (Section section : scored.schedule().sections()) {
            byCourse.put(section.course(), section);
            penalty += penalties.of(section);
        }
        List<Change> changes = new ArrayList<>();
        int distance = 0;
        for (CourseId course : courses) {
            Section to = byCourse.get(course);
            SectionId from = chosen.get(course);
            if (from == null) {
                changes.add(new Change(course, null, to.id(), Reason.NOT_SELECTED));
            } else if (!from.equals(to.id())) {
                distance++;
                changes.add(new Change(course, from, to.id(), reasons.getOrDefault(course, Reason.REARRANGED)));
            }
        }
        return new Alternative(scored.schedule(), distance, penalty, changes, scores);
    }
}
