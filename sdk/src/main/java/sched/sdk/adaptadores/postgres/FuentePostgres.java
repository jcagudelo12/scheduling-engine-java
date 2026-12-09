package sched.sdk.adaptadores.postgres;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sched.sdk.aplicacion.FuenteAcademica;
import sched.sdk.aplicacion.Metricas;
import sched.sdk.aplicacion.OrigenIncremental;
import sched.sdk.dominio.ConstructorDeFoto;
import sched.sdk.dominio.FilaGrupo;
import sched.sdk.dominio.FotoCatalogo;

/**
 * Lee el catálogo de una base PostgreSQL por JDBC con consultas configurables. Por defecto lee las vistas del
 * contrato (university/db/002_vistas_sdk.sql y 004_lectura_incremental.sql); cada universidad puede apuntar a sus propias
 * tablas siempre que las columnas se llamen igual:
 * <ul>
 *   <li>grupos: {@code section_id, course_id, capacity, available_seats, shift, campus, day, start_minute, end_minute},
 *       una fila por franja horaria;</li>
 *   <li>asignaturas: {@code course_id, credits};</li>
 *   <li>reglas: {@code max_credits} (una fila; ninguna = sin tope);</li>
 *   <li>solo para la lectura incremental: <b>cambios</b>, igual que grupos pero con un parámetro {@code ?} (un
 *       {@code timestamptz}: los grupos modificados después de ese instante) y la columna extra {@code updated_at};
 *       y <b>huellas</b>: una fila con {@code group_count, group_id_hash, credits_hash, max_credits, db_now}.</li>
 * </ul>
 * Usa UNA conexión que reutiliza entre ciclos (solo lectura, {@code REPEATABLE READ}, con tiempo máximo por consulta y
 * {@code ApplicationName=sched-sdk} para que el DBA la reconozca). Cada lectura es una transacción corta que termina con
 * {@code commit}, así la conexión no queda "en transacción" entre ciclos. Si la conexión se cayó (reinicio de la base,
 * cierre por un cortafuegos, {@code pg_terminate_backend}), la descarta y reabre; si el fallo era de conexión, lo
 * reintenta una vez en el acto. Es un solo hilo: no es seguro para varios.
 */
public final class FuentePostgres implements FuenteAcademica, OrigenIncremental, AutoCloseable {

    private static final String COLUMNAS_GRUPOS = "section_id, course_id, capacity, available_seats, shift, campus, "
            + "day, start_minute, end_minute";
    public static final String SQL_GRUPOS = "SELECT " + COLUMNAS_GRUPOS + " FROM sdk_grupos";
    public static final String SQL_ASIGNATURAS = "SELECT course_id, credits FROM sdk_asignaturas";
    public static final String SQL_REGLAS = "SELECT max_credits FROM sdk_reglas";
    /** {@code updated_at} se pide para medir el retraso de publicación (si una consulta propia no la trae, solo no se mide). */
    public static final String SQL_CAMBIOS = "SELECT " + COLUMNAS_GRUPOS + ", updated_at FROM sdk_grupos_cambios "
            + "WHERE updated_at > ?";
    /** {@code now()} es la hora de la base al empezar la transacción: de ahí sale la marca del próximo ciclo. */
    public static final String SQL_HUELLAS = "SELECT group_count, group_id_hash, credits_hash, max_credits, now() AS db_now "
            + "FROM sdk_huellas";

    /** La hora de la base al empezar la transacción, sin huellas: la marca de un ciclo en que no se calculan. */
    public static final String SQL_AHORA = "SELECT now() AS db_now";

    /** Tiempo máximo por consulta si no se indica otro. */
    public static final int TIEMPO_CONSULTA_MS = 5000;

    private static final Logger log = LoggerFactory.getLogger(FuentePostgres.class);

    private final String url;
    private final String usuario;
    private final String clave;
    private final String sqlGrupos;
    private final String sqlAsignaturas;
    private final String sqlReglas;
    private final String sqlCambios;
    private final String sqlHuellas;
    private final int tiempoConsultaMs;

    private Connection conexion;
    /** Los descartes de la última lectura completa, para avisar solo cuando cambian y no cada ciclo. */
    private List<String> ultimosDescartados = List.of();
    private final Set<String> avisadosEnIncremental = new HashSet<>();
    private InfoLectura info;
    private int conexionesAbiertas;
    private Metricas metricas = Metricas.NINGUNA;
    /** Cuándo se modificó cada grupo de la última lectura incremental. Solo se llena si hay métricas. */
    private final Map<String, Instant> modificados = new HashMap<>();

    public FuentePostgres(String url, String usuario, String clave, String sqlGrupos, String sqlAsignaturas,
                          String sqlReglas) {
        this(url, usuario, clave, sqlGrupos, sqlAsignaturas, sqlReglas, SQL_CAMBIOS, SQL_HUELLAS, TIEMPO_CONSULTA_MS);
    }

    public FuentePostgres(String url, String usuario, String clave, String sqlGrupos, String sqlAsignaturas,
                          String sqlReglas, String sqlCambios, String sqlHuellas, int tiempoConsultaMs) {
        this.url = url;
        this.usuario = usuario;
        this.clave = clave;
        this.sqlGrupos = sqlGrupos;
        this.sqlAsignaturas = sqlAsignaturas;
        this.sqlReglas = sqlReglas;
        this.sqlCambios = sqlCambios;
        this.sqlHuellas = sqlHuellas;
        this.tiempoConsultaMs = tiempoConsultaMs;
    }

    /**
     * Activa las métricas: cuenta las reconexiones y, en cada lectura incremental, guarda la marca {@code updated_at} de
     * los grupos que vuelven (solo los modificados, unos pocos; la lectura completa no la lee), para medir el retraso.
     */
    public FuentePostgres conMetricas(Metricas metricas) {
        this.metricas = metricas;
        return this;
    }

    @Override
    public Instant modificadoEn(String idGrupo) {
        return modificados.get(idGrupo);
    }

    // ---- Lecturas ----

    /** Lectura completa sin huellas: exactamente la de la v1 (modo {@code completa}). */
    @Override
    public FotoCatalogo leer() throws FuenteNoDisponible {
        long inicio = System.nanoTime();
        LecturaCompleta lectura = enTransaccion(c -> leerTodo(c, false));
        info = new InfoLectura("completa", lectura.filas(), milisDesde(inicio), null);
        return lectura.foto();
    }

    @Override
    public LecturaCompleta leerCompleta() throws FuenteNoDisponible {
        return enTransaccion(c -> leerTodo(c, true));
    }

    @Override
    public LecturaCambios leerCambios(Instant desde) throws FuenteNoDisponible {
        return leerCambios(desde, true);
    }

    @Override
    public LecturaCambios leerCambios(Instant desde, boolean conHuellas) throws FuenteNoDisponible {
        return enTransaccion(c -> {
            int filas = 0;
            // Primero las huellas (o, si no se piden, solo la hora): la transacción y su "now()" empiezan aquí, antes
            // de leer cualquier grupo.
            Huellas huellas = null;
            Instant marca;
            try (PreparedStatement p = c.prepareStatement(conHuellas ? sqlHuellas : SQL_AHORA); ResultSet r = p.executeQuery()) {
                r.next();
                if (conHuellas) {
                    huellas = new Huellas(r.getLong("group_count"), r.getLong("group_id_hash"), r.getLong("credits_hash"),
                            r.getInt("max_credits"));
                }
                marca = r.getObject("db_now", OffsetDateTime.class).toInstant();
                filas++;
            }
            ConstructorDeFoto constructor = new ConstructorDeFoto();
            modificados.clear();
            try (PreparedStatement p = c.prepareStatement(sqlCambios)) {
                p.setObject(1, OffsetDateTime.ofInstant(desde, java.time.ZoneOffset.UTC));
                try (ResultSet r = p.executeQuery()) {
                    int columnaMarca = metricas == Metricas.NINGUNA ? 0 : columna(r, "updated_at");
                    while (r.next()) {
                        FilaGrupo fila = fila(r);
                        constructor.agregar(fila);
                        if (columnaMarca > 0) {
                            OffsetDateTime marcaGrupo = r.getObject(columnaMarca, OffsetDateTime.class);
                            if (marcaGrupo != null) {
                                modificados.merge(fila.idGrupo(), marcaGrupo.toInstant(),
                                        (a, b) -> a.isAfter(b) ? a : b);
                            }
                        }
                        filas++;
                    }
                }
            }
            FotoCatalogo parcial = constructor.construir();
            avisarDescartadosIncremental(constructor.descartados());
            return new LecturaCambios(constructor.idsLeidos(), parcial.grupos(), marca, huellas, filas);
        });
    }

    @Override
    public InfoLectura infoUltimaLectura() {
        return info;
    }

    private LecturaCompleta leerTodo(Connection c, boolean conHuellas) throws SQLException {
        int filas = 0;
        Huellas huellas = null;
        Instant marca = null;
        ConstructorDeFoto constructor = new ConstructorDeFoto();
        if (conHuellas) {
            try (PreparedStatement p = c.prepareStatement(sqlHuellas); ResultSet r = p.executeQuery()) {
                r.next();
                huellas = new Huellas(r.getLong("group_count"), r.getLong("group_id_hash"), r.getLong("credits_hash"),
                        r.getInt("max_credits"));
                marca = r.getObject("db_now", OffsetDateTime.class).toInstant();
                filas++;
            }
        }
        // PreparedStatement (y no Statement): el driver los prepara en el servidor tras unos usos y se ahorra
        // planificar las vistas en cada ciclo.
        try (PreparedStatement p = c.prepareStatement(sqlGrupos); ResultSet r = p.executeQuery()) {
            while (r.next()) {
                constructor.agregar(fila(r));
                filas++;
            }
        }
        try (PreparedStatement p = c.prepareStatement(sqlAsignaturas); ResultSet r = p.executeQuery()) {
            while (r.next()) {
                constructor.agregarCreditos(r.getString("course_id"), entero(r, "credits"));
                filas++;
            }
        }
        try (PreparedStatement p = c.prepareStatement(sqlReglas); ResultSet r = p.executeQuery()) {
            boolean hay = r.next();
            constructor.maxCreditos(hay ? entero(r, "max_credits") : Integer.valueOf(0));
            filas++;
        }
        FotoCatalogo foto = constructor.construir();
        avisarDescartados(constructor.descartados());
        return new LecturaCompleta(foto, marca, huellas, filas);
    }

    /** Posición (desde 1) de la columna con ese nombre, o 0 si la consulta no la trae. */
    private static int columna(ResultSet r, String nombre) throws SQLException {
        var meta = r.getMetaData();
        for (int i = 1; i <= meta.getColumnCount(); i++) {
            if (nombre.equalsIgnoreCase(meta.getColumnLabel(i))) {
                return i;
            }
        }
        return 0;
    }

    private static FilaGrupo fila(ResultSet r) throws SQLException {
        return new FilaGrupo(r.getString("section_id"), r.getString("course_id"), entero(r, "capacity"),
                entero(r, "available_seats"), r.getString("shift"), r.getString("campus"), entero(r, "day"),
                entero(r, "start_minute"), entero(r, "end_minute"));
    }

    private static Integer entero(ResultSet filas, String columna) throws SQLException {
        int valor = filas.getInt(columna);
        return filas.wasNull() ? null : valor;
    }

    private static long milisDesde(long inicioNanos) {
        return (System.nanoTime() - inicioNanos) / 1_000_000;
    }

    // ---- Conexión y transacciones ----

    @FunctionalInterface
    private interface Lectura<T> {
        T leer(Connection conexion) throws SQLException;
    }

    /**
     * Ejecuta una lectura en una transacción sobre la conexión persistente. Si la conexión estaba abierta de antes y el
     * fallo es de conexión (SQLState 08xxx o 57Pxx: cortada, base reiniciada, backend terminado), la reabre y lo
     * intenta una vez más en el acto; cualquier otro fallo descarta la conexión y se informa (el próximo ciclo abre una nueva).
     */
    private <T> T enTransaccion(Lectura<T> lectura) throws FuenteNoDisponible {
        boolean reutilizada = conexion != null;
        try {
            return intentar(lectura);
        } catch (SQLException e) {
            descartarConexion();
            if (reutilizada && esFalloDeConexion(e)) {
                log.info("La conexión a la base se había caído ({}); se reabre", e.getMessage());
                try {
                    return intentar(lectura);
                } catch (SQLException e2) {
                    descartarConexion();
                    throw new FuenteNoDisponible("error leyendo la base de datos: " + e2.getMessage(), e2);
                }
            }
            throw new FuenteNoDisponible("error leyendo la base de datos: " + e.getMessage(), e);
        }
    }

    private <T> T intentar(Lectura<T> lectura) throws SQLException {
        Connection c = conexion();
        T resultado = lectura.leer(c);
        c.commit();
        return resultado;
    }

    private Connection conexion() throws SQLException {
        if (conexion == null || conexion.isClosed()) {
            Properties propiedades = new Properties();
            propiedades.setProperty("user", usuario);
            propiedades.setProperty("password", clave);
            propiedades.setProperty("connectTimeout", "5");   // segundos
            propiedades.setProperty("socketTimeout", "30");
            propiedades.setProperty("tcpKeepAlive", "true");
            propiedades.setProperty("ApplicationName", "sched-sdk");
            propiedades.setProperty("options", "-c statement_timeout=" + tiempoConsultaMs);
            Connection nueva = DriverManager.getConnection(url, propiedades);
            try {
                nueva.setReadOnly(true);
                nueva.setAutoCommit(false);
                nueva.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            } catch (SQLException e) {
                cerrarSilencioso(nueva);
                throw e;
            }
            if (conexionesAbiertas > 0) {
                metricas.reconexionJdbc();
            }
            conexion = nueva;
            conexionesAbiertas++;
            log.debug("Conexión nueva a la base de datos (n.º {})", conexionesAbiertas);
        }
        return conexion;
    }

    private static boolean esFalloDeConexion(SQLException e) {
        String estado = e.getSQLState();
        return estado != null && (estado.startsWith("08") || estado.startsWith("57P"));
    }

    private void descartarConexion() {
        if (conexion != null) {
            cerrarSilencioso(conexion);
            conexion = null;
        }
    }

    private static void cerrarSilencioso(Connection c) {
        try {
            c.close();
        } catch (SQLException e) {
            // ya estaba rota: no hay nada más que hacer
        }
    }

    /** Cuántas conexiones se han abierto en total (para las pruebas y el diagnóstico). */
    public int conexionesAbiertas() {
        return conexionesAbiertas;
    }

    @Override
    public void cerrar() {
        descartarConexion();
    }

    @Override
    public void close() {
        cerrar();
    }

    // ---- Avisos de datos inválidos ----

    private void avisarDescartados(List<String> descartados) {
        if (!descartados.equals(ultimosDescartados)) {
            if (!descartados.isEmpty()) {
                log.warn("{} elementos de la base no se envían al motor por ser inválidos: {}", descartados.size(),
                        descartados.stream().limit(10).toList());
            }
            ultimosDescartados = descartados;
        }
        avisadosEnIncremental.clear();
        avisadosEnIncremental.addAll(descartados);
    }

    /** En una lectura parcial solo se avisa de los descartes nuevos (la lista no es comparable con la de la completa). */
    private void avisarDescartadosIncremental(List<String> descartados) {
        List<String> nuevos = descartados.stream().filter(avisadosEnIncremental::add).toList();
        if (!nuevos.isEmpty()) {
            log.warn("{} elementos de la base no se envían al motor por ser inválidos: {}", nuevos.size(),
                    nuevos.stream().limit(10).toList());
        }
    }
}
