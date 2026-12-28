package sched.comparison;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;
import org.chocosolver.solver.constraints.Constraint;
import org.chocosolver.solver.search.strategy.Search;
import org.chocosolver.solver.variables.BoolVar;
import org.chocosolver.solver.variables.IntVar;

/** La librería de programación con restricciones Choco (Java). */
final class ChocoSolver extends ExternalSolver {

    /** Las variables de Choco son de 32 bits: se juntan niveles hasta 2^30. */
    static final long WEIGHT_LIMIT = 1L << 30;

    /** Cómo elige Choco qué probar. */
    enum Strategy {
        /** Curso por curso (menos grupos primero) y el grupo más prometedor primero, como haría una búsqueda a mano. */
        GUIDED,
        /** La misma, más "último conflicto" de Choco. */
        GUIDED_LAST_CONFLICT,
        /** La de fábrica de Choco. */
        DEFAULT
    }

    private final Strategy strategy;
    private final long weightLimit;

    ChocoSolver() {
        this(Strategy.GUIDED, WEIGHT_LIMIT);
    }

    ChocoSolver(Strategy strategy, long weightLimit) {
        this.strategy = strategy;
        this.weightLimit = weightLimit;
    }

    @Override
    Engine engine(Model model) {
        org.chocosolver.solver.Model choco = new org.chocosolver.solver.Model();
        int groups = model.sections.length;
        IntVar[] vars = new IntVar[model.vars.size()];
        for (int i = 0; i < vars.length; i++) {
            int max = Math.toIntExact(model.vars.get(i).max());
            vars[i] = i < groups || max == 1 ? choco.boolVar("v" + i) : choco.intVar("v" + i, 0, max, true);
        }
        for (int[] course : model.courseGroups) {
            choco.sum(bools(vars, course), "=", 1).post();
        }
        for (int[] clique : model.atMostOne) {
            choco.sum(bools(vars, clique), "<=", 1).post();
        }
        for (Model.Linear c : model.linear) {
            scalar(choco, vars, c.vars(), c.coefs(), "<=", c.rhs()).post();
        }
        List<IntVar> objectives = new ArrayList<>();
        for (Model.Level block : model.blocks(weightLimit)) {
            IntVar objective = choco.intVar("bloque" + objectives.size(), 0, Math.toIntExact(block.max()), true);
            int[] indexes = block.vars();
            IntVar[] terms = new IntVar[indexes.length + 1];
            int[] coefs = new int[indexes.length + 1];
            for (int i = 0; i < indexes.length; i++) {
                terms[i] = vars[indexes[i]];
                coefs[i] = Math.toIntExact(block.coefs()[i]);
            }
            terms[indexes.length] = objective;
            coefs[indexes.length] = -1;
            choco.scalar(terms, coefs, "=", Math.toIntExact(-block.constant())).post();
            objectives.add(objective);
        }
        org.chocosolver.solver.Solver solver = choco.getSolver();
        configure(model, vars, objectives);
        return new Engine() {
            private int floor;

            @Override
            public Answer next(long remainingNanos) {
                long deadline = System.nanoTime() + Math.min(remainingNanos, Long.MAX_VALUE / 2);
                List<Constraint> temporary = new ArrayList<>();
                int[] chosen = null;
                int first = floor;
                boolean proven = true;
                if (floor > 0) {
                    temporary.add(choco.arithm(objectives.get(0), ">=", floor));
                    temporary.getLast().post();
                }
                for (int b = 0; b < Math.max(objectives.size(), 1); b++) {
                    solver.reset();
                    solver.limitTime(Math.max((deadline - System.nanoTime()) / 1_000_000, 1));
                    boolean found = false;
                    int value = 0;
                    if (!objectives.isEmpty()) {
                        choco.clearObjective();
                        choco.setObjective(org.chocosolver.solver.Model.MINIMIZE, objectives.get(b));
                    }
                    // Con objetivo, cada solución es mejor que la anterior; la última, sin corte, es la óptima.
                    while (solver.solve()) {
                        found = true;
                        chosen = chosen(vars, model);
                        if (objectives.isEmpty()) {
                            break;
                        }
                        value = objectives.get(b).getValue();
                    }
                    if (solver.isStopCriterionMet() && !(objectives.isEmpty() && found)) {
                        proven = false;
                        break;
                    }
                    if (!found) {
                        chosen = null;
                        break;
                    }
                    if (b == 0) {
                        first = value;
                    }
                    if (b < objectives.size() - 1) {
                        solver.reset();
                        temporary.add(choco.arithm(objectives.get(b), "<=", value));
                        temporary.getLast().post();
                    }
                }
                solver.reset();
                temporary.forEach(choco::unpost);
                if (proven && chosen != null) {
                    floor = first;
                    BoolVar[] used = bools(vars, chosen);
                    choco.sum(used, "<=", used.length - 1).post();
                }
                return new Answer(chosen, proven);
            }
        };
    }

    private void configure(Model model, IntVar[] vars, List<IntVar> objectives) {
        if (strategy == Strategy.DEFAULT) {
            return;
        }
        int groups = model.sections.length;
        BoolVar[] decisions = IntStream.range(0, model.courseGroups.length).boxed()
                .sorted(Comparator.comparingInt(c -> model.courseGroups[c].length))
                .flatMapToInt(c -> IntStream.of(model.courseGroups[c]))
                .mapToObj(g -> (BoolVar) vars[g])
                .toArray(BoolVar[]::new);
        List<IntVar> low = new ArrayList<>();
        List<IntVar> high = new ArrayList<>();
        for (int i = groups; i < vars.length; i++) {
            (model.vars.get(i).preferHigh() ? high : low).add(vars[i]);
        }
        // Las auxiliares quedan casi fijadas al elegir los grupos: cada una se prueba por su lado bueno.
        low.addAll(objectives);
        var courses = Search.inputOrderUBSearch(decisions);
        List<org.chocosolver.solver.search.strategy.strategy.AbstractStrategy<?>> search = new ArrayList<>();
        search.add(strategy == Strategy.GUIDED_LAST_CONFLICT ? Search.lastConflict(courses) : courses);
        if (!high.isEmpty()) {
            search.add(Search.inputOrderUBSearch(high.toArray(IntVar[]::new)));
        }
        if (!low.isEmpty()) {
            search.add(Search.inputOrderLBSearch(low.toArray(IntVar[]::new)));
        }
        vars[0].getModel().getSolver()
                .setSearch(search.toArray(org.chocosolver.solver.search.strategy.strategy.AbstractStrategy[]::new));
    }

    private static int[] chosen(IntVar[] vars, Model model) {
        int[] chosen = new int[model.courseGroups.length];
        for (int c = 0; c < chosen.length; c++) {
            for (int g : model.courseGroups[c]) {
                if (vars[g].getValue() == 1) {
                    chosen[c] = g;
                }
            }
        }
        return chosen;
    }

    private static BoolVar[] bools(IntVar[] vars, int[] indexes) {
        BoolVar[] bools = new BoolVar[indexes.length];
        for (int i = 0; i < indexes.length; i++) {
            bools[i] = (BoolVar) vars[indexes[i]];
        }
        return bools;
    }

    private static Constraint scalar(
            org.chocosolver.solver.Model choco, IntVar[] vars, int[] indexes, long[] coefs, String op, long rhs) {
        IntVar[] terms = new IntVar[indexes.length];
        int[] weights = new int[indexes.length];
        for (int i = 0; i < indexes.length; i++) {
            terms[i] = vars[indexes[i]];
            weights[i] = Math.toIntExact(coefs[i]);
        }
        return choco.scalar(terms, weights, op, Math.toIntExact(rhs));
    }
}
