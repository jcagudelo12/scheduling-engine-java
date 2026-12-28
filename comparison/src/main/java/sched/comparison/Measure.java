package sched.comparison;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import sched.domain.Criterion;
import sched.solver.ForwardCheckingSolver;
import sched.solver.Problem;
import sched.solver.SearchResult;
import sched.solver.Solver;

/**
 * Mide solicitudes completas (del {@link Problem} al {@link SearchResult}, armado del modelo incluido) con el motor y
 * los buscadores externos, y deja un resumen en Markdown y las mediciones crudas en CSV.
 *
 * <pre>
 * java -jar comparison/target/sched-comparison-0.1.0.jar [--completa] [--reales &lt;carpeta&gt;] [--jornada-sede &lt;carpeta&gt;]
 *     [--salida &lt;carpeta&gt;] [--piloto]
 * </pre>
 */
public final class Measure {

    private static final int K = 5;
    /** Tiempo máximo por solicitud, igual para todos. */
    private static final Duration CUT = Duration.ofSeconds(5);
    /** El tiempo máximo por defecto del motor ({@code SCHED_SEARCH_TIMEOUT_MS}). */
    private static final Duration PRODUCTION = Duration.ofMillis(150);
    private static final int PARALLEL_WORKERS = 8;

    private record Contender(String name, Solver solver) {
    }

    private record Case(String group, String name, List<Problem> problems) {
    }

    private record Sample(long total, long build, long solve, boolean complete) {
    }

    private final PrintWriter raw;
    private final StringBuilder summary = new StringBuilder();
    private final List<String> differences = new ArrayList<>();
    private long compared;

    private Measure(PrintWriter raw) {
        this.raw = raw;
    }

    public static void main(String[] args) throws Exception {
        boolean full = false;
        boolean pilot = false;
        Path real = null;
        Path shifts = null;
        Path out = Path.of("comparison", "target", "resultados");
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--completa" -> full = true;
                case "--piloto" -> pilot = true;
                case "--reales" -> real = Path.of(args[++i]);
                case "--jornada-sede" -> shifts = Path.of(args[++i]);
                case "--salida" -> out = Path.of(args[++i]);
                default -> throw new IllegalArgumentException("opción desconocida: " + args[i]);
            }
        }
        Files.createDirectories(out);
        try (PrintWriter raw = new PrintWriter(Files.newBufferedWriter(out.resolve("mediciones.csv")))) {
            Measure measure = new Measure(raw);
            if (pilot) {
                measure.pilot();
            } else {
                measure.run(full, real, shifts);
            }
            Files.writeString(out.resolve("resumen.md"), measure.summary.toString());
            System.out.print(measure.summary);
        }
        System.out.println("Resultados en " + out);
    }

    private static List<Contender> contenders() {
        return List.of(
                new Contender("motor", new ForwardCheckingSolver()),
                new Contender("cp-sat", new CpSatSolver(1)),
                new Contender("choco", new ChocoSolver()),
                new Contender("cp-sat-" + PARALLEL_WORKERS + "-hilos", new CpSatSolver(PARALLEL_WORKERS)));
    }

    private void run(boolean full, Path real, Path shifts) throws IOException {
        long started = System.nanoTime();
        List<Contender> contenders = contenders();
        List<Case> cases = cases(full, real, shifts);
        warmUp(contenders, full ? 8 : 2);
        raw.println("limite_ms,grupo,caso,buscador,ronda,problema,total_us,armado_us,resolucion_us,completa");

        line("## Tiempo por solicitud con tiempo máximo de " + CUT.toSeconds() + " s (ms)");
        line("");
        line("`n` = mediciones; `cortes` = respuestas que llegaron al tiempo máximo (cuentan con el tiempo que "
                + "alcanzaron a correr). `armado` y `resolución` son medianas, solo en los externos.");
        line("");
        line("| caso | buscador | n | mediana | p95 | máximo | armado | resolución | cortes |");
        line("|---|---|---|---|---|---|---|---|---|");
        for (Case c : cases) {
            List<List<Sample>> samples = measure(c, contenders, CUT, full ? 3_000 : 300, full ? 5 : 3, full ? 60 : 30);
            for (int e = 0; e < contenders.size(); e++) {
                List<Sample> s = samples.get(e);
                boolean external = contenders.get(e).solver() instanceof ExternalSolver;
                line(String.format(Locale.ROOT, "| %s | %s | %d | %s | %s | %s | %s | %s | %d |",
                        e == 0 ? c.name() : "", contenders.get(e).name(), s.size(),
                        ms(percentile(s.stream().mapToLong(Sample::total), 0.5)),
                        ms(percentile(s.stream().mapToLong(Sample::total), 0.95)),
                        ms(percentile(s.stream().mapToLong(Sample::total), 1.0)),
                        external ? ms(percentile(s.stream().mapToLong(Sample::build), 0.5)) : "-",
                        external ? ms(percentile(s.stream().mapToLong(Sample::solve), 0.5)) : "-",
                        s.stream().filter(x -> !x.complete()).count()));
            }
            System.err.println(c.name() + " listo (" + (System.nanoTime() - started) / 1_000_000_000 + " s)");
        }

        line("");
        line("## Respuestas completas con el límite real del motor (" + PRODUCTION.toMillis() + " ms)");
        line("");
        line("| caso | " + String.join(" | ", contenders.stream().map(Contender::name).toList()) + " |");
        line("|---|" + "---|".repeat(contenders.size()));
        for (Case c : cases) {
            List<List<Sample>> samples = measure(c, contenders, PRODUCTION, full ? 600 : 0, full ? 3 : 1, full ? 5 : 1);
            StringBuilder row = new StringBuilder("| " + c.name() + " |");
            for (List<Sample> s : samples) {
                row.append(' ').append(s.stream().filter(Sample::complete).count()).append('/').append(s.size()).append(" |");
            }
            line(row.toString());
        }

        line("");
        line("## ¿Dan las mismas respuestas?");
        line("");
        line("Respuestas completas de los externos comparadas con las del motor en las mediciones: " + compared
                + "; diferencias: " + differences.size() + ".");
        differences.stream().distinct().limit(20).forEach(d -> line("- " + d));
        line("");
        line("Duración de la corrida: " + (System.nanoTime() - started) / 1_000_000_000 + " s.");
    }

    /**
     * Rondas sobre los problemas del caso: en cada una todos los buscadores resuelven los mismos problemas, y el orden
     * de los buscadores rota. Cada buscador hace al menos una ronda y sigue mientras no haya gastado {@code budgetMs}
     * (o, si las rondas son caras, hasta {@code minRounds} sin pasar de cuatro veces ese presupuesto); nunca más de
     * {@code maxRounds}.
     */
    private List<List<Sample>> measure(
            Case c, List<Contender> contenders, Duration cut, long budgetMs, int minRounds, int maxRounds) {
        List<List<Sample>> samples = new ArrayList<>();
        contenders.forEach(x -> samples.add(new ArrayList<>()));
        long[] spent = new long[contenders.size()];
        boolean running = true;
        for (int round = 0; running && round < maxRounds; round++) {
            running = false;
            boolean[] active = new boolean[contenders.size()];
            for (int e = 0; e < active.length; e++) {
                active[e] = round == 0 || spent[e] < budgetMs * 1_000_000
                        || round < minRounds && spent[e] < 4 * budgetMs * 1_000_000;
                running |= active[e];
            }
            for (int p = 0; p < c.problems().size(); p++) {
                Problem problem = withLimit(c.problems().get(p), cut);
                SearchResult[] results = new SearchResult[contenders.size()];
                for (int step = 0; step < contenders.size(); step++) {
                    int e = (step + round + p) % contenders.size();
                    if (!active[e]) {
                        continue;
                    }
                    Solver solver = contenders.get(e).solver();
                    long start = System.nanoTime();
                    results[e] = solver.search(problem);
                    long total = System.nanoTime() - start;
                    spent[e] += total;
                    Sample sample = solver instanceof ExternalSolver x
                            ? new Sample(total, x.buildNanos(), x.solveNanos(), results[e].complete())
                            : new Sample(total, 0, 0, results[e].complete());
                    samples.get(e).add(sample);
                    raw.printf(Locale.ROOT, "%d,%s,\"%s\",%s,%d,%d,%d,%d,%d,%d%n", cut.toMillis(), c.group(), c.name(),
                            contenders.get(e).name(), round, p, total / 1000, sample.build() / 1000,
                            sample.solve() / 1000, sample.complete() ? 1 : 0);
                }
                for (int e = 1; e < results.length; e++) {
                    if (results[0] != null && results[e] != null && results[0].complete() && results[e].complete()) {
                        compared++;
                        String difference = difference(problem, results[0], results[e]);
                        if (difference != null) {
                            differences.add(c.name() + ", problema " + p + ", " + contenders.get(e).name() + ": " + difference);
                        }
                    }
                }
            }
        }
        return samples;
    }

    /**
     * {@code null} si las dos respuestas valen lo mismo según el contrato: con criterios, mismos puntajes y mismos
     * grupos; con costo, mismos costos; sin ninguno, la misma cantidad.
     */
    static String difference(Problem problem, SearchResult a, SearchResult b) {
        if (a.results().size() != b.results().size()) {
            return "cantidad " + a.results().size() + " contra " + b.results().size();
        }
        boolean ranked = problem.ranking() != null
                && (problem.ranking().lead() != null || !problem.ranking().order().isEmpty());
        if (ranked) {
            if (!a.scores().equals(b.scores())) {
                return "puntajes " + a.scores() + " contra " + b.scores();
            }
            return a.results().equals(b.results()) ? null : "mismos puntajes, grupos distintos";
        }
        List<Long> costs = a.results().stream().map(sched.solver.Scored::cost).toList();
        List<Long> others = b.results().stream().map(sched.solver.Scored::cost).toList();
        return costs.equals(others) ? null : "costos " + costs + " contra " + others;
    }

    static Problem withLimit(Problem p, Duration limit) {
        return new Problem(p.courses(), p.candidates(), p.maxResults(), p.cost(), limit, p.idOrdered(), p.ranking(),
                p.maxDayMinutes());
    }

    /** Problemas pequeños y variados (otras semillas) para que la JVM compile todo antes de medir. */
    private void warmUp(List<Contender> contenders, int secondsPerContender) {
        List<List<Criterion>> orders = List.of(List.of(Criterion.SEATS), List.of(Criterion.DAYS),
                List.of(Criterion.DAYS, Criterion.GAPS, Criterion.AVOID), List.of(Criterion.CAMPUS_CHANGES));
        for (Contender contender : contenders) {
            long end = System.nanoTime() + secondsPerContender * 1_000_000_000L;
            for (int i = 0; System.nanoTime() < end; i++) {
                Problem problem = i % 6 == 5 ? Cases.enrollment(K)
                        : Cases.scaled(4 + i % 3, 6, 900 + i, K, orders.get(i % orders.size()));
                contender.solver().search(withLimit(problem, CUT));
            }
        }
    }

    private static List<Case> cases(boolean full, Path real, Path shifts) throws IOException {
        List<Case> cases = new ArrayList<>();
        cases.add(new Case("a", "a: matrícula 7x6 con costo (semilla 42)", List.of(Cases.enrollment(K))));
        cases.add(new Case("a", "a: sin solución 7x8", List.of(Cases.noSolution(K))));

        List<Criterion> seats = List.of(Criterion.SEATS);
        List<Criterion> days = List.of(Criterion.DAYS);
        int[][] sizes = full
                ? new int[][] {{4, 8}, {6, 8}, {8, 8}, {8, 16}, {10, 8}, {12, 8}, {12, 16}}
                : new int[][] {{6, 8}, {10, 8}, {12, 16}};
        List<List<Criterion>> orders = full
                ? List.of(seats, days, List.of(Criterion.DAYS, Criterion.GAPS, Criterion.AVOID),
                        List.of(Criterion.CAMPUS_CHANGES))
                : List.of(seats, days);
        for (List<Criterion> order : orders) {
            for (int[] size : sizes) {
                long seed = 1000 + 100L * size[0] + size[1];
                cases.add(new Case("b", "b: " + size[0] + "x" + size[1] + " " + names(order) + " (semilla " + seed + ")",
                        List.of(Cases.scaled(size[0], size[1], seed, K, order))));
            }
        }

        if (real != null) {
            realCases(cases, "c: ITM", new RealCases(real), full);
        }
        // La segunda oferta (con jornadas y sedes) solo entra en la corrida completa: la normal debe ser corta.
        if (shifts != null && full) {
            realCases(cases, "c: ITM jornada y sede", new RealCases(shifts), full);
        }
        return cases;
    }

    private record Variant(List<Criterion> criteria, int maxDayMinutes) {
    }

    private static void realCases(List<Case> cases, String prefix, RealCases real, boolean full) {
        List<Criterion> exigent = List.of(Criterion.DAYS, Criterion.GAPS, Criterion.AVOID);
        List<Variant> variants = full
                ? List.of(new Variant(List.of(), 0), new Variant(List.of(Criterion.DAYS), 0),
                        new Variant(List.of(Criterion.GAPS), 0), new Variant(exigent, 0), new Variant(List.of(), 240),
                        new Variant(exigent, 240), new Variant(List.of(Criterion.CAMPUS_CHANGES), 0))
                : List.of(new Variant(List.of(), 0), new Variant(List.of(Criterion.DAYS), 0), new Variant(exigent, 240));
        for (Variant v : variants) {
            String name = (v.criteria().isEmpty() ? "por defecto" : names(v.criteria()))
                    + (v.maxDayMinutes() > 0 ? ", tope " + v.maxDayMinutes() / 60 + " h" : "");
            List<RealCases.Sample> samples = real.requests(full ? 3000 : 400, v.criteria(), v.maxDayMinutes(), K);
            cases.add(new Case("c", prefix + " " + name + ", típicas",
                    RealCases.typical(samples, full ? 20 : 3, 7)));
            cases.add(new Case("c", prefix + " " + name + ", difíciles", RealCases.hardest(samples, full ? 10 : 1)));
        }
    }

    private static String names(List<Criterion> order) {
        return String.join("+", order.stream().map(Criterion::wireName).toList());
    }

    /** Compara configuraciones de los externos para no medir contra una mala: se elige la mejor antes de la corrida. */
    private void pilot() {
        List<Contender> variants = new ArrayList<>();
        variants.add(new Contender("cp-sat un nivel a la vez", new CpSatSolver(1)));
        variants.add(new Contender("cp-sat sin presolve, un nivel", new CpSatSolver(1, 1, false)));
        variants.add(new Contender("cp-sat bloques 2^20", new CpSatSolver(1, 1L << 20, true)));
        variants.add(new Contender("cp-sat bloques 2^50", new CpSatSolver(1, CpSatSolver.WEIGHT_LIMIT, true)));
        variants.add(new Contender("cp-sat bloques 2^50 sin presolve",
                new CpSatSolver(1, CpSatSolver.WEIGHT_LIMIT, false)));
        for (ChocoSolver.Strategy strategy : ChocoSolver.Strategy.values()) {
            variants.add(new Contender("choco " + strategy + " bloques",
                    new ChocoSolver(strategy, ChocoSolver.WEIGHT_LIMIT)));
        }
        variants.add(new Contender("choco GUIDED niveles", new ChocoSolver(ChocoSolver.Strategy.GUIDED, 1)));
        warmUp(variants, 2);
        raw.println("limite_ms,grupo,caso,buscador,ronda,problema,total_us,armado_us,resolucion_us,completa");
        line("| caso | configuración | mediana (ms) | máximo (ms) | cortes |");
        line("|---|---|---|---|---|");
        List<Case> cases = new ArrayList<>();
        cases.add(new Case("p", "matrícula 7x6 costo", List.of(Cases.enrollment(K))));
        for (List<Criterion> order : List.of(List.of(Criterion.SEATS), List.of(Criterion.DAYS),
                List.of(Criterion.DAYS, Criterion.GAPS, Criterion.AVOID), List.of(Criterion.CAMPUS_CHANGES))) {
            cases.add(new Case("p", "8x8 " + names(order), List.of(Cases.scaled(8, 8, 5, K, order))));
        }
        for (Case c : cases) {
            List<List<Sample>> samples = measure(c, variants, CUT, 1_000, 3, 9);
            for (int e = 0; e < variants.size(); e++) {
                List<Sample> s = samples.get(e);
                line(String.format(Locale.ROOT, "| %s | %s | %s | %s | %d |", c.name(), variants.get(e).name(),
                        ms(percentile(s.stream().mapToLong(Sample::total), 0.5)),
                        ms(percentile(s.stream().mapToLong(Sample::total), 1.0)),
                        s.stream().filter(x -> !x.complete()).count()));
            }
        }
        line("Diferencias: " + differences.size() + " de " + compared);
        differences.stream().distinct().limit(10).forEach(this::line);
    }

    private static long percentile(java.util.stream.LongStream values, double q) {
        long[] sorted = values.toArray();
        Arrays.sort(sorted);
        return sorted[Math.max((int) Math.ceil(q * sorted.length) - 1, 0)];
    }

    private static String ms(long nanos) {
        double ms = nanos / 1e6;
        return String.format(Locale.ROOT, ms < 1 ? "%.3f" : ms < 10 ? "%.2f" : "%.1f", ms);
    }

    private void line(String text) {
        summary.append(text).append('\n');
    }
}
