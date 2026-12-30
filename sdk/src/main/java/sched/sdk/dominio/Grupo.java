package sched.sdk.dominio;

import java.time.LocalDate;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Un grupo (sección) de una asignatura con su horario y su cupo. Las franjas siempre están
 * ordenadas y sin repetidas, de modo que dos grupos iguales son {@code equals}. Un grupo sin franjas es un grupo sin
 * horario (virtual asincrónico, ADR 0022); que sea a propósito lo comprueba {@link ConstructorDeFoto}.
 *
 * <p>{@code fechaInicio} y {@code fechaFin} son el primer y el último día de clases, ambos incluidos, de un grupo que dura solo
 * parte del periodo (ADR 0025): van las dos o ninguna, y sin ellas el grupo dura todo el periodo.
 *
 * @param jornada opcional ({@code null} si no hay), por ejemplo "diurna"
 * @param sede    opcional ({@code null} si no hay), por ejemplo "Sede Norte"
 */
public record Grupo(String id, String curso, int cupo, int cuposLibres, String jornada, String sede,
                    List<Franja> franjas, LocalDate fechaInicio, LocalDate fechaFin) {

    private static final Pattern IDENTIFICADOR = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    public Grupo {
        jornada = vacioANulo(jornada);
        sede = vacioANulo(sede);
        franjas = franjas.stream().sorted().distinct().toList();
    }

    /** Un grupo que dura todo el periodo (sin fechas). */
    public Grupo(String id, String curso, int cupo, int cuposLibres, String jornada, String sede, List<Franja> franjas) {
        this(id, curso, cupo, cuposLibres, jornada, sede, franjas, null, null);
    }

    private static String vacioANulo(String texto) {
        return texto == null || texto.isBlank() ? null : texto;
    }

    /** El mismo grupo con otro cupo libre (lo único que cambia en un evento de cupos). */
    public Grupo conCuposLibres(int libres) {
        return new Grupo(id, curso, cupo, libres, jornada, sede, franjas, fechaInicio, fechaFin);
    }

    /**
     * Motivo por el que el motor rechazaría este grupo, o {@code null} si es válido. Son las mismas reglas del motor:
     * un solo grupo inválido haría que descartara una carga completa entera.
     */
    public String problema() {
        if (id == null || !IDENTIFICADOR.matcher(id).matches()) {
            return "identificador de grupo inválido";
        }
        if (curso == null || !IDENTIFICADOR.matcher(curso).matches()) {
            return "identificador de asignatura inválido";
        }
        if (cupo < 0 || cuposLibres < 0) {
            return "cupo negativo";
        }
        for (Franja franja : franjas) {
            String problema = franja.problema();
            if (problema != null) {
                return problema;
            }
        }
        if (textoInvalido(jornada)) {
            return "jornada de más de 64 caracteres o con caracteres de control";
        }
        if (textoInvalido(sede)) {
            return "sede de más de 64 caracteres o con caracteres de control";
        }
        return problemaDeFechas();
    }

    private String problemaDeFechas() {
        if (fechaInicio == null && fechaFin == null) {
            return null;
        }
        if (fechaInicio == null || fechaFin == null) {
            return "solo trae una de las dos fechas (start_date y end_date van las dos o ninguna)";
        }
        // AAAA-MM-DD solo admite años de cuatro cifras.
        if (anioInvalido(fechaInicio) || anioInvalido(fechaFin)) {
            return "fecha fuera de los años 1 a 9999";
        }
        if (fechaInicio.isAfter(fechaFin)) {
            return "la fecha de inicio (" + fechaInicio + ") es posterior a la de fin (" + fechaFin + ")";
        }
        return null;
    }

    private static boolean anioInvalido(LocalDate fecha) {
        return fecha.getYear() < 1 || fecha.getYear() > 9999;
    }

    private static boolean textoInvalido(String texto) {
        return texto != null && (texto.length() > 64 || texto.chars().anyMatch(Character::isISOControl));
    }

    /** Valida un identificador de asignatura (para los créditos). */
    static boolean identificadorValido(String id) {
        return id != null && IDENTIFICADOR.matcher(id).matches();
    }
}
