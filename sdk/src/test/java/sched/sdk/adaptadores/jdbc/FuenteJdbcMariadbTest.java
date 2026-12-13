package sched.sdk.adaptadores.jdbc;

import org.junit.jupiter.api.Tag;
import org.testcontainers.junit.jupiter.Testcontainers;

/** MariaDB 11.4 con MariaDB Connector/J ({@code jdbc:mariadb:}). Se corre con {@code -Psdk-multibase}. */
@Tag("multibase")
@Testcontainers(disabledWithoutDocker = true)
class FuenteJdbcMariadbTest extends FuenteJdbcMysqlFamiliaTest {
    @Override
    String imagen() {
        return "mariadb:11.4.14";   // LTS; exacta, sin etiqueta flotante
    }

    @Override
    String prefijoVariables() {
        return "MARIADB";
    }

    @Override
    org.testcontainers.containers.wait.strategy.WaitStrategy espera() {
        return org.testcontainers.containers.wait.strategy.Wait.forLogMessage(".*ready for connections.*\\n", 2);
    }

    @Override
    String urlJdbc(String host, int puerto) {
        return "jdbc:mariadb://" + host + ":" + puerto + "/universidad";
    }
}
