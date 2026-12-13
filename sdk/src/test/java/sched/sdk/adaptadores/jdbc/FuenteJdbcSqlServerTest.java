package sched.sdk.adaptadores.jdbc;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Testcontainers;

/** SQL Server 2022 (imagen oficial de Microsoft, 2,2 GB en disco) con el esquema de sdk/esquemas/sqlserver. Se corre con {@code -Psdk-multibase}. */
@Tag("multibase")
@Testcontainers(disabledWithoutDocker = true)
class FuenteJdbcSqlServerTest extends FuenteJdbcContratoTest {

    private static final Path ESQUEMA = Path.of("esquemas", "sqlserver");
    private static final String BASE = "jdbc:sqlserver://%s:%d;encrypt=true;trustServerCertificate=true";
    private GenericContainer<?> contenedor;
    private String urlServidor;
    private String url;

    @Override
    Dialecto dialecto() {
        return Dialecto.SQLSERVER;
    }

    @Override
    void crearBase() throws Exception {
        // Solo para pruebas: la imagen de SQL Server no se distribuye ni se usa en producción. Versión exacta (2022-latest flota)
        // y edición Developer explícita: es gratuita para desarrollo y pruebas, y no es la de producción (esa exige licencia).
        contenedor = new GenericContainer<>("mcr.microsoft.com/mssql/server:2022-CU28-GDR1-ubuntu-22.04")
                .withEnv("ACCEPT_EULA", "Y")
                .withEnv("MSSQL_PID", "Developer")
                .withEnv("MSSQL_SA_PASSWORD", "Admin-Clave-1")
                .withExposedPorts(1433)
                .waitingFor(Wait.forLogMessage(".*SQL Server is now ready for client connections.*\\n", 1).withStartupTimeout(java.time.Duration.ofMinutes(4)));
        contenedor.start();
        urlServidor = BASE.formatted(contenedor.getHost(), contenedor.getMappedPort(1433));
        // "Ready for client connections" sale un poco antes de que 'sa' pueda entrar: se reintenta.
        SQLException ultimo = null;
        for (int intento = 0; intento < 60; intento++) {
            try (Connection c = DriverManager.getConnection(urlServidor, "sa", claveAdmin()); Statement s = c.createStatement()) {
                s.execute("CREATE DATABASE universidad");
                ultimo = null;
                break;
            } catch (SQLException e) {
                ultimo = e;
                Thread.sleep(1000);
            }
        }
        if (ultimo != null) {
            throw ultimo;
        }
        url = urlServidor + ";databaseName=universidad";
        try (Connection c = conectarAdmin()) {
            for (String archivo : List.of("001_esquema.sql", "002_vistas_sdk.sql", "003_lectura_incremental.sql", "004_permisos.sql")) {
                ejecutarScript(c, ESQUEMA.resolve(archivo), Map.of("CAMBIAR_CLAVE", claveLector()));
            }
        }
    }

    @Override
    void pararBase() {
        if (contenedor != null) {
            contenedor.stop();
        }
    }

    @Override
    String url() {
        return url;
    }

    @Override
    String usuarioAdmin() {
        return "sa";
    }

    @Override
    String claveAdmin() {
        return "Admin-Clave-1";
    }

    @Override
    String claveLector() {
        return "Lector-Clave-1";
    }

    @Override
    void matarConexionesDelLector() throws SQLException {
        List<Integer> sesiones = new ArrayList<>();
        try (Connection c = conectarAdmin(); Statement s = c.createStatement();
             var r = s.executeQuery("SELECT session_id FROM sys.dm_exec_sessions WHERE login_name = 'sdk_lector'")) {
            while (r.next()) {
                sesiones.add(r.getInt(1));
            }
        }
        for (int id : sesiones) {
            admin("KILL " + id);
        }
    }

    /** SQL Server no tiene una función "dormir" dentro de un SELECT: una consulta pesada hace lo mismo. */
    @Override
    String sqlGruposLento() {
        // Se pide x.n en el SELECT para que el optimizador no descarte la subconsulta.
        return "SELECT section_id, course_id, capacity, available_seats, shift, campus, day, start_minute, end_minute, x.n "
                + "FROM sdk_grupos CROSS JOIN (SELECT SUM(CAST(value % 1000 AS BIGINT)) AS n FROM GENERATE_SERIES(CAST(1 AS BIGINT), "
                + "CAST(20000000000 AS BIGINT))) x";
    }
}
