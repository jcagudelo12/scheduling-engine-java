package sched.solver;

import java.util.Arrays;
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
 * cargas solo crecen).
 */
final class DailyLimit {

    private static final int DAYS = 7;

    private final int limit;
    /** Minutos de cada grupo por día: {@code minutes[g * 7 + día]}. */
    private final int[] minutes;
    private final int[] load;
    /** Por día, lo menos que los cursos restantes ya revisados aportarán. */
    private final long[] required = new long[DAYS];
    private final int[] least = new int[DAYS];

    DailyLimit(int limit, Section[] sections, int courses) {
        this.limit = limit;
        this.minutes = new int[sections.length * DAYS];
        for (int g = 0; g < sections.length; g++) {
            WeekSpans w = sections[g].weekSpans();
            for (int i = 0; i < w.count(); i++) {
                minutes[g * DAYS + WeekSpans.dayOf(w.start(i))] += w.end(i) - w.start(i);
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
    }

    /**
     * Quita de {@code domain} (dominio de un curso restante en el nivel {@code level + 1}) los grupos que no caben
     * con la carga ya elegida y acumula lo mínimo que el curso aportará por día. {@code false} si queda vacío.
     */
    boolean restrict(int level, long[] domain) {
        int now = (level + 1) * DAYS;
        Arrays.fill(least, Integer.MAX_VALUE);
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
            }
        }
        if (!any) {
            return false;
        }
        for (int d = 0; d < DAYS; d++) {
            required[d] += least[d];
        }
        return true;
    }

    /** Tras revisar todos los cursos restantes: {@code false} si sus mínimos ya no caben en algún día. */
    boolean feasible(int level) {
        int now = (level + 1) * DAYS;
        for (int d = 0; d < DAYS; d++) {
            if (load[now + d] + required[d] > limit) {
                return false;
            }
        }
        return true;
    }
}
