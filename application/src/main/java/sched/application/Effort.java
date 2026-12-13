package sched.application;

import java.time.Duration;
import sched.solver.SearchResult;

/** Suma lo que costaron todas las búsquedas de la solicitud, para informarlo como una sola. */
final class Effort {
    private final long start = System.nanoTime();
    private long nodes;

    SearchResult record(SearchResult result) {
        nodes += Math.max(0, result.nodes());
        return result;
    }

    long nodes() {
        return nodes;
    }

    Duration elapsed() {
        return Duration.ofNanos(System.nanoTime() - start);
    }
}
