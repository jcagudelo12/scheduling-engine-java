package sched.sdk.adaptadores.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;

/**
 * Lo único que cambia de una base SQL a otra (ADR 0016). {@link FuenteJdbc} hace todo el trabajo genérico (leer, armar la
 * foto, reconectar); cada dialecto solo sabe:
 * <ul>
 *   <li>cómo se pregunta la <b>hora del servidor</b> ({@link #sqlAhora()}) y, si la base puede, cómo se calcula la huella
 *       en SQL ({@link #sqlHuellas()}; {@code null} = la calcula el SDK en Java, ver {@link Huella});</li>
 *   <li>cómo se envía y se lee una <b>marca de tiempo</b> ({@link #fijarMarca}, {@link #leerMarca}): PostgreSQL guarda
 *       {@code timestamptz} (con zona); las otras tres suelen guardar fechas "sin zona", que el SDK interpreta en la zona
 *       indicada (UTC por defecto);</li>
 *   <li>qué <b>propiedades</b> de conexión y qué ajustes de sesión usa (tiempos máximos, solo lectura, aislamiento);</li>
 *   <li>qué errores significan "la conexión se cayó" ({@link #esFalloDeConexion}), para reabrirla.</li>
 * </ul>
 * Las consultas de grupos, asignaturas, reglas y cambios son SQL estándar y no están aquí: son iguales en las cuatro.
 */
public enum Dialecto {

    POSTGRESQL("postgresql", "jdbc:postgresql:") {
        @Override
        public String sqlAhora() {
            return "SELECT now() AS db_now";
        }

        /** La huella de PostgreSQL ya existe como vista del contrato (university/db/004_lectura_incremental.sql). */
        @Override
        public String sqlHuellas() {
            return "SELECT group_count, group_id_hash, credits_hash, max_credits, now() AS db_now FROM sdk_huellas";
        }

        @Override
        public void fijarMarca(PreparedStatement p, int posicion, Instant marca, ZoneId zona) throws SQLException {
            p.setObject(posicion, OffsetDateTime.ofInstant(marca, ZoneOffset.UTC));
        }

        @Override
        public Instant leerMarca(ResultSet r, int columna, ZoneId zona) throws SQLException {
            OffsetDateTime v = r.getObject(columna, OffsetDateTime.class);
            return v == null ? null : v.toInstant();
        }

        @Override
        void propiedades(Properties p, int tiempoConsultaMs) {
            p.setProperty("connectTimeout", "5");   // segundos
            p.setProperty("socketTimeout", "30");
            p.setProperty("tcpKeepAlive", "true");
            p.setProperty("ApplicationName", "sched-sdk");
            // El tiempo máximo lo aplica el servidor: así falla la consulta y no solo el cliente.
            p.setProperty("options", "-c statement_timeout=" + tiempoConsultaMs);
        }

        @Override
        void aislamiento(Connection c) throws SQLException {
            c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
        }

        @Override
        void limitarConsulta(Statement s, int tiempoConsultaMs) {
            // statement_timeout ya va en la conexión
        }

        @Override
        boolean esFalloDeConexion(SQLException e) {
            String estado = e.getSQLState();
            return estado != null && (estado.startsWith("08") || estado.startsWith("57P"));
        }
    },

    MYSQL("mysql", "jdbc:mysql:", "jdbc:mariadb:") {
        @Override
        public String sqlAhora() {
            return "SELECT UTC_TIMESTAMP(6) AS db_now";
        }

        @Override
        public void fijarMarca(PreparedStatement p, int posicion, Instant marca, ZoneId zona) throws SQLException {
            p.setObject(posicion, LocalDateTime.ofInstant(marca, zona));
        }

        @Override
        public Instant leerMarca(ResultSet r, int columna, ZoneId zona) throws SQLException {
            LocalDateTime v = r.getObject(columna, LocalDateTime.class);
            return v == null ? null : v.atZone(zona).toInstant();
        }

        @Override
        void propiedades(Properties p, int tiempoConsultaMs) {
            p.setProperty("connectTimeout", "5000");   // milisegundos
            p.setProperty("socketTimeout", "30000");
            p.setProperty("tcpKeepAlive", "true");
        }

        @Override
        void iniciarSesion(Connection c, int tiempoConsultaMs) throws SQLException {
            // Los TIMESTAMP de MySQL se muestran en la zona de la sesión: UTC para que "sin zona" signifique UTC.
            try (Statement s = c.createStatement()) {
                s.execute("SET time_zone = '+00:00'");
            }
        }

        @Override
        void aislamiento(Connection c) throws SQLException {
            c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
        }

        // 2006/2013: "server has gone away" / "lost connection"; 1053: apagado; 1927: conexión matada (MariaDB);
        // 1317 / 70100: consulta interrumpida por KILL (MySQL); 4031: cerrada por inactividad.
        private static final Set<Integer> CODIGOS = Set.of(2006, 2013, 1053, 1927, 1317, 4031);

        @Override
        boolean esFalloDeConexion(SQLException e) {
            String estado = e.getSQLState();
            return CODIGOS.contains(e.getErrorCode()) || (estado != null && (estado.startsWith("08") || estado.equals("70100")));
        }
    },

    SQLSERVER("sqlserver", "jdbc:sqlserver:") {
        @Override
        public String sqlAhora() {
            return "SELECT SYSUTCDATETIME() AS db_now";
        }

        @Override
        public void fijarMarca(PreparedStatement p, int posicion, Instant marca, ZoneId zona) throws SQLException {
            p.setObject(posicion, LocalDateTime.ofInstant(marca, zona));   // datetime2
        }

        @Override
        public Instant leerMarca(ResultSet r, int columna, ZoneId zona) throws SQLException {
            LocalDateTime v = r.getObject(columna, LocalDateTime.class);
            return v == null ? null : v.atZone(zona).toInstant();
        }

        @Override
        void propiedades(Properties p, int tiempoConsultaMs) {
            p.setProperty("loginTimeout", "5");   // segundos
            p.setProperty("applicationName", "sched-sdk");
        }

        @Override
        void iniciarSesion(Connection c, int tiempoConsultaMs) throws SQLException {
            // Si una fila está bloqueada por una escritura, esperar a lo sumo el tiempo máximo de consulta (el valor
            // por defecto es esperar para siempre).
            try (Statement s = c.createStatement()) {
                s.execute("SET LOCK_TIMEOUT " + tiempoConsultaMs);
            }
        }

        /**
         * SNAPSHOT (lecturas coherentes sin bloquear a las escrituras) si la base lo permite
         * ({@code ALLOW_SNAPSHOT_ISOLATION ON}; sdk/esquemas/sqlserver/ lo activa); si no, READ COMMITTED.
         */
        @Override
        void aislamiento(Connection c) throws SQLException {
            try {
                c.setTransactionIsolation(4096);   // SQLServerConnection.TRANSACTION_SNAPSHOT
            } catch (SQLException e) {
                c.rollback();
                c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            }
        }

        // 233, 10053, 10054, 10060: conexión cerrada o reiniciada; 596: sesión matada; 6005: apagado; 0 sin estado: el
        // controlador la marcó como cerrada.
        private static final Set<Integer> CODIGOS = Set.of(233, 596, 6005, 10053, 10054, 10060);

        @Override
        boolean esFalloDeConexion(SQLException e) {
            String estado = e.getSQLState();
            return CODIGOS.contains(e.getErrorCode()) || (estado != null && estado.startsWith("08"));
        }
    },

    ORACLE("oracle", "jdbc:oracle:") {
        @Override
        public String sqlAhora() {
            return "SELECT CAST(SYS_EXTRACT_UTC(SYSTIMESTAMP) AS TIMESTAMP) AS db_now FROM dual";
        }

        @Override
        public void fijarMarca(PreparedStatement p, int posicion, Instant marca, ZoneId zona) throws SQLException {
            p.setObject(posicion, LocalDateTime.ofInstant(marca, zona));
        }

        @Override
        public Instant leerMarca(ResultSet r, int columna, ZoneId zona) throws SQLException {
            LocalDateTime v = r.getObject(columna, LocalDateTime.class);
            return v == null ? null : v.atZone(zona).toInstant();
        }

        @Override
        void propiedades(Properties p, int tiempoConsultaMs) {
            p.setProperty("oracle.net.CONNECT_TIMEOUT", "5000");   // milisegundos
            p.setProperty("oracle.jdbc.ReadTimeout", "30000");
            p.setProperty("v$session.program", "sched-sdk");
        }

        @Override
        void iniciarSesion(Connection c, int tiempoConsultaMs) throws SQLException {
            try (Statement s = c.createStatement()) {
                s.execute("ALTER SESSION SET TIME_ZONE = 'UTC'");
            }
        }

        /**
         * Oracle no tiene REPEATABLE READ; una transacción de solo lectura ya ve una foto coherente de toda la
         * transacción (el controlador la abre con {@code SET TRANSACTION READ ONLY} al llamar a setReadOnly).
         */
        @Override
        void aislamiento(Connection c) {
        }

        // ORA-03113/03114/03135: conexión perdida; 00028/00031: sesión matada; 01012: sin sesión; 01033/01034/01089/01090:
        // base iniciando o apagándose; 17002/17008/17410: error de red o conexión cerrada (las del controlador).
        private static final Set<Integer> CODIGOS = Set.of(3113, 3114, 3135, 28, 31, 1012, 1033, 1034, 1089, 1090, 17002, 17008, 17410);

        @Override
        boolean esFalloDeConexion(SQLException e) {
            String estado = e.getSQLState();
            return CODIGOS.contains(e.getErrorCode()) || (estado != null && estado.startsWith("08"));
        }
    };

    private final String nombre;
    private final String[] prefijosUrl;

    Dialecto(String nombre, String... prefijosUrl) {
        this.nombre = nombre;
        this.prefijosUrl = prefijosUrl;
    }

    public String nombre() {
        return nombre;
    }

    /** La consulta de la hora del servidor, en UTC, con la columna {@code db_now}. */
    public abstract String sqlAhora();

    /** La consulta de huellas de esta base, o {@code null} si el SDK las calcula en Java (lo habitual: portable). */
    public String sqlHuellas() {
        return null;
    }

    /** Pone la marca como parámetro de una comparación con {@code updated_at}. */
    public abstract void fijarMarca(PreparedStatement p, int posicion, Instant marca, ZoneId zona) throws SQLException;

    /** Lee una marca (columna {@code updated_at} o {@code db_now}) como instante. {@code null} si la fila trae NULL. */
    public abstract Instant leerMarca(ResultSet r, int columna, ZoneId zona) throws SQLException;

    /** Propiedades de conexión propias de la base (tiempos de conexión y de lectura, nombre de la aplicación). */
    abstract void propiedades(Properties propiedades, int tiempoConsultaMs);

    /** Ajustes de la sesión recién abierta (zona horaria, esperas por bloqueos). Por defecto, ninguno. */
    void iniciarSesion(Connection c, int tiempoConsultaMs) throws SQLException {
    }

    /** El nivel de aislamiento más fuerte que la base ofrece sin bloquear escrituras: una foto coherente por lectura. */
    abstract void aislamiento(Connection c) throws SQLException;

    /** Tiempo máximo de una consulta. Por defecto, el del estándar JDBC (en segundos, redondeando hacia arriba). */
    void limitarConsulta(Statement s, int tiempoConsultaMs) throws SQLException {
        s.setQueryTimeout(Math.max(1, (tiempoConsultaMs + 999) / 1000));
    }

    /** {@code true} si el error significa que la conexión se cayó (no que la consulta esté mal). */
    abstract boolean esFalloDeConexion(SQLException e);

    /** El dialecto por su nombre ({@code postgresql}, {@code mysql}, {@code mariadb}, {@code sqlserver}, {@code oracle}, con alias). */
    public static Dialecto desdeNombre(String texto) {
        return switch (texto.strip().toLowerCase(Locale.ROOT)) {
            case "postgresql", "postgres", "pg" -> POSTGRESQL;
            case "mysql", "mariadb" -> MYSQL;
            case "sqlserver", "mssql", "sql-server", "sql_server" -> SQLSERVER;
            case "oracle" -> ORACLE;
            default -> throw new IllegalArgumentException("dialecto desconocido '" + texto
                    + "' (use postgresql, mysql, mariadb, sqlserver u oracle)");
        };
    }

    /** El dialecto que corresponde a la URL JDBC, o {@code null} si no se reconoce. */
    public static Dialecto desdeUrl(String url) {
        String u = url.strip().toLowerCase(Locale.ROOT);
        for (Dialecto d : values()) {
            for (String prefijo : d.prefijosUrl) {
                if (u.startsWith(prefijo)) {
                    return d;
                }
            }
        }
        return null;
    }
}
