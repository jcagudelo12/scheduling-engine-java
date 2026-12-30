package sched.domain;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Fechas de clase de un grupo que no dura todo el periodo: del primer al último día, ambos incluidos (ADR 0025).
 *
 * <p>Los días de la semana se manejan como una máscara de bits: el bit {@code i} es el día
 * {@link Weekday#ordinal()} (bit 0 = lunes).
 */
public record DateRange(LocalDate start, LocalDate end) {

    /** Máscara con los siete días de la semana. */
    public static final int ALL_WEEKDAYS = 0x7F;

    public DateRange {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        if (start.isAfter(end)) {
            throw new IllegalArgumentException("la fecha de inicio " + start + " es posterior a la de fin " + end);
        }
    }

    public boolean contains(LocalDate date) {
        return !date.isBefore(start) && !date.isAfter(end);
    }

    /** Días de la semana que caen al menos una vez en el rango. */
    public int weekdays() {
        return weekdays(start.toEpochDay(), end.toEpochDay());
    }

    /** Días de la semana de las fechas comunes a los dos rangos; {@code 0} si no comparten ninguna. */
    public int commonWeekdays(DateRange other) {
        return weekdays(
                Math.max(start.toEpochDay(), other.start.toEpochDay()), Math.min(end.toEpochDay(), other.end.toEpochDay()));
    }

    /**
     * Días de la semana entre dos fechas dadas como {@link LocalDate#toEpochDay()}, ambas incluidas; {@code 0} si
     * {@code from > to}.
     */
    public static int weekdays(long from, long to) {
        if (from > to) {
            return 0;
        }
        if (to - from >= 6) {
            return ALL_WEEKDAYS;
        }
        // El día 0 de la época (1970-01-01) fue jueves, que es el ordinal 3.
        int first = (int) Math.floorMod(from + 3, 7L);
        int bits = ((1 << (int) (to - from + 1)) - 1) << first;
        return (bits | bits >>> 7) & ALL_WEEKDAYS;
    }
}
