package sched.sdk;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.time.ZoneOffset;
import sched.sdk.adaptadores.jdbc.Dialecto;
import sched.sdk.adaptadores.jdbc.FuenteJdbc;
import sched.sdk.aplicacion.IntervaloAdaptable.Politica;

/**
 * La configuración del agente, leída de variables de entorno (docs en sdk/README.md). Nunca imprime la clave:
 * {@link #toString()} la oculta.
 */
public record Configuracion(
        String dbUrl, String dbUsuario, String dbClave,
        Dialecto dialecto, ZoneId zonaDb,
        String sqlGrupos, String sqlAsignaturas, String sqlReglas, String sqlCambios, String sqlHuellas, String sqlAhora,
        String motor, boolean tls, Path tlsCert, Path tlsLlave, Path tlsCa,
        Politica intervalo, Duration esperaRespuesta, Duration esperaCarga, int gruposPorBloque, int enviosEnVuelo, Path estado,
        Deteccion deteccion, Duration solape, Duration lecturaCompletaCada, Duration huellaCada, int tiempoConsultaMs,
        int metricasPuerto, String metricasDireccion) {

    /** Cómo detecta los cambios: leyendo solo lo modificado (con redes de seguridad) o leyendo todo cada vez. */
    public enum Deteccion {
        INCREMENTAL, COMPLETA
    }

    /** Puerto de {@code /metrics} si no se indica otro (el habitual de los exportadores de Prometheus para agentes). */
    public static final int PUERTO_METRICAS_POR_DEFECTO = 9464;

    /**
     * Tiempo mínimo entre cálculos de la huella si no se indica otro: 10 s, lo que daban 5 ciclos de 2 s (el valor anterior,
     * medido el 2026-12-09), pero ahora no depende de cuánto dure cada ciclo.
     */
    public static final long HUELLA_CADA_MS_POR_DEFECTO = 10_000;

    /**
     * Intervalo de lectura adaptable si no se indica otro (medido en bench/results/sdk-intervalo-adaptable.md). El piso
     * bajó de 500 a 200 ms el 2026-12-13 (bench/results/dia-de-matricula.md, "Sugerencias viejas"): con 8.000 estudiantes
     * redujo otro 43 % las sugerencias viejas sin cambiar la CPU de la base; en reposo el intervalo sigue subiendo a 2 s.
     */
    public static final long INTERVALO_MIN_MS_POR_DEFECTO = 200;
    public static final long INTERVALO_MAX_MS_POR_DEFECTO = 2000;

    /**
     * Cambios que el SDK puede tener enviados al motor sin confirmar a la vez, si no se indica otro (ADR 0014, nota del 2026-12-13). 1 =
     * enviar uno y esperar su confirmación antes del siguiente, como antes del 2026-12-13. Elegido con la medición de
     * bench/results/dia-de-matricula.md ("Envío en ventana").
     */
    public static final int ENVIOS_EN_VUELO_POR_DEFECTO = 32;
    /** Tope de {@code SDK_ENVIOS_EN_VUELO}: más allá no hay ganancia y solo se acumula memoria en el stream. */
    public static final int ENVIOS_EN_VUELO_MAXIMO = 1024;

    /** Un valor obligatorio falta o es inválido. */
    public static final class ConfiguracionInvalida extends RuntimeException {
        private static final long serialVersionUID = 1L;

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
        String dbUrl = obligatorio(env, "SDK_DB_URL");
        Dialecto dialecto = dialecto(env, dbUrl);
        return new Configuracion(
                dbUrl, obligatorio(env, "SDK_DB_USUARIO"), clave, dialecto, zonaDb(env),
                valor(env, "SDK_SQL_GRUPOS", FuenteJdbc.SQL_GRUPOS),
                valor(env, "SDK_SQL_ASIGNATURAS", FuenteJdbc.SQL_ASIGNATURAS),
                valor(env, "SDK_SQL_REGLAS", FuenteJdbc.SQL_REGLAS),
                valor(env, "SDK_SQL_CAMBIOS", FuenteJdbc.SQL_CAMBIOS),
                sqlHuellas(env, dialecto),
                valor(env, "SDK_SQL_AHORA", dialecto.sqlAhora()),
                obligatorio(env, "SDK_MOTOR"), tls, cert, llave, ca,
                politicaDeIntervalo(env),
                Duration.ofMillis(entero(env, "SDK_TIMEOUT_RESPUESTA_MS", 10_000)),
                Duration.ofMillis(entero(env, "SDK_TIMEOUT_CARGA_MS", 60_000)),
                (int) entero(env, "SDK_GRUPOS_POR_BLOQUE", 200),
                enviosEnVuelo(env),
                Path.of(valor(env, "SDK_ESTADO", "sdk-estado.json")),
                deteccion, Duration.ofMillis(entero(env, "SDK_SOLAPE_MS", 10_000)),
                Duration.ofMillis(enteroOCero(env, "SDK_LECTURA_COMPLETA_CADA_MS", 60_000)),
                huellaCada(env, politicaDeIntervalo(env)),
                (int) entero(env, "SDK_DB_TIMEOUT_CONSULTA_MS", FuenteJdbc.TIEMPO_CONSULTA_MS),
                puertoMetricas(env), valor(env, "SDK_METRICAS_DIRECCION", "0.0.0.0"));
    }

    /**
     * La base: {@code SDK_DB_DIALECTO} (postgresql, mysql, mariadb, sqlserver u oracle) o, si falta, la que dice la URL JDBC
     * ({@code jdbc:postgresql:}, {@code jdbc:mysql:}, {@code jdbc:mariadb:}, {@code jdbc:sqlserver:}, {@code jdbc:oracle:}).
     */
    private static Dialecto dialecto(Map<String, String> env, String url) {
        String nombre = valor(env, "SDK_DB_DIALECTO", null);
        if (nombre != null) {
            try {
                return Dialecto.desdeNombre(nombre);
            } catch (IllegalArgumentException e) {
                throw new ConfiguracionInvalida("SDK_DB_DIALECTO: " + e.getMessage());
            }
        }
        Dialecto detectado = Dialecto.desdeUrl(url);
        if (detectado == null) {
            throw new ConfiguracionInvalida("no se reconoce la base de SDK_DB_URL; indique SDK_DB_DIALECTO "
                    + "(postgresql, mysql, mariadb, sqlserver u oracle)");
        }
        return detectado;
    }

    /** La zona en que la base guarda las fechas "sin zona" (UTC por defecto); no aplica a PostgreSQL con timestamptz. */
    private static ZoneId zonaDb(Map<String, String> env) {
        String zona = valor(env, "SDK_DB_ZONA", null);
        if (zona == null) {
            return ZoneOffset.UTC;
        }
        try {
            return ZoneId.of(zona.strip());
        } catch (DateTimeException e) {
            throw new ConfiguracionInvalida("SDK_DB_ZONA debe ser una zona como UTC o America/Bogota, no '" + zona + "'");
        }
    }

    /**
     * Las huellas: con {@code SDK_SQL_HUELLAS} las calcula esa consulta; si no, {@code SDK_HUELLA_MODO} (auto por defecto:
     * la vista {@code sdk_huellas} en PostgreSQL y el SDK en Java en las demás; {@code java} fuerza el cálculo en Java).
     * {@code null} = en Java.
     */
    private static String sqlHuellas(Map<String, String> env, Dialecto dialecto) {
        String propia = valor(env, "SDK_SQL_HUELLAS", null);
        String modo = valor(env, "SDK_HUELLA_MODO", "auto").toLowerCase();
        return switch (modo) {
            case "auto" -> propia != null ? propia : dialecto.sqlHuellas();
            case "java" -> {
                if (propia != null) {
                    throw new ConfiguracionInvalida("SDK_HUELLA_MODO=java no se combina con SDK_SQL_HUELLAS");
                }
                yield null;
            }
            case "sql" -> {
                String sql = propia != null ? propia : dialecto.sqlHuellas();
                if (sql == null) {
                    throw new ConfiguracionInvalida("SDK_HUELLA_MODO=sql en " + dialecto.nombre()
                            + " necesita SDK_SQL_HUELLAS (no hay consulta por defecto)");
                }
                yield sql;
            }
            default -> throw new ConfiguracionInvalida("SDK_HUELLA_MODO debe ser auto, java o sql, no '" + modo + "'");
        };
    }

    /**
     * El intervalo de lectura. Tres formas, de la más antigua a la más nueva:
     * <ul>
     *   <li>{@code SDK_INTERVALO_MS}: fijo (la configuración de siempre; mismo significado);</li>
     *   <li>{@code SDK_INTERVALO_MIN_MS} y/o {@code SDK_INTERVALO_MAX_MS}: adaptable entre ambos (si falta uno, se usa el
     *       valor por defecto, ajustado para que mínimo &lt;= máximo); igual a mínimo = máximo para un intervalo fijo;</li>
     *   <li>nada: adaptable con los valores por defecto.</li>
     * </ul>
     * Usar {@code SDK_INTERVALO_MS} junto con MIN/MAX es ambiguo y se rechaza.
     */
    private static Politica politicaDeIntervalo(Map<String, String> env) {
        boolean fijoIndicado = valor(env, "SDK_INTERVALO_MS", null) != null;
        boolean minIndicado = valor(env, "SDK_INTERVALO_MIN_MS", null) != null;
        boolean maxIndicado = valor(env, "SDK_INTERVALO_MAX_MS", null) != null;
        int vacios = (int) Math.min(entero(env, "SDK_INTERVALO_CICLOS_VACIOS", Politica.CICLOS_VACIOS_POR_DEFECTO), 1_000_000);
        double subida = decimal(env, "SDK_INTERVALO_FACTOR_SUBIDA", Politica.FACTOR_SUBIDA_POR_DEFECTO, false);
        double lectura = decimal(env, "SDK_INTERVALO_FACTOR_LECTURA", Politica.FACTOR_LECTURA_POR_DEFECTO, true);
        long min;
        long max;
        if (fijoIndicado && (minIndicado || maxIndicado)) {
            throw new ConfiguracionInvalida("SDK_INTERVALO_MS (intervalo fijo) no se combina con SDK_INTERVALO_MIN_MS / "
                    + "SDK_INTERVALO_MAX_MS: use uno u otro (un intervalo fijo es MIN = MAX)");
        } else if (fijoIndicado) {
            min = max = entero(env, "SDK_INTERVALO_MS", 0);
        } else {
            min = entero(env, "SDK_INTERVALO_MIN_MS", maxIndicado
                    ? Math.min(INTERVALO_MIN_MS_POR_DEFECTO, entero(env, "SDK_INTERVALO_MAX_MS", 0)) : INTERVALO_MIN_MS_POR_DEFECTO);
            max = entero(env, "SDK_INTERVALO_MAX_MS", Math.max(INTERVALO_MAX_MS_POR_DEFECTO, min));
        }
        if (min > max) {
            throw new ConfiguracionInvalida("SDK_INTERVALO_MIN_MS (" + min + ") no puede ser mayor que SDK_INTERVALO_MAX_MS (" + max + ")");
        }
        if (subida <= 1.0) {
            throw new ConfiguracionInvalida("SDK_INTERVALO_FACTOR_SUBIDA debe ser mayor que 1");
        }
        return new Politica(Duration.ofMillis(min), Duration.ofMillis(max), vacios, subida, lectura);
    }

    /**
     * Cada cuánto, como mínimo, se calcula la huella del catálogo. {@code SDK_HUELLA_CADA_MS} (por tiempo; 0 = en todos los
     * ciclos; 10 000 por defecto). {@code SDK_HUELLA_CADA} (la forma anterior, en ciclos) se sigue aceptando: equivale a
     * {@code N} ciclos del intervalo más largo (con intervalo fijo, exactamente N ciclos; N = 1 es en todos los ciclos).
     * Indicar las dos es ambiguo y se rechaza.
     */
    private static Duration huellaCada(Map<String, String> env, Politica intervalo) {
        boolean enMs = valor(env, "SDK_HUELLA_CADA_MS", null) != null;
        boolean enCiclos = valor(env, "SDK_HUELLA_CADA", null) != null;
        if (enMs && enCiclos) {
            throw new ConfiguracionInvalida("SDK_HUELLA_CADA (en ciclos) no se combina con SDK_HUELLA_CADA_MS (en milisegundos): use solo la segunda");
        }
        if (enCiclos) {
            long n = entero(env, "SDK_HUELLA_CADA", 1);
            if (n > 10_000) {
                throw new ConfiguracionInvalida("SDK_HUELLA_CADA debe estar entre 1 y 10000");
            }
            return n == 1 ? Duration.ZERO : intervalo.max().multipliedBy(n);
        }
        return Duration.ofMillis(enteroOCero(env, "SDK_HUELLA_CADA_MS", HUELLA_CADA_MS_POR_DEFECTO));
    }

    /** Un número decimal positivo; con {@code admiteCero}, también 0. */
    private static double decimal(Map<String, String> env, String nombre, double porDefecto, boolean admiteCero) {
        String v = valor(env, nombre, null);
        if (v == null) {
            return porDefecto;
        }
        try {
            double d = Double.parseDouble(v.strip());
            if (Double.isNaN(d) || Double.isInfinite(d) || d < 0 || (d == 0 && !admiteCero)) {
                throw new ConfiguracionInvalida(nombre + " debe ser un número " + (admiteCero ? "mayor o igual a 0" : "positivo"));
            }
            return d;
        } catch (NumberFormatException e) {
            throw new ConfiguracionInvalida(nombre + " debe ser un número, no '" + v + "'");
        }
    }

    /** {@code SDK_ENVIOS_EN_VUELO}: de 1 (uno por uno, sin ventana) a {@value #ENVIOS_EN_VUELO_MAXIMO}. */
    private static int enviosEnVuelo(Map<String, String> env) {
        long n = entero(env, "SDK_ENVIOS_EN_VUELO", ENVIOS_EN_VUELO_POR_DEFECTO);
        if (n > ENVIOS_EN_VUELO_MAXIMO) {
            throw new ConfiguracionInvalida("SDK_ENVIOS_EN_VUELO debe estar entre 1 y " + ENVIOS_EN_VUELO_MAXIMO);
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
        boolean propias = !sqlGrupos.equals(FuenteJdbc.SQL_GRUPOS) || !sqlAsignaturas.equals(FuenteJdbc.SQL_ASIGNATURAS)
                || !sqlReglas.equals(FuenteJdbc.SQL_REGLAS);
        // Las huellas en Java (null) salen de las mismas consultas de grupos, asignaturas y reglas: sirven con las propias.
        boolean huellasUtilizables = sqlHuellas == null || !sqlHuellas.equals(dialecto.sqlHuellas());
        boolean cambiosPropios = !sqlCambios.equals(FuenteJdbc.SQL_CAMBIOS) && huellasUtilizables;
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
        return "Configuracion[db=" + dbUrl + ", dialecto=" + dialecto.nombre() + ", usuario=" + dbUsuario + ", motor=" + motor + ", tls=" + tls
                + ", deteccion=" + deteccion + ", solape=" + solape + ", lecturaCompletaCada=" + lecturaCompletaCada + ", huellaCada=" + huellaCada
                + ", metricas=" + (metricasPuerto == 0 ? "desactivadas" : metricasDireccion + ":" + metricasPuerto)
                + ", intervalo=" + intervalo.min().toMillis() + (intervalo.esFija() ? " ms (fijo)" : "-" + intervalo.max().toMillis() + " ms (adaptable)") + ", gruposPorBloque=" + gruposPorBloque + ", enviosEnVuelo=" + enviosEnVuelo + ", estado=" + estado + "]";
    }
}
