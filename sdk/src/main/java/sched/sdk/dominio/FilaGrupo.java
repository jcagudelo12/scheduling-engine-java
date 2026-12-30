package sched.sdk.dominio;

import java.time.LocalDate;

/**
 * Una fila de la consulta de grupos: una franja de un grupo. Los números pueden venir nulos de la base;
 * el {@link ConstructorDeFoto} descarta los grupos con datos faltantes.
 *
 * <p>{@code sinHorario} es la columna opcional {@code no_schedule} (ADR 0022): 1 = el grupo no tiene franjas a propósito
 * (virtual asincrónico) y entonces {@code dia}, {@code inicio} y {@code fin} vienen nulos; 0 o nulo = un grupo normal.
 *
 * <p>{@code fechaInicio} y {@code fechaFin} son las columnas opcionales {@code start_date} y {@code end_date} (ADR 0025):
 * nulas en un grupo que dura todo el periodo.
 */
public record FilaGrupo(String idGrupo, String idCurso, Integer cupo, Integer cuposLibres, String jornada,
                        String sede, Integer dia, Integer inicio, Integer fin, Integer sinHorario,
                        LocalDate fechaInicio, LocalDate fechaFin) {

    /** Una fila sin fechas (una consulta que no trae las columnas {@code start_date} y {@code end_date}). */
    public FilaGrupo(String idGrupo, String idCurso, Integer cupo, Integer cuposLibres, String jornada,
                     String sede, Integer dia, Integer inicio, Integer fin, Integer sinHorario) {
        this(idGrupo, idCurso, cupo, cuposLibres, jornada, sede, dia, inicio, fin, sinHorario, null, null);
    }

    /** Una fila sin la marca (una consulta que no trae la columna {@code no_schedule}). */
    public FilaGrupo(String idGrupo, String idCurso, Integer cupo, Integer cuposLibres, String jornada,
                     String sede, Integer dia, Integer inicio, Integer fin) {
        this(idGrupo, idCurso, cupo, cuposLibres, jornada, sede, dia, inicio, fin, null);
    }
}
