package sched.sdk.aplicacion;

import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sched.sdk.aplicacion.Motor.MotorNoDisponible;

/**
 * El único stream de cambios abierto contra el motor: lo abre (con espera creciente si el motor no responde), lo
 * reabre si murió y lo descarta cuando falla. No es seguro para varios hilos: lo usa el hilo del {@link Sincronizador}.
 */
final class GestorDeCanal {

    private static final Logger log = LoggerFactory.getLogger(GestorDeCanal.class);

    private final Motor motor;
    private final Metricas metricas;
    private final Reloj reloj;
    private final BooleanSupplier detenido;
    private final Retroceso retroceso;
    /** Se invoca cada vez que el motor no deja abrir el stream (el sincronizador cuenta el error del ciclo). */
    private final Runnable alFallarApertura;
    private CanalDeCambios canal;

    GestorDeCanal(Motor motor, Metricas metricas, Reloj reloj, BooleanSupplier detenido, Retroceso retroceso,
                  Runnable alFallarApertura) {
        this.motor = motor;
        this.metricas = metricas;
        this.reloj = reloj;
        this.detenido = detenido;
        this.retroceso = retroceso;
        this.alFallarApertura = alFallarApertura;
    }

    /** El canal abierto, o {@code null} si no hay. */
    CanalDeCambios actual() {
        return canal;
    }

    /** Descarta el canal si ya terminó por su cuenta (error del motor o cierre remoto). */
    void descartarSiMurio() {
        if (canal != null && !canal.vivo()) {
            log.warn("El stream de cambios se cerró; se reabrirá");
            descartar();
        }
    }

    /** Abre el stream si falta, reintentando con espera creciente. {@code false} si se pidió detener. */
    boolean asegurar() {
        while (canal == null) {
            if (detenido.getAsBoolean()) {
                return false;
            }
            if (!abrirUnaVez()) {
                esperar();
            }
        }
        return true;
    }

    /** Un solo intento de abrir el stream. */
    boolean abrirUnaVez() {
        try {
            canal = motor.abrirCambios();
            metricas.streamAbierto(true);
            log.info("Stream de cambios abierto");
            return true;
        } catch (MotorNoDisponible e) {
            log.warn("No se pudo abrir el stream de cambios: {}", e.getMessage());
            alFallarApertura.run();
            return false;
        }
    }

    void descartar() {
        if (canal != null) {
            canal.close();
            canal = null;
            metricas.streamAbierto(false);
        }
    }

    /** Duerme la espera creciente antes de reintentar. */
    void esperar() {
        reloj.dormir(retroceso.siguiente());
    }

    /** El motor respondió: la próxima espera vuelve a empezar desde el mínimo. */
    void reiniciarEspera() {
        retroceso.reiniciar();
    }
}
