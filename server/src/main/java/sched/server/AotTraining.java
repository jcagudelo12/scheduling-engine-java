package sched.server;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import sched.application.ApplyLogEntry;
import sched.application.CatalogLogEntry;
import sched.application.CatalogReplica;
import sched.application.Readiness;
import sched.domain.CourseId;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.domain.SectionSeats;
import sched.domain.TimeSlot;
import sched.domain.Weekday;
import tools.jackson.databind.json.JsonMapper;

/**
 * Entrenamiento de la caché AOT de la JVM ({@code SCHED_AOT_TRAINING=on}, ver ADR 0015).
 *
 * <p>Se ejecuta <b>una sola vez, al construir la imagen</b> ({@code docker build}), con la JVM arrancada con
 * {@code -XX:AOTCacheOutput=...}: la JVM anota qué clases se cargan y qué métodos se usan mucho, y al salir
 * escribe el archivo {@code app.aot}. Para que esa anotación sea útil la aplicación tiene que recorrer el camino
 * real de una réplica de consulta, pero en la construcción de la imagen no hay NATS ni institución. Por eso en este
 * modo:
 *
 * <ul>
 *   <li>no se crean la conexión a NATS ni el seguidor del historial (ver {@link EngineConfig}); el catálogo se carga
 *       aquí, en memoria, con datos inventados;
 *   <li>corre el calentamiento normal ({@link Warmup}) sobre ese catálogo;
 *   <li>después se piden por HTTP real a {@code localhost} las rutas de los estudiantes y las sondas (con token
 *       firmado con una llave desechable si {@code SCHED_AUTH=jwt}), para que Tomcat, Spring MVC, los filtros y
 *       Jackson queden cargados y perfilados;
 *   <li>al terminar, la instancia pide salir con código 0: el proceso termina solo y escribe la caché.
 * </ul>
 *
 * <p>Solo aplica al rol {@code query}. No se conecta a nada fuera del proceso (solo los puertos HTTP de la propia
 * aplicación, en {@code localhost}) y nunca se usa en producción: sin {@code SCHED_AOT_TRAINING=on} este bean ni
 * existe.
 */
final class AotTraining implements SmartLifecycle {

    /** Cómo salir; en producción cierra el contexto y la JVM, en las pruebas solo anota el código. */
    @FunctionalInterface
    interface Exit {
        void exit(int code);
    }

    private static final Logger log = LoggerFactory.getLogger(AotTraining.class);

    /** Tiempo máximo de cada solicitud del entrenamiento. */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    private static final int COURSES = 12;
    private static final int GROUPS = 4;
    /** Vueltas de solicitudes HTTP: las suficientes para que los métodos del camino HTTP queden perfilados. */
    static final int ROUNDS = 300;

    private final CatalogReplica replica;
    private final Readiness readiness;
    private final JsonMapper json;
    private final boolean jwt;
    private final IntSupplier httpPort;
    private final IntSupplier adminPort;
    private final String keyFile;
    private final String issuer;
    private final String audience;
    private final Duration readyAtMost;
    private final Exit exit;
    private volatile Thread thread;
    private volatile Integer exitCode;

    AotTraining(Role role, CatalogReplica replica, Readiness readiness, JsonMapper json, boolean jwt,
            IntSupplier httpPort, IntSupplier adminPort, String keyFile, String issuer, String audience,
            Duration readyAtMost, Exit exit) {
        if (role != Role.QUERY) {
            throw new IllegalStateException(
                    "SCHED_AOT_TRAINING=on solo funciona con SCHED_ROLE=query (no hay NATS ni ingesta en el entrenamiento)");
        }
        this.replica = replica;
        this.readiness = readiness;
        this.json = json;
        this.jwt = jwt;
        this.httpPort = httpPort;
        this.adminPort = adminPort;
        this.keyFile = keyFile;
        this.issuer = issuer;
        this.audience = audience;
        this.readyAtMost = readyAtMost;
        this.exit = exit;
    }

    @Override
    public synchronized void start() {
        if (thread == null) {
            thread = Thread.ofPlatform().name("sched-aot-training").daemon().start(this::run);
        }
    }

    @Override
    public synchronized void stop() {
        Thread running = thread;
        // Al terminar, el propio hilo cierra el contexto (y por tanto llama a stop()): no se interrumpe a sí mismo.
        if (running != null && running != Thread.currentThread()) {
            running.interrupt();
        }
    }

    @Override
    public boolean isRunning() {
        Thread running = thread;
        return running != null && running.isAlive();
    }

    /** Código con el que pidió salir; {@code null} mientras no haya terminado (para las pruebas). */
    Integer exitCode() {
        return exitCode;
    }

    private void run() {
        int code = 0;
        try {
            loadCatalog();
            await("calentamiento", readiness::isReady, readyAtMost);
            log.info("entrenamiento AOT: la instancia está lista; se piden las rutas HTTP ({} vueltas)", ROUNDS);
            traffic();
            log.info("entrenamiento AOT terminado; se sale para escribir la caché");
        } catch (InterruptedException _) {
            log.info("entrenamiento AOT interrumpido por el apagado");
            return;
        } catch (Throwable e) {
            code = 1;
            log.error("entrenamiento AOT falló: {}: {}", e.getClass().getSimpleName(), e.getMessage());
        }
        exitCode = code;
        exit.exit(code);
    }

    /** Catálogo inventado: {@value #COURSES} cursos de {@value #GROUPS} grupos en horarios distintos, con cupo. */
    private void loadCatalog() throws Exception {
        List<SectionSeats> sections = new ArrayList<>();
        for (int c = 0; c < COURSES; c++) {
            for (int g = 0; g < GROUPS; g++) {
                int start = 420 + 120 * ((c + 2 * g) % 6);
                Section section = new Section(new SectionId("C" + c + "-" + g), new CourseId("C" + c),
                        List.of(TimeSlot.of(Weekday.values()[(c + g) % 5], start, start + 120).orElseThrow()), 30);
                sections.add(new SectionSeats(section, 10));
            }
        }
        new ApplyLogEntry(replica).execute(new CatalogLogEntry.Snapshot(1, sections));
        readiness.markCaughtUp();
    }

    private void traffic() throws Exception {
        HttpClient client = LocalHttp.newClient();
        String base = "http://localhost:" + httpPort.getAsInt();
        String admin = "http://localhost:" + adminPort.getAsInt();
        PrivateKey key = jwt ? privateKey() : null;
        List<String> courses = List.of("C0", "C1", "C2", "C3", "C4", "C5");
        Map<String, String> selection = new LinkedHashMap<>();
        courses.forEach(c -> selection.put(c, c + "-0"));
        for (int i = 0; i < ROUNDS; i++) {
            String student = "entrenamiento-" + i;
            String token = key == null ? null : token(key, student, courses);
            // Con jwt, el contexto sale del token; sin autenticación, del cuerpo.
            String combos = jwt ? "{}" : json.writeValueAsString(
                    Map.of("student_id", student, "eligible_courses", courses, "avoid", List.of()));
            String alternatives = json.writeValueAsString(jwt
                    ? Map.of("selection", selection, "enrolled", List.of("C0-0"))
                    : Map.of("student_id", student, "eligible_courses", courses, "selection", selection,
                            "enrolled", List.of("C0-0")));
            send(client, post(base + "/combinations", token, combos));
            send(client, post(base + "/alternatives", token, alternatives));
            // Rutas de error y sondas: las que también recibe una réplica de verdad.
            send(client, post(base + "/combinations", token, "{ no es json"));
            send(client, post(base + "/combinations", null, combos));
            send(client, get(base + "/health"));
            send(client, get(base + "/ready"));
            if (i % 25 == 0) {
                send(client, get(admin + "/actuator/prometheus"));
                send(client, get(admin + "/actuator/health"));
            }
        }
    }

    private static void send(HttpClient client, HttpRequest request) throws Exception {
        // El código de la respuesta da igual (las rutas de error son parte del entrenamiento); solo importa recorrerlas.
        client.send(request, HttpResponse.BodyHandlers.discarding());
    }

    private static HttpRequest get(String url) {
        return HttpRequest.newBuilder(URI.create(url)).timeout(REQUEST_TIMEOUT).GET().build();
    }

    private static HttpRequest post(String url, String token, String body) {
        var builder = HttpRequest.newBuilder(URI.create(url)).timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return builder.POST(HttpRequest.BodyPublishers.ofString(body)).build();
    }

    /** Llave desechable del entrenamiento (PKCS#8 PEM, creada en el {@code docker build}); nunca la del servicio real. */
    private PrivateKey privateKey() throws Exception {
        if (keyFile == null || keyFile.isBlank()) {
            throw new IllegalStateException("con SCHED_AUTH=jwt el entrenamiento necesita SCHED_AOT_TRAINING_KEY "
                    + "(llave privada Ed25519 PEM desechable)");
        }
        String pem = Files.readString(Path.of(keyFile), StandardCharsets.US_ASCII)
                .replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
        return KeyFactory.getInstance("Ed25519")
                .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)));
    }

    private String token(PrivateKey key, String student, List<String> courses) throws Exception {
        long now = Instant.now().getEpochSecond();
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("alg", "EdDSA");
        header.put("typ", "JWT");
        header.put("kid", "aot-training");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("iss", issuer);
        payload.put("aud", audience);
        payload.put("sub", student);
        payload.put("courses", courses);
        payload.put("iat", now);
        payload.put("exp", now + 600);
        String input = b64(json.writeValueAsBytes(header)) + "." + b64(json.writeValueAsBytes(payload));
        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(key);
        signer.update(input.getBytes(StandardCharsets.US_ASCII));
        return input + "." + b64(signer.sign());
    }

    private static String b64(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static void await(String what, BooleanSupplier condition, Duration atMost) throws InterruptedException {
        long deadline = System.nanoTime() + atMost.toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new IllegalStateException("no terminó a tiempo: " + what);
            }
            Thread.sleep(50);
        }
    }
}
