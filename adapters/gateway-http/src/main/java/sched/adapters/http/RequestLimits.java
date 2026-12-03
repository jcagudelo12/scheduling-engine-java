package sched.adapters.http;

/**
 * Límites de tamaño de las solicitudes de consulta. Acotan el trabajo que una sola solicitud
 * puede pedirle al motor: la búsqueda crece de forma exponencial con los cursos.
 *
 * <p>Los valores por defecto son los de un pregrado: 12 cursos por solicitud, 42 ventanas a
 * evitar o permitir (6 días de 7 franjas), ids de hasta 64 caracteres y cuerpos de hasta 64 KiB;
 * hasta 10 jornadas y 20 sedes en los filtros, de hasta 64 caracteres cada una.
 *
 * @param maxCourses máximo de cursos en {@code eligible_courses}, de elementos en
 *     {@code selection} y de grupos en {@code enrolled}
 * @param maxAvoid máximo de ventanas en {@code avoid} y en {@code allowed}
 * @param maxIdLength longitud máxima de cualquier id (estudiante, curso o grupo)
 * @param maxBodyBytes tamaño máximo del cuerpo HTTP en bytes
 * @param maxShifts máximo de elementos en {@code shifts} (jornadas)
 * @param maxCampuses máximo de elementos en {@code campuses} (sedes)
 * @param maxFilterTextLength longitud máxima de cada jornada o sede
 */
public record RequestLimits(
        int maxCourses,
        int maxAvoid,
        int maxIdLength,
        long maxBodyBytes,
        int maxShifts,
        int maxCampuses,
        int maxFilterTextLength) {

    public static final RequestLimits DEFAULTS = new RequestLimits(12, 42, 64, 64 * 1024);

    public RequestLimits {
        if (maxCourses < 1 || maxAvoid < 0 || maxIdLength < 1 || maxBodyBytes < 1
                || maxShifts < 0 || maxCampuses < 0 || maxFilterTextLength < 1) {
            throw new IllegalArgumentException("Límites de solicitud inválidos: cursos=" + maxCourses
                    + ", avoid=" + maxAvoid + ", id=" + maxIdLength + ", cuerpo=" + maxBodyBytes
                    + ", jornadas=" + maxShifts + ", sedes=" + maxCampuses + ", texto=" + maxFilterTextLength);
        }
    }

    /** Con los límites por defecto de los filtros de jornada y sede (10, 20 y 64 caracteres). */
    public RequestLimits(int maxCourses, int maxAvoid, int maxIdLength, long maxBodyBytes) {
        this(maxCourses, maxAvoid, maxIdLength, maxBodyBytes, 10, 20, 64);
    }
}
