package sched.solver;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import sched.domain.Criterion;
import sched.domain.Section;
import sched.domain.WeekSpans;

/**
 * Traduce los criterios de orden de una solicitud ({@link Ranking}) a las tablas que usa {@link RankedSearch}: qué es
 * cada componente del vector de costos, cuánto aporta cada grupo y en qué orden se prueban los grupos de cada curso.
 * Se arma una vez por solicitud y después no cambia.
 */
final class RankingTables {

    static final int DAYS = 7;

    static final int LEAD = 0;
    static final int AVOID = 1;
    static final int DAYS_KIND = 2;
    static final int GAPS = 3;
    static final int SEATS = 4;
    static final int CAMPUS = 5;

    /** Largo del vector de costos. */
    final int nv;
    /** Tipo de cada componente del vector. */
    final int[] kind;
    /** Componentes aditivos (criterio previo y {@code avoid}). */
    final int[] additive;
    /** Posición de cada criterio en el vector; -1 si no está. */
    final int daysAt;
    final int gapsAt;
    final int seatsAt;
    final int campusAt;
    /** Hay huecos o cambios de sede: hacen falta las clases de cada día. */
    final boolean needStruct;
    /** Hay algún componente cuya cota depende de los cursos sin asignar. */
    final boolean needRemaining;

    /** Costo de cada grupo en los componentes aditivos (null en los demás). */
    final long[][] cost;
    final long[] avoidOf;
    final int[] seats;
    final int[] dayMask;
    final int[] campus;
    /** Minutos de clase por día que más dicta cualquier grupo del curso. */
    final long[][] maxDayMinutes;
    /** Máximo de clases que una combinación puede tener en un día, más una. */
    final int dayCapacity;

    final CourseGroups groups;
    /** Grupos de cada curso en el orden en que se prueban. */
    final int[][] order;
    /** Grupos de cada curso por rango (ids). */
    final int[][] byRank;

    /** Valor de ordenación de cada grupo por componente (menor primero). */
    private final long[][] heuristic;

    RankingTables(Problem problem, Section[] sections, int[] courseOf, ForwardCheckingSolver.Stats stats) {
        Ranking ranking = problem.ranking();
        int n = problem.courses().size();
        int m = sections.length;
        nv = ranking.size();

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
        Map<String, Integer> campusIds = new HashMap<>();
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
                int day = WeekSpans.dayOf(w.start(i));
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
        dayCapacity = capacity;

        groups = new CourseGroups(problem, sections, courseOf, stats);
        order = groups.byCourse;
        byRank = new int[n][];
        for (int c = 0; c < n; c++) {
            // Orden por rango (ids): con promesa de ids ordenados ya viene así.
            sortByRank(order[c]);
            byRank[c] = order[c].clone();
            sortByHeuristic(order[c]);
        }
    }

    private void sortByRank(int[] list) {
        int[] rank = groups.rank;
        // Inserción estable: pocos grupos por curso; con ids ordenados no mueve nada.
        for (int i = 1; i < list.length; i++) {
            int g = list[i];
            int j = i - 1;
            while (j >= 0 && rank[g] < rank[list[j]]) {
                list[j + 1] = list[j];
                j--;
            }
            list[j + 1] = g;
        }
    }

    private void sortByHeuristic(int[] list) {
        if (list.length > 16) {
            Integer[] boxed = new Integer[list.length];
            for (int i = 0; i < boxed.length; i++) {
                boxed[i] = list[i];
            }
            Arrays.sort(boxed, (a, b) -> before(a, b) ? -1 : before(b, a) ? 1 : 0);
            for (int i = 0; i < boxed.length; i++) {
                list[i] = boxed[i];
            }
            return;
        }
        for (int i = 1; i < list.length; i++) {
            int g = list[i];
            int j = i - 1;
            while (j >= 0 && before(g, list[j])) {
                list[j + 1] = list[j];
                j--;
            }
            list[j + 1] = g;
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
        return groups.rank[a] < groups.rank[b];
    }
}
