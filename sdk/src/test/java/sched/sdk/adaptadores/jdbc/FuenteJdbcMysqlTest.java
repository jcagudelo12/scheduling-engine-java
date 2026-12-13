package sched.sdk.adaptadores.jdbc;

import org.junit.jupiter.api.Tag;
import org.testcontainers.junit.jupiter.Testcontainers;

/** MySQL 8.4 con MySQL Connector/J ({@code jdbc:mysql:}). Se corre con {@code -Psdk-multibase}. */
@Tag("multibase")
@Testcontainers(disabledWithoutDocker = true)
class FuenteJdbcMysqlTest extends FuenteJdbcMysqlFamiliaTest {
    @Override
    String imagen() {
        return "mysql:8.4.13";   // LTS; exacta, sin etiqueta flotante
    }

    @Override
    String prefijoVariables() {
        return "MYSQL";
    }

    @Override
    org.testcontainers.containers.wait.strategy.WaitStrategy espera() {
        // El servidor temporal dice "port: 0"; el definitivo, "port: 3306".
        return org.testcontainers.containers.wait.strategy.Wait.forLogMessage(".*ready for connections.*port: 3306.*\\n", 1);
    }

    @Override
    String urlJdbc(String host, int puerto) {
        return "jdbc:mysql://" + host + ":" + puerto + "/universidad?allowPublicKeyRetrieval=true&useSSL=false";
    }
}
