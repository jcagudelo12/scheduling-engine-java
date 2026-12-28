package sched.sdk.dominio;

/**
 * Una fila de la consulta de grupos: una franja de un grupo. Los números pueden venir nulos de la base;
 * el {@link ConstructorDeFoto} descarta los grupos con datos faltantes.
 *
 * <p>{@code sinHorario} es la columna opcional {@code no_schedule} (ADR 0022): 1 = el grupo no tiene franjas a propósito
 * (virtual asincrónico) y entonces {@code dia}, {@code inicio} y {@code fin} vienen nulos; 0 o nulo = un grupo normal.
 */
public record FilaGrupo(String idGrupo, String idCurso, Integer cupo, Integer cuposLibres, String jornada,
                        String sede, Integer dia, Integer inicio, Integer fin, Integer sinHorario) {

    /** Una fila sin la marca (una consulta que no trae la columna {@code no_schedule}). */
    public FilaGrupo(String idGrupo, String idCurso, Integer cupo, Integer cuposLibres, String jornada,
                     String sede, Integer dia, Integer inicio, Integer fin) {
        this(idGrupo, idCurso, cupo, cuposLibres, jornada, sede, dia, inicio, fin, null);
    }
}
