package sched.sdk.dominio;

/** Un cambio incremental que el SDK envía al motor (un evento de {@code SyncChanges}). */
public sealed interface Cambio {

    /** Identificador del grupo al que se refiere. */
    String id();

    /** Solo cambió el cupo libre de un grupo que el motor ya conoce. */
    record CuposCambiados(String id, int cuposLibres) implements Cambio {
    }

    /** Grupo nuevo, o grupo existente cuyo horario, asignatura, cupo total, jornada o sede cambiaron. */
    record GrupoActualizado(Grupo grupo) implements Cambio {
        @Override
        public String id() {
            return grupo.id();
        }
    }

    /** El grupo ya no existe en la universidad. */
    record GrupoBorrado(String id) implements Cambio {
    }
}
