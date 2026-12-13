package sched.sdk.aplicacion;

import java.time.Instant;
import sched.sdk.dominio.FotoCatalogo;

/** Puerto de salida: lo que la universidad tiene ahora. */
public interface FuenteAcademica {

    /** Lee el catálogo en este momento. Puede ser una lectura incremental, pero el resultado es siempre la foto completa. */
    FotoCatalogo leer() throws FuenteNoDisponible;

    /** Fuerza una lectura completa de la base (se usa para las cargas completas al motor). Por defecto, igual que {@link #leer()}. */
    default FotoCatalogo leerCompleto() throws FuenteNoDisponible {
        return leer();
    }

    /** Cómo fue la última lectura (para el registro), o {@code null} si la fuente no lo informa. */
    default InfoLectura infoUltimaLectura() {
        return null;
    }

    /**
     * Cuándo se modificó en la base el grupo que acaba de leerse (la marca {@code updated_at}), o {@code null} si no se
     * sabe (lectura completa, o una consulta propia sin esa columna). Solo se usa para medir el retraso de publicación.
     */
    default Instant modificadoEn(String idGrupo) {
        return null;
    }

    /** Libera lo que la fuente tenga abierto (por ejemplo, la conexión a la base). */
    default void cerrar() {
    }

    /**
     * Cómo fue una lectura: el modo usado ("incremental" o "completa"), cuántas filas leyó de la base, cuánto tardó
     * la lectura de la base y, si fue completa a pesar de estar en modo incremental, por qué.
     */
    record InfoLectura(String modo, int filas, long milisegundos, String motivo) {
    }

    /** La base de la universidad no responde o la consulta falló. */
    class FuenteNoDisponible extends Exception {
        private static final long serialVersionUID = 1L;

        public FuenteNoDisponible(String mensaje, Throwable causa) {
            super(mensaje, causa);
        }
    }
}
