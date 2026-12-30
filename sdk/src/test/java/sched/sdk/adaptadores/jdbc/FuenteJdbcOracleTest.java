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

/**
 * Oracle Database 23ai Free (imagen de gvenzl) con el esquema de sdk/esquemas/oracle.
 * Se corre con {@code -Psdk-multibase}.
 */
@Tag("multibase")
@Testcontainers(disabledWithoutDocker = true)
class FuenteJdbcOracleTest extends FuenteJdbcContratoTest {

    /**
     * {@code gvenzl/oracle-free:23.26.4-slim}: 2,9 GB en disco, arranca en ~30 s. La variante {@code -faststart} arranca en
     * unos segundos menos pero ocupa 6,5 GB; se puede elegir con {@code -Dsdk.oracle.imagen=...}.
     */
    private static final String IMAGEN_POR_DEFECTO = "gvenzl/oracle-free:23.26.4-slim";
    private static final Path ESQUEMA = Path.of("esquemas", "oracle");
    private GenericContainer<?> contenedor;
    private String url;

    @Override
    Dialecto dialecto() {
        return Dialecto.ORACLE;
    }

    @Override
    void crearBase() throws Exception {
        contenedor = new GenericContainer<>(System.getProperty("sdk.oracle.imagen", IMAGEN_POR_DEFECTO))
                .withEnv("ORACLE_PASSWORD", "sistema-clave")
                .withEnv("APP_USER", "universidad")
                .withEnv("APP_USER_PASSWORD", "admin-clave")
                .withExposedPorts(1521)
                .waitingFor(Wait.forLogMessage(".*DATABASE IS READY TO USE!.*\\n", 1).withStartupTimeout(java.time.Duration.ofMinutes(6)));
        contenedor.start();
        url = "jdbc:oracle:thin:@//" + contenedor.getHost() + ":" + contenedor.getMappedPort(1521) + "/FREEPDB1";
        try (Connection c = DriverManager.getConnection(url, "system", "sistema-clave"); Statement s = c.createStatement()) {
            s.execute("GRANT CREATE VIEW, CREATE SYNONYM TO universidad");
        }
        try (Connection c = conectarAdmin()) {
            for (String archivo : List.of("001_esquema.sql", "002_vistas_sdk.sql", "003_lectura_incremental.sql")) {
                ejecutarScript(c, ESQUEMA.resolve(archivo), Map.of());
            }
        }
        // Los usuarios y sinónimos los crea un DBA.
        try (Connection c = DriverManager.getConnection(url, "system", "sistema-clave")) {
            ejecutarScript(c, ESQUEMA.resolve("004_permisos.sql"), Map.of("CAMBIAR_CLAVE", claveLector()));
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
        return "universidad";
    }

    @Override
    String claveAdmin() {
        return "admin-clave";
    }

    @Override
    String claveLector() {
        return "Lector-Clave-1";
    }

    @Override
    String fecha(String iso) {
        return "DATE '" + iso + "'";
    }

    @Override
    String fechaConHora(String iso) {
        return "TO_DATE('" + iso + " 23:59:59', 'YYYY-MM-DD HH24:MI:SS')";
    }

    @Override
    void matarConexionesDelLector() throws SQLException {
        List<String> sesiones = new ArrayList<>();
        try (Connection c = DriverManager.getConnection(url, "system", "sistema-clave"); Statement s = c.createStatement();
             var r = s.executeQuery("SELECT sid, serial# FROM v$session WHERE username = 'SDK_LECTOR'")) {
            while (r.next()) {
                sesiones.add(r.getInt(1) + "," + r.getInt(2));
            }
        }
        try (Connection c = DriverManager.getConnection(url, "system", "sistema-clave"); Statement s = c.createStatement()) {
            for (String id : sesiones) {
                s.execute("ALTER SYSTEM KILL SESSION '" + id + "' IMMEDIATE");
            }
        }
    }

    /** Oracle no tiene una función "dormir" en un SELECT: una consulta jerárquica pesada hace lo mismo. */
    @Override
    String sqlGruposLento() {
        return "SELECT section_id, course_id, capacity, available_seats, shift, campus, day, start_minute, end_minute, x.n "
                + "FROM sdk_grupos CROSS JOIN (SELECT COUNT(*) AS n FROM dual CONNECT BY LEVEL <= 2000000000) x";
    }
}
