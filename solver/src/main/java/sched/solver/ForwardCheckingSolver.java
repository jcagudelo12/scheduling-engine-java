package sched.solver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import sched.domain.CourseId;
import sched.domain.Schedule;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.domain.WeekSpans;

/**
 * Búsqueda con retroceso, verificación hacia adelante (forward checking) y heurística MRV.
 *
 * <p>Variables: los cursos; dominio: los grupos candidatos del curso, como bitset. Al asignar
 * un grupo se quitan de los dominios de los demás cursos los grupos que se cruzan con él
 * (conflictos entre grupos, calculados de forma perezosa); si algún dominio queda vacío se retrocede
 * sin explorar más. Se asigna primero el curso con menos grupos restantes (empate: orden de la
 * solicitud) y sus grupos se prueban por menor costo y luego por {@code SectionId}.
 *
 * <p><b>Armado barato.</b> El armado del problema ocurre en cada solicitud y crece con los grupos
 * candidatos {@code m}, mientras que la búsqueda explora pocas decenas de nodos. Por eso: (1) la
 * fila de cruces de un grupo ({@code conflicts[g]}) se calcula la primera vez que el grupo se
 * prueba, no los {@code m(m-1)/2} pares de entrada; (2) cada grupo trae sus franjas ya ordenadas
 * ({@link Section#weekSpans()}), calculadas al entrar al catálogo; (3) si el problema declara que
 * los candidatos de cada curso vienen ordenados por id ({@link Problem#idOrdered()}), el rango de
 * un grupo es su posición dentro de su curso y no se comparan textos. El resultado es el mismo
 * que con la matriz completa y los rangos globales.
 *
 * <p>Con costo se devuelven las {@code maxResults} combinaciones de menor costo total, con
 * ramificación y poda: cota inferior = costo parcial + menor costo de cada curso sin asignar
 * dentro de su dominio actual. Sin costo la búsqueda termina en cuanto reúne {@code maxResults}.
 * La salida va por costo y luego por ids de grupo en el orden de cursos de la solicitud. Entre
 * combinaciones de igual costo que no caben en el top-K, cuáles quedan depende del orden de
 * búsqueda (determinista), no del orden por ids.
 *
 * <p>Con criterios ordenados del estudiante ({@link Problem#ranking()}) la búsqueda es otra,
 * {@link RankedSearch}: vector de costos comparado en orden lexicográfico y desempate exacto por ids.
 *
 * <p>Tope de minutos de clase por día ({@link Problem#maxDayMinutes()}): con él, {@link DailyLimit} suma por día lo
 * elegido, rechaza el grupo que pasa del tope y quita de los dominios de los cursos que faltan los grupos que ya no
 * caben (también falla si lo mínimo que aportarán ya pasa del tope). Los grupos que él solos lo pasan se descartan al
 * armar. Sin tope no se crea nada y la búsqueda es la de siempre.
 *
 * <p>Tiempo máximo: si {@link Problem#timeLimit()} vence, la búsqueda se corta y se devuelve lo
 * encontrado con {@code complete = false}. Con costo, entonces, son las mejores combinaciones
 * halladas hasta ese momento y no un top-K garantizado. El reloj se lee cada
 * {@value Budget#CHECK_EVERY} nodos, así que el corte llega con una demora de microsegundos.
 */
public final class ForwardCheckingSolver implements Solver {

    /** Contadores de la última búsqueda; solo para pruebas. */
    static final class Stats {
        long nodes;
        /** Filas de la matriz de cruces que se llegaron a calcular (perezosa: solo los grupos probados). */
        long conflictRows;
        /** Veces que {@code idOrdered} se declaró pero no se cumplía y se usó la ordenación general. */
        long idOrderFallbacks;
    }

    @Override
    public SearchResult search(Problem problem) {
        return search(problem, new Stats());
    }

    SearchResult search(Problem problem, Stats stats) {
        int n = problem.courses().size();
        if (problem.maxResults() <= 0) {
            return new SearchResult(List.of(), true);
        }
        Map<CourseId, Integer> courseIndex = new HashMap<>();
        for (int i = 0; i < n; i++) {
            courseIndex.put(problem.courses().get(i), i);
        }
        List<Section> candidates = problem.candidates();
        Section[] sections = new Section[candidates.size()];
        int[] courseOf = new int[sections.length];
        boolean[] covered = new boolean[n];
        int m = 0;
        int dailyLimit = problem.maxDayMinutes();
        for (Section s : candidates) {
            Integer c = courseIndex.get(s.course());
            // Con tope diario, un grupo que él solo ya lo pasa en algún día no cabe en ninguna combinación.
            if (c != null && (dailyLimit == 0 || s.weekSpans().maxDayMinutes() <= dailyLimit)) {
                sections[m] = s;
                courseOf[m++] = c;
                covered[c] = true;
            }
        }
        for (int c = 0; c < n; c++) {
            if (!covered[c]) {
                // Un curso sin grupos hace imposible cualquier combinación: la respuesta es exacta.
                return new SearchResult(List.of(), true);
            }
        }
        if (m < sections.length) {
            sections = Arrays.copyOf(sections, m);
            courseOf = Arrays.copyOf(courseOf, m);
        }
        if (problem.hasRanking()) {
            // Criterios ordenados del estudiante: otra búsqueda, con vector de costos (ver RankedSearch).
            return new RankedSearch(problem, sections, courseOf, stats, Budget.of(problem)).run();
        }
        return new Search(problem, sections, courseOf, stats, Budget.of(problem)).run();
    }

    private static final class Entry {
        final long cost;
        final int[] chosen;

        Entry(long cost, int[] chosen) {
            this.cost = cost;
            this.chosen = chosen;
        }
    }

    static final class Search {
        private final int n;
        private final int words;
        private final int k;
        private final boolean costed;
        private final Section[] sections;
        private final long[] costs;
        /** Cruces de cada grupo con los de otros cursos; la fila {@code g} es null hasta que se prueba {@code g}. */
        private final long[][] conflicts;
        private final WeekSpans[] spans;
        private final int[] courseOf;
        private final boolean idOrdered;
        private final int[][] order;
        /** Posición de cada grupo en el orden natural de {@code SectionId} (ids iguales, mismo rango). */
        private final int[] rank;
        private final long[][][] domains;
        private final int[] chosen;
        private final boolean[] assigned;
        private final Stats stats;
        private final Budget budget;
        /** Tope de minutos de clase por día; null si no hay. */
        private final DailyLimit daily;
        private final Comparator<Entry> output;
        /** Con costo: las mejores hasta ahora (la peor arriba). */
        private final PriorityQueue<Entry> top;
        /** Sin costo: las primeras {@code k} halladas, sin cola de prioridad. */
        private final List<Entry> found;

        Search(Problem problem, Section[] sections, int[] courseOf, Stats stats, Budget budget) {
            this.n = problem.courses().size();
            this.k = problem.maxResults();
            this.costed = problem.hasCost();
            this.sections = sections;
            this.courseOf = courseOf;
            this.stats = stats;
            this.budget = budget;
            int m = sections.length;
            this.words = Math.max((m + 63) >>> 6, 1);

            costs = new long[m];
            for (int g = 0; g < m; g++) {
                costs[g] = problem.cost().of(sections[g]);
                if (costs[g] < 0) {
                    throw new IllegalArgumentException("El costo de un grupo no puede ser negativo: " + sections[g].id());
                }
            }

            spans = new WeekSpans[m];
            for (int g = 0; g < m; g++) {
                spans[g] = sections[g].weekSpans();
            }
            conflicts = new long[m][];

            int[] positions = problem.idOrdered() ? positionsInCourse(problem, sections, courseOf) : null;
            if (problem.idOrdered() && positions == null) {
                stats.idOrderFallbacks++;
            }
            // Sin promesa de orden (o incumplida): la ordenación general, que no supone nada.
            this.idOrdered = positions != null;
            rank = positions != null ? positions : ranks(sections);

            // Grupos de cada curso por menor costo y luego SectionId (por rango).
            int[] perCourse = new int[n];
            for (int g = 0; g < m; g++) {
                perCourse[courseOf[g]]++;
            }
            order = new int[n][];
            for (int c = 0; c < n; c++) {
                order[c] = new int[perCourse[c]];
                perCourse[c] = 0;
            }
            for (int g = 0; g < m; g++) {
                order[courseOf[g]][perCourse[courseOf[g]]++] = g;
            }
            for (int c = 0; c < n; c++) {
                sortByCostThenRank(order[c], idOrdered);
            }

            domains = new long[n + 1][n][words];
            for (int g = 0; g < m; g++) {
                domains[0][courseOf[g]][g >>> 6] |= 1L << g;
            }
            chosen = new int[n];
            assigned = new boolean[n];
            daily = problem.maxDayMinutes() > 0 ? new DailyLimit(problem.maxDayMinutes(), sections, n) : null;

            output = Comparator.comparingLong((Entry e) -> e.cost).thenComparing(this::compareIds);
            top = costed ? new PriorityQueue<>(output.reversed()) : null;
            found = costed ? null : new ArrayList<>(Math.min(k, 64));
        }

        /**
         * Rango de cada grupo cuando los candidatos de cada curso vienen ordenados (estrictamente) por id: su
         * posición entre los candidatos de su curso. Solo se comparan grupos del mismo curso, así que es el
         * mismo orden que {@link #ranks} sin ordenar textos. La promesa de {@link Problem#idOrdered()} se
         * verifica aquí (una pasada, una comparación de ids por candidato): si no se cumple se devuelve
         * {@code null} y quien llama usa {@link #ranks}.
         */
        static int[] positionsInCourse(Problem problem, Section[] sections, int[] courseOf) {
            int courses = problem.courses().size();
            int[] next = new int[courses];
            SectionId[] last = new SectionId[courses];
            int[] rank = new int[sections.length];
            for (int g = 0; g < rank.length; g++) {
                int c = courseOf[g];
                SectionId id = sections[g].id();
                if (last[c] != null && last[c].compareTo(id) >= 0) {
                    return null;
                }
                last[c] = id;
                rank[g] = next[c]++;
            }
            return rank;
        }

        /** Rango de cada grupo según el orden natural de su id; ids iguales comparten rango. */
        static int[] ranks(Section[] sections) {
            int m = sections.length;
            SectionId[] sorted = new SectionId[m];
            for (int g = 0; g < m; g++) {
                sorted[g] = sections[g].id();
            }
            Arrays.sort(sorted);
            int unique = 0;
            for (int g = 0; g < m; g++) {
                if (unique == 0 || sorted[g].compareTo(sorted[unique - 1]) != 0) {
                    sorted[unique++] = sorted[g];
                }
            }
            int[] rank = new int[m];
            for (int g = 0; g < m; g++) {
                rank[g] = Arrays.binarySearch(sorted, 0, unique, sections[g].id());
            }
            return rank;
        }

        /** Ordena índices de grupo por costo y luego rango (inserción: son pocos grupos por curso; estable). */
        private void sortByCostThenRank(int[] groups, boolean idOrdered) {
            if (idOrdered && groups.length > 16 && groups.length < (1 << 20)) {
                // Con rangos únicos y crecientes en la posición inicial, (costo, posición) es un orden total:
                // se ordena una clave long en vez de insertar uno a uno (O(g log g) en vez de O(g^2)).
                long maxCost = 0;
                for (int g : groups) {
                    maxCost = Math.max(maxCost, costs[g]);
                }
                if (maxCost < (1L << 43)) {
                    long[] keys = new long[groups.length];
                    for (int i = 0; i < keys.length; i++) {
                        keys[i] = (costs[groups[i]] << 20) | i;
                    }
                    Arrays.sort(keys);
                    int[] original = groups.clone();
                    for (int i = 0; i < keys.length; i++) {
                        groups[i] = original[(int) (keys[i] & ((1 << 20) - 1))];
                    }
                    return;
                }
            }
            for (int i = 1; i < groups.length; i++) {
                int g = groups[i];
                int j = i - 1;
                while (j >= 0 && before(g, groups[j])) {
                    groups[j + 1] = groups[j];
                    j--;
                }
                groups[j + 1] = g;
            }
        }

        private boolean before(int a, int b) {
            return costs[a] != costs[b] ? costs[a] < costs[b] : rank[a] < rank[b];
        }

        private int compareIds(Entry a, Entry b) {
            for (int c = 0; c < n; c++) {
                int x = rank[a.chosen[c]];
                int y = rank[b.chosen[c]];
                if (x != y) {
                    return x < y ? -1 : 1;
                }
            }
            return 0;
        }

        SearchResult run() {
            search(0, 0);
            List<Entry> entries = costed ? new ArrayList<>(top) : found;
            entries.sort(output);
            List<Scored> result = new ArrayList<>(entries.size());
            for (Entry e : entries) {
                List<Section> picked = new ArrayList<>(n);
                for (int c = 0; c < n; c++) {
                    picked.add(sections[e.chosen[c]]);
                }
                result.add(new Scored(new Schedule(picked), e.cost));
            }
            return new SearchResult(result, !budget.cut(), stats.nodes);
        }

        private boolean full() {
            return (costed ? top.size() : found.size()) >= k;
        }

        private void search(int level, long cost) {
            if (budget.expired()) {
                return;
            }
            stats.nodes++;
            if (level == n) {
                record(cost);
                return;
            }
            // MRV y cota inferior en una sola pasada sobre los cursos sin asignar.
            int v = -1;
            int bestCard = Integer.MAX_VALUE;
            long sumMin = 0;
            long vMin = 0;
            for (int c = 0; c < n; c++) {
                if (assigned[c]) {
                    continue;
                }
                long[] d = domains[level][c];
                int card = 0;
                for (long w : d) {
                    card += Long.bitCount(w);
                }
                long min = costed ? costs[firstIn(d, order[c])] : 0;
                if (card < bestCard) {
                    bestCard = card;
                    v = c;
                    vMin = min;
                }
                sumMin += min;
            }
            long othersMin = sumMin - vMin;

            long[] dv = domains[level][v];
            for (int g : order[v]) {
                if ((dv[g >>> 6] & (1L << g)) == 0) {
                    continue;
                }
                long next = cost + costs[g];
                // Los grupos vienen por costo creciente: si este ya no mejora, ninguno siguiente lo hará.
                if (full() && (!costed || next + othersMin >= top.peek().cost)) {
                    break;
                }
                if (daily != null && !daily.fits(level, g)) {
                    continue;
                }
                if (!filter(level, v, g)) {
                    continue;
                }
                assigned[v] = true;
                chosen[v] = g;
                search(level + 1, next);
                assigned[v] = false;
                if (budget.expired()) {
                    return;
                }
            }
        }

        private static int firstIn(long[] domain, int[] order) {
            for (int g : order) {
                if ((domain[g >>> 6] & (1L << g)) != 0) {
                    return g;
                }
            }
            throw new IllegalStateException("dominio vacío");
        }

        /** Fila de cruces de {@code g}: los grupos de otros cursos cuyas franjas se solapan con las suyas. */
        private long[] conflictsOf(int g) {
            stats.conflictRows++;
            long[] row = new long[words];
            WeekSpans mine = spans[g];
            int course = courseOf[g];
            for (int b = 0; b < spans.length; b++) {
                if (courseOf[b] != course && mine.overlaps(spans[b])) {
                    row[b >>> 6] |= 1L << b;
                }
            }
            return row;
        }

        /** Forward checking: dominios del siguiente nivel sin los grupos que chocan con {@code g}. */
        private boolean filter(int level, int v, int g) {
            long[] conf = conflicts[g];
            if (conf == null) {
                conf = conflicts[g] = conflictsOf(g);
            }
            if (daily != null) {
                daily.begin();
            }
            for (int c = 0; c < n; c++) {
                if (assigned[c] || c == v) {
                    continue;
                }
                long[] from = domains[level][c];
                long[] to = domains[level + 1][c];
                long any = 0;
                for (int w = 0; w < words; w++) {
                    long x = from[w] & ~conf[w];
                    to[w] = x;
                    any |= x;
                }
                if (any == 0) {
                    return false;
                }
                if (daily != null && !daily.restrict(level, to)) {
                    return false;
                }
            }
            return daily == null || daily.feasible(level);
        }

        private void record(long cost) {
            if (!costed) {
                // Sin costo todas valen lo mismo: las primeras k son el resultado y la búsqueda se detiene.
                found.add(new Entry(cost, chosen.clone()));
            } else if (!full()) {
                top.add(new Entry(cost, chosen.clone()));
            } else if (cost < top.peek().cost) {
                top.poll();
                top.add(new Entry(cost, chosen.clone()));
            }
        }
    }
}
