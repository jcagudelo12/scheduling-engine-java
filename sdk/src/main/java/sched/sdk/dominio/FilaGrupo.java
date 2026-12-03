package sched.sdk.dominio;

/**
 * Una fila de la consulta de grupos: una franja de un grupo. Los números pueden venir nulos de la base;
 * el {@link ConstructorDeFoto} descarta los grupos con datos faltantes.
 */
public record FilaGrupo(String idGrupo, String idCurso, Integer cupo, Integer cuposLibres, String jornada,
                        String sede, Integer dia, Integer inicio, Integer fin) {
}
