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

    /**
     * {@code true} si el canal sabe enviar varios eventos sin esperar la respuesta de cada uno ({@link #enviarSinEsperar} y
     * {@link #esperarRespuesta}); entonces el {@link Sincronizador} mantiene una ventana de envíos en vuelo. Por defecto
     * {@code false}: solo {@link #enviar}, de uno en uno.
     */
    default boolean admiteEnVuelo() {
        return false;
    }

    /**
     * Escribe un evento en el stream SIN esperar su respuesta. Las respuestas llegan en el mismo orden en que se
     * escribieron los eventos (una por evento) y se leen con {@link #esperarRespuesta}.
     */
    default void enviarSinEsperar(long seq, Cambio cambio) throws CanalCaido {
        throw new UnsupportedOperationException("este canal solo envía de uno en uno");
    }

    /** Espera la respuesta del evento más antiguo que quedó sin responder. */
    default RespuestaMotor esperarRespuesta(Duration espera) throws CanalCaido {
        throw new UnsupportedOperationException("este canal solo envía de uno en uno");
    }

    /** {@code false} si el stream ya terminó (error del motor, cierre remoto). */
    boolean vivo();

    @Override
    void close();

    /** El stream falló, se cerró o el motor no respondió a tiempo. El canal ya no sirve. */
    class CanalCaido extends Exception {
        private static final long serialVersionUID = 1L;

        public CanalCaido(String mensaje, Throwable causa) {
            super(mensaje, causa);
        }
    }
}
