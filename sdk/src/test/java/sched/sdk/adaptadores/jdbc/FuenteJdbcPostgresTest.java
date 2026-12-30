package sched.sdk.adaptadores.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Testcontainers;
import sched.sdk.aplicacion.FuenteAcademica.FuenteNoDisponible;

/**
 * PostgreSQL: lee las vistas REALES de la universidad simulada (university/db/*.sql) con el rol de solo lectura, y
 * además de las pruebas comunes comprueba lo propio de esta base (vista de huellas, tiempo máximo del servidor).
 * Se salta limpiamente si no hay Docker.
 */
@Testcontainers(disabledWithoutDocker = true)
class FuenteJdbcPostgresTest extends FuenteJdbcContratoTest {

    private static final Path SQL = Path.of("..", "university", "db");
    private GenericContainer<?> postgres;
    private String url;

    @Override
    Dialecto dialecto() {
        return Dialecto.POSTGRESQL;
    }

    @Override
    void crearBase() throws Exception {
        postgres = new GenericContainer<>("postgres:17.12-alpine")
                .withEnv("POSTGRES_USER", "universidad")
                .withEnv("POSTGRES_PASSWORD", "admin-clave")
                .withEnv("POSTGRES_DB", "universidad")
                .withExposedPorts(5432)
                .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*\\n", 2));
        postgres.start();
        url = "jdbc:postgresql://" + postgres.getHost() + ":" + postgres.getMappedPort(5432) + "/universidad";
        try (Connection c = conectarAdmin()) {
            ejecutarScriptCompleto(c, SQL.resolve("001_esquema.sql"));
            ejecutarScriptCompleto(c, SQL.resolve("002_vistas_sdk.sql"));
            // El rol de solo lectura que crea university/app/migrar.py, y sus permisos.
            try (Statement s = c.createStatement()) {
                s.execute("CREATE ROLE sdk_lector LOGIN PASSWORD 'lector-clave'");
            }
            ejecutarScriptCompleto(c, SQL.resolve("003_permisos.sql"));
            ejecutarScriptCompleto(c, SQL.resolve("004_lectura_incremental.sql"));
            ejecutarScriptCompleto(c, SQL.resolve("005_grupos_sin_horario.sql"));
            ejecutarScriptCompleto(c, SQL.resolve("007_grupos_con_fechas.sql"));
        }
    }

    /** Los scripts de PostgreSQL traen funciones con ";" dentro: se ejecutan enteros, no sentencia a sentencia. */
    private static void ejecutarScriptCompleto(Connection c, Path archivo) throws Exception {
        try (Statement s = c.createStatement()) {
            s.execute(java.nio.file.Files.readString(archivo));
        }
    }

    @Override
    void pararBase() {
        if (postgres != null) {
            postgres.stop();
        }
    }

    @Override
    String url() {
        return url;
    }

    @Override
    String usuarioAdmin() {
        return "universidad";
    }

    @Override
    String claveAdmin() {
        return "admin-clave";
    }

    @Override
    String claveLector() {
        return "lector-clave";
    }

    @Override
    String literal(boolean valor) {
        return String.valueOf(valor);
    }

    @Override
    void matarConexionesDelLector() throws SQLException {
        admin("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE usename = 'sdk_lector'");
    }

    // ---- Lo propio de PostgreSQL ----

    @Test
    void elRolDeLecturaNoLeeTablasComoEstudiantesYSiLaVistaDeHuellas() throws Exception {
        try (Connection c = DriverManager.getConnection(url, "sdk_lector", "lector-clave"); Statement s = c.createStatement()) {
            assertThrows(SQLException.class, () -> s.executeQuery("SELECT * FROM estudiantes"));
            assertTrue(s.executeQuery("SELECT * FROM sdk_huellas").next());
        }
    }

    @Test
    void laConexionSeIdentificaYTieneTiempoMaximoPorConsulta() throws Exception {
        try (FuenteJdbc f = new FuenteJdbc(url, "sdk_lector", "lector-clave", Dialecto.POSTGRESQL, UTC, FuenteJdbc.SQL_GRUPOS,
                FuenteJdbc.SQL_ASIGNATURAS, FuenteJdbc.SQL_REGLAS, FuenteJdbc.SQL_CAMBIOS, Dialecto.POSTGRESQL.sqlHuellas(),
                Dialecto.POSTGRESQL.sqlAhora(), 1234)) {
            f.leer();
            try (Connection c = conectarAdmin(); Statement s = c.createStatement();
                 var r = s.executeQuery("SELECT count(*) FROM pg_stat_activity WHERE application_name = 'sched-sdk' AND usename = 'sdk_lector'")) {
                r.next();
                assertTrue(r.getInt(1) >= 1);
            }
        }
        // El tiempo máximo hace fallar (y no colgar) una consulta lenta, y lo dice el servidor.
        try (FuenteJdbc lenta = new FuenteJdbc(url, "sdk_lector", "lector-clave", Dialecto.POSTGRESQL, UTC,
                sqlGruposLento(), FuenteJdbc.SQL_ASIGNATURAS, FuenteJdbc.SQL_REGLAS, FuenteJdbc.SQL_CAMBIOS,
                Dialecto.POSTGRESQL.sqlHuellas(), Dialecto.POSTGRESQL.sqlAhora(), 500)) {
            FuenteNoDisponible e = assertThrows(FuenteNoDisponible.class, lenta::leer);
            assertTrue(e.getMessage().contains("statement timeout"), e.getMessage());
        }
    }

    @Override
    String sqlGruposLento() {
        return "SELECT section_id, course_id, capacity, available_seats, shift, campus, day, start_minute, end_minute "
                + "FROM sdk_grupos, (SELECT pg_sleep(3)) x";
    }

    @Test
    void laHuellaEnJavaYLaDeLaVistaDetectanLoMismo() throws Exception {
        // No son el mismo número (hashes distintos) pero cuentan los mismos grupos y reaccionan igual a un borrado.
        try (FuenteJdbc sql = fuente(false); FuenteJdbc java = fuente(true)) {
            assertEquals(sql.leerCompleta().huellas().grupos(), java.leerCompleta().huellas().grupos());
            assertEquals(sql.leerCompleta().huellas().maxCreditos(), java.leerCompleta().huellas().maxCreditos());
        }
    }

    @Test
    void sinDialectoLaUrlLoDecide() {
        assertEquals(Dialecto.POSTGRESQL, new FuenteJdbc(url, "x", "y", FuenteJdbc.SQL_GRUPOS, FuenteJdbc.SQL_ASIGNATURAS,
                FuenteJdbc.SQL_REGLAS).dialecto());
    }
}
