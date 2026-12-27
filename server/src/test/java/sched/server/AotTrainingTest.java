package sched.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import sched.application.Readiness;

/**
 * El modo de entrenamiento de la caché AOT (ADR 0015) arranca sin NATS ni gRPC de ingesta (no hay nada de eso al
 * construir la imagen), recorre el calentamiento y las rutas HTTP con un catálogo inventado y pide salir con código 0.
 * La salida se sustituye por un {@link CompletableFuture} para que la prueba no mate la JVM de las pruebas.
 * No necesita Docker.
 */
@SpringBootTest(classes = {SchedServer.class, AotTrainingTest.TestExit.class}, webEnvironment = RANDOM_PORT, properties = {
        "sched.aot-training=on",
        "sched.role=query",
        "sched.auth=none",
        "sched.allow-insecure-auth=true",
        "management.server.port=0",
        "sched.warmup=on",
        "sched.warmup.min-s=1",
        "sched.warmup.max-s=5",
        "sched.warmup.threads=1",
})
class AotTrainingTest {

    private static final CompletableFuture<Integer> EXIT = new CompletableFuture<>();

    @TestConfiguration
    static class TestExit {
        @Bean
        AotTraining.Exit exit() {
            return EXIT::complete;
        }
    }

    @Autowired
    private ApplicationContext context;

    @Autowired
    private Readiness readiness;

    @Test
    void trainsWithoutNatsOrIngestAndExitsCleanly() throws Exception {
        assertEquals(0, EXIT.get(120, TimeUnit.SECONDS), "sale con código 0");
        assertTrue(readiness.isReady(), "el calentamiento terminó con el catálogo inventado");
        // Sin conexión a NATS, ni historial compartido, ni puerto gRPC de ingesta.
        assertEquals(0, context.getBeansOfType(io.nats.client.Connection.class).size());
        assertEquals(0, context.getBeansOfType(IngestGrpcServer.class).size());
        assertEquals(1, context.getBeansOfType(AotTraining.class).size());
    }
}
