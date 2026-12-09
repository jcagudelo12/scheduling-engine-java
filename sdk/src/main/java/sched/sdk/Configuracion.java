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
        String sqlGrupos, String sqlAsignaturas, String sqlReglas, String sqlCambios, String sqlHuellas,
        String motor, boolean tls, Path tlsCert, Path tlsLlave, Path tlsCa,
        Duration intervalo, Duration esperaRespuesta, Duration esperaCarga, int gruposPorBloque, Path estado,
        Deteccion deteccion, Duration solape, Duration lecturaCompletaCada, int huellaCada, int tiempoConsultaMs,
        int metricasPuerto, String metricasDireccion) {

    /** Cómo detecta los cambios: leyendo solo lo modificado (con redes de seguridad) o leyendo todo cada vez. */
    public enum Deteccion {
        INCREMENTAL, COMPLETA
    }

    /** Puerto de {@code /metrics} si no se indica otro (el habitual de los exportadores de Prometheus para agentes). */
    public static final int PUERTO_METRICAS_POR_DEFECTO = 9464;

    /** Ciclos entre cálculos de la huella si no se indica otro. */
    public static final int HUELLA_CADA_POR_DEFECTO = 5;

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
        String modo = valor(env, "SDK_DETECCION", "incremental").toLowerCase();
        Deteccion deteccion = switch (modo) {
            case "incremental" -> Deteccion.INCREMENTAL;
            case "completa" -> Deteccion.COMPLETA;
            default -> throw new ConfiguracionInvalida("SDK_DETECCION debe ser incremental o completa, no '" + modo + "'");
        };
        return new Configuracion(
                obligatorio(env, "SDK_DB_URL"), obligatorio(env, "SDK_DB_USUARIO"), clave,
                valor(env, "SDK_SQL_GRUPOS", FuentePostgres.SQL_GRUPOS),
                valor(env, "SDK_SQL_ASIGNATURAS", FuentePostgres.SQL_ASIGNATURAS),
                valor(env, "SDK_SQL_REGLAS", FuentePostgres.SQL_REGLAS),
                valor(env, "SDK_SQL_CAMBIOS", FuentePostgres.SQL_CAMBIOS),
                valor(env, "SDK_SQL_HUELLAS", FuentePostgres.SQL_HUELLAS),
                obligatorio(env, "SDK_MOTOR"), tls, cert, llave, ca,
                Duration.ofMillis(entero(env, "SDK_INTERVALO_MS", 2000)),
                Duration.ofMillis(entero(env, "SDK_TIMEOUT_RESPUESTA_MS", 10_000)),
                Duration.ofMillis(entero(env, "SDK_TIMEOUT_CARGA_MS", 60_000)),
                (int) entero(env, "SDK_GRUPOS_POR_BLOQUE", 200),
                Path.of(valor(env, "SDK_ESTADO", "sdk-estado.json")),
                deteccion, Duration.ofMillis(entero(env, "SDK_SOLAPE_MS", 10_000)),
                Duration.ofMillis(enteroOCero(env, "SDK_LECTURA_COMPLETA_CADA_MS", 60_000)),
                huellaCada(env),
                (int) entero(env, "SDK_DB_TIMEOUT_CONSULTA_MS", FuentePostgres.TIEMPO_CONSULTA_MS),
                puertoMetricas(env), valor(env, "SDK_METRICAS_DIRECCION", "0.0.0.0"));
    }

    /**
     * {@code SDK_HUELLA_CADA}: cada cuántos ciclos incrementales se calcula la huella del catálogo (por defecto
     * {@value #HUELLA_CADA_POR_DEFECTO}; 1 = en todos, como antes).
     */
    private static int huellaCada(Map<String, String> env) {
        long n = entero(env, "SDK_HUELLA_CADA", HUELLA_CADA_POR_DEFECTO);
        if (n > 10_000) {
            throw new ConfiguracionInvalida("SDK_HUELLA_CADA debe estar entre 1 y 10000");
        }
        return (int) n;
    }

    /** {@code SDK_METRICAS_PUERTO}: 9464 por defecto; {@code 0} desactiva el endpoint {@code /metrics}. */
    private static int puertoMetricas(Map<String, String> env) {
        long puerto = enteroOCero(env, "SDK_METRICAS_PUERTO", PUERTO_METRICAS_POR_DEFECTO);
        if (puerto > 65_535) {
            throw new ConfiguracionInvalida("SDK_METRICAS_PUERTO debe estar entre 0 y 65535");
        }
        return (int) puerto;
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

    /** Como {@link #entero} pero admite 0 (por ejemplo, "nunca"). */
    private static long enteroOCero(Map<String, String> env, String nombre, long porDefecto) {
        String v = valor(env, nombre, null);
        if (v == null) {
            return porDefecto;
        }
        try {
            long n = Long.parseLong(v.strip());
            if (n < 0) {
                throw new ConfiguracionInvalida(nombre + " debe ser un entero positivo o 0");
            }
            return n;
        } catch (NumberFormatException e) {
            throw new ConfiguracionInvalida(nombre + " debe ser un entero, no '" + v + "'");
        }
    }

    /**
     * La lectura incremental usa las vistas del contrato. Si la universidad puso consultas propias de grupos,
     * asignaturas o reglas pero no las de cambios y huellas, no hay cómo leer solo lo modificado: se usa la lectura completa.
     */
    public boolean incrementalPosible() {
        boolean propias = !sqlGrupos.equals(FuentePostgres.SQL_GRUPOS) || !sqlAsignaturas.equals(FuentePostgres.SQL_ASIGNATURAS)
                || !sqlReglas.equals(FuentePostgres.SQL_REGLAS);
        boolean cambiosPropios = !sqlCambios.equals(FuentePostgres.SQL_CAMBIOS) && !sqlHuellas.equals(FuentePostgres.SQL_HUELLAS);
        return !propias || cambiosPropios;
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
                + ", deteccion=" + deteccion + ", solape=" + solape + ", lecturaCompletaCada=" + lecturaCompletaCada + ", huellaCada=" + huellaCada
                + ", metricas=" + (metricasPuerto == 0 ? "desactivadas" : metricasDireccion + ":" + metricasPuerto)
                + ", intervalo=" + intervalo + ", gruposPorBloque=" + gruposPorBloque + ", estado=" + estado + "]";
    }
}
