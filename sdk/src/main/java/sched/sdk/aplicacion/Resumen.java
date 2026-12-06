package sched.sdk.aplicacion;

/** Lo que pasó en un ciclo, para el registro. */
public record Resumen(int enviados, int cupos, int actualizados, int borrados, int recargas, long ultimoSeq) {

    public boolean huboActividad() {
        return enviados > 0 || recargas > 0;
    }
}
