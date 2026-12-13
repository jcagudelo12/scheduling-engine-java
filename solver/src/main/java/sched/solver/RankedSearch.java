package sched.solver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import sched.domain.Criterion;
import sched.domain.Schedule;
import sched.domain.Section;
import sched.domain.WeekSpans;

/**
 * La búsqueda de {@link ForwardCheckingSolver} cuando el estudiante eligió criterios de orden
 * ({@link Problem#ranking()}): las {@code maxResults} mejores combinaciones en orden lexicográfico, exactas,
 * con ramificación y poda. Comparte con la búsqueda de un solo costo las ideas (MRV, forward checking con
 * dominios en bitsets, filas de cruces perezosas, reloj de {@link Budget}) pero cambia el costo.
 *
 * <p><b>Vector de costos.</b> Cada combinación tiene un vector (menor es mejor, comparado
 * lexicográficamente): el criterio previo opcional ({@link Ranking#lead()}) y los criterios del estudiante.
 * Los empates se rompen por los ids de grupo en el orden de los cursos de la solicitud, así que el resultado
 * es único y no depende del orden de búsqueda (a diferencia de la ruta de un solo costo).
 *
 * <p><b>Cota inferior por componente</b> (para un nodo con algunos grupos ya elegidos; "restantes" son los
 * cursos sin asignar, con sus dominios actuales):
 *
 * <ul>
 *   <li><b>Aditivos</b> ({@code avoid}, criterio previo): suma de lo elegido más, por cada curso restante, el
 *       menor costo de su dominio. Exacta en el sentido clásico: cada curso aportará al menos eso.
 *   <li><b>Días</b>: un día con clase no deja de tenerla al agregar grupos, así que los días ya usados son
 *       cota; además cada curso restante aportará al menos los días de su grupo con menos días, y el total
 *       no puede ser menor que el mayor de esos mínimos.
 *   <li><b>Cupo</b>: el menor cupo del conjunto solo puede bajar al agregar grupos; el valor final es a lo
 *       sumo el menor entre el cupo mínimo ya elegido y, por cada curso restante, el mayor cupo de su
 *       dominio. El costo es el cupo negado, así que esa cota superior del cupo es cota inferior del costo.
 *   <li><b>Cambios de sede</b>: monótono. Insertar una clase X entre dos consecutivas A y B del día cambia
 *       el conteo en c(A,X) + c(X,B) - c(A,B) &gt;= 0, porque c es la métrica discreta (0 si misma sede, 1 si
 *       no) y cumple la desigualdad triangular c(A,B) &lt;= c(A,X) + c(X,B); insertar al inicio o al final
 *       solo suma. Por eso el valor parcial es cota inferior.
 *   <li><b>Huecos</b>: no son monótonos, una clase nueva puede llenar un hueco. Con {@code hueco(d)} = fin de
 *       la última clase - inicio de la primera - minutos de clase del día {@code d}, agregar una clase de
 *       {@code L} minutos al día {@code d} no encoge el rango (el rango solo crece) y suma {@code L} a los
 *       minutos de clase, así que el hueco baja a lo sumo {@code L}. Los cursos restantes agregan, cada uno,
 *       a lo sumo los minutos que más dicta cualquiera de sus grupos ese día; por lo tanto el hueco final de
 *       cada día es al menos {@code max(0, hueco actual - minutos restantes posibles de ese día)}.
 * </ul>
 *
 * <p>Se poda un nodo cuando su vector de cotas es mayor o igual (lexicográfico, y luego por una cota de los
 * ids) que la peor de las {@code k} mejores halladas. Un componente de la cota se calcula solo si los
 * anteriores empatan con la peor. Los grupos de cada curso se prueban por la heurística de los criterios (el
 * mismo orden de los criterios, cada uno con su valor propio del grupo) y luego por id; si el primero es
 * aditivo o el cupo, la cota de ese primer componente solo crece a lo largo de esa lista y se corta el
 * recorrido en cuanto supera a la peor.
 *
 * <p><b>Cola larga.</b> Igual que en {@link ForwardCheckingSolver}, tras {@value Equivalence#AFTER_NODES} nodos seguidos
 * sin guardar ninguna combinación se activan los grupos equivalentes ({@link Equivalence}: mismas franjas, sede, cupo y costos) y la poda por soporte de
 * los grupos viables para el primer criterio ({@code improvable}); ninguna cambia el resultado, que es único.
 *
 * <p><b>El criterio de días en la cola.</b> Si la cota de días de un nodo queda por debajo de la de la peor (casi
 * siempre: la cota barata ignora los cruces y el tope diario), la comparación lexicográfica se detiene ahí y las
 * cotas de los criterios siguientes (huecos, costo, ids) nunca cortan nada, aunque ninguna combinación del nodo pueda
 * mejorar los días de la peor. Con la cola activa, el nodo (y cada hijo, antes de crearlo) se corta si dos cosas se
 * cumplen: (1) no hay forma de empatar los días y mejorar el resto, mirando las cotas de lo que sigue; (2) se prueba
 * que ninguna combinación usa menos días ({@link #noDaysBelow}). Es exacto: solo descarta nodos donde ninguna combinación
 * puede ser mejor que la peor, o igual a ella con ids menores.
 *
 * <p><b>El piso de días y la búsqueda por conjuntos de días.</b> Con los días como primer criterio, la cola larga activa y la
 * lista llena, se prueba una vez ({@link #proveDaysFloor}) que ninguna combinación usa menos días que la peor guardada: para cada
 * conjunto de {@code w - 1} días con clase se busca, aparte y con los grupos que caben en él, una combinación completa; si ninguno la
 * tiene, el mínimo de días de todo el problema es {@code w}. Con eso las {@code k} mejores usan exactamente {@code w} días, y la
 * búsqueda sigue, conservando las {@code k} halladas, conjunto por conjunto de {@code w} días ({@link #searchByDaySets}), cada uno con los dominios reducidos a
 * los grupos que caben en él, y con los días siempre empatados con la peor. Es exacta: toda combinación con {@code w} días cae en un
 * solo conjunto, las de más días no pueden mejorar a la peor y no hay de menos. Ver ADR 0021.
 *
 * <p>Estado incremental por nivel (sin asignar memoria en el bucle): valores parciales, máscara de días y
 * cupo mínimo por nivel; y, si hay huecos o cambios de sede, las clases elegidas de cada día en arreglos
 * ordenados que se actualizan al probar un grupo y se deshacen al volver.
 */
final class RankedSearch {

    private static final int DAYS = 7;

    private static final int LEAD = 0;
    private static final int AVOID = 1;
    private static final int DAYS_KIND = 2;
    private static final int GAPS = 3;
    private static final int SEATS = 4;
    private static final int CAMPUS = 5;

    private final int n;
    private final int words;
    private final int k;
    private final int nv;
    private final Ranking ranking;
    private final Section[] sections;
    private final int[] courseOf;
    private final WeekSpans[] spans;
    private final long[][] conflicts;
    private final int[] rank;
    private final int[][] order;
    private final int[][] byRank;
    private final long[][][] domains;
    private final int[] chosen;
    private final boolean[] assigned;
    private final ForwardCheckingSolver.Stats stats;
    private final Budget budget;
    /** Tope de minutos de clase por día; null si no hay. */
    private final DailyLimit daily;

    /** Tipo de cada componente del vector. */
    private final int[] kind;
    /** Costo de cada grupo en los componentes aditivos (null en los demás). */
    private final long[][] cost;
    /** Valor de ordenación de cada grupo por componente (menor primero). */
    private final long[][] heuristic;
    private final long[] avoidOf;
    private final int[] seats;
    private final int[] dayMask;
    private final int[] campus;
    /** Minutos de clase por día que más dicta cualquier grupo del curso. */
    private final long[][] maxDayMinutes;
    /** Tope de minutos de clase por día; 0 si no hay. */
    private final int dailyCap;
    private final int[] additive;
    private final int daysAt;
    private final int gapsAt;
    private final int seatsAt;
    private final int campusAt;
    private final boolean needStruct;
    private final boolean needRemaining;

    // Estado por nivel.
    private final long[][] value;
    private final int[] mask;
    private final int[] minSeats;
    private final long[][] remaining;
    private final long[][] fill;

    // Clases elegidas por día, ordenadas por inicio (solo con huecos o cambios de sede).
    private final int[][] starts;
    private final int[][] ends;
    private final int[][] campuses;
    private final int[] count = new int[DAYS];
    private final long[] busy = new long[DAYS];
    private long gapDelta;
    private long changeDelta;
    private final long[][] minAdd;
    private final long[] bestSeats;
    private final long[] fewestDays;

    private static final class Entry {
        final long[] vector;
        final int[] chosen;

        Entry(long[] vector, int[] chosen) {
            this.vector = vector;
            this.chosen = chosen;
        }
    }

    private final Comparator<Entry> output;
    private final PriorityQueue<Entry> top;

    /** Clase de equivalencia de cada grupo; null mientras no se calcule (o si no hay equivalentes). */
    private int[] equivalent;
    /** Por clase, el nodo en que un grupo de la clase se exploró sin conseguir nada. */
    private long[] failedAt;
    /** Combinaciones guardadas hasta ahora (para saber si un subárbol consiguió algo). */
    private long recorded;
    /** Nodo a partir del cual se activan las podas de la cola larga; avanza cada vez que se guarda una combinación. */
    private long enableAt;
    /** Poda por soporte de los grupos que aún pueden mejorar a la peor (se activa junto con las equivalencias). */
    private boolean strong;
    private int checks;
    private int cuts;
    private long[][] viable;
    /** Por nivel, los grupos de cada curso que caben en menos días que la peor (ver {@link #noDaysBelow}). */
    private long[][][] daysSets;
    /** Por nivel, si {@code daysSets} quedó calculado y con qué {@code w}. */
    private boolean[] daysStored;
    /** Por nivel, {@code W} tal que se probó que ninguna combinación del nodo usa menos de {@code W} días (0 si no se sabe). */
    private long[] daysProven;
    private int[] daysW;
    /** Días mínimos que se probó que usa cualquier combinación (0 = no se sabe), ver {@link #proveDaysFloor}. */
    private int daysFloor;
    /** La {@code w} para la que ya se intentó la prueba global (0 = ninguna). */
    private int floorTriedFor;
    /** Se probó el piso de días y hay que seguir por conjuntos de días ({@link #searchByDaySets}). */
    private boolean restart;
    /** Se está buscando por conjuntos de días ({@link #searchByDaySets}): no se vuelve a intentar la prueba. */
    private boolean layered;
    /** Días de cada conjunto de la búsqueda por conjuntos: el piso probado, que es lo que usan las {@code k} mejores. */
    private int layerDays;
    private long[][][] floorDomains;
    private DailyLimit floorDaily;
    private boolean[] floorAssigned;

    RankedSearch(
            Problem problem,
            Section[] sections,
            int[] courseOf,
            ForwardCheckingSolver.Stats stats,
            Budget budget) {
        this.ranking = problem.ranking();
        this.n = problem.courses().size();
        this.k = problem.maxResults();
        this.sections = sections;
        this.courseOf = courseOf;
        this.stats = stats;
        this.budget = budget;
        this.enableAt = stats.equivalenceAfter;
        this.dailyCap = problem.maxDayMinutes();
        this.daily = problem.maxDayMinutes() > 0 ? new DailyLimit(problem.maxDayMinutes(), sections, n) : null;
        int m = sections.length;
        this.words = Math.max((m + 63) >>> 6, 1);
        this.nv = ranking.size();

        // Componentes del vector.
        kind = new int[nv];
        int at = 0;
        if (ranking.lead() != null) {
            kind[at++] = LEAD;
        }
        for (Criterion c : ranking.order()) {
            kind[at++] = switch (c) {
                case DAYS -> DAYS_KIND;
                case GAPS -> GAPS;
                case AVOID -> AVOID;
                case SEATS -> SEATS;
                case CAMPUS_CHANGES -> CAMPUS;
            };
        }
        int additives = 0;
        int d = -1;
        int g0 = -1;
        int s0 = -1;
        int c0 = -1;
        for (int i = 0; i < nv; i++) {
            switch (kind[i]) {
                case LEAD, AVOID -> additives++;
                case DAYS_KIND -> d = i;
                case GAPS -> g0 = i;
                case SEATS -> s0 = i;
                case CAMPUS -> c0 = i;
                default -> throw new AssertionError("componente desconocido: " + kind[i]);
            }
        }
        additive = new int[additives];
        additives = 0;
        for (int i = 0; i < nv; i++) {
            if (kind[i] == LEAD || kind[i] == AVOID) {
                additive[additives++] = i;
            }
        }
        daysAt = d;
        gapsAt = g0;
        seatsAt = s0;
        campusAt = c0;
        needStruct = gapsAt >= 0 || campusAt >= 0;
        needRemaining = additives > 0 || daysAt >= 0 || seatsAt >= 0 || gapsAt >= 0;

        // Datos estáticos por grupo.
        cost = new long[nv][];
        heuristic = new long[nv][];
        avoidOf = new long[m];
        seats = new int[m];
        dayMask = new int[m];
        campus = new int[m];
        long[] ownGap = new long[m];
        maxDayMinutes = new long[n][DAYS];
        int[] maxSpans = new int[n];
        java.util.Map<String, Integer> campusIds = new java.util.HashMap<>();
        long[] dayBusy = new long[DAYS];
        for (int g = 0; g < m; g++) {
            Section s = sections[g];
            avoidOf[g] = ranking.avoid().of(s);
            if (avoidOf[g] < 0) {
                throw new IllegalArgumentException("El costo de un grupo no puede ser negativo: " + s.id());
            }
            if (seatsAt >= 0) {
                seats[g] = ranking.seats().applyAsInt(s);
            }
            campus[g] = campusIds.computeIfAbsent(s.campus(), key -> campusIds.size());
            WeekSpans w = s.weekSpans();
            Arrays.fill(dayBusy, 0);
            int lastDay = -1;
            int lastEnd = 0;
            for (int i = 0; i < w.count(); i++) {
                int day = Metrics.dayOf(w.start(i));
                dayMask[g] |= 1 << day;
                dayBusy[day] += w.end(i) - w.start(i);
                if (day == lastDay) {
                    ownGap[g] += w.start(i) - lastEnd;
                }
                lastDay = day;
                lastEnd = w.end(i);
            }
            for (int day = 0; day < DAYS; day++) {
                maxDayMinutes[courseOf[g]][day] = Math.max(maxDayMinutes[courseOf[g]][day], dayBusy[day]);
            }
            maxSpans[courseOf[g]] = Math.max(maxSpans[courseOf[g]], w.count());
        }
        for (int i = 0; i < nv; i++) {
            heuristic[i] = new long[m];
            switch (kind[i]) {
                case LEAD -> {
                    cost[i] = new long[m];
                    for (int g = 0; g < m; g++) {
                        cost[i][g] = ranking.lead().of(sections[g]);
                        if (cost[i][g] < 0) {
                            throw new IllegalArgumentException(
                                    "El costo de un grupo no puede ser negativo: " + sections[g].id());
                        }
                        heuristic[i][g] = cost[i][g];
                    }
                }
                case AVOID -> {
                    cost[i] = avoidOf;
                    heuristic[i] = avoidOf;
                }
                case DAYS_KIND -> {
                    for (int g = 0; g < m; g++) {
                        heuristic[i][g] = Integer.bitCount(dayMask[g]);
                    }
                }
                case GAPS -> heuristic[i] = ownGap;
                case SEATS -> {
                    for (int g = 0; g < m; g++) {
                        heuristic[i][g] = -(long) seats[g];
                    }
                }
                case CAMPUS -> {
                    // Sin valor propio útil: empata y decide el siguiente criterio o el id.
                }
                default -> throw new AssertionError("componente desconocido: " + kind[i]);
            }
        }
        int capacity = 1;
        for (int c = 0; c < n; c++) {
            capacity += maxSpans[c];
        }
        starts = needStruct ? new int[DAYS][capacity] : null;
        ends = needStruct ? new int[DAYS][capacity] : null;
        campuses = needStruct ? new int[DAYS][capacity] : null;

        int[] positions = problem.idOrdered() ? ForwardCheckingSolver.Search.positionsInCourse(problem, sections, courseOf) : null;
        if (problem.idOrdered() && positions == null) {
            stats.idOrderFallbacks++;
        }
        rank = positions != null ? positions : ForwardCheckingSolver.Search.ranks(sections);

        int[] perCourse = new int[n];
        for (int g = 0; g < m; g++) {
            perCourse[courseOf[g]]++;
        }
        order = new int[n][];
        byRank = new int[n][];
        for (int c = 0; c < n; c++) {
            order[c] = new int[perCourse[c]];
            perCourse[c] = 0;
        }
        for (int g = 0; g < m; g++) {
            order[courseOf[g]][perCourse[courseOf[g]]++] = g;
        }
        for (int c = 0; c < n; c++) {
            // Orden por rango (ids): con promesa de ids ordenados ya viene así.
            sortByRank(order[c]);
            byRank[c] = order[c].clone();
            sortByHeuristic(order[c]);
        }

        domains = new long[n + 1][n][words];
        for (int g = 0; g < m; g++) {
            domains[0][courseOf[g]][g >>> 6] |= 1L << g;
        }
        conflicts = new long[m][];
        spans = new WeekSpans[m];
        for (int g = 0; g < m; g++) {
            spans[g] = sections[g].weekSpans();
        }
        chosen = new int[n];
        assigned = new boolean[n];
        value = new long[n + 1][nv];
        mask = new int[n + 1];
        minSeats = new int[n + 1];
        minSeats[0] = Integer.MAX_VALUE;
        remaining = new long[n + 1][nv];
        fill = new long[n + 1][DAYS];
        minAdd = new long[n][additive.length];
        bestSeats = new long[n];
        fewestDays = new long[n];

        output = this::compare;
        top = new PriorityQueue<>(output.reversed());
    }

    private int compare(Entry a, Entry b) {
        for (int i = 0; i < nv; i++) {
            if (a.vector[i] != b.vector[i]) {
                return a.vector[i] < b.vector[i] ? -1 : 1;
            }
        }
        for (int c = 0; c < n; c++) {
            int x = rank[a.chosen[c]];
            int y = rank[b.chosen[c]];
            if (x != y) {
                return x < y ? -1 : 1;
            }
        }
        return 0;
    }

    private void sortByRank(int[] groups) {
        // Inserción estable: pocos grupos por curso; con ids ordenados no mueve nada.
        for (int i = 1; i < groups.length; i++) {
            int g = groups[i];
            int j = i - 1;
            while (j >= 0 && rank[g] < rank[groups[j]]) {
                groups[j + 1] = groups[j];
                j--;
            }
            groups[j + 1] = g;
        }
    }

    private void sortByHeuristic(int[] groups) {
        if (groups.length > 16) {
            Integer[] boxed = new Integer[groups.length];
            for (int i = 0; i < boxed.length; i++) {
                boxed[i] = groups[i];
            }
            Arrays.sort(boxed, (a, b) -> before(a, b) ? -1 : before(b, a) ? 1 : 0);
            for (int i = 0; i < boxed.length; i++) {
                groups[i] = boxed[i];
            }
            return;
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
        for (int i = 0; i < nv; i++) {
            long x = heuristic[i][a];
            long y = heuristic[i][b];
            if (x != y) {
                return x < y;
            }
        }
        return rank[a] < rank[b];
    }

    SearchResult run() {
        search(0);
        if (restart) {
            searchByDaySets();
        }
        List<Entry> entries = new ArrayList<>(top);
        entries.sort(output);
        int lead = ranking.lead() == null ? 0 : 1;
        List<Scored> result = new ArrayList<>(entries.size());
        List<List<Long>> allScores = new ArrayList<>(entries.size());
        for (Entry e : entries) {
            List<Section> picked = new ArrayList<>(n);
            long avoid = 0;
            for (int c = 0; c < n; c++) {
                picked.add(sections[e.chosen[c]]);
                avoid += avoidOf[e.chosen[c]];
            }
            List<Long> scores = new ArrayList<>(ranking.order().size());
            for (int i = 0; i < ranking.order().size(); i++) {
                long v = e.vector[lead + i];
                scores.add(Metrics.signed(ranking.order().get(i), v));
            }
            result.add(new Scored(new Schedule(picked), avoid));
            allScores.add(scores);
        }
        return new SearchResult(result, !budget.cut(), stats.nodes, allScores);
    }

    private boolean full() {
        return top.size() >= k;
    }

    private void search(int level) {
        if (budget.expired()) {
            return;
        }
        stats.nodes++;
        if (daysStored != null) {
            daysStored[level] = false;
            daysProven[level] = 0;
        }
        long nodeId = stats.nodes;
        if (nodeId > enableAt) {
            enableAt = Long.MAX_VALUE;
            enableEquivalence();
        }
        if (level == n) {
            record();
            return;
        }
        if (strong && !layered && kind[0] == DAYS_KIND && full()) {
            int w = (int) top.peek().vector[0];
            if (w != floorTriedFor) {
                floorTriedFor = w;
                if (proveDaysFloor(w)) {
                    stats.daysFloorProofs++;
                    restart = true;
                    layerDays = w;
                    return;
                }
            }
        }
        // MRV: el curso sin asignar con menos grupos (empate: el primero de la solicitud).
        int v = -1;
        int bestCard = Integer.MAX_VALUE;
        int first = -1;
        for (int c = 0; c < n; c++) {
            if (assigned[c]) {
                continue;
            }
            if (first < 0) {
                first = c;
            }
            int card = 0;
            for (long w : domains[level][c]) {
                card += Long.bitCount(w);
            }
            if (card < bestCard) {
                bestCard = card;
                v = c;
            }
        }
        scanDomains(level);
        if (strong && cutByLackOfSupport(level)) {
            return;
        }
        if (full()) {
            // Si ya ni el mejor caso de este nodo mejora a la peor, solo queda decidir por ids: se asignan los
            // cursos en el orden de la solicitud, así la cota por ids es exacta y la poda es mucho más fuerte.
            aggregate(level, -1);
            if (nodePrunable(level)) {
                return;
            }
            if (nodeTied(level)) {
                v = first;
            }
        }
        aggregate(level, v);

        long[] dv = domains[level][v];
        int[] same = equivalent;
        for (int g : order[v]) {
            if ((dv[g >>> 6] & (1L << g)) == 0 || same != null && failedAt[same[g]] == nodeId) {
                continue;
            }
            // Si el primer componente (aditivo o cupo) ya supera a la peor, también los grupos siguientes.
            if (full() && firstExceeds(level, g)) {
                break;
            }
            long before = recorded;
            if (daily != null && !daily.fits(level, g)) {
                if (same != null) {
                    failedAt[same[g]] = nodeId;
                }
                continue;
            }
            apply(level, g);
            chosen[v] = g;
            if (full() && prunable(level, v, g)) {
                undo(g);
                if (same != null) {
                    failedAt[same[g]] = nodeId;
                }
                continue;
            }
            if (!filter(level, v, g)) {
                undo(g);
                if (same != null) {
                    failedAt[same[g]] = nodeId;
                }
                continue;
            }
            assigned[v] = true;
            search(level + 1);
            assigned[v] = false;
            undo(g);
            if (budget.expired() || restart) {
                return;
            }
            if (same != null && recorded == before) {
                failedAt[same[g]] = nodeId;
            }
        }
    }

    /**
     * Busca grupos equivalentes (mismas franjas, sede, cupo y costos) y activa la poda por soporte. Se llama una vez,
     * cuando la búsqueda ya exploró muchos nodos.
     */
    private void enableEquivalence() {
        if (sections.length < stats.minSections) {
            return;
        }
        int m = sections.length;
        long[] campusKey = new long[m];
        long[] seatsKey = new long[m];
        for (int g = 0; g < m; g++) {
            campusKey[g] = campus[g];
            seatsKey[g] = seats[g];
        }
        long[] leadKey = ranking.lead() != null ? cost[0] : new long[m];
        equivalent = Equivalence.classes(order, spans, campusKey, seatsKey, avoidOf, leadKey);
        if (equivalent != null) {
            failedAt = new long[m];
        }
        viable = new long[n][words];
        daysSets = new long[n + 1][n][words];
        daysStored = new boolean[n + 1];
        daysProven = new long[n + 1];
        daysW = new int[n + 1];
        strong = true;
    }

    /**
     * {@code true} si el nodo no tiene nada que encontrar (ver {@link #improvable}). Sin tope diario y sin la lista
     * llena no se revisa (no recorta nada que la verificación hacia adelante no haya recortado ya). Si revisar casi
     * nunca corta, se apaga.
     */
    private boolean cutByLackOfSupport(int level) {
        boolean full = full();
        if (daily == null && !full) {
            return false;
        }
        if (!improvable(level, full)) {
            cuts++;
            return true;
        }
        if (++checks == Equivalence.USEFUL_AFTER && cuts * Equivalence.USEFUL_RATIO < checks) {
            strong = false;
        }
        return false;
    }

    /**
     * Con la lista llena, {@code false} si ninguna combinación de este nodo puede mejorar a la peor (o igualarla en
     * el primer criterio). Se arma, por curso sin asignar, el conjunto de grupos "viables" para el primer criterio
     * (los que aún caben en la cota: costo aditivo, días o cupo) y se descartan los que no tienen un grupo viable
     * compatible en cada otro curso (una pasada) o que no caben en el tope diario con lo que aportan los demás.
     * Si un curso se queda sin ninguno, o el costo mínimo que suman los viables ya pasa de la peor, el nodo no sirve.
     * No toca los dominios de la búsqueda: el resultado y el orden de exploración son los de siempre.
     */
    private boolean improvable(int level, boolean full) {
        // Sin la lista llena cualquier combinación sirve: solo se comprueba que el nodo pueda completarse.
        long worst = full ? top.peek().vector[0] : Long.MAX_VALUE / 4;
        int first = full ? kind[0] : -1;
        boolean additiveFirst = first == LEAD || first == AVOID;
        long slack = 0;
        if (additiveFirst) {
            long sum = 0;
            for (int c = 0; c < n; c++) {
                if (!assigned[c]) {
                    sum += minAdd[c][0];
                }
            }
            slack = worst - value[level][0] - sum;
            if (slack < 0) {
                return false;
            }
        }
        for (int c = 0; c < n; c++) {
            if (assigned[c]) {
                continue;
            }
            long[] bits = viable[c];
            long[] d = domains[level][c];
            for (int w = 0; w < words; w++) {
                long x = d[w];
                long keep = x;
                while (x != 0) {
                    int g = (w << 6) + Long.numberOfTrailingZeros(x);
                    x &= x - 1;
                    boolean ok = switch (first) {
                        case LEAD, AVOID -> cost[0][g] - minAdd[c][0] <= slack;
                        case DAYS_KIND -> Integer.bitCount(mask[level] | dayMask[g]) <= worst;
                        case SEATS -> -(long) Math.min(minSeats[level], seats[g]) <= worst;
                        default -> true;
                    };
                    if (!ok) {
                        keep &= ~(1L << g);
                    }
                }
                bits[w] = keep;
            }
        }
        if (daily != null) {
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
        long total = 0;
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
                        conf = conflicts[g] = ConflictRows.of(g, spans, courseOf, words, stats);
                    }
                    if (!hasViableSupport(c, conf, viable)) {
                        bits[w] &= ~(1L << g);
                    } else if (additiveFirst && cost[0][g] < min) {
                        min = cost[0][g];
                    } else if (!additiveFirst) {
                        min = 0;
                    }
                }
            }
            if (min == Long.MAX_VALUE) {
                return false;
            }
            total += min;
        }
        return !additiveFirst || value[level][0] + total <= worst;
    }

    private boolean hasViableSupport(int c, long[] conf, long[][] sets) {
        for (int o = 0; o < n; o++) {
            if (assigned[o] || o == c) {
                continue;
            }
            long[] other = sets[o];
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

    /**
     * Para cada curso sin asignar, lo mínimo (o máximo) que sus grupos del dominio actual aportan a cada
     * componente: menor costo aditivo, mayor cupo y menos días. Una pasada por los dominios por nodo.
     */
    private void scanDomains(int level) {
        if (!needRemaining) {
            return;
        }
        for (int c = 0; c < n; c++) {
            if (assigned[c]) {
                continue;
            }
            long[] mins = minAdd[c];
            for (int a = 0; a < additive.length; a++) {
                mins[a] = Long.MAX_VALUE;
            }
            long maxSeat = Long.MIN_VALUE;
            long minDays = Long.MAX_VALUE;
            long[] d = domains[level][c];
            for (int w = 0; w < words; w++) {
                long bits = d[w];
                while (bits != 0) {
                    int g = (w << 6) + Long.numberOfTrailingZeros(bits);
                    bits &= bits - 1;
                    for (int a = 0; a < additive.length; a++) {
                        mins[a] = Math.min(mins[a], cost[additive[a]][g]);
                    }
                    if (seatsAt >= 0) {
                        maxSeat = Math.max(maxSeat, seats[g]);
                    }
                    if (daysAt >= 0) {
                        minDays = Math.min(minDays, Integer.bitCount(dayMask[g]));
                    }
                }
            }
            bestSeats[c] = maxSeat;
            fewestDays[c] = minDays;
        }
    }

    /**
     * Lo que los cursos sin asignar, salvo {@code v}, aportarán como mínimo a cada componente (ver la
     * documentación de la clase), a partir de {@link #scanDomains}.
     */
    private void aggregate(int level, int v) {
        long[] rem = remaining[level];
        Arrays.fill(rem, 0);
        Arrays.fill(fill[level], 0);
        if (seatsAt >= 0) {
            rem[seatsAt] = Long.MAX_VALUE;
        }
        if (!needRemaining) {
            return;
        }
        for (int c = 0; c < n; c++) {
            if (assigned[c] || c == v) {
                continue;
            }
            for (int a = 0; a < additive.length; a++) {
                rem[additive[a]] += minAdd[c][a];
            }
            if (seatsAt >= 0) {
                rem[seatsAt] = Math.min(rem[seatsAt], bestSeats[c]);
            }
            if (daysAt >= 0) {
                rem[daysAt] = Math.max(rem[daysAt], fewestDays[c]);
            }
            if (gapsAt >= 0) {
                for (int day = 0; day < DAYS; day++) {
                    fill[level][day] += maxDayMinutes[c][day];
                }
            }
        }
    }

    /** La cota de días {@code b} subida a lo que se probó para el nodo ({@link #daysProven}), sin pasar de la peor. */
    private long provenDays(int level, int i, long b) {
        return daysProven == null ? b : Math.max(b, Math.min(Math.max(daysProven[level], daysFloor), top.peek().vector[i]));
    }

    /**
     * Como {@link #nodeBound} pero con la cota de días subida a lo que se probó para el nodo. Solo sirve para podar: la
     * decisión de ramificar por ids ({@link #nodeTied}) sigue usando la cota sin subir, para no cambiar el orden de búsqueda.
     */
    private long provenBound(int level, int i) {
        long b = nodeBound(level, i);
        return kind[i] == DAYS_KIND ? provenDays(level, i, b) : b;
    }

    /** Cota inferior del componente {@code i} del nodo (sin elegir aún el siguiente grupo), a partir de {@link #aggregate}. */
    private long nodeBound(int level, int i) {
        return switch (kind[i]) {
            case LEAD, AVOID -> value[level][i] + remaining[level][i];
            case DAYS_KIND -> Math.max(value[level][i], remaining[level][i]);
            case SEATS -> -Math.min(minSeats[level], remaining[level][i]);
            case GAPS -> {
                long sum = 0;
                for (int d = 0; d < DAYS; d++) {
                    sum += Math.max(0, gapOf(d) - fillAt(level, d));
                }
                yield sum;
            }
            default -> value[level][i];
        };
    }

    /**
     * {@code true} si se prueba que ninguna combinación del nodo usa menos de {@code w} días con clase (la {@code w} es
     * la de la peor de las {@code k}). La cota barata de días ({@link #aggregate}) casi nunca llega a eso: un grupo
     * cualquiera siempre cabe "en menos días" si se ignoran los cruces y el tope diario. Aquí se arma, por curso sin
     * asignar, el conjunto de grupos que caben en {@code w - 1} días con los ya elegidos y en el tope diario (con lo
     * menos que aportan los demás cursos, como {@link DailyLimit}), y se descartan los que no tienen un grupo así
     * compatible en cada otro curso (una pasada, como {@link #improvable}). Si algún curso se queda sin ninguno, no hay
     * combinación con menos de {@code w} días. Los conjuntos que quedan ({@code daysSets}) contienen a los de cualquier
     * hijo del nodo, y {@link #childNoDaysBelow} parte de ellos. Solo con la poda de la cola activa (usa sus arreglos).
     */
    private boolean noDaysBelow(int level, int w) {
        int limit = w - 1;
        long[][] sets = daysSets[level];
        daysStored[level] = false;
        for (int c = 0; c < n; c++) {
            if (assigned[c]) {
                continue;
            }
            long[] bits = sets[c];
            long[] d = domains[level][c];
            long any = 0;
            for (int word = 0; word < words; word++) {
                long x = d[word];
                long keep = x;
                while (x != 0) {
                    int g = (word << 6) + Long.numberOfTrailingZeros(x);
                    x &= x - 1;
                    if (Integer.bitCount(mask[level] | dayMask[g]) > limit) {
                        keep &= ~(1L << g);
                    }
                }
                bits[word] = keep;
                any |= keep;
            }
            if (any == 0) {
                return true;
            }
        }
        if (daily != null) {
            daily.begin();
            for (int c = 0; c < n; c++) {
                if (!assigned[c] && !daily.restrictAt(level, sets[c])) {
                    return true;
                }
            }
            if (!daily.feasibleAt(level)) {
                return true;
            }
        }
        for (int c = 0; c < n; c++) {
            if (assigned[c]) {
                continue;
            }
            long[] bits = sets[c];
            long any = 0;
            for (int word = 0; word < words; word++) {
                long x = bits[word];
                while (x != 0) {
                    int g = (word << 6) + Long.numberOfTrailingZeros(x);
                    x &= x - 1;
                    long[] conf = conflicts[g];
                    if (conf == null) {
                        conf = conflicts[g] = ConflictRows.of(g, spans, courseOf, words, stats);
                    }
                    if (!hasViableSupport(c, conf, sets)) {
                        bits[word] &= ~(1L << g);
                    }
                }
                any |= bits[word];
            }
            if (any == 0) {
                return true;
            }
        }
        daysStored[level] = true;
        daysW[level] = w;
        return false;
    }

    /** Días con clase en algún grupo del problema (un bit por día). */
    private int presentDays() {
        int present = 0;
        for (int g = 0; g < sections.length; g++) {
            present |= dayMask[g];
        }
        return present;
    }

    /** Copia en {@code to} los grupos de {@code from} cuyos días caben en {@code allowed}; devuelve cuántos son. */
    private int copyWithin(long[] from, long[] to, int allowed) {
        int count = 0;
        for (int i = 0; i < words; i++) {
            long x = from[i];
            long keep = x;
            while (x != 0) {
                int g = (i << 6) + Long.numberOfTrailingZeros(x);
                x &= x - 1;
                if ((dayMask[g] & ~allowed) != 0) {
                    keep &= ~(1L << g);
                }
            }
            to[i] = keep;
            count += Long.bitCount(keep);
        }
        return count;
    }

    /**
     * Prueba, desde la raíz, que ninguna combinación usa menos de {@code w} días: para cada conjunto de {@code w - 1} días
     * (de los que alguna clase usa) se busca una combinación con todos los grupos dentro de él (verificación hacia adelante
     * con el tope diario). Si ninguno la tiene, toda combinación usa al menos {@code w} días. Es una búsqueda aparte: no
     * cuenta nodos de la principal ni toca su estado. {@code false} también si el tiempo se agotó antes de decidir.
     */
    private boolean proveDaysFloor(int w) {
        int present = presentDays();
        if (w <= 1 || Integer.bitCount(present) <= w - 1) {
            return false;
        }
        if (floorDomains == null) {
            floorDomains = new long[n + 1][n][words];
            floorDaily = daily != null ? new DailyLimit(dailyCap, sections, n) : null;
            floorAssigned = new boolean[n];
        }
        for (int set = present; ; set = (set - 1) & present) {
            if (Integer.bitCount(set) == w - 1) {
                for (int c = 0; c < n; c++) {
                    copyWithin(domains[0][c], floorDomains[0][c], set);
                }
                Arrays.fill(floorAssigned, false);
                if (floorSearch(0)) {
                    return false;
                }
            }
            if (set == 0) {
                return true;
            }
        }
    }

    /**
     * Sigue la búsqueda tras probar que ninguna combinación usa menos de {@code layerDays} días (y con la lista llena, así que
     * las {@code k} mejores usan exactamente esos días): conserva lo guardado (que ya da una peor con la que podar desde el primer
     * nodo) y recorre, uno por uno, los conjuntos de
     * {@code layerDays} días con los grupos que caben en ellos. Cada combinación con esos días cae en un solo conjunto, y las de
     * más días no pueden entrar (la peor de las {@code k} ya usaba {@code layerDays}); las de menos días no existen (el piso: por eso
     * no hace falta exigir "exactamente" esos días al guardar). Con los dominios reducidos a un conjunto,
     * la verificación hacia adelante y las cotas de huecos y costo podan mucho más que con todos los grupos.
     */
    private void searchByDaySets() {
        restart = false;
        layered = true;
        daysFloor = layerDays;
        long[][] root = new long[n][];
        for (int c = 0; c < n; c++) {
            root[c] = domains[0][c].clone();
        }
        // Los conjuntos con más grupos primero: llenan la lista con combinaciones buenas y la poda empieza antes.
        List<int[]> sets = new ArrayList<>();
        int present = presentDays();
        for (int set = present; ; set = (set - 1) & present) {
            if (Integer.bitCount(set) == layerDays) {
                int total = 0;
                boolean empty = false;
                for (int c = 0; c < n && !empty; c++) {
                    int in = copyWithin(root[c], domains[0][c], set);
                    empty = in == 0;
                    total += in;
                }
                if (!empty) {
                    sets.add(new int[] {set, total});
                }
            }
            if (set == 0) {
                break;
            }
        }
        sets.sort((a, b) -> Integer.compare(b[1], a[1]));
        for (int[] entry : sets) {
            for (int c = 0; c < n; c++) {
                copyWithin(root[c], domains[0][c], entry[0]);
            }
            search(0);
            if (budget.expired()) {
                return;
            }
        }
    }

    /** {@code true} si hay una combinación completa con los dominios {@code floorDomains[level]} (o no se pudo decidir). */
    private boolean floorSearch(int level) {
        if (budget.expired()) {
            return true;
        }
        if (level == n) {
            return true;
        }
        boolean[] done = floorAssigned;
        int v = -1;
        int best = Integer.MAX_VALUE;
        for (int c = 0; c < n; c++) {
            if (done[c]) {
                continue;
            }
            int card = 0;
            for (long x : floorDomains[level][c]) {
                card += Long.bitCount(x);
            }
            if (card == 0) {
                return false;
            }
            if (card < best) {
                best = card;
                v = c;
            }
        }
        long[] dv = floorDomains[level][v];
        for (int i = 0; i < words; i++) {
            long x = dv[i];
            while (x != 0) {
                int g = (i << 6) + Long.numberOfTrailingZeros(x);
                x &= x - 1;
                if (floorDaily != null && !floorDaily.fits(level, g)) {
                    continue;
                }
                long[] conf = conflicts[g];
                if (conf == null) {
                    conf = conflicts[g] = ConflictRows.of(g, spans, courseOf, words, stats);
                }
                if (floorDaily != null) {
                    floorDaily.begin();
                }
                boolean ok = true;
                for (int c = 0; c < n && ok; c++) {
                    if (done[c] || c == v) {
                        continue;
                    }
                    long[] from = floorDomains[level][c];
                    long[] to = floorDomains[level + 1][c];
                    long any = 0;
                    for (int w = 0; w < words; w++) {
                        long y = from[w] & ~conf[w];
                        to[w] = y;
                        any |= y;
                    }
                    ok = any != 0 && (floorDaily == null || floorDaily.restrict(level, to));
                }
                if (ok && floorDaily != null) {
                    ok = floorDaily.feasible(level);
                }
                if (!ok) {
                    continue;
                }
                done[v] = true;
                boolean found = floorSearch(level + 1);
                done[v] = false;
                if (found) {
                    return true;
                }
            }
        }
        return false;
    }

    /** {@code true} si la cota de cada componente del nodo (sin elegir aún el siguiente grupo) es igual a la de la peor. */
    private boolean nodeTied(int level) {
        Entry worst = top.peek();
        for (int i = 0; i < nv; i++) {
            if (nodeBound(level, i) != worst.vector[i]) {
                return false;
            }
        }
        return true;
    }

    /**
     * {@code true} si ninguna combinación de este nodo puede ser mejor que la peor de las {@code k}: la cota de su
     * vector (con los dominios ya filtrados, así que es más justa que la del padre) es mayor, o igual y con ids no menores.
     * Requiere {@code aggregate(level, -1)}.
     *
     * <p>Si en el criterio de días la cota queda por debajo de la peor, el nodo solo se corta si no hay forma de
     * empatar en días y mejorar en el resto (lo barato se mira primero) y además se prueba que ninguna combinación
     * del nodo usa menos días ({@link #noDaysBelow}).
     */
    private boolean nodePrunable(int level) {
        Entry worst = top.peek();
        for (int i = 0; i < nv; i++) {
            long b = provenBound(level, i);
            long w = worst.vector[i];
            if (b == w) {
                continue;
            }
            if (b > w) {
                return true;
            }
            if (kind[i] == DAYS_KIND && viable != null) {
                // Se intenta siempre: aunque el nodo se salve, lo que queda de la prueba acota a sus hijos.
                boolean cannotTie = !canTie(level, i + 1);
                if (noDaysBelow(level, (int) w)) {
                    daysProven[level] = w;
                    return cannotTie;
                }
                return false;
            }
            return false;
        }
        return !canBeatByIds(level);
    }

    /** {@code true} si, con todos los criterios hasta {@code from} empatados con la peor, aún se puede igualarla o mejorarla. */
    private boolean canTie(int level, int from) {
        Entry worst = top.peek();
        for (int i = from; i < nv; i++) {
            long b = provenBound(level, i);
            long w = worst.vector[i];
            if (b != w) {
                return b < w;
            }
        }
        return canBeatByIds(level);
    }

    /** Con todos los criterios empatados, {@code true} si los ids no descartan el nodo (cota con el menor id posible de cada curso). */
    private boolean canBeatByIds(int level) {
        Entry worst = top.peek();
        for (int c = 0; c < n; c++) {
            int lower = assigned[c] ? rank[chosen[c]] : minRank(domains[level][c], byRank[c]);
            int w = rank[worst.chosen[c]];
            if (lower != w) {
                return lower < w;
            }
        }
        return false;
    }

    /** {@code true} si la cota del primer componente con {@code g} ya es mayor que la de la peor. */
    private boolean firstExceeds(int level, int g) {
        long bound;
        switch (kind[0]) {
            case LEAD, AVOID -> bound = value[level][0] + cost[0][g] + remaining[level][0];
            case SEATS -> bound = -Math.min(Math.min(minSeats[level], seats[g]), remaining[level][0]);
            default -> {
                return false;
            }
        }
        return bound > top.peek().vector[0];
    }

    /** Estado del siguiente nivel tras elegir {@code g}: valores parciales, días, cupo y clases por día. */
    private void apply(int level, int g) {
        long[] now = value[level];
        long[] next = value[level + 1];
        int newMask = mask[level] | dayMask[g];
        int newSeats = seatsAt >= 0 ? Math.min(minSeats[level], seats[g]) : minSeats[level];
        mask[level + 1] = newMask;
        minSeats[level + 1] = newSeats;
        for (int i = 0; i < nv; i++) {
            switch (kind[i]) {
                case LEAD, AVOID -> next[i] = now[i] + cost[i][g];
                case DAYS_KIND -> next[i] = Integer.bitCount(newMask);
                case SEATS -> next[i] = -(long) newSeats;
                default -> {
                    // Huecos y cambios de sede: abajo, con las clases por día.
                }
            }
        }
        if (needStruct) {
            insert(g);
            if (gapsAt >= 0) {
                next[gapsAt] = now[gapsAt] + gapDelta;
            }
            if (campusAt >= 0) {
                next[campusAt] = now[campusAt] + changeDelta;
            }
        }
    }

    private void undo(int g) {
        if (!needStruct) {
            return;
        }
        WeekSpans w = spans[g];
        for (int i = 0; i < w.count(); i++) {
            int s = w.start(i);
            int d = Metrics.dayOf(s);
            int c = count[d];
            int[] st = starts[d];
            int p = 0;
            while (st[p] != s) {
                p++;
            }
            System.arraycopy(st, p + 1, st, p, c - p - 1);
            System.arraycopy(ends[d], p + 1, ends[d], p, c - p - 1);
            System.arraycopy(campuses[d], p + 1, campuses[d], p, c - p - 1);
            count[d] = c - 1;
            busy[d] -= w.end(i) - s;
        }
    }

    /**
     * Minutos que aún pueden agregar los cursos restantes al día {@code d}: los que dictan sus grupos, sin pasar de lo
     * que queda del tope diario (la clase que se agrega no puede hacer pasar el día del tope).
     */
    private long fillAt(int level, int d) {
        long f = fill[level][d];
        return dailyCap > 0 ? Math.min(f, Math.max(0, dailyCap - busy[d])) : f;
    }

    /** Hueco del día: rango de las clases menos los minutos de clase. */
    private long gapOf(int d) {
        int c = count[d];
        return c < 2 ? 0 : ends[d][c - 1] - starts[d][0] - busy[d];
    }

    /** Inserta las clases del grupo en su día y deja en {@code gapDelta} y {@code changeDelta} lo que cambió. */
    private void insert(int g) {
        WeekSpans w = spans[g];
        int campusId = campus[g];
        long gaps = 0;
        long changes = 0;
        for (int i = 0; i < w.count(); i++) {
            int s = w.start(i);
            int e = w.end(i);
            int d = Metrics.dayOf(s);
            long before = gapOf(d);
            int c = count[d];
            int[] st = starts[d];
            int p = c;
            while (p > 0 && st[p - 1] > s) {
                p--;
            }
            System.arraycopy(st, p, st, p + 1, c - p);
            System.arraycopy(ends[d], p, ends[d], p + 1, c - p);
            System.arraycopy(campuses[d], p, campuses[d], p + 1, c - p);
            st[p] = s;
            ends[d][p] = e;
            campuses[d][p] = campusId;
            count[d] = c + 1;
            busy[d] += e - s;
            int[] cp = campuses[d];
            boolean prev = p > 0;
            boolean next = p < c;
            if (prev && cp[p - 1] != campusId) {
                changes++;
            }
            if (next && cp[p + 1] != campusId) {
                changes++;
            }
            if (prev && next && cp[p - 1] != cp[p + 1]) {
                changes--;
            }
            gaps += gapOf(d) - before;
        }
        gapDelta = gaps;
        changeDelta = changes;
    }

    /** Cota inferior del componente {@code i} para el nodo con {@code g} ya aplicado. */
    private long bound(int level, int i) {
        return switch (kind[i]) {
            case LEAD, AVOID -> value[level + 1][i] + remaining[level][i];
            case DAYS_KIND -> provenDays(level, i, Math.max(value[level + 1][i], remaining[level][i]));
            case SEATS -> -Math.min(minSeats[level + 1], remaining[level][i]);
            case GAPS -> {
                long sum = 0;
                for (int d = 0; d < DAYS; d++) {
                    sum += Math.max(0, gapOf(d) - fillAt(level, d));
                }
                yield sum;
            }
            default -> value[level + 1][i];
        };
    }

    /**
     * {@code true} si ninguna combinación de este nodo puede ser mejor que la peor de las {@code k} halladas:
     * su vector de cotas es mayor, o igual y con ids no menores.
     */
    private boolean prunable(int level, int v, int g) {
        Entry worst = top.peek();
        for (int i = 0; i < nv; i++) {
            long b = bound(level, i);
            long w = worst.vector[i];
            if (b != w) {
                if (b > w) {
                    return true;
                }
                // Días por debajo de la peor: el hijo solo sirve si puede mejorar en días o empatar y mejorar el resto.
                return kind[i] == DAYS_KIND && daysStored != null && daysStored[level] && w <= daysW[level]
                        && !childCanTie(level, v, g, i + 1) && childNoDaysBelow(level, v, g, (int) w);
            }
        }
        return !childCanBeatByIds(level, v, g);
    }

    /** Con los criterios hasta {@code from} empatados con la peor, {@code true} si el hijo aún puede igualarla o mejorarla. */
    private boolean childCanTie(int level, int v, int g, int from) {
        Entry worst = top.peek();
        for (int i = from; i < nv; i++) {
            long b = bound(level, i);
            long w = worst.vector[i];
            if (b != w) {
                return b < w;
            }
        }
        return childCanBeatByIds(level, v, g);
    }

    /** Con todos los criterios empatados, {@code true} si los ids no descartan el hijo (cota con el menor id posible de cada curso). */
    private boolean childCanBeatByIds(int level, int v, int g) {
        Entry worst = top.peek();
        for (int c = 0; c < n; c++) {
            int lower;
            if (c == v) {
                lower = rank[g];
            } else if (assigned[c]) {
                lower = rank[chosen[c]];
            } else {
                lower = minRank(domains[level][c], byRank[c]);
            }
            int w = rank[worst.chosen[c]];
            if (lower != w) {
                return lower < w;
            }
        }
        return false;
    }

    /**
     * Como {@link #noDaysBelow} pero para el hijo que elige {@code g} para {@code v}, antes de crearlo: parte de los grupos
     * que el padre ya dejó como viables (que caben en menos de {@code w} días y tienen soporte), les quita los que chocan con
     * {@code g} y vuelve a exigir los días con los de {@code g}. Como esos conjuntos contienen a los del hijo, si algún
     * curso se queda sin grupos tampoco hay combinación del hijo con menos de {@code w} días. Requiere que
     * {@code apply(level, g)} ya se haya hecho (días y carga del tope) y que el padre tenga sus conjuntos
     * ({@code daysStored[level]} con una {@code w} no menor).
     */
    private boolean childNoDaysBelow(int level, int v, int g, int w) {
        int limit = w - 1;
        int next = level + 1;
        long[][] sets = daysSets[next];
        long[][] parent = daysSets[level];
        long[] conf = conflicts[g];
        if (conf == null) {
            conf = conflicts[g] = ConflictRows.of(g, spans, courseOf, words, stats);
        }
        int maskNow = mask[next];
        assigned[v] = true;
        try {
            for (int c = 0; c < n; c++) {
                if (assigned[c]) {
                    continue;
                }
                long[] bits = sets[c];
                long[] up = parent[c];
                long any = 0;
                for (int word = 0; word < words; word++) {
                    long x = up[word] & ~conf[word];
                    long keep = x;
                    while (x != 0) {
                        int h = (word << 6) + Long.numberOfTrailingZeros(x);
                        x &= x - 1;
                        if (Integer.bitCount(maskNow | dayMask[h]) > limit) {
                            keep &= ~(1L << h);
                        }
                    }
                    bits[word] = keep;
                    any |= keep;
                }
                if (any == 0) {
                    return true;
                }
            }
            if (daily != null) {
                daily.begin();
                for (int c = 0; c < n; c++) {
                    if (!assigned[c] && !daily.restrictAt(next, sets[c])) {
                        return true;
                    }
                }
                if (!daily.feasibleAt(next)) {
                    return true;
                }
            }
            for (int c = 0; c < n; c++) {
                if (assigned[c]) {
                    continue;
                }
                long[] bits = sets[c];
                long any = 0;
                for (int word = 0; word < words; word++) {
                    long x = bits[word];
                    while (x != 0) {
                        int h = (word << 6) + Long.numberOfTrailingZeros(x);
                        x &= x - 1;
                        long[] row = conflicts[h];
                        if (row == null) {
                            row = conflicts[h] = ConflictRows.of(h, spans, courseOf, words, stats);
                        }
                        if (!hasViableSupport(c, row, sets)) {
                            bits[word] &= ~(1L << h);
                        }
                    }
                    any |= bits[word];
                }
                if (any == 0) {
                    return true;
                }
            }
            return false;
        } finally {
            assigned[v] = false;
        }
    }

    private int minRank(long[] domain, int[] byRank) {
        for (int g : byRank) {
            if ((domain[g >>> 6] & (1L << g)) != 0) {
                return rank[g];
            }
        }
        throw new IllegalStateException("dominio vacío");
    }

    /** Forward checking: dominios del siguiente nivel sin los grupos que chocan con {@code g}. */
    private boolean filter(int level, int v, int g) {
        long[] conf = conflicts[g];
        if (conf == null) {
            conf = conflicts[g] = ConflictRows.of(g, spans, courseOf, words, stats);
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

    private void record() {
        if (layered) {
            // La lista conserva lo hallado antes de pasar a los conjuntos de días: esa combinación puede volver a aparecer. Cuenta
            // como guardada: los grupos equivalentes que vienen después no se pueden descartar por "este subárbol no dio nada".
            for (Entry e : top) {
                if (Arrays.equals(e.chosen, chosen)) {
                    recorded++;
                    return;
                }
            }
        }
        long[] vector = value[n].clone();
        Entry entry = new Entry(vector, chosen.clone());
        if (enableAt != Long.MAX_VALUE) {
            enableAt = stats.nodes + Math.min(stats.equivalenceAfter, 1L << 40);
        }
        if (!full()) {
            recorded++;
            top.add(entry);
        } else if (compare(entry, top.peek()) < 0) {
            recorded++;
            top.poll();
            top.add(entry);
        }
    }
}
