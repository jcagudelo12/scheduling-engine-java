package sched.comparison;

import com.google.ortools.Loader;
import com.google.ortools.sat.BoolVar;
import com.google.ortools.sat.CpModel;
import com.google.ortools.sat.CpSolver;
import com.google.ortools.sat.CpSolverStatus;
import com.google.ortools.sat.IntVar;
import com.google.ortools.sat.LinearExpr;
import com.google.ortools.sat.LinearExprBuilder;
import com.google.ortools.sat.Literal;
import java.util.ArrayList;
import java.util.List;

/** El motor de restricciones CP-SAT de Google OR-Tools (C++, llamado por JNI). */
final class CpSatSolver extends ExternalSolver {

    /** Hasta dónde se podrían juntar niveles sin desbordar: muy por debajo del límite de 64 bits de CP-SAT. */
    static final long WEIGHT_LIMIT = 1L << 50;

    static {
        Loader.loadNativeLibraries();
    }

    private final int workers;
    private final long weightLimit;
    private final boolean presolve;

    /**
     * La configuración con la que se mide, la más rápida de las probadas ({@code Measure --piloto}): un solo objetivo
     * ponderado y sin presolve.
     */
    CpSatSolver(int workers) {
        this(workers, WEIGHT_LIMIT, false);
    }

    /**
     * @param workers hilos de búsqueda
     * @param weightLimit ver {@link Model#blocks}; 1 = un nivel a la vez
     * @param presolve el parámetro {@code cp_model_presolve} (de fábrica, {@code true}). Con pesos muy grandes (un solo
     *     objetivo ponderado) y presolve, CP-SAT 9.15.6755 dio por óptima una combinación que no lo era: por eso se
     *     apaga (además es más rápido en estos problemas)
     */
    CpSatSolver(int workers, long weightLimit, boolean presolve) {
        this.workers = workers;
        this.weightLimit = weightLimit;
        this.presolve = presolve;
    }

    @Override
    Engine engine(Model model) {
        CpModel cp = new CpModel();
        int groups = model.sections.length;
        IntVar[] vars = new IntVar[model.vars.size()];
        for (int i = 0; i < vars.length; i++) {
            long max = model.vars.get(i).max();
            vars[i] = i < groups || max == 1 ? cp.newBoolVar("v" + i) : cp.newIntVar(0, max, "v" + i);
        }
        for (int[] course : model.courseGroups) {
            cp.addExactlyOne(literals(vars, course));
        }
        for (int[] clique : model.atMostOne) {
            cp.addAtMostOne(literals(vars, clique));
        }
        for (Model.Linear c : model.linear) {
            cp.addLessOrEqual(expression(vars, c.vars(), c.coefs(), 0), c.rhs());
        }
        List<Model.Level> blocks = model.blocks(weightLimit);
        List<LinearExpr> objectives = blocks.stream()
                .map(b -> expression(vars, b.vars(), b.coefs(), b.constant()))
                .toList();
        return new Engine() {
            /** La siguiente nunca es mejor que la anterior en el primer bloque: cota gratis para la prueba. */
            private long floor;

            @Override
            public Answer next(long remainingNanos) {
                long deadline = System.nanoTime() + Math.min(remainingNanos, Long.MAX_VALUE / 2);
                // Las cotas de los niveles ya resueltos valen solo para esta combinación: van en una copia.
                CpModel step = blocks.size() > 1 ? cp.getClone() : cp;
                int[] chosen = null;
                long first = floor;
                for (int b = 0; b < Math.max(blocks.size(), 1); b++) {
                    CpSolver solver = new CpSolver();
                    solver.getParameters()
                            .setNumWorkers(workers)
                            .setCpModelPresolve(presolve)
                            .setMaxTimeInSeconds(Math.max(deadline - System.nanoTime(), 0) / 1e9);
                    if (!blocks.isEmpty()) {
                        step.minimize(objectives.get(b));
                    }
                    CpSolverStatus status = solver.solve(step);
                    if (status == CpSolverStatus.INFEASIBLE) {
                        return new Answer(null, true);
                    }
                    if (status != CpSolverStatus.OPTIMAL && status != CpSolverStatus.FEASIBLE) {
                        if (status == CpSolverStatus.MODEL_INVALID) {
                            throw new IllegalStateException("modelo inválido: " + step.validate());
                        }
                        return new Answer(chosen, false);
                    }
                    chosen = chosen(solver, vars, model);
                    // Sin objetivo, cualquier solución sirve; con objetivo, FEASIBLE es "no alcanzó a probarlo".
                    if (status == CpSolverStatus.FEASIBLE && !blocks.isEmpty()) {
                        return new Answer(chosen, false);
                    }
                    if (!blocks.isEmpty()) {
                        long value = Math.round(solver.objectiveValue());
                        if (b == 0) {
                            first = value;
                        }
                        if (b < blocks.size() - 1) {
                            step.addLessOrEqual(objectives.get(b), value);
                        }
                    }
                }
                if (first > floor) {
                    floor = first;
                    cp.addGreaterOrEqual(objectives.get(0), floor);
                }
                // Prohíbe la combinación recién hallada.
                LinearExprBuilder cut = LinearExpr.newBuilder();
                for (int g : chosen) {
                    cut.add((BoolVar) vars[g]);
                }
                cp.addLessOrEqual(cut, chosen.length - 1L);
                return new Answer(chosen, true);
            }
        };
    }

    private static int[] chosen(CpSolver solver, IntVar[] vars, Model model) {
        int[] chosen = new int[model.courseGroups.length];
        for (int c = 0; c < chosen.length; c++) {
            for (int g : model.courseGroups[c]) {
                if (solver.value(vars[g]) == 1) {
                    chosen[c] = g;
                }
            }
        }
        return chosen;
    }

    private static Literal[] literals(IntVar[] vars, int[] indexes) {
        List<Literal> literals = new ArrayList<>(indexes.length);
        for (int i : indexes) {
            literals.add((BoolVar) vars[i]);
        }
        return literals.toArray(Literal[]::new);
    }

    private static LinearExpr expression(IntVar[] vars, int[] indexes, long[] coefs, long constant) {
        LinearExprBuilder expression = LinearExpr.newBuilder();
        for (int i = 0; i < indexes.length; i++) {
            expression.addTerm(vars[indexes[i]], coefs[i]);
        }
        return expression.add(constant).build();
    }
}
