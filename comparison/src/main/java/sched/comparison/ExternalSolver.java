package sched.comparison;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import sched.domain.Schedule;
import sched.domain.Section;
import sched.solver.Problem;
import sched.solver.Scored;
import sched.solver.SearchResult;
import sched.solver.Solver;

/**
 * Lo común a los adaptadores de buscadores externos: arman el {@link Model} y el modelo propio de la librería, piden la
 * mejor combinación {@code maxResults} veces (cada vez prohibiendo las anteriores) y devuelven el mismo
 * {@link SearchResult} que el motor. El tiempo máximo del problema cuenta desde que empieza, armado incluido.
 *
 * <p>No es seguro para varios hilos: guarda los tiempos de la última búsqueda.
 */
abstract class ExternalSolver implements Solver {

    /** Lo que devolvió una resolución: los grupos elegidos (o {@code null}) y si quedó probado. */
    record Answer(int[] chosen, boolean proven) {
    }

    /** El modelo ya traducido a la librería externa. */
    interface Engine extends AutoCloseable {
        /** La mejor combinación que no se haya devuelto antes; {@code chosen == null} si no hay (o no se halló). */
        Answer next(long remainingNanos);

        @Override
        default void close() {
        }
    }

    private long buildNanos;
    private long solveNanos;

    abstract Engine engine(Model model);

    /** Nanosegundos que la última búsqueda gastó armando el modelo. */
    final long buildNanos() {
        return buildNanos;
    }

    /** Nanosegundos que la última búsqueda gastó resolviendo. */
    final long solveNanos() {
        return solveNanos;
    }

    @Override
    public final SearchResult search(Problem problem) {
        long started = System.nanoTime();
        long limit = problem.timeLimit() == null ? Long.MAX_VALUE : problem.timeLimit().toNanos();
        buildNanos = 0;
        solveNanos = 0;
        if (problem.maxResults() <= 0) {
            return new SearchResult(List.of(), true);
        }
        Model model = new Model(problem);
        if (model.impossible) {
            buildNanos = System.nanoTime() - started;
            return new SearchResult(List.of(), true);
        }
        List<List<Section>> found = new ArrayList<>();
        boolean complete = true;
        try (Engine engine = engine(model)) {
            buildNanos = System.nanoTime() - started;
            while (found.size() < problem.maxResults()) {
                long remaining = limit - (System.nanoTime() - started);
                if (remaining <= 0) {
                    complete = false;
                    break;
                }
                Answer answer = engine.next(remaining);
                if (answer.chosen() != null) {
                    found.add(Arrays.stream(answer.chosen()).mapToObj(g -> model.sections[g]).toList());
                }
                if (!answer.proven()) {
                    complete = false;
                    break;
                }
                if (answer.chosen() == null) {
                    break;
                }
            }
        }
        solveNanos = System.nanoTime() - started - buildNanos;
        return result(problem, model.ranked(), found, complete);
    }

    private static SearchResult result(Problem problem, boolean ranked, List<List<Section>> found, boolean complete) {
        if (!ranked) {
            // Como el motor: por costo y luego por ids.
            found.sort(Comparator.<List<Section>>comparingLong(s -> Evaluator.cost(problem, s))
                    .thenComparing(ExternalSolver::compareIds));
            return new SearchResult(
                    found.stream().map(s -> new Scored(new Schedule(s), Evaluator.cost(problem, s))).toList(), complete);
        }
        List<Scored> results = found.stream()
                .map(s -> new Scored(new Schedule(s), s.stream().mapToLong(problem.ranking().avoid()::of).sum()))
                .toList();
        return new SearchResult(results, complete, -1,
                found.stream().map(s -> Evaluator.scores(problem.ranking(), s)).toList());
    }

    private static int compareIds(List<Section> a, List<Section> b) {
        for (int i = 0; i < a.size(); i++) {
            int c = a.get(i).id().compareTo(b.get(i).id());
            if (c != 0) {
                return c;
            }
        }
        return 0;
    }
}
