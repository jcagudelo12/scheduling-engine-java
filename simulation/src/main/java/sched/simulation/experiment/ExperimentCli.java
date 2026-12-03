package sched.simulation.experiment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import sched.simulation.analysis.Analysis;
import sched.simulation.analysis.AnalysisCli;
import sched.simulation.analysis.Bootstrap;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Subcomando {@code experiment --config <json> --out <dir> [--seed n] [--profiles n] [--analyze]} y
 * {@code calibration --results <csv>}.
 */
public final class ExperimentCli {

    /** Diferencia máxima tolerada, sin aviso, entre A y B en asignaturas matriculadas por estudiante. */
    static final double ENROLLED_GAP_WARNING = 0.1;

    private ExperimentCli() {
    }

    /** @return {@code false} si se pidió {@code --analyze} y falla la condición de diseño (Rtraslape en B) */
    public static boolean experiment(List<String> allArgs) throws Exception {
        boolean analyze = allArgs.contains("--analyze");
        List<String> args = allArgs.stream().filter(a -> !a.equals("--analyze")).toList();
        Map<String, String> flags = flags(args, "--config", "--out", "--seed", "--profiles");
        if (!flags.containsKey("--config") || !flags.containsKey("--out")) {
            throw new IllegalArgumentException("uso: experiment --config <json> --out <dir> [--seed n] [--profiles n] [--analyze]");
        }
        ExperimentConfig config = ExperimentConfig.load(Path.of(flags.get("--config")));
        if (flags.containsKey("--seed")) {
            config = config.withSeed(Long.parseLong(flags.get("--seed")));
        }
        if (flags.containsKey("--profiles")) {
            config = config.withProfiles(Integer.parseInt(flags.get("--profiles")));
        }
        Path out = Path.of(flags.get("--out"));
        Files.createDirectories(out);

        long started = System.nanoTime();
        Experiment.Result result = Experiment.run(config, Experiment.prepare(config), progressToStderr());
        double wallSeconds = (System.nanoTime() - started) / 1e9;

        ResultsCsv.write(out.resolve("results.csv"), result.reactive(), result.assisted());
        writeMetadata(out.resolve("metadata.json"), config, flags.get("--config"), result);

        System.out.printf(Locale.ROOT, "experimento: semilla=%d perfiles=%d asignaturas=%d grupos=%d cupos=%d%n",
                config.seed(), config.profiles(), result.setup().offer().courses().size(),
                result.setup().offer().sections().size(), result.setup().offer().totalSeats());
        System.out.printf(Locale.ROOT, "tiempo de ejecución: %.1f s%n", wallSeconds);
        System.out.println(summary(result));
        List<ResultRow> rowsA = result.reactive().stream().map(StudentResult::toRow).toList();
        System.out.print(CalibrationReport.format(
                CalibrationReport.compare(rowsA, result.setup().calibration()), rowsA.size()));
        System.out.println("\nresultados: " + out.resolve("results.csv"));
        System.out.println("metadatos:  " + out.resolve("metadata.json"));
        if (!analyze) {
            return true;
        }
        System.out.println();
        return AnalysisCli.run(out.resolve("results.csv"), out,
                new Analysis.Params(0.05, 0.20, config.seed(), Bootstrap.DEFAULT_RESAMPLES));
    }

    public static void calibration(List<String> args) {
        Map<String, String> flags = flags(args, "--results", "--calibration");
        if (!flags.containsKey("--results")) {
            throw new IllegalArgumentException("uso: calibration --results <results.csv> [--calibration <json>]");
        }
        List<ResultRow> rows = ResultsCsv.read(Path.of(flags.get("--results")));
        List<ResultRow> rowsA = rows.stream().filter(r -> r.condition().equals("A")).toList();
        System.out.print(CalibrationReport.format(
                CalibrationReport.compare(rows, Calibration.load(flags.get("--calibration"))), rowsA.size()));
    }

    /**
     * Avance por la salida de error (la estándar queda para el resumen): {@code PROGRESS <condición> <hechos>/<total>}
     * cada 2 % de los perfiles y al terminar cada condición. No toca los archivos de resultados.
     */
    static Experiment.Progress progressToStderr() {
        return (condition, started, total) -> {
            int step = Math.max(1, total / 50);
            if (started % step == 0 || started == total) {
                System.err.printf(Locale.ROOT, "PROGRESS %s %d/%d%n", condition.code(), started, total);
                System.err.flush();
            }
        };
    }

    static String summary(Experiment.Result result) {
        StringBuilder out = new StringBuilder();
        out.append(String.format(Locale.ROOT, "%-3s %12s %10s %10s %10s %12s %12s%n", "", "Ttotal (s)", "Rtraslape", "Rcupo", "Rtotal", "engine (ms)", "matriculadas"));
        for (List<StudentResult> rows : List.of(result.reactive(), result.assisted())) {
            if (rows.isEmpty()) {
                continue;
            }
            out.append(String.format(Locale.ROOT, "%-3s %12.1f %10.2f %10.2f %10.2f %12.2f %12.2f%n",
                    rows.getFirst().condition().code(),
                    mean(rows, StudentResult::tTotalSeconds),
                    mean(rows, r -> r.rTraslape()),
                    mean(rows, r -> r.rCupo()),
                    mean(rows, r -> r.rTotal()),
                    mean(rows, r -> r.engineNanos() / 1e6),
                    mean(rows, r -> r.coursesEnrolled())));
        }
        double gap = enrolledGap(result);
        if (Math.abs(gap) > ENROLLED_GAP_WARNING) {
            out.append(String.format(Locale.ROOT,
                    "AVISO: la media de asignaturas matriculadas difiere entre A y B en %.2f (B - A), más de %.1f: "
                            + "amenaza a la validez, el análisis de Ttotal debe mostrarla.%n", gap, ENROLLED_GAP_WARNING));
        }
        return out.toString();
    }

    /** Diferencia B - A de la media de asignaturas matriculadas (un resultado más completo no debe pagarse con menos materias). */
    static double enrolledGap(Experiment.Result result) {
        return mean(result.assisted(), r -> r.coursesEnrolled()) - mean(result.reactive(), r -> r.coursesEnrolled());
    }

    static double mean(List<StudentResult> rows, java.util.function.ToDoubleFunction<StudentResult> f) {
        return rows.stream().mapToDouble(f).average().orElse(Double.NaN);
    }

    private static void writeMetadata(Path path, ExperimentConfig config, String configFile, Experiment.Result result)
            throws IOException {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("seed", config.seed());
        meta.put("profiles", config.profiles());
        meta.put("version", version());
        meta.put("date", Instant.now().toString());
        meta.put("java", System.getProperty("java.version"));
        meta.put("configFile", configFile);
        // null = distribución de semestres de la consulta (la de la tesis); si no, la corrida es una VARIANTE.
        meta.put("variant", config.population().semesterWeights() == null
                ? null : Map.of("semesterWeights", config.population().semesterWeights()));
        meta.put("streams", List.of("offer", "profiles", "arrivals", "behavior-time", "behavior-choice"));
        Map<String, Object> offer = new LinkedHashMap<>();
        offer.put("courses", result.setup().offer().courses().size());
        offer.put("sections", result.setup().offer().sections().size());
        offer.put("seats", result.setup().offer().totalSeats());
        offer.put("maxCredits", result.setup().offer().rules().maxCredits());
        meta.put("offer", offer);
        Map<String, Object> enrolled = new LinkedHashMap<>();
        enrolled.put("A", mean(result.reactive(), r -> r.coursesEnrolled()));
        enrolled.put("B", mean(result.assisted(), r -> r.coursesEnrolled()));
        enrolled.put("gapBMinusA", enrolledGap(result));
        meta.put("coursesEnrolledMean", enrolled);
        meta.put("config", config);
        JsonMapper mapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();
        Files.writeString(path, mapper.writeValueAsString(meta) + "\n");
    }

    /** {@code git describe}, o "desconocida" si no hay git o no es un repositorio. */
    static String version() {
        try {
            Process process = new ProcessBuilder("git", "describe", "--always", "--dirty")
                    .redirectErrorStream(true).start();
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return "desconocida";
            }
            String text = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            return process.exitValue() == 0 && !text.isEmpty() ? text : "desconocida";
        } catch (IOException | InterruptedException e) {
            return "desconocida";
        }
    }

    private static Map<String, String> flags(List<String> args, String... allowed) {
        Map<String, String> flags = new LinkedHashMap<>();
        for (int i = 0; i < args.size(); i += 2) {
            String name = args.get(i);
            if (!List.of(allowed).contains(name) || i + 1 >= args.size()) {
                throw new IllegalArgumentException("argumento no válido: " + name);
            }
            flags.put(name, args.get(i + 1));
        }
        return flags;
    }
}
