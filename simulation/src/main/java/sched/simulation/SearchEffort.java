package sched.simulation;

import java.io.PrintWriter;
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
import sched.application.AppException;
import sched.application.ApplyLogEntry;
import sched.application.CatalogReplica;
import sched.application.GenerateCombinations;
import sched.application.IngestCatalog;
import sched.application.IngestState;
import sched.application.SuggestAlternatives;
import sched.application.ports.EngineMetrics;
import sched.domain.CourseId;
import sched.domain.Preferences;
import sched.domain.SectionId;
import sched.domain.StudentContext;
import sched.domain.StudentId;
import sched.domain.TimeSlot;
import sched.domain.Weekday;
import sched.solver.ForwardCheckingSolver;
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
 * <p>{@code timeout_ms = 0} busca sin tiempo máximo (puede tardar muchísimo: úselo solo con una muestra). Se
 * repite todo {@code pasadas} veces y solo se escribe la última, ya con la JVM caliente. Una fila por solicitud:
 * tipo, curso(s) pedidos, grupos abiertos candidatos, el curso con más grupos, si lleva {@code avoid}, nodos,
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

    private SearchEffort() {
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
        Duration timeout = timeoutMs > 0 ? Duration.ofMillis(timeoutMs) : null;

        Scenario scenario = Scenario.load(dir.resolve("scenario.json"));
        CatalogReplica replica = new CatalogReplica();
        IngestState state = new IngestState(replica);
        new IngestCatalog(state, new InMemoryCatalogLog(new ApplyLogEntry(replica)))
                .execute(1, scenario.sections(), scenario.courses(), scenario.rules());

        Capture capture = new Capture();
        ForwardCheckingSolver solver = new ForwardCheckingSolver();
        GenerateCombinations generate = new GenerateCombinations(solver, replica, maxCombinations, timeout, capture);
        SuggestAlternatives suggest = new SuggestAlternatives(solver, replica, maxAlternatives, timeout, capture);

        JsonMapper mapper = JsonMapper.builder().build();
        JsonNode combos = mapper.readTree(dir.resolve("students.json"));
        JsonNode alts = mapper.readTree(dir.resolve("alternatives.json"));

        for (int pass = 1; pass <= passes; pass++) {
            boolean last = pass == passes;
            try (PrintWriter out = last ? new PrintWriter(Files.newBufferedWriter(Path.of(args[1]))) : null) {
                if (out != null) {
                    out.println("tipo\tidx\tcursos\tcandidatos\tmax_grupos_curso\tavoid\tnodos\tus_solver\tus_total\tcompleta\tresultados");
                }
                long t0 = System.nanoTime();
                int i = 0;
                for (JsonNode body : combos) {
                    StudentContext student = student(body);
                    capture.nodes = -1;
                    capture.solverNanos = 0;
                    capture.complete = false;
                    long started = System.nanoTime();
                    int results = 0;
                    try {
                        results = generate.execute(student).schedules().size();
                    } catch (AppException e) {
                        capture.nodes = -1;
                    }
                    long total = System.nanoTime() - started;
                    if (out != null) {
                        row(out, "C", i, student, replica, capture, total, results);
                    }
                    i++;
                }
                i = 0;
                for (JsonNode body : alts) {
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
                    long started = System.nanoTime();
                    int results = 0;
                    try {
                        results = suggest.execute(student, selection, enrolled).alternatives().size();
                    } catch (AppException e) {
                        capture.nodes = -1;
                    }
                    long total = System.nanoTime() - started;
                    if (out != null) {
                        row(out, "A", i, student, replica, capture, total, results);
                    }
                    i++;
                }
                System.err.printf(Locale.ROOT, "pasada %d/%d: %.1f s%n", pass, passes, (System.nanoTime() - t0) / 1e9);
            }
        }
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
        return new StudentContext(new StudentId(body.get("student_id").asString()), courses, new Preferences(avoid));
    }

    private static void row(PrintWriter out, String kind, int idx, StudentContext student, CatalogReplica replica,
                            Capture capture, long totalNanos, int results) throws AppException {
        int[] shape = replica.read((catalog, stale) -> {
            int candidates = 0;
            int max = 0;
            for (CourseId course : student.eligibleCourses()) {
                int n = catalog.openSectionsOf(List.of(course)).size();
                candidates += n;
                max = Math.max(max, n);
            }
            return new int[] {candidates, max};
        });
        out.printf(Locale.ROOT, "%s\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d%n", kind, idx, student.eligibleCourses().size(),
                shape[0], shape[1], student.preferences().isEmpty() ? 0 : 1, capture.nodes, capture.solverNanos / 1000,
                totalNanos / 1000, capture.complete ? 1 : 0, results);
    }
}
