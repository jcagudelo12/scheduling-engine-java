package sched.simulation;

import java.io.PrintWriter;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import sched.adapters.inmemory.InMemoryCatalogLog;
import sched.application.Alternatives;
import sched.application.Combinations;
import sched.application.ScoredSchedule;
import sched.domain.Schedule;
import sched.domain.Section;
import sched.application.AppException;
import sched.application.ApplyLogEntry;
import sched.application.CatalogReplica;
import sched.application.GenerateCombinations;
import sched.application.IngestCatalog;
import sched.application.IngestState;
import sched.application.SuggestAlternatives;
import sched.application.ports.EngineMetrics;
import sched.domain.CourseId;
import sched.domain.Criterion;
import sched.domain.Preferences;
import sched.domain.SectionId;
import sched.domain.StudentContext;
import sched.domain.StudentFilters;
import sched.domain.StudentId;
import sched.domain.TimeSlot;
import sched.domain.Weekday;
import sched.solver.Solver;
import sched.solver.SolverKind;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Esfuerzo de búsqueda por solicitud, sin red ni HTTP: carga el catálogo de un escenario del banco
 * ({@code bench/scenario.json}) y reproduce {@code students.json} (/combinations) y {@code alternatives.json}
 * (/alternatives) con los mismos casos de uso y el mismo solver que el servidor, registrando nodos
 * explorados y tiempo por solicitud.
 *
 * <pre>
 * java -cp simulation/target/sched-simulation.jar sched.simulation.SearchEffort \
 *     &lt;carpeta con scenario.json, students.json y alternatives.json&gt; &lt;salida.tsv&gt; [timeout_ms=150] [pasadas=2] [maxCombinaciones=5] [maxAlternativas=5]
 * </pre>
 *
 * <p>Con la variable de entorno {@code CRITERIA=days,gaps,avoid} cada solicitud lleva esos criterios de orden del
 * estudiante (ver {@link Criterion}); sin ella, ninguno.
 *
 * <p>Con {@code DEFAULT_CRITERIA=seats} (igual que {@code SCHED_DEFAULT_CRITERIA} del servidor, ADR 0019) las solicitudes sin
 * {@code CRITERIA} se ordenan por esos criterios, con {@code avoid} antes si la solicitud lo trae: así se reproduce lo que hace
 * el motor por defecto ("más cupo primero"). Sin ella (o vacía) no hay criterios: el orden de antes del ADR 0019, y los
 * volcados siguen dando los mismos sha256 de siempre ({@code bench/results/busquedas-completas.md}). {@code CRITERIA} manda.
 *
 * <p>Con las variables {@code FREE_DAYS=saturday,friday}, {@code MAX_DAILY_MINUTES=360} y {@code MIN_CREDITS=12} cada
 * solicitud lleva además esos filtros estrictos (se suman a los que ya traiga la solicitud); sin ellas, ninguno.
 *
 * <p>Con {@code DROP_ORDER=random:<semilla>[:<k>]} cada solicitud de {@code /combinations} y de {@code /alternatives}
 * marca como quitables {@code k} de sus cursos (todos si se omite {@code k}) en un orden aleatorio reproducible (la
 * semilla y el número de solicitud lo fijan), como lo haría un estudiante que manda {@code drop_order} (ADR 0020 y
 * su nota sobre {@code /alternatives}); en {@code /alternatives} nunca se marcan los cursos de grupos ya inscritos.
 * Sin ella no cambia nada, y la línea canónica solo agrega {@code dropped=[...]} cuando se quitó algún curso.
 *
 * <p>Con {@code ONLY_ROWS=<archivo>} solo se corren las solicitudes listadas ({@code C 123}, {@code A 45}).
 *
 * <p>{@code timeout_ms = 0} busca sin tiempo máximo (puede tardar muchísimo: úselo solo con una muestra). Se
 * repite todo {@code pasadas} veces y solo se escribe la última, ya con la JVM caliente. Una fila por solicitud:
 * tipo, curso(s) pedidos, grupos abiertos candidatos (ya con los filtros del estudiante, si los trae), el curso con más grupos, si lleva {@code avoid}, nodos,
 * microsegundos del solver y de toda la solicitud, y si la búsqueda terminó.
 */
public final class SearchEffort {

    private static final class Capture implements EngineMetrics {
        long nodes;
        long solverNanos;
        boolean complete;

        @Override
        public void searchFinished(Operation operation, Duration elapsed, int results, boolean complete, long nodes) {
            this.nodes = nodes;
            this.solverNanos = elapsed.toNanos();
            this.complete = complete;
        }
    }

    /**
     * Criterios de orden que se agregan a cada solicitud, de la variable de entorno {@code CRITERIA} (nombres de la API
     * separados por coma, por ejemplo {@code days,gaps,avoid}). Vacía o ausente: ninguno, como antes.
     */
    private static final List<Criterion> CRITERIA = criteriaFromEnvironment("CRITERIA");

    /** Criterios que se usan cuando {@code CRITERIA} no está, de {@code DEFAULT_CRITERIA} (ver arriba). */
    private static final List<Criterion> DEFAULT_CRITERIA = criteriaFromEnvironment("DEFAULT_CRITERIA");

    /** Días libres que se agregan a cada solicitud, de {@code FREE_DAYS} (nombres de día en inglés separados por coma). */
    private static final Set<Weekday> FREE_DAYS = freeDaysFromEnvironment();
    /** Tope de minutos de clase por día de {@code MAX_DAILY_MINUTES}; 0 = sin tope. */
    private static final int MAX_DAILY_MINUTES = intFromEnvironment("MAX_DAILY_MINUTES");
    /** Créditos mínimos de {@code MIN_CREDITS}; 0 = sin mínimo. */
    private static final int MIN_CREDITS = intFromEnvironment("MIN_CREDITS");

    /** Prioridad por materia de {@code DROP_ORDER=random:<semilla>[:<k>]}; {@code null} = ninguna, como siempre. */
    private static final DropMode DROP_MODE = DropMode.fromEnvironment(System.getenv("DROP_ORDER"));

    /** Cuántos cursos de cada solicitud se marcan quitables y con qué semilla se ordenan. */
    private record DropMode(long seed, int count) {
        static DropMode fromEnvironment(String raw) {
            if (raw == null || raw.isBlank()) {
                return null;
            }
            String[] parts = raw.strip().split(":");
            if (parts.length < 2 || parts.length > 3 || !parts[0].equals("random")) {
                throw new IllegalArgumentException("DROP_ORDER debe ser random:<semilla>[:<k>]: " + raw);
            }
            return new DropMode(Long.parseLong(parts[1]), parts.length == 3 ? Integer.parseInt(parts[2]) : Integer.MAX_VALUE);
        }

        /** Orden de sacrificio reproducible: mezcla los cursos con la semilla y la posición de la solicitud. */
        List<CourseId> orderFor(List<CourseId> courses, int index) {
            List<CourseId> shuffled = new ArrayList<>(courses);
            java.util.Collections.shuffle(shuffled, new java.util.Random(seed * 1_000_003L + index));
            return List.copyOf(shuffled.subList(0, Math.min(count, shuffled.size())));
        }
    }

    /**
     * Solicitudes que se repiten, de {@code ONLY_ROWS=<archivo>} (una por línea: {@code C 123} o {@code A 45}, como en la salida
     * tsv); {@code null} = todas. Sirve para volver a correr, con otro tiempo máximo, solo las que no terminaron.
     */
    private static final Set<String> ONLY_ROWS = onlyRowsFromEnvironment();

    private SearchEffort() {
    }

    private static Set<String> onlyRowsFromEnvironment() {
        String raw = System.getenv("ONLY_ROWS");
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            Set<String> rows = new HashSet<>();
            for (String line : Files.readAllLines(Path.of(raw.strip()))) {
                if (!line.isBlank()) {
                    rows.add(line.strip().replaceAll("\\s+", " "));
                }
            }
            return rows;
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("ONLY_ROWS ilegible: " + raw, e);
        }
    }

    private static boolean skipped(String kind, int index) {
        return ONLY_ROWS != null && !ONLY_ROWS.contains(kind + " " + index);
    }

    private static Set<Weekday> freeDaysFromEnvironment() {
        Set<Weekday> days = new HashSet<>();
        String raw = System.getenv("FREE_DAYS");
        if (raw != null) {
            for (String name : raw.split(",")) {
                if (!name.isBlank()) {
                    days.add(Weekday.valueOf(name.strip().toUpperCase(Locale.ROOT)));
                }
            }
        }
        return days;
    }

    private static int intFromEnvironment(String name) {
        String raw = System.getenv(name);
        return raw == null || raw.isBlank() ? 0 : Integer.parseInt(raw.strip());
    }

    private static List<Criterion> criteriaFromEnvironment(String variable) {
        String raw = System.getenv(variable);
        List<Criterion> criteria = new ArrayList<>();
        if (raw != null) {
            for (String name : raw.split(",")) {
                if (!name.isBlank()) {
                    criteria.add(Criterion.fromWireName(name.strip())
                            .orElseThrow(() -> new IllegalArgumentException("criterio desconocido: " + name)));
                }
            }
        }
        return criteria;
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("uso: SearchEffort <carpeta> <salida.tsv> [timeout_ms=150] [pasadas=2] [maxComb=5] [maxAlt=5]");
            System.exit(2);
        }
        Path dir = Path.of(args[0]);
        long timeoutMs = args.length > 2 ? Long.parseLong(args[2]) : 150;
        int passes = args.length > 3 ? Integer.parseInt(args[3]) : 2;
        int maxCombinations = args.length > 4 ? Integer.parseInt(args[4]) : 5;
        int maxAlternatives = args.length > 5 ? Integer.parseInt(args[5]) : 5;
        Path dumpPath = args.length > 6 ? Path.of(args[6]) : null;
        com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().threadId();
        Duration timeout = timeoutMs > 0 ? Duration.ofMillis(timeoutMs) : null;

        Scenario scenario = Scenario.load(dir.resolve("scenario.json"));
        CatalogReplica replica = new CatalogReplica();
        IngestState state = new IngestState(replica);
        new IngestCatalog(state, new InMemoryCatalogLog(new ApplyLogEntry(replica)))
                .execute(1, scenario.sections(), scenario.courses(), scenario.rules());

        Capture capture = new Capture();
        Solver solver = SolverKind.FORWARD_CHECKING.create();
        GenerateCombinations generate = new GenerateCombinations(solver, replica, maxCombinations, timeout, capture);
        SuggestAlternatives suggest = new SuggestAlternatives(solver, replica, maxAlternatives, timeout, capture);

        JsonMapper mapper = JsonMapper.builder().build();
        JsonNode combos = mapper.readTree(dir.resolve("students.json"));
        JsonNode alts = mapper.readTree(dir.resolve("alternatives.json"));

        for (int pass = 1; pass <= passes; pass++) {
            boolean last = pass == passes;
            try (PrintWriter out = last ? new PrintWriter(Files.newBufferedWriter(Path.of(args[1]))) : null;
                    PrintWriter dump = last && dumpPath != null ? new PrintWriter(Files.newBufferedWriter(dumpPath)) : null) {
                if (out != null) {
                    out.println("tipo\tidx\tcursos\tcandidatos\tmax_grupos_curso\tavoid\tnodos\tus_solver\tus_total\tcompleta\tresultados\tbytes");
                }
                long t0 = System.nanoTime();
                int i = 0;
                for (JsonNode body : combos) {
                    if (skipped("C", i)) {
                        i++;
                        continue;
                    }
                    StudentContext student = student(body);
                    capture.nodes = -1;
                    capture.solverNanos = 0;
                    capture.complete = false;
                    long bytes0 = threads.getThreadAllocatedBytes(thread);
                    long started = System.nanoTime();
                    int results = 0;
                    String canonical;
                    try {
                        Combinations response = DROP_MODE == null
                                ? generate.execute(student)
                                : generate.execute(student, DROP_MODE.orderFor(student.eligibleCourses(), i));
                        results = response.schedules().size();
                        canonical = dump == null ? null : canonical(response);
                    } catch (AppException e) {
                        capture.nodes = -1;
                        canonical = "ERR " + e.getClass().getSimpleName() + " " + e.getMessage();
                    }
                    long total = System.nanoTime() - started;
                    long bytes = threads.getThreadAllocatedBytes(thread) - bytes0;
                    if (out != null) {
                        row(out, "C", i, student, replica, capture, total, results, bytes);
                    }
                    if (dump != null) {
                        dump.println("C " + i + " " + canonical);
                    }
                    i++;
                }
                i = 0;
                for (JsonNode body : alts) {
                    if (skipped("A", i)) {
                        i++;
                        continue;
                    }
                    StudentContext student = student(body);
                    Map<CourseId, SectionId> selection = new LinkedHashMap<>();
                    body.path("selection").properties()
                            .forEach(e -> selection.put(new CourseId(e.getKey()), new SectionId(e.getValue().asString())));
                    Set<SectionId> enrolled = new HashSet<>();
                    for (JsonNode id : body.path("enrolled")) {
                        enrolled.add(new SectionId(id.asString()));
                    }
                    capture.nodes = -1;
                    capture.solverNanos = 0;
                    capture.complete = false;
                    long bytes0 = threads.getThreadAllocatedBytes(thread);
                    long started = System.nanoTime();
                    int results = 0;
                    String canonical;
                    try {
                        Alternatives response = DROP_MODE == null
                                ? suggest.execute(student, selection, enrolled)
                                : suggest.execute(student, selection, enrolled,
                                        DROP_MODE.orderFor(droppable(student, selection, enrolled), i));
                        results = response.alternatives().size();
                        canonical = dump == null ? null : canonical(response);
                    } catch (AppException e) {
                        capture.nodes = -1;
                        canonical = "ERR " + e.getClass().getSimpleName() + " " + e.getMessage();
                    }
                    long total = System.nanoTime() - started;
                    long bytes = threads.getThreadAllocatedBytes(thread) - bytes0;
                    if (out != null) {
                        row(out, "A", i, student, replica, capture, total, results, bytes);
                    }
                    if (dump != null) {
                        dump.println("A " + i + " " + canonical);
                    }
                    i++;
                }
                System.err.printf(Locale.ROOT, "pasada %d/%d: %.1f s%n", pass, passes, (System.nanoTime() - t0) / 1e9);
            }
        }
    }

    /** Los cursos que se pueden quitar de una solicitud de alternativas: todos menos los de grupos ya inscritos. */
    private static List<CourseId> droppable(
            StudentContext student, Map<CourseId, SectionId> selection, Set<SectionId> enrolled) {
        return student.eligibleCourses().stream()
                .filter(course -> !enrolled.contains(selection.get(course)))
                .toList();
    }

    private static StudentContext student(JsonNode body) {
        List<CourseId> courses = new ArrayList<>();
        for (JsonNode c : body.path("eligible_courses")) {
            courses.add(new CourseId(c.asString()));
        }
        List<TimeSlot> avoid = new ArrayList<>();
        for (JsonNode w : body.path("avoid")) {
            avoid.add(TimeSlot.of(Weekday.valueOf(w.get("day").asString().toUpperCase(Locale.ROOT)),
                    w.get("start_minute").asInt(), w.get("end_minute").asInt()).orElseThrow());
        }
        // Filtros estrictos (ADR 0013), si la solicitud los trae (escenario con --jornada-sede).
        Set<String> shifts = new HashSet<>();
        body.path("shifts").forEach(n -> shifts.add(n.asString()));
        Set<String> campuses = new HashSet<>();
        body.path("campuses").forEach(n -> campuses.add(n.asString()));
        List<TimeSlot> allowed = new ArrayList<>();
        for (JsonNode w : body.path("allowed")) {
            allowed.add(TimeSlot.of(Weekday.valueOf(w.get("day").asString().toUpperCase(Locale.ROOT)),
                    w.get("start_minute").asInt(), w.get("end_minute").asInt()).orElseThrow());
        }
        return new StudentContext(new StudentId(body.get("student_id").asString()), courses, new Preferences(avoid),
                new StudentFilters(shifts, campuses, allowed, FREE_DAYS, MAX_DAILY_MINUTES, MIN_CREDITS),
                CRITERIA.isEmpty() ? Criterion.whenAbsent(DEFAULT_CRITERIA, !avoid.isEmpty()) : CRITERIA);
    }

    private static void row(PrintWriter out, String kind, int idx, StudentContext student, CatalogReplica replica,
                            Capture capture, long totalNanos, int results, long bytes) throws AppException {
        int[] shape = replica.read((catalog, stale) -> {
            int candidates = 0;
            int max = 0;
            for (CourseId course : student.eligibleCourses()) {
                int n = catalog.openSectionsOf(List.of(course), student.filters()::admits).size();
                candidates += n;
                max = Math.max(max, n);
            }
            return new int[] {candidates, max};
        });
        out.printf(Locale.ROOT, "%s\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d%n", kind, idx, student.eligibleCourses().size(),
                shape[0], shape[1], student.preferences().isEmpty() ? 0 : 1, capture.nodes, capture.solverNanos / 1000,
                totalNanos / 1000, capture.complete ? 1 : 0, results, bytes);
    }

    private static String ids(Schedule schedule) {
        StringBuilder sb = new StringBuilder();
        for (Section section : schedule.sections()) {
            sb.append(sb.isEmpty() ? "" : ",").append(section.id().value());
        }
        return sb.toString();
    }

    /** Forma canónica de {@code /combinations}: cada combinación como ids de grupo y penalización, más los campos escalares. */
    private static String canonical(Combinations c) {
        StringBuilder sb = new StringBuilder();
        sb.append("seq=").append(c.catalogSeq()).append(" stale=").append(c.stale())
                .append(" credits=").append(c.totalCredits()).append('/').append(c.maxCredits())
                .append(" complete=").append(c.complete()).append(" without=").append(c.coursesWithoutOptions());
        if (c.emptyReason() != null) {
            sb.append(" empty=").append(c.emptyReason());
        }
        if (!c.droppedCourses().isEmpty()) {
            sb.append(" dropped=").append(c.droppedCourses());
        }
        for (ScoredSchedule s : c.schedules()) {
            sb.append(" | ").append(ids(s.schedule())).append(" p=").append(s.penalty());
            if (!s.scores().isEmpty()) {
                sb.append(" s=").append(s.scores());
            }
        }
        return sb.toString();
    }

    /** Forma canónica de {@code /alternatives}: como la anterior, con conflictos, distancia y cambios. */
    private static String canonical(Alternatives a) {
        StringBuilder sb = new StringBuilder();
        sb.append("seq=").append(a.catalogSeq()).append(" stale=").append(a.stale())
                .append(" credits=").append(a.totalCredits()).append('/').append(a.maxCredits())
                .append(" valid=").append(a.selectionValid()).append(" conflicts=").append(a.conflicts())
                .append(" complete=").append(a.complete()).append(" without=").append(a.coursesWithoutOptions());
        if (a.emptyReason() != null) {
            sb.append(" empty=").append(a.emptyReason());
        }
        if (!a.droppedCourses().isEmpty()) {
            sb.append(" dropped=").append(a.droppedCourses());
        }
        for (Alternatives.Alternative alt : a.alternatives()) {
            sb.append(" | ").append(ids(alt.schedule())).append(" d=").append(alt.distance())
                    .append(" p=").append(alt.penalty()).append(" ").append(alt.changes());
            if (!alt.scores().isEmpty()) {
                sb.append(" s=").append(alt.scores());
            }
        }
        return sb.toString();
    }
}
