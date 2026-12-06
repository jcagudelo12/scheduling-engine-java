package sched.sdk.aplicacion;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** El reloj de verdad. Las esperas terminan antes cuando se pide detener el agente. */
public final class RelojReal implements Reloj {

    private final CountDownLatch parada;

    public RelojReal(CountDownLatch parada) {
        this.parada = parada;
    }

    @Override
    public Instant ahora() {
        return Instant.now();
    }

    @Override
    public void dormir(Duration duracion) {
        try {
            parada.await(duracion.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
