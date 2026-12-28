package sched.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.builder.SpringApplicationBuilder;

class AuthModeTest {

    private final EngineConfig config = new EngineConfig();
    private final Logger logger = (Logger) LoggerFactory.getLogger(EngineConfig.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    @BeforeEach
    void captureLogs() {
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void releaseLogs() {
        logger.detachAppender(logs);
    }

    @Test
    void onlyJwtAndNoneAreValid() {
        assertEquals(AuthMode.JWT, AuthMode.parse("jwt"));
        assertEquals(AuthMode.NONE, AuthMode.parse("none"));
        // Un error de escritura no debe dejar la API abierta sin avisar: no arranca.
        for (String bad : new String[] {"", "JWT", "None", "off", "false", "jwtt"}) {
            assertThrows(IllegalArgumentException.class, () -> AuthMode.parse(bad), bad);
        }
    }

    @Test
    void insecurePermissionAcceptsOnlyTrueFalseOrEmpty() {
        for (String yes : new String[] {"true", "TRUE", "True"}) {
            assertTrue(AuthMode.parseAllowInsecure(yes), yes);
        }
        for (String no : new String[] {"", "false", "FALSE"}) {
            assertFalse(AuthMode.parseAllowInsecure(no), no);
        }
        for (String bad : new String[] {"1", "0", "yes", "on", "si", "tru", " true", " "}) {
            var e = assertThrows(IllegalArgumentException.class, () -> AuthMode.parseAllowInsecure(bad), bad);
            assertTrue(e.getMessage().contains("SCHED_ALLOW_INSECURE_AUTH"), e.getMessage());
        }
    }

    @Test
    void noneWithoutPermissionStopsRolesThatServeQueries() {
        for (Role role : new Role[] {Role.QUERY, Role.ALL}) {
            var e = assertThrows(IllegalArgumentException.class, () -> config.authMode("none", "false", role));
            assertTrue(e.getMessage().contains("SCHED_AUTH=jwt"), e.getMessage());
            assertTrue(e.getMessage().contains("SCHED_ALLOW_INSECURE_AUTH=true"), e.getMessage());
        }
        assertTrue(logs.list.isEmpty(), "no llega a advertir: no arranca");
    }

    @Test
    void noneWithPermissionStartsAndWarns() {
        assertEquals(AuthMode.NONE, config.authMode("none", "true", Role.QUERY));
        assertEquals(1, logs.list.size());
        assertEquals(Level.WARN, logs.list.getFirst().getLevel());
        assertTrue(logs.list.getFirst().getFormattedMessage().startsWith("SCHED_AUTH=none"));
    }

    @Test
    void jwtAndIngestAreNotAffectedByThePermission() {
        for (String allow : new String[] {"", "false", "true"}) {
            assertEquals(AuthMode.JWT, config.authMode("jwt", allow, Role.ALL));
            // La ingesta no atiende consultas: none no expone nada.
            assertEquals(AuthMode.NONE, config.authMode("none", allow, Role.INGEST));
        }
        assertTrue(logs.list.isEmpty());
        // Un valor mal escrito impide arrancar siempre, como en las demás opciones.
        assertThrows(IllegalArgumentException.class, () -> config.authMode("jwt", "si", Role.ALL));
        assertThrows(IllegalArgumentException.class, () -> config.authMode("none", "si", Role.INGEST));
    }

    /**
     * El arranque real: la variable de entorno llega por application.properties y, sin permiso, el motor no
     * levanta. Usa el modo de entrenamiento para no necesitar NATS (ni Docker).
     */
    @Test
    void engineDoesNotStartWithNoneUnlessAllowed() {
        for (String[] variable : new String[][] {{"false", "sin autenticación"}, {"quizas", "inválido"}}) {
            var e = assertThrows(Exception.class, () -> new SpringApplicationBuilder(SchedServer.class)
                    .run("--sched.aot-training=on", "--sched.role=query", "--sched.auth=none",
                            "--SCHED_ALLOW_INSECURE_AUTH=" + variable[0],
                            "--server.port=0", "--management.server.port=-1")
                    .close());
            Throwable cause = e;
            while (cause.getCause() != null) {
                cause = cause.getCause();
            }
            assertTrue(cause.getMessage().contains(variable[1]), cause.getMessage());
        }
    }
}
