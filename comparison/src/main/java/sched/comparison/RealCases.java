package sched.comparison;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import sched.adapters.inmemory.InMemoryCatalogLog;
import sched.application.AppException;
import sched.application.ApplyLogEntry;
import sched.application.CatalogReplica;
import sched.application.GenerateCombinations;
import sched.application.IngestCatalog;
import sched.application.IngestState;
import sched.domain.CourseId;
import sched.domain.Criterion;
import sched.domain.Preferences;
import sched.domain.StudentContext;
import sched.domain.StudentFilters;
import sched.domain.StudentId;
import sched.domain.TimeSlot;
import sched.domain.Weekday;
import sched.simulation.Scenario;
import sched.solver.ForwardCheckingSolver;
import sched.solver.Problem;
import sched.solver.SearchResult;
import sched.solver.Solver;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Problemas con las materias reales del ITM: la carpeta la genera {@code bench/generate_scenario.py --profile itm
 * --plans bench/itm/planes.json} (grupos, horarios, cupos y estudiantes son sintéticos). Cada {@link Problem} es
 * exactamente el que el motor le daría a su solver: sale del caso de uso {@link GenerateCombinations}.
 */
final class RealCases {

    private final CatalogReplica replica = new CatalogReplica();
    private final List<JsonNode> students = new ArrayList<>();

    RealCases(Path dir) throws IOException {
        Scenario scenario = Scenario.load(dir.resolve("scenario.json"));
        IngestState state = new IngestState(replica);
        try {
            new IngestCatalog(state, new InMemoryCatalogLog(new ApplyLogEntry(replica)))
                    .execute(1, scenario.sections(), scenario.courses(), scenario.rules());
        } catch (Exception e) {
            throw new IOException("no se pudo cargar el catálogo de " + dir, e);
        }
        JsonMapper.builder().build().readTree(dir.resolve("students.json")).forEach(students::add);
    }

    /** Una solicitud y lo que le costó al motor (nodos). */
    record Sample(Problem problem, long nodes) {
    }

    /**
     * Arma las primeras {@code limit} solicitudes con los criterios y el tope dados. Con {@code criteria} vacío se usa el
     * orden por defecto del motor ("más cupo primero", con las franjas a evitar antes si el estudiante las pidió).
     */
    List<Sample> requests(int limit, List<Criterion> criteria, int maxDayMinutes, int maxResults) {
        List<Sample> samples = new ArrayList<>();
        Solver engine = new ForwardCheckingSolver();
        Solver recorder = problem -> {
            SearchResult result = engine.search(problem);
            // Sin el tiempo restante que puso el caso de uso: quien mide pone el suyo.
            samples.add(new Sample(new Problem(problem.courses(), problem.candidates(), problem.maxResults(),
                    problem.cost(), null, problem.idOrdered(), problem.ranking(), problem.maxDayMinutes()), result.nodes()));
            return result;
        };
        GenerateCombinations generate =
                new GenerateCombinations(recorder, replica, maxResults, Duration.ofMillis(500));
        for (JsonNode body : students.subList(0, Math.min(limit, students.size()))) {
            try {
                generate.execute(student(body, criteria, maxDayMinutes));
            } catch (AppException e) {
                // Solicitud que el motor rechaza antes de buscar (por ejemplo, demasiados créditos): no es un caso.
            }
        }
        return samples;
    }

    /** {@code count} solicitudes al azar (semilla fija): el caso típico. */
    static List<Problem> typical(List<Sample> samples, int count, long seed) {
        List<Sample> shuffled = new ArrayList<>(samples);
        java.util.Collections.shuffle(shuffled, new Random(seed));
        return shuffled.stream().limit(count).map(Sample::problem).toList();
    }

    /** Las {@code count} en que el motor más nodos explora: la cola (el criterio de elección favorece a los externos). */
    static List<Problem> hardest(List<Sample> samples, int count) {
        return samples.stream()
                .sorted(java.util.Comparator.comparingLong(Sample::nodes).reversed())
                .limit(count).map(Sample::problem).toList();
    }

    private static StudentContext student(JsonNode body, List<Criterion> criteria, int maxDayMinutes) {
        List<CourseId> courses = new ArrayList<>();
        body.path("eligible_courses").forEach(c -> courses.add(new CourseId(c.asString())));
        List<TimeSlot> avoid = windows(body.path("avoid"));
        Set<String> shifts = new HashSet<>();
        body.path("shifts").forEach(n -> shifts.add(n.asString()));
        Set<String> campuses = new HashSet<>();
        body.path("campuses").forEach(n -> campuses.add(n.asString()));
        return new StudentContext(new StudentId(body.get("student_id").asString()), courses, new Preferences(avoid),
                new StudentFilters(shifts, campuses, windows(body.path("allowed")), Set.of(), maxDayMinutes, 0),
                criteria.isEmpty() ? Criterion.whenAbsent(List.of(Criterion.SEATS), !avoid.isEmpty()) : criteria);
    }

    private static List<TimeSlot> windows(JsonNode nodes) {
        List<TimeSlot> windows = new ArrayList<>();
        nodes.forEach(w -> windows.add(TimeSlot.of(Weekday.valueOf(w.get("day").asString().toUpperCase(Locale.ROOT)),
                w.get("start_minute").asInt(), w.get("end_minute").asInt()).orElseThrow()));
        return windows;
    }
}
