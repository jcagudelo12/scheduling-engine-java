package sched.solver;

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
 * <p><b>Tramos</b> (ADR 0025). Con grupos que no duran todo el periodo, huecos y cambios de sede valen lo del peor
 * tramo y se llevan en {@link SegmentDays}, que explica por qué sus cotas siguen siendo inferiores. Días, costos
 * aditivos y cupo no dependen de las fechas.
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
 * los grupos viables para el primer criterio ({@link ViableSupport}); ninguna cambia el resultado, que es único.
 *
 * <p><b>El criterio de días en la cola.</b> Si la cota de días de un nodo queda por debajo de la de la peor (casi
 * siempre: la cota barata ignora los cruces y el tope diario), la comparación lexicográfica se detiene ahí y las
 * cotas de los criterios siguientes (huecos, costo, ids) nunca cortan nada, aunque ninguna combinación del nodo pueda
 * mejorar los días de la peor. Con la cola activa, el nodo (y cada hijo, antes de crearlo) se corta si dos cosas se
 * cumplen: (1) no hay forma de empatar los días y mejorar el resto, mirando las cotas de lo que sigue; (2) se prueba
 * que ninguna combinación usa menos días ({@link DayProof#noDaysBelow}). Es exacto: solo descarta nodos donde ninguna combinación
 * puede ser mejor que la peor, o igual a ella con ids menores.
 *
 * <p><b>El piso de días y la búsqueda por conjuntos de días.</b> Con los días como primer criterio, la cola larga activa y la
 * lista llena, se prueba una vez ({@link DaySets#proveFloor}) que ninguna combinación usa menos días que la peor guardada: para cada
 * conjunto de {@code w - 1} días con clase se busca, aparte y con los grupos que caben en él, una combinación completa; si ninguno la
 * tiene, el mínimo de días de todo el problema es {@code w}. Con eso las {@code k} mejores usan exactamente {@code w} días, y la
 * búsqueda sigue, conservando las {@code k} halladas, conjunto por conjunto de {@code w} días ({@link #searchByDaySets}), cada uno con los dominios reducidos a
 * los grupos que caben en él, y con los días siempre empatados con la peor. Es exacta: toda combinación con {@code w} días cae en un
 * solo conjunto, las de más días no pueden mejorar a la peor y no hay de menos. Ver ADR 0021.
 *
 * <p>Estado incremental por nivel (sin asignar memoria en el bucle): valores parciales, máscara de días y
 * cupo mínimo por nivel; y, si hay huecos o cambios de sede, las clases elegidas de cada día en arreglos
 * ordenados que se actualizan al probar un grupo y se deshacen al volver.
 *
 * <p><b>Reparto.</b> Aquí quedan el recorrido del árbol y su estado incremental. Lo demás está aparte:
 * {@link RankingTables} (lo que se arma una vez por solicitud), {@link UnassignedCourses} (lo que aportarán los cursos sin asignar),
 * {@link RankedTop} (las {@code k} mejores y la respuesta), {@link ViableSupport} y {@link DayProof} (podas de la cola
 * larga), {@link DaySets} (el piso de días) y {@link ConflictRows} (cruces y forward checking).
 */
final class RankedSearch {

    private static final int DAYS = RankingTables.DAYS;

    private static final int LEAD = RankingTables.LEAD;
    private static final int AVOID = RankingTables.AVOID;
    private static final int DAYS_KIND = RankingTables.DAYS_KIND;
    private static final int GAPS = RankingTables.GAPS;
    private static final int SEATS = RankingTables.SEATS;

    private final int n;
    private final int words;
    private final int nv;
    private final Ranking ranking;
    private final Section[] sections;
    private final WeekSpans[] spans;
    private final ConflictRows conflicts;
    private final int[] rank;
    private final int[][] order;
    private final int[][] byRank;
    private final long[][][] domains;
    private final int[] chosen;
    private final boolean[] assigned;
    private final ForwardCheckingSolver.Stats stats;
    private final Budget budget;
    /** Lo que se arma una vez a partir de los criterios. */
    private final RankingTables tables;
    /** Tope de minutos de clase por día; null si no hay. */
    private final DailyLimit daily;

    /** Tipo de cada componente del vector. */
    private final int[] kind;
    /** Costo de cada grupo en los componentes aditivos (null en los demás). */
    private final long[][] cost;
    private final long[] avoidOf;
    private final int[] seats;
    private final int[] dayMask;
    private final int[] campus;
    /** Tope de minutos de clase por día; 0 si no hay. */
    private final int dailyCap;
    private final int daysAt;
    private final int gapsAt;
    private final int seatsAt;
    private final int campusAt;
    private final boolean needStruct;
    /** Fechas de los grupos; null si ningún candidato las tiene. */
    private final Segments segments;
    /** Huecos y cambios de sede por tramo; null si la semana es una sola (entonces se usan los arreglos de abajo). */
    private final SegmentDays segmentDays;

    // Estado por nivel.
    private final long[][] value;
    private final int[] mask;
    private final int[] minSeats;
    private final long[][] remaining;
    private final long[][] fill;
    /** Lo que aportarán los cursos sin asignar: llena {@code remaining} y {@code fill}. */
    private final UnassignedCourses unassigned;

    // Clases elegidas por día, ordenadas por inicio (solo con huecos o cambios de sede).
    private final int[][] starts;
    private final int[][] ends;
    private final int[][] campuses;
    private final int[] count = new int[DAYS];
    private final long[] busy = new long[DAYS];
    private long gapDelta;
    private long changeDelta;

    /** Las mejores combinaciones halladas. */
    private final RankedTop best;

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
    private final SupportPayoff payoff = new SupportPayoff();
    /** Poda por soporte y prueba de días del nodo: null hasta que se activan las podas de la cola larga. */
    private ViableSupport support;
    private DayProof dayProof;
    /** La {@code w} para la que ya se intentó la prueba global (0 = ninguna). */
    private int floorTriedFor;
    /** Se probó el piso de días y hay que seguir por conjuntos de días ({@link #searchByDaySets}). */
    private boolean restart;
    /** Se está buscando por conjuntos de días ({@link #searchByDaySets}): no se vuelve a intentar la prueba. */
    private boolean layered;
    /** Días de cada conjunto de la búsqueda por conjuntos: el piso probado, que es lo que usan las {@code k} mejores. */
    private int layerDays;
    /** La prueba del piso de días y sus conjuntos; null hasta que hace falta. */
    private DaySets daySetsFloor;

    RankedSearch(
            Problem problem,
            Section[] sections,
            int[] courseOf,
            Segments segments,
            ForwardCheckingSolver.Stats stats,
            Budget budget) {
        this.segments = segments;
        this.ranking = problem.ranking();
        this.n = problem.courses().size();
        this.sections = sections;
        this.stats = stats;
        this.budget = budget;
        this.enableAt = stats.equivalenceAfter;
        this.dailyCap = problem.maxDayMinutes();
        this.daily = problem.maxDayMinutes() > 0
                ? DailyLimit.of(problem.maxDayMinutes(), sections, n, segments)
                : null;
        tables = new RankingTables(problem, sections, courseOf, stats);
        this.nv = tables.nv;
        kind = tables.kind;
        daysAt = tables.daysAt;
        gapsAt = tables.gapsAt;
        seatsAt = tables.seatsAt;
        campusAt = tables.campusAt;
        needStruct = tables.needStruct;
        cost = tables.cost;
        avoidOf = tables.avoidOf;
        seats = tables.seats;
        dayMask = tables.dayMask;
        campus = tables.campus;
        starts = needStruct ? new int[DAYS][tables.dayCapacity] : null;
        ends = needStruct ? new int[DAYS][tables.dayCapacity] : null;
        campuses = needStruct ? new int[DAYS][tables.dayCapacity] : null;
        words = tables.groups.words;
        spans = tables.groups.spans;
        rank = tables.groups.rank;
        order = tables.order;
        byRank = tables.byRank;
        domains = tables.groups.domains();
        conflicts = new ConflictRows(spans, courseOf, words, stats, segments);
        segmentDays = needStruct && segments != null && segments.split
                ? new SegmentDays(segments, spans, campus, tables.dayCapacity, dailyCap)
                : null;
        chosen = new int[n];
        assigned = new boolean[n];
        value = new long[n + 1][nv];
        mask = new int[n + 1];
        minSeats = new int[n + 1];
        minSeats[0] = Integer.MAX_VALUE;
        unassigned = new UnassignedCourses(tables, domains, assigned);
        remaining = unassigned.remaining;
        fill = unassigned.fill;
        best = new RankedTop(problem.maxResults(), rank);
    }

    SearchResult run() {
        search(0);
        if (restart) {
            searchByDaySets();
        }
        return best.result(ranking, sections, avoidOf, !budget.cut(), stats.nodes);
    }

    private void search(int level) {
        if (budget.expired()) {
            return;
        }
        stats.nodes++;
        if (dayProof != null) {
            dayProof.enter(level);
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
        if (strong && !layered && kind[0] == DAYS_KIND && best.full()) {
            int w = (int) best.worst().vector[0];
            if (w != floorTriedFor) {
                floorTriedFor = w;
                if (daySetsFloor == null) {
                    daySetsFloor = new DaySets(n, words, dayMask, conflicts, sections, dailyCap, segments, budget);
                }
                if (daySetsFloor.proveFloor(domains[0], w)) {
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
        unassigned.scan(level);
        if (strong && cutByLackOfSupport(level)) {
            return;
        }
        if (best.full()) {
            // Si ya ni el mejor caso de este nodo mejora a la peor, solo queda decidir por ids: se asignan los
            // cursos en el orden de la solicitud, así la cota por ids es exacta y la poda es mucho más fuerte.
            unassigned.aggregate(level, -1);
            if (nodePrunable(level)) {
                return;
            }
            if (nodeTied(level)) {
                v = first;
            }
        }
        unassigned.aggregate(level, v);

        long[] dv = domains[level][v];
        int[] same = equivalent;
        for (int g : order[v]) {
            if ((dv[g >>> 6] & (1L << g)) == 0 || same != null && failedAt[same[g]] == nodeId) {
                continue;
            }
            // Si el primer componente (aditivo o cupo) ya supera a la peor, también los grupos siguientes.
            if (best.full() && firstExceeds(level, g)) {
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
            if (best.full() && prunable(level, v, g)) {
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
        equivalent = segments != null
                ? Equivalence.classes(order, spans, campusKey, seatsKey, avoidOf, leadKey, segments.dateKeys())
                : Equivalence.classes(order, spans, campusKey, seatsKey, avoidOf, leadKey);
        if (equivalent != null) {
            failedAt = new long[m];
        }
        support = new ViableSupport(tables, value, mask, minSeats, unassigned.minAdd, domains, assigned, conflicts, daily, best);
        dayProof = new DayProof(words, dayMask, mask, domains, assigned, conflicts, daily);
        strong = true;
    }

    /**
     * {@code true} si el nodo no tiene nada que encontrar (ver {@link ViableSupport#improvable}). Sin tope diario y sin la lista
     * llena no se revisa (no recorta nada que la verificación hacia adelante no haya recortado ya). Si revisar casi
     * nunca corta, se apaga.
     */
    private boolean cutByLackOfSupport(int level) {
        boolean full = best.full();
        if (daily == null && !full) {
            return false;
        }
        if (!support.improvable(level, full)) {
            payoff.cut();
            return true;
        }
        if (payoff.passedWithoutPayingOff()) {
            strong = false;
        }
        return false;
    }

    /** La cota de días {@code b} subida a lo que se probó para el nodo ({@link DayProof#provenDays}), sin pasar de la peor. */
    private long provenDays(int level, int i, long b) {
        return dayProof == null ? b : Math.max(b, Math.min(dayProof.provenDays(level), best.worst().vector[i]));
    }

    /**
     * Como {@link #nodeBound} pero con la cota de días subida a lo que se probó para el nodo. Solo sirve para podar: la
     * decisión de ramificar por ids ({@link #nodeTied}) sigue usando la cota sin subir, para no cambiar el orden de búsqueda.
     */
    private long provenBound(int level, int i) {
        long b = nodeBound(level, i);
        return kind[i] == DAYS_KIND ? provenDays(level, i, b) : b;
    }

    /** Cota inferior del componente {@code i} del nodo (sin elegir aún el siguiente grupo), a partir de {@link UnassignedCourses#aggregate}. */
    private long nodeBound(int level, int i) {
        return switch (kind[i]) {
            case LEAD, AVOID -> value[level][i] + remaining[level][i];
            case DAYS_KIND -> Math.max(value[level][i], remaining[level][i]);
            case SEATS -> -Math.min(minSeats[level], remaining[level][i]);
            case GAPS -> {
                if (segmentDays != null) {
                    yield segmentDays.gapBound(fill[level]);
                }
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
        dayProof.floor(layerDays);
        long[][] root = new long[n][];
        for (int c = 0; c < n; c++) {
            root[c] = domains[0][c].clone();
        }
        for (int set : daySetsFloor.covering(root, domains[0], layerDays)) {
            daySetsFloor.restrict(root, domains[0], set);
            search(0);
            if (budget.expired()) {
                return;
            }
        }
    }

    /** {@code true} si la cota de cada componente del nodo (sin elegir aún el siguiente grupo) es igual a la de la peor. */
    private boolean nodeTied(int level) {
        RankedTop.Entry worst = best.worst();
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
     * del nodo usa menos días ({@link DayProof#noDaysBelow}).
     */
    private boolean nodePrunable(int level) {
        RankedTop.Entry worst = best.worst();
        for (int i = 0; i < nv; i++) {
            long b = provenBound(level, i);
            long w = worst.vector[i];
            if (b == w) {
                continue;
            }
            if (b > w) {
                return true;
            }
            if (kind[i] == DAYS_KIND && dayProof != null) {
                // Se intenta siempre: aunque el nodo se salve, lo que queda de la prueba acota a sus hijos.
                boolean cannotTie = !canTie(level, i + 1);
                if (dayProof.noDaysBelow(level, (int) w)) {
                    dayProof.proven(level, (int) w);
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
        RankedTop.Entry worst = best.worst();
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
        RankedTop.Entry worst = best.worst();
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
        return bound > best.worst().vector[0];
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
            if (segmentDays != null) {
                applySegments(g, next);
                return;
            }
            insert(g);
            if (gapsAt >= 0) {
                next[gapsAt] = now[gapsAt] + gapDelta;
            }
            if (campusAt >= 0) {
                next[campusAt] = now[campusAt] + changeDelta;
            }
        }
    }

    /** Como el final de {@link #apply}, con las clases por tramo. */
    private void applySegments(int g, long[] next) {
        segmentDays.apply(g);
        if (gapsAt >= 0) {
            next[gapsAt] = segmentDays.gaps();
        }
        if (campusAt >= 0) {
            next[campusAt] = segmentDays.changes();
        }
    }

    private void undo(int g) {
        if (!needStruct) {
            return;
        }
        if (segmentDays != null) {
            segmentDays.undo(g);
            return;
        }
        WeekSpans w = spans[g];
        for (int i = 0; i < w.count(); i++) {
            int s = w.start(i);
            int d = WeekSpans.dayOf(s);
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
            int d = WeekSpans.dayOf(s);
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
                if (segmentDays != null) {
                    yield segmentDays.gapBound(fill[level]);
                }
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
        RankedTop.Entry worst = best.worst();
        for (int i = 0; i < nv; i++) {
            long b = bound(level, i);
            long w = worst.vector[i];
            if (b != w) {
                if (b > w) {
                    return true;
                }
                // Días por debajo de la peor: el hijo solo sirve si puede mejorar en días o empatar y mejorar el resto.
                return kind[i] == DAYS_KIND && dayProof != null && dayProof.storedFor(level, w)
                        && !childCanTie(level, v, g, i + 1) && dayProof.childNoDaysBelow(level, v, g, (int) w);
            }
        }
        return !childCanBeatByIds(level, v, g);
    }

    /** Con los criterios hasta {@code from} empatados con la peor, {@code true} si el hijo aún puede igualarla o mejorarla. */
    private boolean childCanTie(int level, int v, int g, int from) {
        RankedTop.Entry worst = best.worst();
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
        RankedTop.Entry worst = best.worst();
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

    private int minRank(long[] domain, int[] byRank) {
        for (int g : byRank) {
            if ((domain[g >>> 6] & (1L << g)) != 0) {
                return rank[g];
            }
        }
        throw new IllegalStateException("dominio vacío");
    }

    /**
     * Forward checking: dominios del siguiente nivel sin los grupos que chocan con {@code g}. Es lo mismo que hace
     * {@link ConflictRows#forwardCheck}, repetido a propósito: es el bucle más recorrido de esta búsqueda y
     * compartirlo la hacía cerca de un 2 % más lenta.
     */
    private boolean filter(int level, int v, int g) {
        long[] conf = conflicts.of(g);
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
        // La lista conserva lo hallado antes de pasar a los conjuntos de días: esa combinación puede volver a aparecer. Cuenta
        // como guardada: los grupos equivalentes que vienen después no se pueden descartar por "este subárbol no dio nada".
        if (layered && best.contains(chosen)) {
            recorded++;
            return;
        }
        if (enableAt != Long.MAX_VALUE) {
            enableAt = stats.nodes + Math.min(stats.equivalenceAfter, 1L << 40);
        }
        if (segmentDays != null) {
            exactSegmentValues();
        }
        if (best.offer(value[n], chosen)) {
            recorded++;
        }
    }

    /** Con la combinación completa, el peor tramo se calcula exacto (el de los niveles es una cota). */
    private void exactSegmentValues() {
        if (gapsAt >= 0) {
            value[n][gapsAt] = segmentDays.exactGaps(chosen);
        }
        if (campusAt >= 0) {
            value[n][campusAt] = segmentDays.exactChanges(chosen);
        }
    }
}
