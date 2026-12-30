package sched.domain;

/**
 * La forma segura de un identificador que llega de fuera (estudiante, curso, grupo, {@code kid}, id de solicitud):
 * solo letras y dígitos ASCII, {@code '.'}, {@code '_'} y {@code '-'}. Así puede ir a un log o a un nombre de archivo
 * sin falsificar líneas ni rutas con separadores.
 */
public final class Identifiers {

    private Identifiers() {
    }

    /** {@code true} si no está vacío, tiene a lo sumo {@code maxLength} caracteres y todos son seguros. */
    public static boolean isSafe(String value, int maxLength) {
        return !value.isEmpty() && value.length() <= maxLength && hasOnlySafeChars(value);
    }

    /** {@code true} si ningún carácter se sale de {@code [A-Za-z0-9._-]} (no mira la longitud). */
    public static boolean hasOnlySafeChars(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '_' || c == '.';
            if (!allowed) {
                return false;
            }
        }
        return true;
    }
}
