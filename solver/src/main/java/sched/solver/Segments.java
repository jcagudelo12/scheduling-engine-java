package sched.solver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import sched.domain.DateRange;
import sched.domain.Section;

/**
 * Los tramos de una solicitud con grupos que no duran todo el periodo (ADR 0025). Las fechas de inicio y fin de los
 * candidatos parten el periodo en tramos dentro de los cuales no cambia qué candidatos están vigentes; en cada uno
 * cuentan solo los días de la semana que sus fechas contienen. Se arma una vez por solicitud y después no cambia.
 *
 * <p>No se crea ({@link #of} devuelve {@code null}) cuando ningún candidato de la solicitud tiene fechas: entonces las
 * búsquedas hacen exactamente lo de siempre, sin mirar el periodo del catálogo.
 */
final class Segments {

    /** Primer día de clases de cada grupo ({@code toEpochDay}); un grupo sin fechas empieza "antes de todo". */
    private final int[] from;
    /** Último día de cada grupo, incluido; sin fechas, "después de todo". */
    private final int[] to;
    /**
     * Los huecos y los cambios de sede no son los de la semana completa: hay más de un tramo, o el periodo no tiene los
     * siete días.
     */
    final boolean split;
    /** Por tramo, en orden de fechas, qué conjunto de vigentes tiene ({@link #active}). */
    final int[] pieceProfile;
    /** Por tramo, sus días de la semana. */
    final int[] pieceDays;
    /** Por conjunto de vigentes, qué grupos lo forman. */
    final boolean[][] active;
    /** Por conjunto de vigentes, los días de la semana de todos sus tramos. */
    final int[] profileDays;
    /** Los pares (conjunto de vigentes, días) distintos y no contenidos en otro: con ellos se acotan las búsquedas. */
    final int[] boundProfile;
    final int[] boundDays;

    static Segments of(Problem problem, Section[] sections) {
        long first = Long.MAX_VALUE;
        long last = Long.MIN_VALUE;
        for (Section section : problem.candidates()) {
            DateRange dates = section.dates().orElse(null);
            if (dates != null) {
                first = Math.min(first, dates.start().toEpochDay());
                last = Math.max(last, dates.end().toEpochDay());
            }
        }
        if (first > last) {
            return null;
        }
        DateRange period = problem.period();
        if (period != null) {
            first = Math.min(first, period.start().toEpochDay());
            last = Math.max(last, period.end().toEpochDay());
        }
        return new Segments(sections, Math.toIntExact(first), Math.toIntExact(last));
    }

    private Segments(Section[] sections, int first, int last) {
        int m = sections.length;
        from = new int[m];
        to = new int[m];
        for (int g = 0; g < m; g++) {
            DateRange dates = sections[g].dates().orElse(null);
            from[g] = dates == null ? Integer.MIN_VALUE : Math.toIntExact(dates.start().toEpochDay());
            to[g] = dates == null ? Integer.MAX_VALUE : Math.toIntExact(dates.end().toEpochDay());
        }
        TreeSet<Integer> cuts = cuts();
        cuts.add(first);
        cuts.add(last + 1);

        List<boolean[]> sets = new ArrayList<>();
        List<int[]> pieces = new ArrayList<>();
        Integer start = null;
        for (int cut : cuts) {
            if (start != null) {
                boolean[] set = activeIn(start, cut - 1);
                int profile = indexOf(sets, set);
                if (profile < 0) {
                    profile = sets.size();
                    sets.add(set);
                }
                int days = DateRange.weekdays(start, cut - 1);
                // Dos tramos seguidos con los mismos vigentes son uno solo.
                if (!pieces.isEmpty() && pieces.getLast()[0] == profile) {
                    pieces.getLast()[1] |= days;
                } else {
                    pieces.add(new int[] {profile, days});
                }
            }
            start = cut;
        }
        active = sets.toArray(boolean[][]::new);
        profileDays = new int[active.length];
        pieceProfile = new int[pieces.size()];
        pieceDays = new int[pieces.size()];
        for (int i = 0; i < pieces.size(); i++) {
            pieceProfile[i] = pieces.get(i)[0];
            pieceDays[i] = pieces.get(i)[1];
            profileDays[pieceProfile[i]] |= pieceDays[i];
        }
        split = pieces.size() > 1 || pieceDays[0] != DateRange.ALL_WEEKDAYS;

        List<int[]> bounds = new ArrayList<>();
        for (int[] piece : pieces) {
            if (bounds.stream().noneMatch(o -> o[0] == piece[0] && (piece[1] & ~o[1]) == 0)) {
                bounds.removeIf(o -> o[0] == piece[0] && (o[1] & ~piece[1]) == 0);
                bounds.add(piece);
            }
        }
        boundProfile = bounds.stream().mapToInt(b -> b[0]).toArray();
        boundDays = bounds.stream().mapToInt(b -> b[1]).toArray();
    }

    /** Fechas en las que cambia el conjunto de vigentes: el inicio de cada grupo con fechas y el día siguiente a su fin. */
    private TreeSet<Integer> cuts() {
        TreeSet<Integer> cuts = new TreeSet<>();
        for (int g = 0; g < from.length; g++) {
            if (from[g] != Integer.MIN_VALUE) {
                cuts.add(from[g]);
                cuts.add(to[g] + 1);
            }
        }
        return cuts;
    }

    private boolean[] activeIn(int first, int last) {
        boolean[] set = new boolean[from.length];
        for (int g = 0; g < set.length; g++) {
            set[g] = from[g] <= first && to[g] >= last;
        }
        return set;
    }

    private static int indexOf(List<boolean[]> sets, boolean[] set) {
        for (int i = 0; i < sets.size(); i++) {
            if (Arrays.equals(sets.get(i), set)) {
                return i;
            }
        }
        return -1;
    }

    /** Días de la semana de las fechas en que coinciden los dos grupos; {@code 0} si no coinciden nunca. */
    int commonDays(int a, int b) {
        return DateRange.weekdays(Math.max(from[a], from[b]), Math.min(to[a], to[b]));
    }

    /**
     * Un valor por grupo que comparten solo los que tienen las mismas fechas, así que están vigentes en los mismos
     * tramos (para {@link Equivalence}).
     */
    long[] dateKeys() {
        long[] keys = new long[from.length];
        for (int g = 0; g < keys.length; g++) {
            keys[g] = (long) from[g] << 32 | to[g] & 0xFFFFFFFFL;
        }
        return keys;
    }

    /**
     * El tope diario para estas fechas. El tope se cumple en cada fecha, también fuera del periodo de los grupos con
     * fechas, donde solo están los que duran todo el periodo. Basta revisar los conjuntos de vigentes que no estén
     * contenidos en otro (mismos días o menos, mismos grupos o menos): en el otro se suma al menos lo mismo. Si queda
     * uno solo, es el de todos los grupos en los siete días, o sea el tope de siempre.
     */
    DailyLimit dailyLimit(int limit, Section[] sections, int courses) {
        List<boolean[]> sets = new ArrayList<>();
        List<Integer> days = new ArrayList<>();
        sets.add(activeIn(Integer.MIN_VALUE, Integer.MAX_VALUE));
        days.add(DateRange.ALL_WEEKDAYS);
        Integer start = null;
        for (int cut : cuts()) {
            if (start != null) {
                boolean[] set = activeIn(start, cut - 1);
                int week = DateRange.weekdays(start, cut - 1);
                int at = indexOf(sets, set);
                if (at < 0) {
                    sets.add(set);
                    days.add(week);
                } else {
                    days.set(at, days.get(at) | week);
                }
            }
            start = cut;
        }
        List<DailyLimit> parts = new ArrayList<>();
        for (int i = 0; i < sets.size(); i++) {
            if (!contained(i, sets, days)) {
                parts.add(new DailyLimit(limit, sections, courses, sets.get(i), days.get(i)));
            }
        }
        return parts.size() == 1
                ? new DailyLimit(limit, sections, courses)
                : new SegmentDailyLimit(limit, parts.toArray(DailyLimit[]::new));
    }

    /** {@code true} si otro conjunto cubre al {@code i} (con dos iguales, sobra el segundo). */
    private static boolean contained(int i, List<boolean[]> sets, List<Integer> days) {
        for (int j = 0; j < sets.size(); j++) {
            if (j != i && covers(sets.get(j), days.get(j), sets.get(i), days.get(i))
                    && (j < i || !covers(sets.get(i), days.get(i), sets.get(j), days.get(j)))) {
                return true;
            }
        }
        return false;
    }

    private static boolean covers(boolean[] big, int bigDays, boolean[] small, int smallDays) {
        if ((smallDays & ~bigDays) != 0) {
            return false;
        }
        for (int g = 0; g < small.length; g++) {
            if (small[g] && !big[g]) {
                return false;
            }
        }
        return true;
    }
}
