package sched.sdk.aplicacion;

/** La respuesta ({@code SyncStatus}) del motor a un evento. */
public sealed interface RespuestaMotor {

    /** Aplicado (o ya aplicado antes, si el seq estaba repetido). */
    record Ack(long seq) implements RespuestaMotor {
    }

    /** Hay un hueco: el motor espera {@code esperado} y llegó {@code recibido}. Hay que hacer una carga completa. */
    record ResyncRequerido(long esperado, long recibido) implements RespuestaMotor {
    }

    /** Datos inválidos o fallo al escribir en el bus; el seq NO se consumió. */
    record Rechazado(long seq, String motivo) implements RespuestaMotor {
    }
}
