package sched.server;

/** Cómo se autentica a quien consulta por HTTP (ADR 0004). */
enum AuthMode {
    /** Token firmado por la institución en {@code Authorization: Bearer}. Es lo normal. */
    JWT,
    /** Sin autenticación: el contexto del estudiante llega en el cuerpo. Solo para desarrollo y pruebas. */
    NONE;

    static AuthMode parse(String value) {
        return switch (value) {
            case "jwt" -> JWT;
            case "none" -> NONE;
            default -> throw new IllegalArgumentException(
                    "SCHED_AUTH inválido: '" + value + "' (use jwt o none)");
        };
    }

    /**
     * Lee {@code SCHED_ALLOW_INSECURE_AUTH}: el permiso explícito para servir consultas con {@code SCHED_AUTH=none}.
     * {@code true} lo concede; {@code false} o vacío, no (sin distinguir mayúsculas). Cualquier otro valor impide
     * arrancar, para que un error de escritura no se interprete en silencio.
     */
    static boolean parseAllowInsecure(String value) {
        if (value.equalsIgnoreCase("true")) {
            return true;
        }
        if (value.isEmpty() || value.equalsIgnoreCase("false")) {
            return false;
        }
        throw new IllegalArgumentException(
                "SCHED_ALLOW_INSECURE_AUTH inválido: '" + value + "' (use true o false)");
    }
}
