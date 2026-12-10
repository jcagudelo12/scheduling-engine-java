package sched.sdk.adaptadores.jdbc;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.testcontainers.containers.GenericContainer;

/**
 * MySQL y MariaDB comparten dialecto, esquema de referencia (sdk/esquemas/mysql) y pruebas; cambian la imagen, el
 * controlador (MySQL Connector/J o MariaDB Connector/J) y el nombre de las variables del contenedor.
 */
abstract class FuenteJdbcMysqlFamiliaTest extends FuenteJdbcContratoTest {

    private static final Path ESQUEMA = Path.of("esquemas", "mysql");
    private GenericContainer<?> contenedor;
    private String url;

    abstract String imagen();

    /** "MYSQL" o "MARIADB": prefijo de las variables de entorno de la imagen. */
    abstract String prefijoVariables();

    /** El arranque inicial levanta un servidor temporal y luego el definitivo: hay que esperar al segundo. */
    abstract org.testcontainers.containers.wait.strategy.WaitStrategy espera();

    abstract String urlJdbc(String host, int puerto);

    @Override
    Dialecto dialecto() {
        return Dialecto.MYSQL;
    }

    @Override
    void crearBase() throws Exception {
        contenedor = new GenericContainer<>(imagen())
                .withEnv(prefijoVariables() + "_ROOT_PASSWORD", "admin-clave")
                .withEnv(prefijoVariables() + "_DATABASE", "universidad")
                .withExposedPorts(3306)
                .waitingFor(espera());
        contenedor.start();
        url = urlJdbc(contenedor.getHost(), contenedor.getMappedPort(3306));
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
        return "root";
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
    void iniciarAdmin(Connection c) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute("SET time_zone = '+00:00'");
        }
    }

    @Override
    void matarConexionesDelLector() throws SQLException {
        List<Long> ids = new ArrayList<>();
        try (Connection c = conectarAdmin(); Statement s = c.createStatement();
             var r = s.executeQuery("SELECT id FROM information_schema.processlist WHERE user = 'sdk_lector'")) {
            while (r.next()) {
                ids.add(r.getLong(1));
            }
        }
        for (long id : ids) {
            admin("KILL " + id);
        }
    }

    @Override
    String sqlGruposLento() {
        return "SELECT section_id, course_id, capacity, available_seats, shift, campus, day, start_minute, end_minute "
                + "FROM sdk_grupos, (SELECT SLEEP(5) AS s) x";
    }
}
