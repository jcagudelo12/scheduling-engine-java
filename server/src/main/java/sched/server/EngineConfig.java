package sched.server;

import io.grpc.ServerCredentials;
import io.grpc.protobuf.services.ProtoReflectionServiceV1;
import io.micrometer.core.instrument.MeterRegistry;
import io.nats.client.Connection;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import sched.adapters.grpc.catalog.CatalogGrpcService;
import sched.adapters.grpc.events.CatalogEventsGrpcService;
import sched.adapters.http.AlternativesController;
import sched.adapters.http.AppSecurityHeadersFilter;
import sched.adapters.http.AppWebConfig;
import sched.adapters.http.BodySizeLimitFilter;
import sched.adapters.http.CombinationsController;
import sched.adapters.http.HealthController;
import sched.adapters.http.HttpExceptionHandler;
import sched.adapters.http.JwtAuthFilter;
import sched.adapters.http.QueryDefaults;
import sched.adapters.http.RequestIdFilter;
import sched.adapters.http.RequestLimits;
import sched.adapters.http.auth.JwtVerifier;
import sched.adapters.http.auth.PublicKeys;
import sched.adapters.nats.CatalogFollower;
import sched.adapters.nats.JetStreamCatalogLog;
import sched.adapters.nats.NatsConnector;
import sched.application.ApplyLogEntry;
import sched.application.CatalogReplica;
import sched.application.GenerateCombinations;
import sched.application.IngestCatalog;
import sched.application.IngestCatalogEvent;
import sched.application.IngestState;
import sched.application.Readiness;
import sched.application.SuggestAlternatives;
import sched.application.ports.EngineMetrics;
import sched.solver.Solver;
import sched.solver.SolverKind;
import tools.jackson.databind.json.JsonMapper;

/** Composición: crea los adaptadores concretos y los inyecta en los casos de uso. */
@Configuration
class EngineConfig {

    private static final Logger log = LoggerFactory.getLogger(EngineConfig.class);

    private static final String SERVES_QUERIES = "'${sched.role}' == 'query' or '${sched.role}' == 'all'";
    private static final String INGESTS = "'${sched.role}' == 'ingest' or '${sched.role}' == 'all'";
    /** Entrenamiento de la caché AOT (ADR 0015): sin NATS, con un catálogo inventado en memoria; ver {@link AotTraining}. */
    private static final String TRAINING = "'${sched.aot-training}' == 'on'";
    private static final String NOT_TRAINING = "'${sched.aot-training}' != 'on'";

    @Bean
    Role role(@Value("${sched.role}") String role) {
        return Role.parse(role);
    }

    // Métricas: el núcleo solo conoce el puerto EngineMetrics; Micrometer queda aquí.

    @Bean
    EngineMetrics engineMetrics(MeterRegistry registry) {
        return new MicrometerEngineMetrics(registry);
    }

    @Bean
    ReplicaMeters replicaMeters(CatalogReplica replica, Readiness readiness) {
        return new ReplicaMeters(replica, readiness);
    }

    /** Spring Boot lo registra como filtro del servlet; mide las consultas y cuenta los rechazos. */
    @Bean
    HttpMetricsFilter httpMetricsFilter(MeterRegistry registry) {
        return new HttpMetricsFilter(registry);
    }

    /** Id de correlación de cada solicitud ({@code X-Request-Id}); primero en la cadena de filtros. */
    @Bean
    RequestIdFilter requestIdFilter() {
        return new RequestIdFilter();
    }

    /** Cabeceras de seguridad del cliente web de demostración ({@code /app/**}). */
    @Bean
    AppSecurityHeadersFilter appSecurityHeadersFilter() {
        return new AppSecurityHeadersFilter();
    }

    /** {@code /app/} sirve el {@code index.html} del cliente web (recursos estáticos del adaptador HTTP). */
    @Bean
    AppWebConfig appWebConfig() {
        return new AppWebConfig();
    }

    // Historial compartido y réplica local (todas las instancias).

    /** Con credenciales (usuario y contraseña, o token) y TLS opcional; nunca se registran. */
    @Bean(destroyMethod = "close")
    @ConditionalOnExpression(NOT_TRAINING)
    Connection nats(
            @Value("${sched.nats.url}") String url,
            @Value("${sched.nats.user}") String user,
            @Value("${sched.nats.password}") String password,
            @Value("${sched.nats.token}") String token,
            @Value("${sched.nats.tls-ca}") String tlsCa) throws Exception {
        return NatsConnector.connect(url, user, password, token, tlsCa);
    }

    @Bean
    @ConditionalOnExpression(NOT_TRAINING)
    JetStreamCatalogLog catalogLog(
            Connection nats,
            @Value("${sched.nats.stream}") String stream,
            @Value("${sched.nats.subject-prefix}") String prefix) throws Exception {
        return JetStreamCatalogLog.connect(nats, stream, prefix);
    }

    @Bean
    CatalogReplica replica() {
        return new CatalogReplica();
    }

    /**
     * Valida {@code SCHED_WARMUP*}: un valor inválido impide arrancar. El calentamiento solo aplica
     * a los roles que sirven consultas; en {@code ingest} no hay nada que calentar.
     */
    @Bean
    WarmupSettings warmupSettings(
            Role role,
            @Value("${sched.warmup}") String mode,
            @Value("${sched.warmup.http}") String httpMode,
            @Value("${sched.warmup.min-s}") long minSeconds,
            @Value("${sched.warmup.max-s}") long maxSeconds,
            @Value("${sched.warmup.threads}") int threads) {
        if (maxSeconds == 0) {
            // SCHED_WARMUP_MAX_S sin definir: el tope depende de si la JVM usa la caché AOT (ADR 0015).
            boolean aot = AotCache.inUse();
            maxSeconds = WarmupSettings.autoMaxSeconds(minSeconds, aot);
            if (role.servesQueries()) {
                log.info("calentamiento: tope automático de {} s (caché AOT {})", maxSeconds, aot ? "activa" : "no usada");
            }
        }
        WarmupSettings settings = WarmupSettings.parse(mode, httpMode, minSeconds, maxSeconds, threads);
        return role.servesQueries() ? settings : WarmupSettings.OFF;
    }

    /** Con el calentamiento activo, la instancia no está lista hasta que {@link Warmup} la marque calentada. */
    @Bean
    Readiness readiness(CatalogReplica replica, WarmupSettings warmup) {
        return new Readiness(replica, warmup.enabled());
    }

    /**
     * Calienta la JVM con consultas sintéticas en proceso antes de que {@code /ready} responda 200
     * (ver {@link Warmup}). Mismo solver, tope de resultados y tiempo máximo que las consultas reales.
     */
    @Bean
    @ConditionalOnExpression("(" + SERVES_QUERIES + ") and '${sched.warmup}' == 'on'")
    Warmup warmup(
            WarmupSettings settings,
            Solver solver,
            CatalogReplica replica,
            Readiness readiness,
            JsonMapper json,
            RequestLimits limits,
            AuthMode authMode,
            Environment environment,
            @Value("${sched.max-combinations}") int maxCombinations,
            @Value("${sched.max-alternatives}") int maxAlternatives,
            @Value("${sched.search-timeout-ms}") long timeoutMs,
            QueryDefaults queryDefaults) {
        return new Warmup(settings, solver, replica, readiness, json, limits, maxCombinations, maxAlternatives,
                searchTimeout(timeoutMs), authMode == AuthMode.JWT,
                // El puerto real (con server.port=0 es el que eligió el sistema) existe cuando arranca el servidor web.
                () -> webPort(environment), queryDefaults);
    }

    @Bean
    @ConditionalOnExpression("(" + SERVES_QUERIES + ") and '${sched.warmup}' == 'on'")
    WarmupMeters warmupMeters(Warmup warmup) {
        return new WarmupMeters(warmup);
    }

    @Bean(initMethod = "start", destroyMethod = "close")
    @ConditionalOnExpression(NOT_TRAINING)
    CatalogFollower follower(
            Connection nats,
            @Value("${sched.nats.stream}") String stream,
            CatalogReplica replica,
            Readiness readiness,
            EngineMetrics metrics,
            JetStreamCatalogLog catalogLog) {
        // catalogLog se inyecta para garantizar que el stream exista antes de leerlo.
        return new CatalogFollower(nats, stream, new ApplyLogEntry(replica), readiness, metrics);
    }

    /**
     * Solo con {@code SCHED_AOT_TRAINING=on} (al construir la imagen): carga un catálogo inventado, recorre las rutas
     * HTTP y sale con código 0 para que la JVM escriba la caché AOT. Ver {@link AotTraining}.
     */
    @Bean
    @ConditionalOnExpression(TRAINING)
    AotTraining aotTraining(
            Role role,
            CatalogReplica replica,
            Readiness readiness,
            JsonMapper json,
            AuthMode authMode,
            WarmupSettings warmup,
            Environment environment,
            ConfigurableApplicationContext context,
            ObjectProvider<AotTraining.Exit> exit,
            @Value("${sched.aot-training.key:}") String keyFile,
            @Value("${sched.jwt.issuer}") String issuer,
            @Value("${sched.jwt.audience}") String audience) {
        return new AotTraining(role, replica, readiness, json, authMode == AuthMode.JWT,
                () -> webPort(environment),
                () -> managementPort(environment),
                keyFile, issuer, audience, warmup.max().plusSeconds(60),
                exit.getIfAvailable(() -> code -> System.exit(SpringApplication.exit(context, () -> code))));
    }

    /** Puerto por defecto de la API (consultas y sondas). */
    static final int DEFAULT_WEB_PORT = 8080;
    /** Puerto por defecto de administración (métricas). */
    static final int DEFAULT_MANAGEMENT_PORT = 8081;

    /** El puerto real de la API: con {@code server.port=0} es el que eligió el sistema (existe cuando arranca el servidor web). */
    private static int webPort(Environment environment) {
        return environment.getProperty("local.server.port", Integer.class,
                environment.getProperty("server.port", Integer.class, DEFAULT_WEB_PORT));
    }

    /** El puerto real de administración, con la misma lógica que {@link #webPort}. */
    private static int managementPort(Environment environment) {
        return environment.getProperty("local.management.port", Integer.class,
                environment.getProperty("management.server.port", Integer.class, DEFAULT_MANAGEMENT_PORT));
    }

    // HTTP: sondas siempre; consultas de estudiantes según el rol.

    @Bean
    HealthController healthController(Readiness readiness) {
        return new HealthController(readiness);
    }

    @Bean
    Solver solver(@Value("${sched.solver}") String name) {
        try {
            return SolverKind.parse(name).create();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "SCHED_SOLVER desconocido: '" + name + "' (use forward-checking o backtracking)", e);
        }
    }

    /** Límites de tamaño de las solicitudes de consulta (valores por defecto en application.properties). */
    @Bean
    RequestLimits requestLimits(
            @Value("${sched.limits.max-courses}") int maxCourses,
            @Value("${sched.limits.max-avoid}") int maxAvoid,
            @Value("${sched.limits.max-id-length}") int maxIdLength,
            @Value("${sched.limits.max-body-bytes}") long maxBodyBytes,
            @Value("${sched.limits.max-shifts}") int maxShifts,
            @Value("${sched.limits.max-campuses}") int maxCampuses,
            @Value("${sched.limits.max-filter-text-length}") int maxFilterTextLength) {
        return new RequestLimits(
                maxCourses, maxAvoid, maxIdLength, maxBodyBytes, maxShifts, maxCampuses, maxFilterTextLength);
    }

    /**
     * Criterios de orden por defecto y umbral de "casi lleno" ({@code SCHED_DEFAULT_CRITERIA},
     * {@code SCHED_ALMOST_FULL_SEATS}, ADR 0019). Un criterio desconocido o repetido impide arrancar; vacío = sin criterios
     * por defecto (el orden anterior al ADR 0019).
     */
    @Bean
    QueryDefaults queryDefaults(
            @Value("${sched.default-criteria}") String criteria,
            @Value("${sched.almost-full-seats}") int almostFullSeats) {
        QueryDefaults defaults = QueryDefaults.parse(criteria, almostFullSeats);
        if (defaults.criteria().isEmpty()) {
            log.info("SCHED_DEFAULT_CRITERIA vacío: sin criterios por defecto, las solicitudes sin criteria se ordenan "
                    + "solo por la penalización de avoid");
        }
        return defaults;
    }

    /**
     * Valida {@code SCHED_AUTH}: un valor desconocido impide arrancar, para que un error de
     * escritura no deje la API abierta sin avisar. Además, {@code none} en un rol que atiende consultas
     * solo arranca con el permiso explícito {@code SCHED_ALLOW_INSECURE_AUTH=true}: una advertencia en el
     * log se pasa por alto con facilidad.
     */
    @Bean
    AuthMode authMode(
            @Value("${sched.auth}") String value,
            @Value("${sched.allow-insecure-auth}") String allowInsecure,
            Role role) {
        AuthMode mode = AuthMode.parse(value);
        boolean allowed = AuthMode.parseAllowInsecure(allowInsecure);
        if (mode == AuthMode.NONE && role.servesQueries()) {
            if (!allowed) {
                throw new IllegalArgumentException(
                        "SCHED_AUTH=none deja la API de consultas sin autenticación y el motor no arranca así: "
                                + "cualquiera que llegue al puerto HTTP podría consultar como cualquier estudiante. "
                                + "Configure SCHED_AUTH=jwt (con SCHED_JWT_PUBLIC_KEYS, SCHED_JWT_ISSUER y "
                                + "SCHED_JWT_AUDIENCE) o, solo en desarrollo o pruebas, agregue "
                                + "SCHED_ALLOW_INSECURE_AUTH=true (ADR 0004)");
            }
            log.warn("SCHED_AUTH=none: la API acepta el contexto del estudiante SIN firmar ni autenticar. "
                    + "Cualquiera que llegue al puerto HTTP puede consultar como cualquier estudiante. "
                    + "Úselo solo en desarrollo o pruebas (ADR 0004)");
        }
        return mode;
    }

    /**
     * Token firmado por la institución (ADR 0004). Sin llaves públicas, con emisor o audiencia sin
     * configurar o con valores inválidos, el servidor no arranca. Spring Boot lo registra como
     * filtro del servlet.
     */
    @Bean
    @ConditionalOnExpression("(" + SERVES_QUERIES + ") and '${sched.auth}' == 'jwt'")
    JwtAuthFilter jwtAuthFilter(
            @Value("${sched.jwt.public-keys}") String publicKeys,
            @Value("${sched.jwt.issuer}") String issuer,
            @Value("${sched.jwt.audience}") String audience,
            @Value("${sched.jwt.clock-skew-s}") long clockSkewSeconds,
            @Value("${sched.jwt.max-ttl-s}") long maxTtlSeconds,
            RequestLimits limits) {
        var keys = PublicKeys.load(publicKeys);
        if (issuer.isBlank() || audience.isBlank()) {
            throw new IllegalArgumentException(
                    "Con SCHED_AUTH=jwt, SCHED_JWT_ISSUER y SCHED_JWT_AUDIENCE son obligatorios");
        }
        var settings = new JwtVerifier.Settings(issuer, audience,
                Duration.ofSeconds(clockSkewSeconds), Duration.ofSeconds(maxTtlSeconds));
        log.info("autenticación por token firmado (EdDSA): kid={}, emisor={}, audiencia={}, vida máxima={} s",
                keys.keySet(), issuer, audience, maxTtlSeconds);
        return new JwtAuthFilter(new JwtVerifier(keys, settings), limits);
    }

    /** Spring Boot lo registra solo como filtro del servlet. */
    @Bean
    BodySizeLimitFilter bodySizeLimitFilter(RequestLimits limits) {
        return new BodySizeLimitFilter(limits.maxBodyBytes());
    }

    @Bean
    HttpExceptionHandler httpExceptionHandler() {
        return new HttpExceptionHandler();
    }

    @Bean
    @ConditionalOnExpression(SERVES_QUERIES)
    CombinationsController combinationsController(
            Solver solver,
            CatalogReplica replica,
            @Value("${sched.max-combinations}") int maxCombinations,
            @Value("${sched.search-timeout-ms}") long timeoutMs,
            RequestLimits limits,
            QueryDefaults queryDefaults,
            EngineMetrics metrics) {
        return new CombinationsController(
                new GenerateCombinations(solver, replica, maxCombinations, searchTimeout(timeoutMs), metrics), limits,
                queryDefaults);
    }

    @Bean
    @ConditionalOnExpression(SERVES_QUERIES)
    AlternativesController alternativesController(
            Solver solver,
            CatalogReplica replica,
            @Value("${sched.max-alternatives}") int maxAlternatives,
            @Value("${sched.search-timeout-ms}") long timeoutMs,
            RequestLimits limits,
            QueryDefaults queryDefaults,
            EngineMetrics metrics) {
        return new AlternativesController(
                new SuggestAlternatives(solver, replica, maxAlternatives, searchTimeout(timeoutMs), metrics), limits,
                queryDefaults);
    }

    /** {@code SCHED_SEARCH_TIMEOUT_MS = 0} desactiva el tiempo máximo (ADR 0009). */
    private static Duration searchTimeout(long millis) {
        if (millis < 0) {
            throw new IllegalArgumentException("SCHED_SEARCH_TIMEOUT_MS no puede ser negativo: " + millis);
        }
        return millis == 0 ? null : Duration.ofMillis(millis);
    }

    // gRPC de ingesta, según el rol.

    @Bean(initMethod = "start", destroyMethod = "stop")
    @ConditionalOnExpression("(" + INGESTS + ") and (" + NOT_TRAINING + ")")
    IngestGrpcServer ingestGrpcServer(
            @Value("${sched.grpc.port}") int port,
            @Value("${sched.grpc.tls}") String tlsMode,
            @Value("${sched.grpc.tls-cert}") String tlsCert,
            @Value("${sched.grpc.tls-key}") String tlsKey,
            @Value("${sched.grpc.tls-client-ca}") String tlsClientCa,
            CatalogReplica replica,
            Readiness readiness,
            EngineMetrics metrics,
            JetStreamCatalogLog catalogLog) {
        // Las credenciales se arman aquí, no al abrir el puerto: sin archivos válidos no arranca.
        ServerCredentials credentials = GrpcCredentials.server(tlsMode, tlsCert, tlsKey, tlsClientCa);
        IngestState ingest = new IngestState(replica);
        return new IngestGrpcServer(port, credentials, readiness, List.of(
                new CatalogGrpcService(new IngestCatalog(ingest, catalogLog, metrics)),
                new CatalogEventsGrpcService(new IngestCatalogEvent(ingest, catalogLog, metrics)),
                // Reflection: grpcurl, grpcui y Postman descubren los servicios sin los .proto.
                ProtoReflectionServiceV1.newInstance()));
    }
}
