package sched.comparison;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import sched.domain.CourseId;
import sched.domain.Criterion;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.domain.TimeSlot;
import sched.domain.Weekday;
import sched.solver.BacktrackingSolver;
import sched.solver.ForwardCheckingSolver;
import sched.solver.Problem;
import sched.solver.Ranking;
import sched.solver.Scored;
import sched.solver.SearchResult;
import sched.solver.SectionCost;
import sched.solver.Solver;

/**
 * El motor, CP-SAT, Choco y la enumeración exhaustiva deben valer lo mismo en problemas aleatorios de semilla fija, y
 * cada horario devuelto se valida por separado ({@link Evaluator}).
 */
class CorrectnessTest {

    /** Qué pide el problema: cómo se ordena. */
    enum Order {
        NOTHING, COST, DAYS, GAPS, AVOID, SEATS, CAMPUS_CHANGES, PAIR, ALL, LEAD
    }

    private static final int SMALL = 120;
    private static final int MEDIUM = 15;
    private static final int TIGHT = 40;

    private final Solver engine = new ForwardCheckingSolver();
    private final Solver exhaustive = new BacktrackingSolver();
    private final List<Solver> externals = List.of(
            new CpSatSolver(1), new ChocoSolver(),
            // Con varios hilos (como la fila extra de la medición) y con la otra técnica, un nivel a la vez: lo mismo.
            new CpSatSolver(8), new ChocoSolver(ChocoSolver.Strategy.GUIDED, 1), new CpSatSolver(1, 1, true));

    @ParameterizedTest
    @EnumSource(Order.class)
    void smallProblems(Order order) {
        int withResults = 0;
        int without = 0;
        for (int seed = 0; seed < SMALL; seed++) {
            Problem problem = problem(new Random(seed * 31L + order.ordinal()), order, 1, 5, 1, 6);
            if (check(problem, "semilla " + seed, externals.subList(0, seed % 4 == 0 ? externals.size() : 2))) {
                withResults++;
            } else {
                without++;
            }
        }
        // La prueba no vale si el generador dejara de producir de los dos tipos.
        assertTrue(withResults > SMALL / 2 && without > 0, withResults + " con solución, " + without + " sin");
    }

    /** Muchos cursos y pocos grupos: la mayoría no tiene solución, y todos deben decirlo. */
    @ParameterizedTest
    @EnumSource(Order.class)
    void tightProblems(Order order) {
        int without = 0;
        for (int seed = 0; seed < TIGHT; seed++) {
            Problem problem = problem(new Random(20_000 + seed * 31L + order.ordinal()), order, 5, 7, 1, 3);
            without += check(problem, "semilla apretada " + seed, externals.subList(0, 2)) ? 0 : 1;
        }
        assertTrue(without > TIGHT / 3, without + " sin solución de " + TIGHT);
    }

    @ParameterizedTest
    @EnumSource(Order.class)
    void mediumProblems(Order order) {
        for (int seed = 0; seed < MEDIUM; seed++) {
            Problem problem = problem(new Random(10_000 + seed * 31L + order.ordinal()), order, 5, 7, 4, 8);
            check(problem, "semilla mediana " + seed, externals.subList(0, 2));
        }
    }

    /**
     * Reproduce el fallo hallado en CP-SAT 9.15.6755: con un solo objetivo ponderado (pesos hasta 2^50) y el presolve
     * de fábrica responde {@code OPTIMAL} con una combinación que no es la mejor. No es un fallo del motor; queda
     * desactivada porque comprueba una librería ajena. Para verlo, quitar {@code @Disabled}: falla.
     */
    @Test
    @Disabled("fallo de una librería externa; ver bench/results/comparacion-con-otros-buscadores.md")
    void cpSatWithPresolveAndLargeWeights() {
        Problem problem = problem(new Random(42 * 31L + Order.ALL.ordinal()), Order.ALL, 1, 5, 1, 6);
        check(problem, "semilla 42", List.of(new CpSatSolver(1, CpSatSolver.WEIGHT_LIMIT, true)));
    }

    private boolean check(Problem problem, String label, List<Solver> others) {
        SearchResult expected = engine.search(problem);
        assertTrue(expected.complete());
        expected.results().forEach(r -> Evaluator.validate(problem, r.schedule().sections()));
        List<Solver> all = new ArrayList<>(others);
        all.add(exhaustive);
        for (Solver solver : all) {
            SearchResult found = solver.search(problem);
            String context = label + " " + solver.getClass().getSimpleName();
            assertTrue(found.complete(), context);
            for (Scored result : found.results()) {
                Evaluator.validate(problem, result.schedule().sections());
            }
            assertNull(Measure.difference(problem, expected, found), context);
            assertEquals(expected.results().size(), found.results().size(), context);
        }
        if (problem.ranking() != null) {
            // El puntaje que informa el motor también se recalcula aparte.
            for (int i = 0; i < expected.results().size(); i++) {
                assertEquals(Evaluator.scores(problem.ranking(), expected.results().get(i).schedule().sections()),
                        expected.scores().get(i), label);
            }
        }
        return !expected.results().isEmpty();
    }

    /** Horarios irregulares, ids desordenados, sedes, cupos repetidos (muchos empates) y a veces tope diario. */
    private static Problem problem(Random random, Order order, int minCourses, int maxCourses, int minGroups,
            int maxGroups) {
        int courses = minCourses + random.nextInt(maxCourses - minCourses + 1);
        List<CourseId> ids = new ArrayList<>();
        List<Section> candidates = new ArrayList<>();
        Map<SectionId, Integer> seats = new HashMap<>();
        Map<SectionId, Long> penalty = new HashMap<>();
        Map<SectionId, Long> lead = new HashMap<>();
        String[] campuses = {"", "Norte", "Sur"};
        int days = 2 + random.nextInt(5);
        for (int c = 0; c < courses; c++) {
            CourseId course = new CourseId("C" + c);
            ids.add(course);
            int groups = minGroups + random.nextInt(maxGroups - minGroups + 1);
            List<Integer> numbers = new ArrayList<>();
            for (int g = 0; g < groups; g++) {
                numbers.add(g);
            }
            Collections.shuffle(numbers, random);
            for (int number : numbers) {
                List<TimeSlot> slots = new ArrayList<>();
                int meetings = 1 + random.nextInt(2);
                for (int m = 0; m < meetings; m++) {
                    int start = 360 + random.nextInt(20) * 30;
                    TimeSlot slot = TimeSlot.of(Weekday.values()[random.nextInt(days)], start,
                            start + 60 + random.nextInt(3) * 30).orElseThrow();
                    if (slots.stream().noneMatch(slot::overlaps)) {
                        slots.add(slot);
                    }
                }
                SectionId id = new SectionId("C" + c + "-" + number);
                seats.put(id, random.nextInt(6) * 7);
                penalty.put(id, (long) random.nextInt(4) * 10);
                lead.put(id, (long) random.nextInt(2));
                candidates.add(new Section(id, course, slots, 40, "", campuses[random.nextInt(campuses.length)]));
            }
        }
        int dailyLimit = random.nextInt(3) == 0 ? 120 + random.nextInt(7) * 30 : 0;
        SectionCost avoid = s -> penalty.get(s.id());
        if (order == Order.NOTHING || order == Order.COST) {
            return new Problem(ids, candidates, 5, order == Order.COST ? avoid : SectionCost.ZERO, null, false, null,
                    dailyLimit);
        }
        List<Criterion> criteria = new ArrayList<>(List.of(Criterion.values()));
        Collections.shuffle(criteria, random);
        criteria = switch (order) {
            case PAIR, LEAD -> List.copyOf(criteria.subList(0, 2));
            case ALL -> criteria;
            default -> List.of(Criterion.valueOf(order.name()));
        };
        Ranking ranking = new Ranking(order == Order.LEAD ? s -> lead.get(s.id()) : null, criteria, avoid,
                s -> seats.get(s.id()));
        return new Problem(ids, candidates, 5, SectionCost.ZERO, null, false, ranking, dailyLimit);
    }
}
