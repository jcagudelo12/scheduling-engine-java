package sched.sdk.adaptadores.postgres;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Properties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sched.sdk.aplicacion.FuenteAcademica;
import sched.sdk.dominio.ConstructorDeFoto;
import sched.sdk.dominio.FilaGrupo;
import sched.sdk.dominio.FotoCatalogo;

/**
 * Lee el catálogo de una base PostgreSQL por JDBC con tres consultas configurables. Por defecto lee las vistas del
 * contrato (university/db/002_vistas_sdk.sql); cada universidad puede apuntar a sus propias tablas siempre que
 * las columnas se llamen igual:
 * <ul>
 *   <li>grupos: {@code section_id, course_id, capacity, available_seats, shift, campus, day, start_minute, end_minute},
 *       una fila por franja horaria;</li>
 *   <li>asignaturas: {@code course_id, credits};</li>
 *   <li>reglas: {@code max_credits} (una fila; ninguna = sin tope).</li>
 * </ul>
 * Cada lectura abre una conexión nueva (no hay conexiones viejas que se queden colgadas entre ciclos) y lee las tres
 * consultas en una sola transacción de solo lectura, para que la foto sea consistente.
 */
public final class FuentePostgres implements FuenteAcademica {

    public static final String SQL_GRUPOS = "SELECT section_id, course_id, capacity, available_seats, shift, campus, "
            + "day, start_minute, end_minute FROM sdk_grupos";
    public static final String SQL_ASIGNATURAS = "SELECT course_id, credits FROM sdk_asignaturas";
    public static final String SQL_REGLAS = "SELECT max_credits FROM sdk_reglas";

    private static final Logger log = LoggerFactory.getLogger(FuentePostgres.class);

    private final String url;
    private final String usuario;
    private final String clave;
    private final String sqlGrupos;
    private final String sqlAsignaturas;
    private final String sqlReglas;
    /** Los descartes de la última lectura, para avisar solo cuando cambian y no cada ciclo. */
    private List<String> ultimosDescartados = List.of();

    public FuentePostgres(String url, String usuario, String clave, String sqlGrupos, String sqlAsignaturas,
                          String sqlReglas) {
        this.url = url;
        this.usuario = usuario;
        this.clave = clave;
        this.sqlGrupos = sqlGrupos;
        this.sqlAsignaturas = sqlAsignaturas;
        this.sqlReglas = sqlReglas;
    }

    @Override
    public FotoCatalogo leer() throws FuenteNoDisponible {
        Properties propiedades = new Properties();
        propiedades.setProperty("user", usuario);
        propiedades.setProperty("password", clave);
        propiedades.setProperty("connectTimeout", "5");   // segundos
        propiedades.setProperty("socketTimeout", "30");
        propiedades.setProperty("ApplicationName", "sched-sdk");
        try (Connection conexion = DriverManager.getConnection(url, propiedades)) {
            conexion.setReadOnly(true);
            conexion.setAutoCommit(false);
            conexion.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            ConstructorDeFoto constructor = new ConstructorDeFoto();
            try (Statement consulta = conexion.createStatement()) {
                try (ResultSet filas = consulta.executeQuery(sqlGrupos)) {
                    while (filas.next()) {
                        constructor.agregar(new FilaGrupo(
                                filas.getString("section_id"), filas.getString("course_id"),
                                entero(filas, "capacity"), entero(filas, "available_seats"),
                                filas.getString("shift"), filas.getString("campus"),
                                entero(filas, "day"), entero(filas, "start_minute"), entero(filas, "end_minute")));
                    }
                }
                try (ResultSet filas = consulta.executeQuery(sqlAsignaturas)) {
                    while (filas.next()) {
                        constructor.agregarCreditos(filas.getString("course_id"), entero(filas, "credits"));
                    }
                }
                try (ResultSet filas = consulta.executeQuery(sqlReglas)) {
                    constructor.maxCreditos(filas.next() ? entero(filas, "max_credits") : Integer.valueOf(0));
                }
            }
            conexion.commit();
            FotoCatalogo foto = constructor.construir();
            avisarDescartados(constructor.descartados());
            return foto;
        } catch (SQLException e) {
            throw new FuenteNoDisponible("error leyendo la base de datos: " + e.getMessage(), e);
        }
    }

    private static Integer entero(ResultSet filas, String columna) throws SQLException {
        int valor = filas.getInt(columna);
        return filas.wasNull() ? null : valor;
    }

    private void avisarDescartados(List<String> descartados) {
        if (!descartados.equals(ultimosDescartados)) {
            if (!descartados.isEmpty()) {
                log.warn("{} elementos de la base no se envían al motor por ser inválidos: {}", descartados.size(),
                        descartados.stream().limit(10).toList());
            }
            ultimosDescartados = descartados;
        }
    }
}
