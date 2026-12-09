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
 * <p><b>Cola larga.</b> Las pocas solicitudes que exploran miles de nodos se atacan con tres podas exactas que no
 * cambian el orden de exploración ni el resultado, y que solo se activan cuando la búsqueda lleva
 * {@value Equivalence#AFTER_NODES} nodos seguidos sin guardar ninguna combinación (el caso común, y una búsqueda que
 * avanza, no pagan nada): (1) <i>grupos equivalentes</i>
 * ({@link Equivalence}): si un grupo se exploró sin dejar ninguna combinación, sus equivalentes (mismas franjas) se
 * saltan; (2) <i>soporte de los viables</i> ({@code improvable}): un grupo solo cuenta si tiene un compatible en cada
 * otro curso restante y, con la lista llena, si su costo no pasa del mínimo de su curso más lo que le sobra a la
 * peor; sin soporte no hay combinación posible en el nodo; (3) con tope diario, la cota semanal de
 * {@link DailyLimit}. Ver {@code bench/results/cola-de-busqueda.md}.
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
        /**
         * Nodos seguidos sin guardar ninguna combinación a partir de los cuales la búsqueda activa las podas de la cola
         * larga (0 = desde el primer nodo); solo para pruebas.
         */
        long equivalenceAfter = Equivalence.AFTER_NODES;
        /** Candidatos mínimos para activar las podas de la cola larga; solo para pruebas (0 = siempre). */
        int minSections = Equivalence.MIN_SECTIONS;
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
        /** Clase de equivalencia de cada grupo; null mientras no se calcule (o si no hay equivalentes). */
        private int[] equivalent;
        /** Por clase, el nodo en que un grupo de la clase se exploró sin conseguir nada. */
        private long[] failedAt;
        /** Combinaciones guardadas hasta ahora (para saber si un subárbol consiguió algo). */
        private long recorded;
        /** Nodo a partir del cual se activan las podas de la cola larga; avanza cada vez que se guarda una combinación. */
        private long enableAt;
        /** Poda por soporte de los grupos de costo viable (se activa junto con las equivalencias; ver {@link #improvable}). */
        private boolean strong;
        private int checks;
        private int cuts;
        private long[][] viable;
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
            this.enableAt = stats.equivalenceAfter;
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
            long nodeId = stats.nodes;
            if (nodeId > enableAt) {
                enableAt = Long.MAX_VALUE;
                enableEquivalence();
            }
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
            if (strong && cutByLackOfSupport(level, cost, sumMin)) {
                return;
            }

            long[] dv = domains[level][v];
            int[] same = equivalent;
            for (int g : order[v]) {
                if ((dv[g >>> 6] & (1L << g)) == 0 || same != null && failedAt[same[g]] == nodeId) {
                    continue;
                }
                long next = cost + costs[g];
                // Los grupos vienen por costo creciente: si este ya no mejora, ninguno siguiente lo hará.
                if (full() && (!costed || next + othersMin >= top.peek().cost)) {
                    break;
                }
                long before = recorded;
                if (daily != null && !daily.fits(level, g) || !filter(level, v, g)) {
                    if (same != null) {
                        failedAt[same[g]] = nodeId;
                    }
                    continue;
                }
                assigned[v] = true;
                chosen[v] = g;
                search(level + 1, next);
                assigned[v] = false;
                if (budget.expired()) {
                    return;
                }
                if (same != null && recorded == before) {
                    failedAt[same[g]] = nodeId;
                }
            }
        }

        /** Busca grupos equivalentes (mismas franjas); si hay, la búsqueda deja de repetirlos. */
        private void enableEquivalence() {
            if (sections.length < stats.minSections) {
                return;
            }
            // Solo las franjas: dentro de un curso los grupos van por costo creciente, así que el primero de la clase en
            // explorarse es el más barato, y si él no consigue nada sus equivalentes (iguales o más caros) tampoco.
            equivalent = Equivalence.classes(order, spans);
            if (equivalent != null) {
                failedAt = new long[sections.length];
            }
            viable = new long[n][words];
            strong = true;
        }

        /**
         * {@code true} si el nodo no tiene nada que encontrar (ver {@link #improvable}). Sin tope diario y sin cota de
         * costo el soporte entre cursos no recorta nada que la verificación hacia adelante no haya recortado ya
         * (medido: mismos nodos), así que ahí no se paga. Si revisar casi nunca corta, se apaga.
         */
        private boolean cutByLackOfSupport(int level, long cost, long sumMin) {
            boolean bounded = costed && full();
            if (!bounded && daily == null) {
                return false;
            }
            // Con la lista llena (y costo) solo importan las combinaciones que mejoran a la peor; si no, cualquiera.
            long limit = bounded ? top.peek().cost : Long.MAX_VALUE;
            long slack = bounded ? limit - 1 - (cost + sumMin) : Long.MAX_VALUE / 4;
            if (slack < 0) {
                return true;
            }
            if (!improvable(level, cost, slack, limit)) {
                cuts++;
                return true;
            }
            if (++checks == Equivalence.USEFUL_AFTER && cuts * Equivalence.USEFUL_RATIO < checks) {
                strong = false;
            }
            return false;
        }

        /**
         * {@code false} si ninguna combinación de este nodo puede completarse o, con la lista llena y costo
         * ({@code limit} es el costo de la peor), mejorar a la peor. Una combinación que mejora gasta a lo sumo {@code slack} más que la suma de los mínimos en cada curso, así que
         * cada grupo suyo es de "costo viable" (su costo no pasa del mínimo de su curso más {@code slack}) y, además,
         * tiene que convivir con un grupo viable en cada otro curso sin asignar. Se quitan los viables sin soporte
         * (una pasada) y, si un curso se queda sin ninguno o los mínimos nuevos ya no mejoran a la peor, el nodo no
         * sirve. No cambia los dominios de la búsqueda (el orden de exploración es el de siempre): solo corta nodos
         * donde no hay nada que encontrar.
         */
        private boolean improvable(int level, long cost, long slack, long limit) {
            for (int c = 0; c < n; c++) {
                if (assigned[c]) {
                    continue;
                }
                long[] bits = viable[c];
                Arrays.fill(bits, 0);
                long[] d = domains[level][c];
                long min = -1;
                for (int g : order[c]) {
                    if ((d[g >>> 6] & (1L << g)) == 0) {
                        continue;
                    }
                    if (min < 0) {
                        min = costs[g];
                    } else if (costs[g] > min + slack) {
                        break;
                    }
                    bits[g >>> 6] |= 1L << g;
                }
            }
            if (daily != null) {
                // El tope diario con solo los grupos viables: sus mínimos por día y por semana son más altos.
                daily.begin();
                for (int c = 0; c < n; c++) {
                    if (!assigned[c] && !daily.restrictAt(level, viable[c])) {
                        return false;
                    }
                }
                if (!daily.feasibleAt(level)) {
                    return false;
                }
            }
            long sum = 0;
            for (int c = 0; c < n; c++) {
                if (assigned[c]) {
                    continue;
                }
                long[] bits = viable[c];
                long min = Long.MAX_VALUE;
                for (int w = 0; w < words; w++) {
                    long b = bits[w];
                    while (b != 0) {
                        int g = (w << 6) + Long.numberOfTrailingZeros(b);
                        b &= b - 1;
                        long[] conf = conflicts[g];
                        if (conf == null) {
                            conf = conflicts[g] = conflictsOf(g);
                        }
                        if (!hasViableSupport(c, conf)) {
                            bits[w] &= ~(1L << g);
                        } else if (costs[g] < min) {
                            min = costs[g];
                        }
                    }
                }
                if (min == Long.MAX_VALUE) {
                    return false;
                }
                sum += min;
            }
            return cost + sum < limit;
        }

        private boolean hasViableSupport(int c, long[] conf) {
            for (int o = 0; o < n; o++) {
                if (assigned[o] || o == c) {
                    continue;
                }
                long[] other = viable[o];
                long any = 0;
                for (int w = 0; w < words; w++) {
                    any |= other[w] & ~conf[w];
                }
                if (any == 0) {
                    return false;
                }
            }
            return true;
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
            if (enableAt != Long.MAX_VALUE) {
                enableAt = stats.nodes + Math.min(stats.equivalenceAfter, 1L << 40);
            }
            if (!costed) {
                // Sin costo todas valen lo mismo: las primeras k son el resultado y la búsqueda se detiene.
                recorded++;
                found.add(new Entry(cost, chosen.clone()));
            } else if (!full()) {
                recorded++;
                top.add(new Entry(cost, chosen.clone()));
            } else if (cost < top.peek().cost) {
                recorded++;
                top.poll();
                top.add(new Entry(cost, chosen.clone()));
            }
        }
    }
}
