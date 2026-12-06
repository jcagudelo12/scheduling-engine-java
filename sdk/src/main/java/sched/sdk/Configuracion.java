package sched.sdk;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import sched.sdk.adaptadores.postgres.FuentePostgres;

/**
 * La configuración del agente, leída de variables de entorno (docs en sdk/README.md). Nunca imprime la clave:
 * {@link #toString()} la oculta.
 */
public record Configuracion(
        String dbUrl, String dbUsuario, String dbClave,
        String sqlGrupos, String sqlAsignaturas, String sqlReglas,
        String motor, boolean tls, Path tlsCert, Path tlsLlave, Path tlsCa,
        Duration intervalo, Duration esperaRespuesta, Duration esperaCarga, int gruposPorBloque, Path estado) {

    /** Un valor obligatorio falta o es inválido. */
    public static final class ConfiguracionInvalida extends RuntimeException {
        public ConfiguracionInvalida(String mensaje) {
            super(mensaje);
        }
    }

    public static Configuracion desde(Map<String, String> env) {
        String clave = valor(env, "SDK_DB_CLAVE", null);
        String archivoClave = valor(env, "SDK_DB_CLAVE_ARCHIVO", null);
        if (clave == null && archivoClave != null) {
            try {
                clave = Files.readString(Path.of(archivoClave)).strip();
            } catch (IOException e) {
                throw new ConfiguracionInvalida("no se puede leer SDK_DB_CLAVE_ARCHIVO (" + archivoClave + "): " + e.getMessage());
            }
        }
        if (clave == null) {
            throw new ConfiguracionInvalida("falta SDK_DB_CLAVE (o SDK_DB_CLAVE_ARCHIVO)");
        }
        String tlsModo = valor(env, "SDK_TLS", "required").toLowerCase();
        if (!tlsModo.equals("required") && !tlsModo.equals("disabled")) {
            throw new ConfiguracionInvalida("SDK_TLS debe ser required o disabled, no '" + tlsModo + "'");
        }
        boolean tls = tlsModo.equals("required");
        Path cert = ruta(env, "SDK_TLS_CERT");
        Path llave = ruta(env, "SDK_TLS_KEY");
        Path ca = ruta(env, "SDK_TLS_CA");
        if (tls && (cert == null || llave == null || ca == null)) {
            throw new ConfiguracionInvalida("con SDK_TLS=required hacen falta SDK_TLS_CERT, SDK_TLS_KEY y SDK_TLS_CA");
        }
        return new Configuracion(
                obligatorio(env, "SDK_DB_URL"), obligatorio(env, "SDK_DB_USUARIO"), clave,
                valor(env, "SDK_SQL_GRUPOS", FuentePostgres.SQL_GRUPOS),
                valor(env, "SDK_SQL_ASIGNATURAS", FuentePostgres.SQL_ASIGNATURAS),
                valor(env, "SDK_SQL_REGLAS", FuentePostgres.SQL_REGLAS),
                obligatorio(env, "SDK_MOTOR"), tls, cert, llave, ca,
                Duration.ofMillis(entero(env, "SDK_INTERVALO_MS", 2000)),
                Duration.ofMillis(entero(env, "SDK_TIMEOUT_RESPUESTA_MS", 10_000)),
                Duration.ofMillis(entero(env, "SDK_TIMEOUT_CARGA_MS", 60_000)),
                (int) entero(env, "SDK_GRUPOS_POR_BLOQUE", 200),
                Path.of(valor(env, "SDK_ESTADO", "sdk-estado.json")));
    }

    private static String valor(Map<String, String> env, String nombre, String porDefecto) {
        String v = env.get(nombre);
        return v == null || v.isBlank() ? porDefecto : v;
    }

    private static String obligatorio(Map<String, String> env, String nombre) {
        String v = valor(env, nombre, null);
        if (v == null) {
            throw new ConfiguracionInvalida("falta " + nombre);
        }
        return v;
    }

    private static Path ruta(Map<String, String> env, String nombre) {
        String v = valor(env, nombre, null);
        return v == null ? null : Path.of(v);
    }

    private static long entero(Map<String, String> env, String nombre, long porDefecto) {
        String v = valor(env, nombre, null);
        if (v == null) {
            return porDefecto;
        }
        try {
            long n = Long.parseLong(v.strip());
            if (n <= 0) {
                throw new ConfiguracionInvalida(nombre + " debe ser un entero positivo");
            }
            return n;
        } catch (NumberFormatException e) {
            throw new ConfiguracionInvalida(nombre + " debe ser un entero, no '" + v + "'");
        }
    }

    @Override
    public String toString() {
        return "Configuracion[db=" + dbUrl + ", usuario=" + dbUsuario + ", motor=" + motor + ", tls=" + tls
                + ", intervalo=" + intervalo + ", gruposPorBloque=" + gruposPorBloque + ", estado=" + estado + "]";
    }
}
