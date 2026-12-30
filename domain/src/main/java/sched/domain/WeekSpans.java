package sched.domain;

import java.util.Arrays;
import java.util.List;

/**
 * Las franjas de un grupo como intervalos semiabiertos {@code [inicio, fin)} de minutos desde el
 * lunes a las 00:00, ordenados, sin solaparse entre sí y sin franjas vacías. Se calcula una sola
 * vez, cuando se crea el {@link Section grupo} (es decir, cuando el grupo entra al catálogo), y no
 * cambia: por eso el solver puede comparar dos grupos sin volver a ordenar ni a recorrer franjas.
 *
 * <p>Dos grupos se cruzan si y solo si algún intervalo de uno se solapa con alguno del otro
 * ({@link #overlaps}). Es la misma regla de {@link TimeSlot#overlaps} para franjas válidas. Las
 * franjas vacías o invertidas ({@code fin <= inicio}) no cuentan, y una franja que se pasa de
 * medianoche (fin &gt; 1440) se mide en minutos absolutos de la semana, igual que antes con las
 * máscaras por solicitud ({@code SlotBitmaps}, que esta clase reemplaza).
 *
 * <p>Inmutable, y por lo tanto segura para lecturas concurrentes y para reemplazar catálogos: un
 * grupo que cambia de franjas es un {@link Section} nuevo con sus propios intervalos.
 */
public final class WeekSpans {

    private static final int MINUTES_PER_DAY = 24 * 60;
    /** Minutos por bloque del resumen: 64 bloques de 160 minutos cubren la semana (10.080 / 160 = 63). */
    private static final int BLOCK_MINUTES = 160;
    private static final WeekSpans NONE = new WeekSpans(new int[0]);

    /** {@code [inicio0, fin0, inicio1, fin1, ...]}, ordenado por inicio y disjunto. */
    private final int[] spans;
    /**
     * Resumen grueso: un bit por bloque de 160 minutos de la semana que toca algún intervalo. Si los
     * resúmenes de dos grupos no comparten ningún bit, no pueden solaparse (descarte rápido y exacto);
     * si comparten alguno, se decide con los intervalos.
     */
    private final long summary;

    private WeekSpans(int[] spans) {
        this.spans = spans;
        long bits = 0;
        for (int i = 0; i < spans.length; i += 2) {
            int first = block(spans[i]);
            int last = block(spans[i + 1] - 1);
            // Bits first..last (ambos incluidos).
            bits |= (-1L << first) & (-1L >>> (63 - last));
        }
        this.summary = bits;
    }

    private static int block(int minute) {
        return Math.min(Math.max(minute, 0) / BLOCK_MINUTES, 63);
    }

    public static WeekSpans of(List<TimeSlot> slots) {
        int count = 0;
        long[] packed = new long[slots.size()];
        for (TimeSlot t : slots) {
            int from = t.day().ordinal() * MINUTES_PER_DAY + t.start();
            int to = t.day().ordinal() * MINUTES_PER_DAY + t.end();
            if (from < to) {
                // Ordenar por inicio: el inicio va en los bits altos y el fin en los bajos (ambos >= 0 en la práctica).
                packed[count++] = ((long) from << 32) | (to & 0xFFFFFFFFL);
            }
        }
        if (count == 0) {
            return NONE;
        }
        Arrays.sort(packed, 0, count);
        int[] merged = new int[2 * count];
        int size = 0;
        for (int i = 0; i < count; i++) {
            int from = (int) (packed[i] >> 32);
            int to = (int) packed[i];
            if (size > 0 && from <= merged[size - 1]) {
                merged[size - 1] = Math.max(merged[size - 1], to);
            } else {
                merged[size++] = from;
                merged[size++] = to;
            }
        }
        return new WeekSpans(size == merged.length ? merged : Arrays.copyOf(merged, size));
    }

    /** {@code true} si algún intervalo de esta se solapa con alguno de {@code other}. */
    public boolean overlaps(WeekSpans other) {
        if ((summary & other.summary) == 0) {
            return false;
        }
        int[] a = spans;
        int[] b = other.spans;
        int i = 0;
        int j = 0;
        while (i < a.length && j < b.length) {
            if (a[i] < b[j + 1] && b[j] < a[i + 1]) {
                return true;
            }
            // Avanza el que termina primero: el otro todavía puede solaparse con el siguiente.
            if (a[i + 1] <= b[j + 1]) {
                i += 2;
            } else {
                j += 2;
            }
        }
        return false;
    }

    /**
     * Como {@link #overlaps(WeekSpans)}, pero solo cuentan los solapamientos en los días de la semana de
     * {@code weekdays} (bit 0 = lunes): para grupos cuyas fechas comunes no tienen los siete días.
     */
    public boolean overlaps(WeekSpans other, int weekdays) {
        if ((summary & other.summary) == 0) {
            return false;
        }
        int[] a = spans;
        int[] b = other.spans;
        int i = 0;
        int j = 0;
        while (i < a.length && j < b.length) {
            int from = Math.max(a[i], b[j]);
            int to = Math.min(a[i + 1], b[j + 1]);
            if (from < to) {
                for (int day = dayOf(from); day <= dayOf(to - 1); day++) {
                    if ((weekdays & 1 << day) != 0) {
                        return true;
                    }
                }
            }
            if (a[i + 1] <= b[j + 1]) {
                i += 2;
            } else {
                j += 2;
            }
        }
        return false;
    }

    /** Inicio (minuto de la semana) del intervalo {@code i}, de {@code 0} a {@code count() - 1}. */
    public int start(int i) {
        return spans[2 * i];
    }

    /** Fin (exclusivo) del intervalo {@code i}. */
    public int end(int i) {
        return spans[2 * i + 1];
    }

    /** Día (0 = lunes ... 6 = domingo) de un minuto absoluto de la semana; lo que pasa del domingo cuenta como domingo. */
    public static int dayOf(int minute) {
        return Math.min(Math.max(minute, 0) / MINUTES_PER_DAY, 6);
    }

    /**
     * Mayor cantidad de minutos de clase que este grupo tiene en un mismo día (cada intervalo cuenta en el día en
     * que empieza, igual que los criterios del solver). Sin memoria: los intervalos van ordenados, así que los de un
     * día son contiguos.
     */
    public int maxDayMinutes() {
        int best = 0;
        int sum = 0;
        int day = -1;
        for (int i = 0; i < spans.length; i += 2) {
            int d = dayOf(spans[i]);
            if (d != day) {
                day = d;
                sum = 0;
            }
            sum += spans[i + 1] - spans[i];
            best = Math.max(best, sum);
        }
        return best;
    }

    /** Número de intervalos disjuntos. */
    public int count() {
        return spans.length / 2;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof WeekSpans w && Arrays.equals(spans, w.spans);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(spans);
    }

    @Override
    public String toString() {
        return Arrays.toString(spans);
    }
}
