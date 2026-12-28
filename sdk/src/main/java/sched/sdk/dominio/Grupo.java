package sched.sdk.dominio;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Un grupo (sección) de una asignatura con su horario y su cupo. Las franjas siempre están
 * ordenadas y sin repetidas, de modo que dos grupos iguales son {@code equals}. Un grupo sin franjas es un grupo sin
 * horario (virtual asincrónico, ADR 0022); que sea a propósito lo comprueba {@link ConstructorDeFoto}.
 *
 * @param jornada opcional ({@code null} si no hay), por ejemplo "diurna"
 * @param sede    opcional ({@code null} si no hay), por ejemplo "Sede Norte"
 */
public record Grupo(String id, String curso, int cupo, int cuposLibres, String jornada, String sede,
                    List<Franja> franjas) {

    private static final Pattern IDENTIFICADOR = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    public Grupo {
        jornada = vacioANulo(jornada);
        sede = vacioANulo(sede);
        franjas = franjas.stream().sorted().distinct().toList();
    }

    private static String vacioANulo(String texto) {
        return texto == null || texto.isBlank() ? null : texto;
    }

    /** El mismo grupo con otro cupo libre (lo único que cambia en un evento de cupos). */
    public Grupo conCuposLibres(int libres) {
        return new Grupo(id, curso, cupo, libres, jornada, sede, franjas);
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
        return null;
    }

    private static boolean textoInvalido(String texto) {
        return texto != null && (texto.length() > 64 || texto.chars().anyMatch(Character::isISOControl));
    }

    /** Valida un identificador de asignatura (para los créditos). */
    static boolean identificadorValido(String id) {
        return id != null && IDENTIFICADOR.matcher(id).matches();
    }
}
