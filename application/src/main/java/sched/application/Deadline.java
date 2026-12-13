package sched.application;

import java.time.Duration;

/** El único presupuesto de tiempo de toda la solicitud: cada búsqueda recibe lo que queda. */
final class Deadline {
    private final Duration limit;
    private final long start = System.nanoTime();

    /** @param limit tiempo máximo de toda la solicitud; {@code null} = sin límite */
    Deadline(Duration limit) {
        this.limit = limit;
    }

    /** Tiempo que queda ({@code null} = sin límite); nunca negativo. */
    Duration remaining() {
        if (limit == null) {
            return null;
        }
        long left = limit.toNanos() - (System.nanoTime() - start);
        return Duration.ofNanos(Math.max(0, left));
    }

    boolean expired() {
        return limit != null && remaining().isZero();
    }
}
