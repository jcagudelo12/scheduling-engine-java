package sched.sdk.adaptadores.jdbc;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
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
 * Lee el catálogo de cualquier base SQL con JDBC (PostgreSQL, MySQL/MariaDB, SQL Server u Oracle; ADR 0016) con consultas
 * configurables. Todo lo que cambia entre bases está en el {@link Dialecto}; esta clase es igual para todas. Por defecto lee
 * las vistas del contrato (university/db/002_vistas_sdk.sql y 004_lectura_incremental.sql, o su equivalente en
 * sdk/esquemas/&lt;base&gt;/); cada universidad puede apuntar a sus propias tablas siempre que las columnas se llamen igual:
 * <ul>
 *   <li>grupos: {@code section_id, course_id, capacity, available_seats, shift, campus, day, start_minute, end_minute},
 *       una fila por franja horaria, y la columna <b>opcional</b> {@code no_schedule} (0/1; ADR 0022): con 1, el grupo no
 *       tiene horario (virtual) y llega en una sola fila con {@code day, start_minute, end_minute} nulos; y las columnas
 *       <b>opcionales</b> {@code start_date, end_date} (tipo DATE; ADR 0025): primer y último día de un grupo que dura solo
 *       parte del periodo;</li>
 *   <li>asignaturas: {@code course_id, credits};</li>
 *   <li>reglas: {@code max_credits} (una fila; ninguna = sin tope);</li>
 *   <li>solo para la lectura incremental: <b>cambios</b>, igual que grupos pero con un parámetro {@code ?} (una marca de
 *       tiempo: los grupos modificados después de ese instante) y la columna extra {@code updated_at}; la <b>hora de la
 *       base</b> ({@code db_now}); y las <b>huellas</b>: una fila con {@code group_count, group_id_hash, credits_hash,
 *       max_credits, db_now} o, si no se indica la consulta, las calcula el SDK en Java con las consultas de grupos,
 *       asignaturas y reglas (ver {@link Huella}).</li>
 * </ul>
 * Usa UNA conexión que reutiliza entre ciclos (solo lectura, con la mayor coherencia que ofrezca la base, con tiempo máximo
 * por consulta y el nombre {@code sched-sdk} cuando la base lo permite, para que el DBA la reconozca). Cada lectura es una
 * transacción corta que termina con {@code commit}, así la conexión no queda "en transacción" entre ciclos. Si la
 * conexión se cayó (reinicio de la base, cierre por un cortafuegos, sesión matada por el DBA), la descarta y reabre; si
 * el fallo era de conexión, lo reintenta una vez en el acto. Es un solo hilo: no es seguro para varios.
 */
public final class FuenteJdbc implements FuenteAcademica, OrigenIncremental, AutoCloseable {

    /**
     * {@code SELECT *} y no la lista de columnas: {@code no_schedule}, {@code start_date} y {@code end_date} son opcionales, y
     * así las vistas que no las tienen siguen funcionando sin configurar nada. Las columnas se leen por nombre.
     */
    public static final String SQL_GRUPOS = "SELECT * FROM sdk_grupos";
    public static final String SQL_ASIGNATURAS = "SELECT course_id, credits FROM sdk_asignaturas";
    public static final String SQL_REGLAS = "SELECT max_credits FROM sdk_reglas";
    /** {@code updated_at} se pide para medir el retraso de publicación (si una consulta propia no la trae, solo no se mide). */
    public static final String SQL_CAMBIOS = "SELECT * FROM sdk_grupos_cambios WHERE updated_at > ?";

    /** Tiempo máximo por consulta si no se indica otro. */
    public static final int TIEMPO_CONSULTA_MS = 5000;

    private static final Logger log = LoggerFactory.getLogger(FuenteJdbc.class);

    private final String url;
    private final String usuario;
    private final String clave;
    private final Dialecto dialecto;
    private final ZoneId zona;
    private final String sqlGrupos;
    private final String sqlAsignaturas;
    private final String sqlReglas;
    private final String sqlCambios;
    /** {@code null}: las huellas las calcula el SDK en Java ({@link Huella}). */
    private final String sqlHuellas;
    private final String sqlAhora;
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

    /** Con las consultas de cambios y huellas por defecto, el dialecto que corresponde a la URL y marcas en UTC. */
    public FuenteJdbc(String url, String usuario, String clave, String sqlGrupos, String sqlAsignaturas, String sqlReglas) {
        this(url, usuario, clave, dialectoDe(url), ZoneOffset.UTC, sqlGrupos, sqlAsignaturas, sqlReglas, SQL_CAMBIOS,
                dialectoDe(url).sqlHuellas(), dialectoDe(url).sqlAhora(), TIEMPO_CONSULTA_MS);
    }

    /**
     * @param zona la zona en que la base guarda las fechas "sin zona" (MySQL, SQL Server, Oracle); PostgreSQL con
     *             {@code timestamptz} no la usa
     * @param sqlHuellas {@code null} para que el SDK calcule las huellas en Java
     */
    public FuenteJdbc(String url, String usuario, String clave, Dialecto dialecto, ZoneId zona, String sqlGrupos,
                      String sqlAsignaturas, String sqlReglas, String sqlCambios, String sqlHuellas, String sqlAhora,
                      int tiempoConsultaMs) {
        this.url = url;
        this.usuario = usuario;
        this.clave = clave;
        this.dialecto = dialecto;
        this.zona = zona;
        this.sqlGrupos = sqlGrupos;
        this.sqlAsignaturas = sqlAsignaturas;
        this.sqlReglas = sqlReglas;
        this.sqlCambios = sqlCambios;
        this.sqlHuellas = sqlHuellas;
        this.sqlAhora = sqlAhora;
        this.tiempoConsultaMs = tiempoConsultaMs;
    }

    private static Dialecto dialectoDe(String url) {
        Dialecto d = Dialecto.desdeUrl(url);
        if (d == null) {
            throw new IllegalArgumentException("no se reconoce la base de la URL JDBC (" + url + "): indique el dialecto");
        }
        return d;
    }

    public Dialecto dialecto() {
        return dialecto;
    }

    /**
     * Activa las métricas: cuenta las reconexiones y, en cada lectura incremental, guarda la marca {@code updated_at} de
     * los grupos que vuelven (solo los modificados, unos pocos; la lectura completa no la lee), para medir el retraso.
     */
    public FuenteJdbc conMetricas(Metricas metricas) {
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
            // Primero las huellas (o, si no se piden, solo la hora): la transacción y la hora de la base empiezan aquí,
            // antes de leer cualquier grupo.
            Huellas huellas = null;
            Instant marca;
            if (conHuellas && sqlHuellas != null) {
                try (PreparedStatement p = preparar(c, sqlHuellas); ResultSet r = p.executeQuery()) {
                    r.next();
                    huellas = leerHuellasSql(r);
                    marca = dialecto.leerMarca(r, r.findColumn("db_now"), zona);
                    filas++;
                }
            } else {
                marca = leerAhora(c);
                filas++;
                if (conHuellas) {
                    huellas = huellasEnJava(c);
                    filas += 3;
                }
            }
            ConstructorDeFoto constructor = new ConstructorDeFoto();
            modificados.clear();
            try (PreparedStatement p = preparar(c, sqlCambios)) {
                dialecto.fijarMarca(p, 1, desde, zona);
                try (ResultSet r = p.executeQuery()) {
                    int columnaMarca = metricas == Metricas.NINGUNA ? 0 : columna(r, "updated_at");
                    Opcionales opcionales = Opcionales.de(r);
                    while (r.next()) {
                        FilaGrupo fila = fila(r, opcionales);
                        constructor.agregar(fila);
                        if (columnaMarca > 0) {
                            Instant marcaGrupo = dialecto.leerMarca(r, columnaMarca, zona);
                            if (marcaGrupo != null) {
                                modificados.merge(fila.idGrupo(), marcaGrupo, (x, y) -> x.isAfter(y) ? x : y);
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
            if (sqlHuellas != null) {
                try (PreparedStatement p = preparar(c, sqlHuellas); ResultSet r = p.executeQuery()) {
                    r.next();
                    huellas = leerHuellasSql(r);
                    marca = dialecto.leerMarca(r, r.findColumn("db_now"), zona);
                    filas++;
                }
            } else {
                marca = leerAhora(c);
                huellas = huellasEnJava(c);
                filas += 4;
            }
        }
        // PreparedStatement (y no Statement): el driver los prepara en el servidor tras unos usos y se ahorra
        // planificar las vistas en cada ciclo.
        try (PreparedStatement p = preparar(c, sqlGrupos); ResultSet r = p.executeQuery()) {
            Opcionales opcionales = Opcionales.de(r);
            while (r.next()) {
                constructor.agregar(fila(r, opcionales));
                filas++;
            }
        }
        try (PreparedStatement p = preparar(c, sqlAsignaturas); ResultSet r = p.executeQuery()) {
            while (r.next()) {
                constructor.agregarCreditos(r.getString("course_id"), entero(r, "credits"));
                filas++;
            }
        }
        try (PreparedStatement p = preparar(c, sqlReglas); ResultSet r = p.executeQuery()) {
            boolean hay = r.next();
            constructor.maxCreditos(hay ? entero(r, "max_credits") : Integer.valueOf(0));
            filas++;
        }
        FotoCatalogo foto = constructor.construir();
        avisarDescartados(constructor.descartados());
        return new LecturaCompleta(foto, marca, huellas, filas);
    }

    private PreparedStatement preparar(Connection c, String sql) throws SQLException {
        PreparedStatement p = c.prepareStatement(sql);
        try {
            dialecto.limitarConsulta(p, tiempoConsultaMs);
        } catch (SQLException e) {
            p.close();
            throw e;
        }
        return p;
    }

    /** La hora de la base (UTC): primera consulta de la transacción, de ahí sale la marca del próximo ciclo. */
    private Instant leerAhora(Connection c) throws SQLException {
        try (PreparedStatement p = preparar(c, sqlAhora); ResultSet r = p.executeQuery()) {
            r.next();
            return dialecto.leerMarca(r, r.findColumn("db_now"), zona);
        }
    }

    private static Huellas leerHuellasSql(ResultSet r) throws SQLException {
        return new Huellas(r.getLong("group_count"), r.getLong("group_id_hash"), r.getLong("credits_hash"),
                r.getInt("max_credits"));
    }

    /**
     * La huella calculada aquí (portable: ver {@link Huella}) con las mismas consultas de grupos, asignaturas y reglas: solo
     * baja los identificadores (sin repetir los de grupos con varias franjas) y los pares asignatura-créditos. Cuenta lo
     * mismo que {@code sdk_huellas} de PostgreSQL: cuántos grupos hay, quiénes son, los créditos y el tope.
     */
    private Huellas huellasEnJava(Connection c) throws SQLException {
        long grupos = 0;
        long huellaGrupos = 0;
        long huellaCreditos = 0;
        String distintos = "SELECT DISTINCT section_id FROM (" + sinPuntoYComa(sqlGrupos) + ") g";
        try (PreparedStatement p = preparar(c, distintos); ResultSet r = p.executeQuery()) {
            while (r.next()) {
                String id = r.getString(1);
                if (id != null) {
                    grupos++;
                    huellaGrupos += Huella.de(id);
                }
            }
        }
        try (PreparedStatement p = preparar(c, sqlAsignaturas); ResultSet r = p.executeQuery()) {
            while (r.next()) {
                String id = r.getString("course_id");
                if (id != null) {
                    huellaCreditos += Huella.de(id, r.getLong("credits"));
                }
            }
        }
        int maxCreditos = 0;
        try (PreparedStatement p = preparar(c, sqlReglas); ResultSet r = p.executeQuery()) {
            if (r.next()) {
                maxCreditos = r.getInt("max_credits");
            }
        }
        return new Huellas(grupos, huellaGrupos, huellaCreditos, maxCreditos);
    }

    private static String sinPuntoYComa(String sql) {
        String t = sql.strip();
        while (t.endsWith(";")) {
            t = t.substring(0, t.length() - 1).strip();
        }
        return t;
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

    /** Posiciones (desde 1) de las columnas opcionales de grupos, o 0 si la consulta no la trae. */
    private record Opcionales(int sinHorario, int fechaInicio, int fechaFin) {

        static Opcionales de(ResultSet r) throws SQLException {
            return new Opcionales(columna(r, "no_schedule"), columna(r, "start_date"), columna(r, "end_date"));
        }
    }

    private static FilaGrupo fila(ResultSet r, Opcionales opcionales) throws SQLException {
        return new FilaGrupo(r.getString("section_id"), r.getString("course_id"), entero(r, "capacity"),
                entero(r, "available_seats"), r.getString("shift"), r.getString("campus"), entero(r, "day"),
                entero(r, "start_minute"), entero(r, "end_minute"),
                opcionales.sinHorario() == 0 ? null : marcaSinHorario(r.getObject(opcionales.sinHorario())),
                fecha(r, opcionales.fechaInicio()), fecha(r, opcionales.fechaFin()));
    }

    /**
     * Una columna DATE como fecha de calendario, sin pasar por un instante: así la zona horaria de la base, de la sesión o de
     * este equipo no puede correrla un día. En Oracle, cuyo DATE trae hora, la hora se descarta.
     */
    private static LocalDate fecha(ResultSet r, int columna) throws SQLException {
        return columna == 0 ? null : r.getObject(columna, LocalDate.class);
    }

    /**
     * El valor de {@code no_schedule}: {@code null}, 0 o 1; cualquier otra cosa vuelve como -1 para que se descarte solo ese
     * grupo. Se acepta un booleano porque algunos controladores devuelven así las columnas de un bit.
     */
    private static Integer marcaSinHorario(Object valor) {
        if (valor == null) {
            return null;
        }
        if (valor instanceof Boolean b) {
            return b ? 1 : 0;
        }
        String texto = valor instanceof Number n ? new java.math.BigDecimal(n.toString()).stripTrailingZeros().toPlainString()
                : valor.toString().strip();
        return switch (texto) {
            case "0" -> 0;
            case "1" -> 1;
            default -> -1;
        };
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
     * fallo es de conexión (lo decide el dialecto y, si no, {@code isValid}: cortada, base reiniciada, sesión matada), la reabre y lo
     * intenta una vez más en el acto; cualquier otro fallo descarta la conexión y se informa (el próximo ciclo abre una nueva).
     */
    private <T> T enTransaccion(Lectura<T> lectura) throws FuenteNoDisponible {
        boolean reutilizada = conexion != null;
        try {
            return intentar(lectura);
        } catch (SQLException e) {
            boolean caida = reutilizada && esFalloDeConexion(e);
            descartarConexion();
            if (caida) {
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

    /**
     * Un fallo es "de conexión" si el dialecto lo reconoce por su código o, si no, si la conexión ya no responde a
     * {@link Connection#isValid} (la comprobación estándar de JDBC, igual en todas las bases).
     */
    private boolean esFalloDeConexion(SQLException e) {
        if (dialecto.esFalloDeConexion(e)) {
            return true;
        }
        try {
            return conexion == null || conexion.isClosed() || !conexion.isValid(2);
        } catch (SQLException ignorada) {
            return true;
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
            dialecto.propiedades(propiedades, tiempoConsultaMs);
            Connection nueva = DriverManager.getConnection(url, propiedades);
            try {
                dialecto.iniciarSesion(nueva, tiempoConsultaMs);
                nueva.setReadOnly(true);
                nueva.setAutoCommit(false);
                dialecto.aislamiento(nueva);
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
