package sched.sdk.aplicacion;

import java.time.Duration;
import sched.sdk.dominio.Cambio;

/**
 * Un stream {@code SyncChanges} abierto. Cerrarlo marca las réplicas del motor como desactualizadas hasta el
 * siguiente cambio aplicado, por eso el agente mantiene uno solo y lo reabre únicamente si falla.
 */
public interface CanalDeCambios extends AutoCloseable {

    /** Envía un evento y espera su respuesta (el motor responde una por evento y en orden). */
    RespuestaMotor enviar(long seq, Cambio cambio, Duration espera) throws CanalCaido;

    /** {@code false} si el stream ya terminó (error del motor, cierre remoto). */
    boolean vivo();

    @Override
    void close();

    /** El stream falló, se cerró o el motor no respondió a tiempo. El canal ya no sirve. */
    class CanalCaido extends Exception {
        public CanalCaido(String mensaje, Throwable causa) {
            super(mensaje, causa);
        }
    }
}
