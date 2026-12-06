package sched.sdk.aplicacion;

import java.time.Duration;

/** Espera creciente entre reintentos: 1, 2, 4... segundos hasta un tope (30 s por defecto). */
final class Retroceso {

    private final Duration tope;
    private Duration siguiente = Duration.ofSeconds(1);

    Retroceso(Duration tope) {
        this.tope = tope;
    }

    Duration siguiente() {
        Duration actual = siguiente;
        siguiente = siguiente.multipliedBy(2).compareTo(tope) > 0 ? tope : siguiente.multipliedBy(2);
        return actual.compareTo(tope) > 0 ? tope : actual;
    }

    void reiniciar() {
        siguiente = Duration.ofSeconds(1);
    }
}
