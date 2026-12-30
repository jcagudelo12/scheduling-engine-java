package sched.solver;

import java.util.Arrays;
import sched.domain.DateRange;
import sched.domain.Section;
import sched.domain.WeekSpans;

/**
 * Tope de minutos de clase por día ({@link Problem#maxDayMinutes()}), comprobado de forma incremental por las
 * búsquedas ({@link ForwardCheckingSolver} y {@link RankedSearch}). Todo se reserva al armar la búsqueda: en el
 * bucle interno no se asigna memoria.
 *
 * <p>Estado por nivel: {@code load[nivel * 7 + día]} son los minutos de clase ya elegidos en cada día al llegar
 * a ese nivel. {@link #fits} calcula el nivel siguiente al probar un grupo y rechaza el que pasaría del tope.
 * {@link #restrict} es el forward checking: quita del dominio de un curso restante los grupos que ya no caben y
 * suma, por día, lo mínimo que ese curso aún tendrá que aportar; {@link #feasible} falla si, entre todos los
 * cursos restantes, esos mínimos ya pasan del tope en algún día (cota válida: los dominios solo se achican y las
 * cargas solo crecen). Además, la cota semanal: lo menos que los cursos restantes aportarán en total en la semana
 * debe caber en lo que queda de los días (lo que falta hasta el tope en cada día en que algún curso restante puede
 * tener clase).
 *
 * <p>Con grupos que no duran todo el periodo, {@link SegmentDailyLimit} junta uno de estos por cada conjunto de grupos
 * que coinciden en fechas; se crea con {@link #of}.
 */
class DailyLimit {

    private static final int DAYS = 7;

    private final int limit;
    /** Minutos de cada grupo por día: {@code minutes[g * 7 + día]}. */
    private final int[] minutes;
    private final int[] load;
    /** Por día, lo menos que los cursos restantes ya revisados aportarán. */
    private final long[] required = new long[DAYS];
    private final int[] least = new int[DAYS];
    /** Minutos totales de cada grupo en la semana. */
    private final int[] total;
    /** Días con clase en algún grupo de los cursos restantes ya revisados (los únicos donde pueden aportar). */
    private int usable;
    /** Días con clase de cada grupo (un bit por día). */
    private final int[] dayMask;
    /** Lo menos que los cursos restantes ya revisados aportarán en toda la semana. */
    private long requiredTotal;

    /** El tope que corresponde a las fechas de los grupos ({@code segments} es {@code null} si no hay fechas). */
    static DailyLimit of(int limit, Section[] sections, int courses, Segments segments) {
        return segments == null
                ? new DailyLimit(limit, sections, courses)
                : segments.dailyLimit(limit, sections, courses);
    }

    DailyLimit(int limit, Section[] sections, int courses) {
        this(limit, sections, courses, null, DateRange.ALL_WEEKDAYS);
    }

    /** Sin estado propio: para {@link SegmentDailyLimit}, que solo reparte. */
    DailyLimit(int limit) {
        this.limit = limit;
        this.minutes = null;
        this.load = null;
        this.total = null;
        this.dayMask = null;
    }

    /** Solo cuentan los grupos de {@code active} ({@code null} = todos) y sus clases en los días de {@code weekdays}. */
    DailyLimit(int limit, Section[] sections, int courses, boolean[] active, int weekdays) {
        this.limit = limit;
        this.minutes = new int[sections.length * DAYS];
        this.total = new int[sections.length];
        this.dayMask = new int[sections.length];
        for (int g = 0; g < sections.length; g++) {
            if (active != null && !active[g]) {
                continue;
            }
            WeekSpans w = sections[g].weekSpans();
            for (int i = 0; i < w.count(); i++) {
                if ((weekdays & 1 << WeekSpans.dayOf(w.start(i))) == 0) {
                    continue;
                }
                minutes[g * DAYS + WeekSpans.dayOf(w.start(i))] += w.end(i) - w.start(i);
                total[g] += w.end(i) - w.start(i);
                dayMask[g] |= 1 << WeekSpans.dayOf(w.start(i));
            }
        }
        this.load = new int[(courses + 1) * DAYS];
    }

    /** Elige {@code g} en {@code level}: deja en el nivel siguiente la carga con él; {@code false} si pasa del tope. */
    boolean fits(int level, int g) {
        int now = level * DAYS;
        int at = g * DAYS;
        for (int d = 0; d < DAYS; d++) {
            int total = load[now + d] + minutes[at + d];
            if (total > limit) {
                return false;
            }
            load[now + DAYS + d] = total;
        }
        return true;
    }

    /** Antes de revisar los dominios del nivel siguiente. */
    void begin() {
        Arrays.fill(required, 0);
        usable = 0;
        requiredTotal = 0;
    }

    /**
     * Quita de {@code domain} (dominio de un curso restante en el nivel {@code level + 1}) los grupos que no caben
     * con la carga ya elegida y acumula lo mínimo que el curso aportará por día. {@code false} si queda vacío.
     */
    boolean restrict(int level, long[] domain) {
        return restrictAt(level + 1, domain);
    }

    /** Como {@link #restrict} para un nodo en el nivel {@code loadLevel} (la carga ya elegida al llegar a él). */
    boolean restrictAt(int loadLevel, long[] domain) {
        int now = loadLevel * DAYS;
        Arrays.fill(least, Integer.MAX_VALUE);
        int days = 0;
        int fewest = Integer.MAX_VALUE;
        boolean any = false;
        for (int w = 0; w < domain.length; w++) {
            long bits = domain[w];
            while (bits != 0) {
                int bit = Long.numberOfTrailingZeros(bits);
                bits &= bits - 1;
                int g = (w << 6) + bit;
                int at = g * DAYS;
                boolean ok = true;
                for (int d = 0; d < DAYS; d++) {
                    if (load[now + d] + minutes[at + d] > limit) {
                        ok = false;
                        break;
                    }
                }
                if (!ok) {
                    domain[w] &= ~(1L << bit);
                    continue;
                }
                any = true;
                for (int d = 0; d < DAYS; d++) {
                    if (minutes[at + d] < least[d]) {
                        least[d] = minutes[at + d];
                    }
                }
                days |= dayMask[g];
                if (total[g] < fewest) {
                    fewest = total[g];
                }
            }
        }
        if (!any) {
            return false;
        }
        for (int d = 0; d < DAYS; d++) {
            required[d] += least[d];
        }
        usable |= days;
        requiredTotal += fewest;
        return true;
    }

    /** Tras revisar todos los cursos restantes: {@code false} si sus mínimos ya no caben en algún día. */
    boolean feasible(int level) {
        return feasibleAt(level + 1);
    }

    /** Como {@link #feasible} para un nodo en el nivel {@code loadLevel}. */
    boolean feasibleAt(int loadLevel) {
        int now = loadLevel * DAYS;
        long room = 0;
        for (int d = 0; d < DAYS; d++) {
            if (load[now + d] + required[d] > limit) {
                return false;
            }
            // Lo que cabe ese día (solo cuentan los días en que algún curso restante puede tener clase).
            if ((usable >> d & 1) != 0) {
                room += limit - load[now + d];
            }
        }
        // Semana: lo menos que aportarán en total los cursos restantes debe caber en lo que queda de los días.
        return requiredTotal <= room;
    }
}
