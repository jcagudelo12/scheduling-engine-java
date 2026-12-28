package sched.comparison;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import sched.domain.CourseId;
import sched.domain.Criterion;
import sched.domain.Section;
import sched.domain.WeekSpans;
import sched.solver.Problem;
import sched.solver.Ranking;
import sched.solver.SectionCost;

/**
 * El problema escrito como programa entero, sin nada propio de un buscador: CP-SAT y Choco traducen exactamente las
 * mismas variables y restricciones.
 *
 * <ul>
 *   <li>Una variable 0/1 por grupo ({@code 0..sections().length-1}); exactamente un grupo por curso.
 *   <li>Cruces: por cada instante en que empieza una clase, "a lo sumo uno" entre todos los grupos con clase en ese
 *       instante (cliques máximas del grafo de intervalos). Cubre todos los pares que se cruzan y propaga mucho más que
 *       una restricción por par.
 *   <li>Tope diario: suma de minutos por día {@code <=} tope.
 *   <li>Cada criterio es un <em>nivel</em>: una expresión lineal no negativa que se minimiza. El orden de los niveles es
 *       el orden lexicográfico; al final, con criterios, un nivel por curso con la posición del id del grupo (el
 *       desempate exacto del motor).
 * </ul>
 */
final class Model {

    private static final int DAYS = 7;
    private static final int MINUTES_PER_DAY = 24 * 60;

    /** Variable entera en {@code [0, max]}. {@code preferHigh} orienta la búsqueda de Choco: probar antes el valor alto. */
    record Var(long max, boolean preferHigh) {
    }

    /** {@code sum(coefs[i] * vars[i]) <= rhs}. */
    record Linear(int[] vars, long[] coefs, long rhs) {
    }

    /** Valor {@code constant + sum(coefs[i] * vars[i])}, siempre entre 0 y {@code max}. */
    record Level(String name, int[] vars, long[] coefs, long constant, long max) {
    }

    private final Problem problem;
    final Section[] sections;
    /** Grupos de cada curso, ordenados del más prometedor al menos (según los criterios y luego el id). */
    final int[][] courseGroups;
    final List<Var> vars = new ArrayList<>();
    final List<int[]> atMostOne = new ArrayList<>();
    final List<Linear> linear = new ArrayList<>();
    final List<Level> levels = new ArrayList<>();
    /** Algún curso no tiene grupos: no hay ninguna combinación. */
    final boolean impossible;

    /** Acumula los términos de una expresión lineal. */
    private static final class Terms {
        private final Map<Integer, Long> map = new LinkedHashMap<>();

        Terms add(int var, long coef) {
            map.merge(var, coef, Long::sum);
            return this;
        }

        int[] vars() {
            return map.keySet().stream().mapToInt(Integer::intValue).toArray();
        }

        long[] coefs() {
            return map.values().stream().mapToLong(Long::longValue).toArray();
        }
    }

    Model(Problem problem) {
        this.problem = problem;
        Map<CourseId, Integer> index = new HashMap<>();
        for (CourseId course : problem.courses()) {
            index.put(course, index.size());
        }
        sections = problem.candidates().stream().filter(s -> index.containsKey(s.course())).toArray(Section[]::new);
        List<List<Integer>> byCourse = new ArrayList<>();
        problem.courses().forEach(c -> byCourse.add(new ArrayList<>()));
        for (int g = 0; g < sections.length; g++) {
            byCourse.get(index.get(sections[g].course())).add(g);
            vars.add(new Var(1, true));
        }
        courseGroups = byCourse.stream().map(l -> l.stream().mapToInt(Integer::intValue).toArray()).toArray(int[][]::new);
        impossible = byCourse.stream().anyMatch(List::isEmpty);
        if (impossible) {
            return;
        }
        cliques();
        dailyLimit();
        Ranking ranking = problem.ranking();
        boolean ranked = ranking != null && (ranking.lead() != null || !ranking.order().isEmpty());
        if (ranked) {
            criteria(ranking);
            idTieBreak();
        } else if (problem.cost() != SectionCost.ZERO) {
            additive("cost", problem.cost());
        }
        sortByPromise(ranked ? ranking : null);
    }

    boolean ranked() {
        Ranking ranking = problem.ranking();
        return ranking != null && (ranking.lead() != null || !ranking.order().isEmpty());
    }

    private int newVar(long max, boolean preferHigh) {
        vars.add(new Var(max, preferHigh));
        return vars.size() - 1;
    }

    private void atMost(Terms terms, long rhs) {
        linear.add(new Linear(terms.vars(), terms.coefs(), rhs));
    }

    private void cliques() {
        Map<Integer, BitSet> atStart = new java.util.TreeMap<>();
        for (Section s : sections) {
            WeekSpans w = s.weekSpans();
            for (int i = 0; i < w.count(); i++) {
                atStart.put(w.start(i), new BitSet());
            }
        }
        for (int g = 0; g < sections.length; g++) {
            WeekSpans w = sections[g].weekSpans();
            for (int i = 0; i < w.count(); i++) {
                for (Map.Entry<Integer, BitSet> e : atStart.entrySet()) {
                    if (e.getKey() >= w.start(i) && e.getKey() < w.end(i)) {
                        e.getValue().set(g);
                    }
                }
            }
        }
        List<BitSet> kept = new ArrayList<>();
        // De mayor a menor: así cada clique contenida en otra ya guardada se descarta.
        for (BitSet clique : atStart.values().stream()
                .sorted(Comparator.comparingInt(BitSet::cardinality).reversed()).toList()) {
            boolean contained = kept.stream().anyMatch(other -> {
                BitSet rest = (BitSet) clique.clone();
                rest.andNot(other);
                return rest.isEmpty();
            });
            if (!contained && clique.cardinality() > 1) {
                kept.add(clique);
                atMostOne.add(clique.stream().toArray());
            }
        }
    }

    /** Minutos de clase de cada grupo en el día {@code d}. */
    private long minutes(int g, int d) {
        WeekSpans w = sections[g].weekSpans();
        long sum = 0;
        for (int i = 0; i < w.count(); i++) {
            if (w.start(i) / MINUTES_PER_DAY == d) {
                sum += w.end(i) - w.start(i);
            }
        }
        return sum;
    }

    private void dailyLimit() {
        if (problem.maxDayMinutes() == 0) {
            return;
        }
        for (int d = 0; d < DAYS; d++) {
            Terms day = new Terms();
            for (int g = 0; g < sections.length; g++) {
                if (minutes(g, d) > 0) {
                    day.add(g, minutes(g, d));
                }
            }
            if (day.vars().length > 0) {
                atMost(day, problem.maxDayMinutes());
            }
        }
    }

    private void criteria(Ranking ranking) {
        if (ranking.lead() != null) {
            additive("lead", ranking.lead());
        }
        for (Criterion criterion : ranking.order()) {
            switch (criterion) {
                case DAYS -> days();
                case GAPS -> gaps();
                case AVOID -> additive("avoid", ranking.avoid());
                case SEATS -> seats(ranking);
                case CAMPUS_CHANGES -> campusChanges();
            }
        }
    }

    /** Costo que se suma por grupo. Se resta el mínimo de cada curso (siempre se paga) para acortar el rango. */
    private void additive(String name, SectionCost cost) {
        Terms terms = new Terms();
        long constant = 0;
        long max = 0;
        for (int[] groups : courseGroups) {
            long low = Long.MAX_VALUE;
            long high = 0;
            for (int g : groups) {
                low = Math.min(low, cost.of(sections[g]));
                high = Math.max(high, cost.of(sections[g]));
            }
            for (int g : groups) {
                terms.add(g, cost.of(sections[g]) - low);
            }
            max += high - low;
        }
        levels.add(new Level(name, terms.vars(), terms.coefs(), constant, max));
    }

    /** {@code y[d] = 1} si hay clase el día {@code d}; por curso, la suma de sus grupos de ese día {@code <= y[d]}. */
    private void days() {
        Terms total = new Terms();
        int count = 0;
        for (int d = 0; d < DAYS; d++) {
            int used = -1;
            for (int[] groups : courseGroups) {
                Terms link = new Terms();
                for (int g : groups) {
                    if (minutes(g, d) > 0) {
                        link.add(g, 1);
                    }
                }
                if (link.vars().length > 0) {
                    if (used < 0) {
                        used = newVar(1, false);
                        total.add(used, 1);
                        count++;
                    }
                    atMost(link.add(used, -1), 0);
                }
            }
        }
        levels.add(new Level("days", total.vars(), total.coefs(), 0, count));
    }

    /**
     * Huecos de un día = fin de la última clase - inicio de la primera - minutos de clase (las clases no se cruzan).
     * Por curso, {@code first} no pasa del inicio del grupo elegido y {@code last} no queda antes de su fin.
     */
    private void gaps() {
        Terms total = new Terms();
        long max = 0;
        for (int d = 0; d < DAYS; d++) {
            long[] start = new long[sections.length];
            long[] end = new long[sections.length];
            boolean any = false;
            for (int g = 0; g < sections.length; g++) {
                start[g] = Long.MAX_VALUE;
                WeekSpans w = sections[g].weekSpans();
                for (int i = 0; i < w.count(); i++) {
                    if (w.start(i) / MINUTES_PER_DAY == d) {
                        start[g] = Math.min(start[g], w.start(i) - (long) d * MINUTES_PER_DAY);
                        end[g] = Math.max(end[g], w.end(i) - (long) d * MINUTES_PER_DAY);
                        any = true;
                    }
                }
            }
            if (!any) {
                continue;
            }
            int first = newVar(MINUTES_PER_DAY, true);
            int last = newVar(MINUTES_PER_DAY, false);
            int gap = newVar(MINUTES_PER_DAY, false);
            for (int[] groups : courseGroups) {
                Terms early = new Terms();
                Terms late = new Terms();
                for (int g : groups) {
                    if (start[g] != Long.MAX_VALUE) {
                        early.add(g, MINUTES_PER_DAY - start[g]);
                        late.add(g, end[g]);
                    }
                }
                if (early.vars().length > 0) {
                    atMost(early.add(first, 1), MINUTES_PER_DAY);
                    atMost(late.add(last, -1), 0);
                }
            }
            Terms span = new Terms().add(last, 1).add(first, -1).add(gap, -1);
            for (int g = 0; g < sections.length; g++) {
                if (minutes(g, d) > 0) {
                    span.add(g, -minutes(g, d));
                }
            }
            atMost(span, 0);
            total.add(gap, 1);
            max += MINUTES_PER_DAY;
        }
        levels.add(new Level("gaps", total.vars(), total.coefs(), 0, max));
    }

    /** {@code m} = menor cupo elegido; el nivel es {@code mayor cupo - m} (más cupo es mejor). */
    private void seats(Ranking ranking) {
        long high = 0;
        for (Section s : sections) {
            high = Math.max(high, ranking.seats().applyAsInt(s));
        }
        int min = newVar(high, true);
        for (int[] groups : courseGroups) {
            Terms terms = new Terms().add(min, 1);
            for (int g : groups) {
                terms.add(g, -ranking.seats().applyAsInt(sections[g]));
            }
            atMost(terms, 0);
        }
        levels.add(new Level("seats", new int[] {min}, new long[] {-1}, high, high));
    }

    private record Block(int start, int end, String campus) {
    }

    /**
     * Cambios de sede. Las clases iguales (mismo horario y sede) se juntan en un bloque: como se cruzan entre sí, la
     * suma de sus grupos es 0 o 1. Para cada par de bloques de distinta sede, {@code z = 1} si ambos están y no hay
     * ninguno entre los dos: {@code a + b - (lo del medio) - z <= 1}.
     */
    private void campusChanges() {
        Terms total = new Terms();
        int count = 0;
        for (int d = 0; d < DAYS; d++) {
            Map<Block, List<Integer>> blocks = new LinkedHashMap<>();
            for (int g = 0; g < sections.length; g++) {
                WeekSpans w = sections[g].weekSpans();
                for (int i = 0; i < w.count(); i++) {
                    if (w.start(i) / MINUTES_PER_DAY == d) {
                        blocks.computeIfAbsent(new Block(w.start(i), w.end(i), sections[g].campus()),
                                key -> new ArrayList<>()).add(g);
                    }
                }
            }
            for (Map.Entry<Block, List<Integer>> a : blocks.entrySet()) {
                for (Map.Entry<Block, List<Integer>> b : blocks.entrySet()) {
                    if (a.getKey().end() > b.getKey().start() || a.getKey().campus().equals(b.getKey().campus())) {
                        continue;
                    }
                    Terms terms = new Terms();
                    a.getValue().forEach(g -> terms.add(g, 1));
                    b.getValue().forEach(g -> terms.add(g, 1));
                    for (Map.Entry<Block, List<Integer>> between : blocks.entrySet()) {
                        if (between.getKey().start() >= a.getKey().end() && between.getKey().end() <= b.getKey().start()) {
                            between.getValue().forEach(g -> terms.add(g, -1));
                        }
                    }
                    int z = newVar(1, false);
                    atMost(terms.add(z, -1), 1);
                    total.add(z, 1);
                    count++;
                }
            }
        }
        levels.add(new Level("campus_changes", total.vars(), total.coefs(), 0, count));
    }

    /** El desempate del motor: por el id del grupo, curso por curso en el orden de la solicitud. */
    private void idTieBreak() {
        for (int[] groups : courseGroups) {
            int[] byId = java.util.Arrays.stream(groups).boxed()
                    .sorted(Comparator.comparing((Integer g) -> sections[g].id()))
                    .mapToInt(Integer::intValue).toArray();
            long[] rank = new long[byId.length];
            for (int i = 0; i < rank.length; i++) {
                rank[i] = i;
            }
            levels.add(new Level("id", byId, rank, 0, byId.length - 1L));
        }
    }

    /** Ordena los grupos de cada curso como los probaría una búsqueda sensata: primero el que mejor pinta solo. */
    private void sortByPromise(Ranking ranking) {
        Comparator<Integer> order = Comparator.comparingInt(g -> 0);
        if (ranking != null) {
            if (ranking.lead() != null) {
                order = order.thenComparingLong(g -> ranking.lead().of(sections[g]));
            }
            for (Criterion criterion : ranking.order()) {
                order = switch (criterion) {
                    case AVOID -> order.thenComparingLong(g -> ranking.avoid().of(sections[g]));
                    case SEATS -> order.thenComparingLong(g -> -ranking.seats().applyAsInt(sections[g]));
                    case DAYS -> order.thenComparingLong(g -> {
                        long days = 0;
                        for (int d = 0; d < DAYS; d++) {
                            days += minutes(g, d) > 0 ? 1 : 0;
                        }
                        return days;
                    });
                    case GAPS, CAMPUS_CHANGES -> order;
                };
            }
        } else if (problem.cost() != SectionCost.ZERO) {
            order = order.thenComparingLong(g -> problem.cost().of(sections[g]));
        }
        Comparator<Integer> complete = order.thenComparing(g -> sections[g].id());
        for (int c = 0; c < courseGroups.length; c++) {
            courseGroups[c] = java.util.Arrays.stream(courseGroups[c]).boxed().sorted(complete)
                    .mapToInt(Integer::intValue).toArray();
        }
    }

    /**
     * Junta niveles consecutivos en un solo objetivo ponderado mientras el producto de sus rangos no pase de
     * {@code limit} (así no desborda y el orden sigue siendo exactamente lexicográfico). Cada bloque se optimiza por
     * separado, en orden. Con {@code limit = 1} queda un bloque por nivel.
     */
    List<Level> blocks(long limit) {
        List<Level> blocks = new ArrayList<>();
        int from = 0;
        while (from < levels.size()) {
            long size = levels.get(from).max() + 1;
            int to = from + 1;
            while (to < levels.size() && size <= limit / (levels.get(to).max() + 1)) {
                size *= levels.get(to).max() + 1;
                to++;
            }
            Terms terms = new Terms();
            long constant = 0;
            long weight = 1;
            for (int i = to - 1; i >= from; i--) {
                Level level = levels.get(i);
                for (int t = 0; t < level.vars().length; t++) {
                    terms.add(level.vars()[t], Math.multiplyExact(weight, level.coefs()[t]));
                }
                constant += weight * level.constant();
                weight = Math.multiplyExact(weight, level.max() + 1);
            }
            blocks.add(new Level("bloque", terms.vars(), terms.coefs(), constant, weight - 1));
            from = to;
        }
        return blocks;
    }
}
