package sched.sdk.aplicacion;

import java.time.Duration;
import java.time.Instant;

/** Puerto de salida: el tiempo, para que las pruebas no esperen de verdad. */
public interface Reloj {

    Instant ahora();

    /** Duerme; puede volver antes si el agente se está apagando. */
    void dormir(Duration duracion);
}
