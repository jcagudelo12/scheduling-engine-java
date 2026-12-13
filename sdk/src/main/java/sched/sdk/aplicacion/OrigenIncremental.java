package sched.sdk.aplicacion;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import sched.sdk.aplicacion.FuenteAcademica.FuenteNoDisponible;
import sched.sdk.dominio.FotoCatalogo;
import sched.sdk.dominio.Grupo;

/**
 * Puerto de salida de la lectura incremental (ADR 0010, opción B): lo que hace falta de la base para no leerla entera
 * en cada ciclo. Cada llamada es UNA transacción de solo lectura. {@link LectorIncremental} lo usa para armar la foto.
 */
public interface OrigenIncremental extends AutoCloseable {

    /** Libera lo que el origen tenga abierto (la conexión a la base). Por defecto no hay nada que liberar. */
    @Override
    default void close() {
    }

    /**
     * Resumen barato de lo que la marca de modificación no deja ver: cuántos grupos hay y una huella de sus
     * identificadores (detecta borrados), una huella de los créditos y el tope de créditos.
     */
    record Huellas(long grupos, long huellaGrupos, long huellaCreditos, int maxCreditos) {
        /** {@code true} si los créditos o el tope son los mismos. */
        public boolean mismasReglas(Huellas otra) {
            return huellaCreditos == otra.huellaCreditos && maxCreditos == otra.maxCreditos;
        }

        /** {@code true} si hay los mismos grupos (mismo conteo y misma huella de identificadores). */
        public boolean mismosGrupos(Huellas otra) {
            return grupos == otra.grupos && huellaGrupos == otra.huellaGrupos;
        }
    }

    /**
     * Lectura completa. {@code marca} es la hora de la base (no la de este equipo) en que empezó la transacción:
     * todo cambio confirmado antes de ese instante ya está en la foto.
     */
    record LecturaCompleta(FotoCatalogo foto, Instant marca, Huellas huellas, int filas) {
    }

    /**
     * Solo los grupos modificados. {@code huellas} es {@code null} si no se pidieron. {@code idsLeidos} son todos los grupos que vinieron; {@code grupos} los que, además, son
     * válidos (un grupo leído y no válido debe desaparecer de la foto, igual que en una lectura completa).
     */
    record LecturaCambios(Set<String> idsLeidos, Map<String, Grupo> grupos, Instant marca, Huellas huellas, int filas) {
    }

    /** Cuándo se modificó el grupo, según la última {@link #leerCambios}; {@code null} si no se sabe. Ver {@link FuenteAcademica#modificadoEn}. */
    default Instant modificadoEn(String idGrupo) {
        return null;
    }

    LecturaCompleta leerCompleta() throws FuenteNoDisponible;

    /** Las huellas y los grupos con marca de modificación posterior a {@code desde}, en una sola transacción. */
    LecturaCambios leerCambios(Instant desde) throws FuenteNoDisponible;

    /**
     * Igual que {@link #leerCambios(Instant)}, pero con {@code conHuellas = false} no calcula las huellas (la parte más
     * cara: recorre las tablas enteras) y {@link LecturaCambios#huellas()} viene {@code null}; la marca de la base se
     * obtiene igual. Por defecto ignora la petición y calcula las huellas.
     */
    default LecturaCambios leerCambios(Instant desde, boolean conHuellas) throws FuenteNoDisponible {
        return leerCambios(desde);
    }
}
