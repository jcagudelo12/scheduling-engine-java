package sched.sdk.aplicacion;

import sched.sdk.dominio.FotoCatalogo;

/** Puerto de salida: lo que la universidad tiene ahora. */
public interface FuenteAcademica {

    /** Lee el catálogo completo en este momento. */
    FotoCatalogo leer() throws FuenteNoDisponible;

    /** La base de la universidad no responde o la consulta falló. */
    class FuenteNoDisponible extends Exception {
        public FuenteNoDisponible(String mensaje, Throwable causa) {
            super(mensaje, causa);
        }
    }
}
