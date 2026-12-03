# Graph Report - scheduling-engine-java  (2026-12-03)

## Corpus Check
- 343 files · ~251,387 words
- Verdict: corpus is large enough that graph structure adds value.
- Unclassified: 18 file(s) not represented in the graph (top: (none) 5, .properties 5, .proto 4)

## Summary
- 3940 nodes · 11957 edges · 167 communities (113 shown, 54 thin omitted)
- Extraction: 93% EXTRACTED · 7% INFERRED · 0% AMBIGUOUS · INFERRED: 828 edges (avg confidence: 0.85)
- Token cost: 815,147 input · 0 output

## Graph Freshness
- Built from commit: `3ae499aa`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- .search
- history.py
- CourseId
- ExperimentConfig
- .calibrate
- CatalogEvent
- Ingesta gRPC del catálogo
- Cliente web /app
- SeatStream
- CatalogReplica.java
- Lab: corrida en vivo
- Calibration
- map
- EngineEndToEndTest.java
- Verificador JWT
- Scripts k6
- Documentos de calidad y ADR
- CourseId
- Experimento y flujos A/B
- SuggestAlternatives.java
- ForwardCheckingSolver
- Compose de observación
- Resúmenes de bench (Python)
- Compose del laboratorio
- Generador de escenarios
- io.micrometer.core.instrument.MeterRegistry
- Pruebas de filtros y arquitectura
- CI de GitHub Actions
- Exportador de casos HTTP
- CombinationsController
- Configuración web del servidor
- Razones de rechazo JWT
- Solver y propiedades
- .prepare
- Lab: escenarios
- Exportador vectores JWT
- .execute
- Prueba de extremo a extremo
- Herramienta de llaves dev
- Gráficas de bench
- Calentamiento JVM
- StreamObserver<>
- Compose de bench
- experiments.py
- Forward Checking Solver
- CatalogReplica
- Readiness
- IngestGrpcMutualTlsTest
- run pico
- Engine Metrics
- org.springframework.http.ResponseEntity
- time
- JwtVerifyBenchmark.java
- Search
- .execute
- Body Size Limit Filter
- Warmup
- AssistedStudent
- .alternatives
- java.security.KeyPair
- InvalidRequestException
- Analysis
- docker compose
- prometheus
- prometheus bench
- ProfileGeneratorTest
- Architecture Test
- docker compose (2)
- .loadCatalog
- Forward Checking Solver Test
- Slot Bitmaps Test
- Jwt Auth Filter Test
- Http Layer Test
- POST /combinations
- Http Metrics Filter
- IngestUseCasesTest
- Shapiro Wilk
- JwtVerifyBenchmark
- docker compose.pico
- Log Confidentiality Test
- Warmup End To End Test
- profile-breakdown.py
- Seat Storm
- Distance Test
- .runCondition
- DevAuth
- Public Paths
- benchmarks README
- docker compose (3)
- PortException
- java.util.SplittableRandom
- IngestReliabilityTest
- SensitivityMarkdown
- sched.proto.institution.v1.SyncStatus
- Export Solver Cases
- docker compose (4)
- ADR 0002: la institución empuja todos los datos
- conceptos base
- pom
- RequestIdFilterTest
- JWT y Bearer
- docker compose.pico (2)
- demo.py
- prometheus (2)
- rules
- ADR 0009 Tiempo maximo de la busqueda
- Laboratorio de pruebas
- Time Limit Test
- Public Keys Test
- services
- bench README (load test)
- io.micrometer.core.instrument.MeterRegistry
- 0001 arquitectura hexagonal
- Role
- run-demo.sh
- profile server
- docker compose (5)
- docker compose (6)
- dashboards
- deploy README
- Instrucciones para Claude en este repositorio
- gateway-http adapter (HTTP student API)
- NatsConnector.java
- run
- Conceptos base
- Main (comandos del simulador)
- server README
- test app
- .penaltyOf
- Backtracking Solver Test
- docker compose.pico (3)
- overflow run
- docker compose (7)
- docker compose (8)
- Power
- docker compose.pico (4)
- docker compose.pico (5)
- docker compose.pico (6)
- docker compose.pico (7)
- docker compose (9)
- sandbox
- docker compose.pico (8)
- generate
- docker compose (10)
- docker compose (11)
- conceptos base (2)
- sched.proto.institution.v1.LoadCatalogResponse
- run-experiment.sh
- package
- cpu
- latency p99
- micro
- conceptos base (3)
- bench README (3)
- conceptos base (4)
- conceptos base (5)
- pom (2)

## God Nodes (most connected - your core abstractions)
1. `CourseId` - 175 edges
2. `SectionId` - 151 edges
3. `Section` - 139 edges
4. `SectionSeats` - 90 edges
5. `CatalogReplica` - 85 edges
6. `ExperimentConfig` - 81 edges
7. `EnrollmentRules` - 68 edges
8. `Weekday` - 64 edges
9. `Course` - 59 edges
10. `TimeSlot` - 57 edges

## Surprising Connections (you probably didn't know these)
- `Laboratorio de pruebas` --references--> `Observabilidad: Prometheus, Grafana y cAdvisor`  [INFERRED]
  lab/README.md → docs/inicio-rapido.md
- `Traefik (balanceador)` --semantically_similar_to--> `Traefik como balanceador (descartado nginx)`  [INFERRED] [semantically similar]
  deploy/README.md → docs/adr/0005-varias-instancias-con-historial-compartido.md
- `In-memory catalog replica with seq numbering` --semantically_similar_to--> `CatalogReplica`  [INFERRED] [semantically similar]
  README.md → application/README.md
- `ArchUnit architecture rules (ArchitectureTest)` --references--> `application README`  [INFERRED]
  CONTRIBUTING.md → application/README.md
- `Diferencias.entre (foto anterior vs actual a eventos)` --semantically_similar_to--> `CatalogEvent / CatalogChange`  [INFERRED] [semantically similar]
  docs/sdk.md → domain/README.md

## Import Cycles
- None detected.

## Hyperedges (group relationships)
- **Adapters implementing application ports and calling use cases** — adapters_readme_nats_bus, adapters_readme_in_memory, application_readme_catalog_log_port, adapters_readme_grpc_catalog, adapters_readme_grpc_events [EXTRACTED 0.85]
- **Hexagonal layer chain: adapters, application, solver, domain** — contributing_dependency_rule, application_readme, adapters_readme, readme_hexagonal_architecture [EXTRACTED 0.90]
- **Módulos Python del laboratorio de pruebas** — lab_readme_app_py, lab_scenarios, lab_runner, lab_results [EXTRACTED 0.90]
- **Puertos del SDK y su ciclo de sincronización** — docs_sdk_puertos, docs_sdk_diferencias, docs_sdk_ciclo_sincronizacion, docs_sdk_agente_sdk [EXTRACTED 0.90]
- **ADRs de los escenarios de calidad criticos E1 a E4** — docs_calidad_readme_adr_0008, docs_calidad_readme_adr_0009, docs_calidad_readme_adr_0010, docs_calidad_readme_adr_0011 [EXTRACTED 0.95]
- **Experimento pareado: condiciones A y B sobre la plataforma simulada** — docs_simulador_condicion_a_reactiva, docs_simulador_condicion_b_asistida, docs_simulador_plataforma_simulada, docs_simulador_analisis_estadistico [EXTRACTED 0.95]
- **Peak load test pipeline (run-pico, scenario, k6, storm, report)** — bench_readme_run_pico, bench_readme_generate_scenario, bench_readme_load_pico, bench_readme_seat_storm, bench_report_pico [EXTRACTED 0.95]
- **Tecnicas de busqueda del solver de horarios** — docs_conceptos_base_csp, docs_conceptos_base_backtracking, docs_conceptos_base_forward_checking, docs_conceptos_base_mrv, docs_conceptos_base_ramificacion_poda [EXTRACTED 0.95]
- **ADRs 0008-0011 derived from quality scenarios E1-E4** — docs_adr_0008_grupos_llenos_en_el_pico_de_matricula, docs_adr_0009_tiempo_maximo_de_la_busqueda, docs_adr_0010_deteccion_de_cambios_en_el_sdk, docs_adr_0011_repartir_la_demanda_entre_grupos [EXTRACTED 1.00]
- **Laboratorio unifies three test types** — docs_adr_0012_laboratorio_de_pruebas_lab_streamlit, bench_run_pico, bench_generate_scenario, docs_adr_0012_laboratorio_de_pruebas_tres_tipos_de_prueba [EXTRACTED 1.00]
- **Capas hexagonales del motor** — docs_adr_0001_arquitectura_hexagonal_module_domain, docs_adr_0001_arquitectura_hexagonal_module_solver, docs_adr_0001_arquitectura_hexagonal_module_application, docs_adr_0001_arquitectura_hexagonal_module_adapters, docs_adr_0001_arquitectura_hexagonal_module_server [EXTRACTED 1.00]
- **Quality analysis: context, assumptions, prioritization, scenarios** — docs_calidad_01_ficha_de_contexto, docs_calidad_02_supuestos, docs_calidad_03_priorizacion, docs_calidad_04_escenarios [EXTRACTED 1.00]
- **Solver interface and its two implementations** — solver_readme_solver_interface, solver_readme_forwardcheckingsolver, solver_readme_backtrackingsolver [EXTRACTED 1.00]
- **Flujo de sincronización del catálogo (push, réplica, historial compartido)** — docs_adr_0002_roles_de_la_institucion_push_model, docs_adr_0003_replica_del_catalogo_catalogreplica, docs_adr_0005_varias_instancias_con_historial_compartido_shared_log, docs_adr_0007_sdk_de_integracion_propio_sdk_agent [INFERRED 0.85]
- **Calibration method pipeline** — simulation_experiments_calibration_latin_hypercube_nelder_mead, simulation_experiments_calibration_hellinger_distance, simulation_experiments_calibration_noise_floor, simulation_experiments_calibration_non_identifiable_parameters [INFERRED 0.85]
- **Seguridad de la ingesta: mTLS, JWT Ed25519 y kid** — docs_conceptos_base_tls_mtls, docs_conceptos_base_jwt_bearer, docs_conceptos_base_ed25519, docs_conceptos_base_kid, docs_contrato_institucion_seguridad_institucion [INFERRED 0.85]
- **Verificación del token del estudiante** — docs_adr_0004_contexto_del_estudiante_en_token_firmado_jwtauthfilter, docs_adr_0004_contexto_del_estudiante_en_token_firmado_jwtverifier, docs_adr_0004_contexto_del_estudiante_en_token_firmado_studentcontext, docs_adr_0004_contexto_del_estudiante_en_token_firmado_bouncycastle_ed25519 [INFERRED 0.85]
- **Evidence behind the main conclusion (Ttotal reduction vs 20%)** — simulation_experiments_resultados_analysis_main_hypothesis, simulation_experiments_resultados_sensitivity_variations, simulation_experiments_resultados_sensitivity_browse_breakpoint, simulation_experiments_resultados_sensitivity_replicas [INFERRED 0.85]

## Communities (167 total, 54 thin omitted)

### Community 1 - "history.py"
Cohesion: 0.05
Nodes (64): aligned_load_table(), all_runs(), base_folder(), clean_note(), compare_experiments(), config_diff(), delete_run(), describe_experiment() (+56 more)

### Community 2 - "CourseId"
Cohesion: 0.10
Nodes (10): Schedule, TimeSlot, Weekday, FRIDAY, MONDAY, SATURDAY, SUNDAY, THURSDAY (+2 more)

### Community 3 - "ExperimentConfig"
Cohesion: 0.12
Nodes (11): ExperimentConfig, SensitivityCli, Outcome, SensitivityRunner, Breakpoint, BrowseBreakpoint, Replicas, Row (+3 more)

### Community 4 - ".calibrate"
Cohesion: 0.09
Nodes (10): CalibrationCli, CalibrationMarkdown, Calibrator, Outcome, Sensitivity, Fit, Objective, ParameterSpace (+2 more)

### Community 5 - "CatalogEvent"
Cohesion: 0.08
Nodes (12): JetStreamCatalogLog, JetStreamIntegrationTest, Instance, Recorder, Change, CatalogChange, SeatsChanged, SectionRemoved (+4 more)

### Community 6 - "Ingesta gRPC del catálogo"
Cohesion: 0.08
Nodes (15): CatalogGrpcService, CatalogEventsGrpcService, InMemoryCatalogLog, AppException, CatalogUnavailable, ApplyLogEntry, CatalogLogEntry, IngestCatalog (+7 more)

### Community 7 - "Cliente web /app"
Cohesion: 0.09
Nodes (57): base64UrlToText(), buildAlternativesRequest(), buildCombinationsRequest(), callEngine(), cellKey(), cellsToAvoid(), conflictsText(), courseColors() (+49 more)

### Community 9 - "SeatStream"
Cohesion: 0.11
Nodes (4): StreamObserver<>, StreamObserver<>, SeatStream, StreamObserver<>

### Community 10 - "CatalogReplica.java"
Cohesion: 0.14
Nodes (8): SequenceGap, Admission, DUPLICATE, NEXT, ApplyOutcome, APPLIED, DUPLICATE, SequenceGapException

### Community 11 - "Lab: corrida en vivo"
Cohesion: 0.05
Nodes (51): live_panel(), show_live(), bench/run-pico.sh (usado por el laboratorio), active_run(), build_env(), busy_ports(), cleanup_containers(), cpu_warning() (+43 more)

### Community 12 - "Calibration"
Cohesion: 0.13
Nodes (5): Calibration, Category, CalibrationReport, Comparison, Seeds

### Community 16 - "Scripts k6"
Cohesion: 0.05
Nodes (34): options, ALT_SHARE, alts, combos, DOWN, drain, drainedAt, E1_SAMPLE (+26 more)

### Community 17 - "Documentos de calidad y ADR"
Cohesion: 0.09
Nodes (25): ADR 0008 grupos llenos en el pico de matricula (E1), ADR 0009 tiempo maximo de la busqueda (E2), ADR 0010 deteccion de cambios en el SDK (E3), ADR 0011 repartir la demanda entre grupos (E4), Escenarios de calidad E1 a E5, Backtracking, CSP problema de satisfaccion de restricciones, Forward checking (+17 more)

### Community 18 - "CourseId"
Cohesion: 0.06
Nodes (19): HealthControllerTest, Snapshot, Selected, Snapshot, SuggestAlternativesPropertiesTest, Eval, Scenario, Catalog (+11 more)

### Community 19 - "Experimento y flujos A/B"
Cohesion: 0.07
Nodes (31): docs/simulador.md, Calibración del flujo A con la consulta a estudiantes, base.json, calibrated.json, Flujo A (reactivo), Flujo B (asistido, sin datos empíricos), Piso de ruido (n=135), Parámetros no identificables (+23 more)

### Community 20 - "SuggestAlternatives.java"
Cohesion: 0.08
Nodes (16): Alternatives, Alternative, Change, Reason, CLASH, NO_SEATS, NOT_SELECTED, REARRANGED (+8 more)

### Community 21 - "ForwardCheckingSolver"
Cohesion: 0.24
Nodes (3): GenerateCombinationsTest, MicrometerEngineMetricsTest, ForwardCheckingSolver

### Community 22 - "Compose de observación"
Cohesion: 0.05
Nodes (36): command, container_name, cpuset, image, volumes, GF_ANALYTICS_CHECK_FOR_PLUGIN_UPDATES, GF_ANALYTICS_CHECK_FOR_UPDATES, GF_ANALYTICS_FEEDBACK_LINKS_ENABLED (+28 more)

### Community 23 - "Resúmenes de bench (Python)"
Cohesion: 0.06
Nodes (20): prom(), cpu_in_window(), mem_max(), fmt(), load_run(), cum(), jit_between(), main() (+12 more)

### Community 24 - "Compose del laboratorio"
Cohesion: 0.05
Nodes (36): GID, UID, args, context, LAB_REPO_DIR, STREAMLIT_BROWSER_GATHER_USAGE_STATS, STREAMLIT_SERVER_ADDRESS, STREAMLIT_SERVER_FILE_WATCHER_TYPE (+28 more)

### Community 25 - "Generador de escenarios"
Cohesion: 0.10
Nodes (25): hhmm(), itm(), avoid_for(), worst(), parse_capacities(), parse_pairs(), semester_plan(), uniform() (+17 more)

### Community 26 - "io.micrometer.core.instrument.MeterRegistry"
Cohesion: 0.18
Nodes (3): BodySizeLimitFilter, JwtAuthFilter, RequestIdFilter

### Community 27 - "Pruebas de filtros y arquitectura"
Cohesion: 0.11
Nodes (4): AppSecurityHeadersFilterTest, TimeSlotTest, ArchitectureTest, HttpMetricsFilterTest

### Community 28 - "CI de GitHub Actions"
Cohesion: 0.06
Nodes (33): name, runs-on, steps, concurrency, cancel-in-progress, group, name, runs-on (+25 more)

### Community 29 - "Exportador de casos HTTP"
Cohesion: 0.08
Nodes (9): JwtVerifier, Settings, WarmupTokens, ExportRequestCasesTest, Cases, Catalog, Profile, Req (+1 more)

### Community 30 - "CombinationsController"
Cohesion: 0.12
Nodes (10): CombinationsController, CombinationsResponse, ScheduleDto, SectionDto, SlotDto, StudentContextDto, CombinationsControllerTest, RequestValidationTest (+2 more)

### Community 31 - "Configuración web del servidor"
Cohesion: 0.10
Nodes (4): AppWebConfig, RequestLimits, EngineConfig, HttpOnlyConfig

### Community 32 - "Razones de rechazo JWT"
Cohesion: 0.08
Nodes (14): InvalidTokenException, Reason, AUDIENCE, BAD_SIGNATURE, EXPIRED, ISSUER, LIFETIME, MALFORMED (+6 more)

### Community 33 - "Solver y propiedades"
Cohesion: 0.22
Nodes (3): Problem, ForwardCheckingSolverPropertiesTest, SolverPropertiesTest

### Community 34 - ".prepare"
Cohesion: 0.09
Nodes (9): Condition, ASSISTED, REACTIVE, Result, ExperimentCli, ResultRow, ResultsCsv, StudentResult (+1 more)

### Community 35 - "Lab: escenarios"
Cohesion: 0.13
Nodes (17): default_semester_counts(), generate(), list_scenarios(), load(), new_id(), ScenarioConfig, ScenarioInfo, slug() (+9 more)

### Community 37 - ".execute"
Cohesion: 0.14
Nodes (3): UseCasesTest, CatalogReplicaHolder, CreditCheck

### Community 40 - "Gráficas de bench"
Cohesion: 0.09
Nodes (19): cpu_chart(), end_label(), es_num(), hbars(), latency_chart(), legend(), line_series(), main() (+11 more)

### Community 42 - "StreamObserver<>"
Cohesion: 0.18
Nodes (3): StreamObserver<>, SnapshotBuffer, ConvertTest

### Community 43 - "Compose de bench"
Cohesion: 0.08
Nodes (23): context, LOGGING_LEVEL_ROOT, LOGGING_LEVEL_SCHED_SERVER, SCHED_AUTH, SCHED_GRPC_TLS, SCHED_MAX_COMBINATIONS, SCHED_NATS_URL, SCHED_ROLE (+15 more)

### Community 44 - "experiments.py"
Cohesion: 0.05
Nodes (76): fmt_eta(), form(), glossary(), live_panel(), render(), run_label(), runs_list(), semester_variant_section() (+68 more)

### Community 45 - "Forward Checking Solver"
Cohesion: 0.16
Nodes (3): Budget, Entry, Search

### Community 46 - "CatalogReplica"
Cohesion: 0.07
Nodes (10): HttpExceptionHandler, CatalogReplica, Reader, GenerateCombinations, Snapshot, SuggestAlternatives, Scored, SearchResult (+2 more)

### Community 48 - "Readiness"
Cohesion: 0.11
Nodes (5): HealthController, CatalogFollower, SyncLost, Readiness, ReadinessTest

### Community 49 - "IngestGrpcMutualTlsTest"
Cohesion: 0.12
Nodes (3): GrpcCredentials, IngestGrpcServer, IngestGrpcMutualTlsTest

### Community 50 - "run pico"
Cohesion: 0.11
Nodes (16): check_port(), data_file(), ENGINE1_CPUS, ENGINE2_CPUS, ENGINE3_CPUS, GRAFANA_PORT, LB_CPUS, NATS_CPUS (+8 more)

### Community 51 - "Engine Metrics"
Cohesion: 0.14
Nodes (9): IngestOutcome, APPLIED, DUPLICATE, FAILED, GAP, Operation, ALTERNATIVES, COMBINATIONS (+1 more)

### Community 52 - "org.springframework.http.ResponseEntity"
Cohesion: 0.14
Nodes (5): CreditLimitErrorDto, InvalidRequestDto, HttpErrors, CreditLimitExceeded, InvalidSelection

### Community 53 - "time"
Cohesion: 0.24
Nodes (8): b64(), main(), token(), check(), finish(), java_experiments(), main(), wait()

### Community 55 - "Search"
Cohesion: 0.42
Nodes (3): Search, Point, Result

### Community 56 - ".execute"
Cohesion: 0.28
Nodes (4): SuggestAlternativesTest, Choice, Clash, Conflicts

### Community 57 - "Body Size Limit Filter"
Cohesion: 0.13
Nodes (3): Counting, Limited, BodyTooLargeException

### Community 58 - "Warmup"
Cohesion: 0.17
Nodes (4): Warmup, Report, WarmupSettings, WarmupSettingsTest

### Community 59 - "AssistedStudent"
Cohesion: 0.07
Nodes (14): AssistedStudent, EventQueue, Event, Dist, Platform, Outcome, ACCEPTED, CLASH (+6 more)

### Community 60 - ".alternatives"
Cohesion: 0.24
Nodes (9): AlternativesController, AlternativeDto, AlternativesRequestDto, AlternativesResponse, ChangeDto, ChoiceDto, ClashDto, ConflictsDto (+1 more)

### Community 61 - "java.security.KeyPair"
Cohesion: 0.23
Nodes (3): TestPki, Identity, Pem

### Community 62 - "InvalidRequestException"
Cohesion: 0.20
Nodes (4): InvalidRequestException, RequestIdentity, RequestValidation, VerifiedStudent

### Community 63 - "Analysis"
Cohesion: 0.05
Nodes (25): Analysis, ClashCheck, MainHypothesis, Normality, PairedComparison, Params, Result, SubgroupRow (+17 more)

### Community 64 - "docker compose"
Cohesion: 0.11
Nodes (17): name, command, depends_on, image, ports, profiles, restart, volumes (+9 more)

### Community 65 - "prometheus"
Cohesion: 0.11
Nodes (17): names, port, refresh_interval, type, global, evaluation_interval, scrape_interval, replacement (+9 more)

### Community 66 - "prometheus bench"
Cohesion: 0.11
Nodes (17): names, port, refresh_interval, type, global, evaluation_interval, scrape_interval, replacement (+9 more)

### Community 67 - "ProfileGeneratorTest"
Cohesion: 0.23
Nodes (3): PopulationParams, ShiftWeights, ProfileGeneratorTest

### Community 69 - "docker compose (2)"
Cohesion: 0.17
Nodes (17): environment, SCHED_AUTH, SCHED_GRPC_TLS, SCHED_GRPC_TLS_CERT, SCHED_GRPC_TLS_CLIENT_CA, SCHED_GRPC_TLS_KEY, SCHED_JWT_AUDIENCE, SCHED_JWT_ISSUER (+9 more)

### Community 76 - "POST /combinations"
Cohesion: 0.18
Nodes (10): SCHED_SEARCH_TIMEOUT_MS (150 ms por defecto), SearchResult y bandera complete, Problem.timeLimit y solvers (ForwardCheckingSolver, BacktrackingSolver), Autenticacion con token JWT EdDSA, avoid como restriccion suave y penalizacion, Campo complete de la respuesta, Limites de la solicitud (SCHED_MAX_*), POST /alternatives (+2 more)

### Community 79 - "Shapiro Wilk"
Cohesion: 0.25
Nodes (3): ShapiroWilk, Result, ShapiroWilkTest

### Community 80 - "JwtVerifyBenchmark"
Cohesion: 0.17
Nodes (3): Claims, JwtVerifyBenchmark, SolverComparisonBenchmark

### Community 81 - "docker compose.pico"
Cohesion: 0.40
Nodes (15): environment, environment, environment, JAVA_TOOL_OPTIONS, LOGGING_LEVEL_ROOT, LOGGING_LEVEL_SCHED_SERVER, SCHED_AUTH, SCHED_GRPC_TLS (+7 more)

### Community 84 - "profile-breakdown.py"
Cohesion: 0.35
Nodes (8): alloc(), classify(), classify_frame(), cpu(), frame_name(), own_methods(), read(), thread_category()

### Community 85 - "Seat Storm"
Cohesion: 0.21
Nodes (5): SeatStorm, Result, Sender, SeatStormTest, Sent

### Community 87 - ".runCondition"
Cohesion: 0.10
Nodes (8): Progress, ArrivalParams, BehaviorParams, EngineParams, OfferParams, PlatformParams, TimeParams, ExperimentTest

### Community 90 - "benchmarks README"
Cohesion: 0.11
Nodes (16): benchmarks (microbenchmarks JMH), BacktrackingBenchmark, CatalogLookupBenchmark, ExportSolverCases (herramienta de comparación con Rust), JMH, JwtVerifyBenchmark, SolverComparisonBenchmark, JwtAuthFilter (adapters/gateway-http) (+8 more)

### Community 91 - "docker compose (3)"
Cohesion: 0.14
Nodes (14): labels, traefik.enable, traefik.http.middlewares.engine-bodylimit.buffering.maxrequestbodybytes, traefik.http.middlewares.engine-bodylimit.buffering.memrequestbodybytes, traefik.http.middlewares.engine-inflight.inflightreq.amount, traefik.http.middlewares.engine-inflight.inflightreq.sourcecriterion.ipstrategy.depth, traefik.http.middlewares.engine-ratelimit.ratelimit.average, traefik.http.middlewares.engine-ratelimit.ratelimit.burst (+6 more)

### Community 92 - "PortException"
Cohesion: 0.27
Nodes (5): PortFailure, PortException, Kind, INVALID_DATA, UNAVAILABLE

### Community 93 - "java.util.SplittableRandom"
Cohesion: 0.10
Nodes (10): Curriculum, Experiment, Setup, OfferGenerator, Profile, ProfileGenerator, Shift, MANANA (+2 more)

### Community 98 - "docker compose (4)"
Cohesion: 0.15
Nodes (13): GF_ANALYTICS_CHECK_FOR_PLUGIN_UPDATES, GF_ANALYTICS_CHECK_FOR_UPDATES, GF_ANALYTICS_FEEDBACK_LINKS_ENABLED, GF_ANALYTICS_REPORTING_ENABLED, GF_AUTH_ANONYMOUS_ENABLED, GF_AUTH_DISABLE_LOGIN_FORM, GF_DASHBOARDS_DEFAULT_HOME_DASHBOARD_PATH, GF_NEWS_NEWS_FEED_ENABLED (+5 more)

### Community 99 - "ADR 0002: la institución empuja todos los datos"
Cohesion: 0.09
Nodes (15): Compilación JIT (C1/C2) y desborde en arranque en frío, SCHED_WARMUP_HTTP (calentar Tomcat, apagado por defecto), ADR 0002: la institución empuja todos los datos, Adaptadores grpc-catalog y grpc-events (LoadCatalog, SyncChanges), Contrato proto/ (institution/v1), ADR 0003: réplica en memoria del catálogo, Eventos SeatsChanged, SectionUpserted, SectionRemoved, Respuestas con stale = true (+7 more)

### Community 100 - "conceptos base"
Cohesion: 0.15
Nodes (11): Actuator (puerto de administracion 8081), cAdvisor, GitHub Actions (CI), Grafana (tablero Motor de horarios), Hilos virtuales, Maven, mvnw y modulos, Medicion de rendimiento (JMH, k6, async-profiler), Prometheus, Micrometer y metricas (p99) (+3 more)

### Community 101 - "pom"
Cohesion: 0.47
Nodes (13): sched:sched-adapter-gateway-http, sched:sched-adapter-grpc-catalog, sched:sched-adapter-grpc-events, sched:sched-adapter-in-memory, sched:sched-adapter-nats-bus, sched:sched-application, sched:sched-benchmarks, sched:sched-domain (+5 more)

### Community 103 - "JWT y Bearer"
Cohesion: 0.29
Nodes (7): BouncyCastle, Firma EdDSA Ed25519 y llaves, gRPC y Protocol Buffers, JWT y Bearer, kid (rotacion de llaves), TLS, mTLS, certificados y CA, Seguridad: mTLS y token del estudiante

### Community 104 - "docker compose.pico (2)"
Cohesion: 0.17
Nodes (11): name, command, cpuset, image, services, nats, x-engine, depends_on (+3 more)

### Community 105 - "demo.py"
Cohesion: 0.04
Nodes (65): active_run(), blocking_for_demo(), blocking_for_tests(), busy_ports(), cached_containers(), catalog_info(), classify(), compose_cmd() (+57 more)

### Community 106 - "prometheus (2)"
Cohesion: 0.17
Nodes (11): apiVersion, datasources, access, editable, isDefault, jsonData, name, type (+3 more)

### Community 107 - "rules"
Cohesion: 0.17
Nodes (11): summary, groups, name, rules, severity, alert, annotations, expr (+3 more)

### Community 108 - "ADR 0009 Tiempo maximo de la busqueda"
Cohesion: 0.11
Nodes (34): ADR 0006: mejores combinaciones con ramificación y poda, Alternativas cuando no hay solución, Criterios ordenados por el estudiante (orden lexicográfico), Filtros estrictos del estudiante, ADR 0008 Grupos llenos en el pico de matricula, ADR 0009 Tiempo maximo de la busqueda, ADR 0010 Deteccion de cambios en el SDK, ADR 0011 Repartir la demanda entre grupos (+26 more)

### Community 109 - "Laboratorio de pruebas"
Cohesion: 0.09
Nodes (22): Análisis estadístico (analyze), Calibración del flujo A con la consulta, Condición A: reactiva (línea base), Condición B: asistida por el motor, Experimento pareado reactivo (A) vs asistido (B), Heterogeneidad entre estudiantes, Oferta sintética estilo ITM, Plataforma simulada (+14 more)

### Community 112 - "services"
Cohesion: 0.29
Nodes (6): ports, ports, name, services, ingest, lb

### Community 113 - "bench README (load test)"
Cohesion: 0.06
Nodes (44): EngineMetrics port, bench README (load test), async-profiler, Controlled conditions (fixed seed, pinned cores, 3 reps), Quality scenarios E1 and E2, generate_scenario.py (--profile itm), ITM data profile (24 programs x 9 semesters, 29,755 students), k6 load generator (+36 more)

### Community 115 - "0001 arquitectura hexagonal"
Cohesion: 0.18
Nodes (10): Módulos adapters/* (HTTP, gRPC, NATS, in-memory), Módulo application (casos de uso y puertos), Módulo domain (sched-domain), Módulo server (Spring Boot), Módulo solver (sched-solver), CatalogReplica, CatalogFollower y ApplyLogEntry, Puerto CatalogLog (JetStream y en memoria) (+2 more)

### Community 116 - "Role"
Cohesion: 0.14
Nodes (8): AuthMode, JWT, NONE, Role, ALL, INGEST, QUERY, AuthModeTest

### Community 117 - "run-demo.sh"
Cohesion: 0.70
Nodes (4): fail(), port_busy(), say(), run-demo.sh script

### Community 120 - "profile server"
Cohesion: 0.33
Nodes (8): convert(), cpu_ticks(), LC_ALL, requests(), profile-server.sh script, sleep_until_ms(), wait_until(), window()

### Community 121 - "docker compose (5)"
Cohesion: 0.20
Nodes (10): context, target, build, depends_on, image, ports, restart, volumes (+2 more)

### Community 122 - "docker compose (6)"
Cohesion: 0.20
Nodes (10): SCHED_INGEST_TLS_CA, SCHED_INGEST_TLS_CERT, SCHED_INGEST_TLS_KEY, SCHED_INGEST_URL, simulator, depends_on, environment, image (+2 more)

### Community 123 - "dashboards"
Cohesion: 0.20
Nodes (9): apiVersion, path, providers, allowUiUpdates, disableDeletion, name, options, type (+1 more)

### Community 124 - "deploy README"
Cohesion: 0.25
Nodes (7): deploy (despliegue local con Docker Compose), docker-compose.yml del despliegue, NATS / JetStream, Perfil observability (Prometheus, Grafana, cAdvisor), setup-dev.sh (secretos y certificados), Traefik (balanceador), Traefik como balanceador (descartado nginx)

### Community 125 - "Instrucciones para Claude en este repositorio"
Cohesion: 0.67
Nodes (3): El repositorio, Grafo del proyecto (graphify), Instrucciones para Claude en este repositorio

### Community 129 - "gateway-http adapter (HTTP student API)"
Cohesion: 0.06
Nodes (41): CombinationsController and AlternativesController, ExportJwtVectorsTest (Rust comparison tool), RequestIdFilter, BodySizeLimitFilter, AppSecurityHeadersFilter, gateway-http adapter (HTTP student API), HealthController (/health, /ready), JwtAuthFilter / JwtVerifier / PublicKeys, Demo web client page (Asistente de horarios), Avoid-slots grid (franjas a evitar) (+33 more)

### Community 132 - "run"
Cohesion: 0.33
Nodes (8): ENGINE_CPUS, MAX_COMBINATIONS, NATS_CPUS, record_environment(), run_k6(), sample(), run.sh script, wait_http()

### Community 133 - "Conceptos base"
Cohesion: 0.13
Nodes (42): gateway-http README, adapters README, application README, CONTRIBUTING guide, ADR process (Propuesto -> Aceptado, dated notes), Conventional Commits convention, gRPC proto compatibility rules (v1 vs v2), JaCoCo coverage thresholds for domain, solver, application (+34 more)

### Community 134 - "Main (comandos del simulador)"
Cohesion: 0.12
Nodes (19): Camino A: simulación en memoria, Camino B: sistema completo con Docker, Camino C: desarrollo local, Cliente web de demostración (/app/), Observabilidad: Prometheus, Grafana y cAdvisor, Seguridad: JWT EdDSA y mTLS, Agente SDK, Ciclo de sincronización del SDK (+11 more)

### Community 135 - "server README"
Cohesion: 0.25
Nodes (8): Variables de configuración SCHED_*, Guía para Kubernetes (probes, HPA), Módulo server, EngineConfig, ExportRequestCasesTest (comparación histórica con Rust), IngestGrpcServer / GrpcCredentials, MicrometerEngineMetrics, Warmup (WarmupCases, WarmupSettings, WarmupTokens)

### Community 136 - "test app"
Cohesion: 0.15
Nodes (6): fake_finished_run(), sandbox(), test_experiment_tab_marks_variant_runs(), test_experiment_tab_shows_results_of_a_finished_run(), test_history_tab_delete_needs_the_confirmation_checkbox(), test_history_tab_lists_runs_and_compares_experiments()

### Community 140 - "docker compose.pico (3)"
Cohesion: 0.57
Nodes (8): labels, labels, labels, traefik.enable, traefik.http.routers.engine.entrypoints, traefik.http.routers.engine.rule, traefik.http.services.engine.loadbalancer.server.port, labels

### Community 141 - "overflow run"
Cohesion: 0.39
Nodes (6): LC_ALL, poll_start(), overflow-run.sh script, sleep_until_ms(), snap(), wait_until()

### Community 143 - "docker compose (7)"
Cohesion: 0.25
Nodes (8): replicas, depends_on, deploy, image, pull_policy, restart, volumes, engine

### Community 144 - "docker compose (8)"
Cohesion: 0.25
Nodes (8): depends_on, entrypoint, image, ports, profiles, restart, volumes, grafana

### Community 149 - "docker compose.pico (4)"
Cohesion: 0.29
Nodes (7): cpuset, depends_on, image, mem_limit, profiles, pull_policy, engine2

### Community 150 - "docker compose.pico (5)"
Cohesion: 0.29
Nodes (7): cpuset, depends_on, image, mem_limit, profiles, pull_policy, engine3

### Community 151 - "docker compose.pico (6)"
Cohesion: 0.29
Nodes (7): cpuset, depends_on, image, mem_limit, ports, pull_policy, ingest

### Community 152 - "docker compose.pico (7)"
Cohesion: 0.29
Nodes (7): command, cpuset, image, ports, pull_policy, volumes, lb

### Community 153 - "docker compose (9)"
Cohesion: 0.29
Nodes (7): NATS_ENGINE_PASSWORD, command, environment, image, restart, volumes, nats

### Community 156 - "docker compose.pico (8)"
Cohesion: 0.33
Nodes (6): cpuset, depends_on, image, mem_limit, pull_policy, engine1

### Community 158 - "generate"
Cohesion: 0.53
Nodes (4): issue(), new_key(), generate.sh script, setup-dev.sh script

### Community 159 - "docker compose (10)"
Cohesion: 0.33
Nodes (6): command, image, profiles, restart, volumes, cadvisor

### Community 160 - "docker compose (11)"
Cohesion: 0.33
Nodes (6): command, image, ports, restart, volumes, lb

### Community 162 - "conceptos base (2)"
Cohesion: 0.33
Nodes (5): Docker y Docker Compose, Healthcheck y sondas (/health, /ready), Kubernetes (solo guia), Recolector de basura Serial, Traefik (balanceador con limites)

### Community 163 - "sched.proto.institution.v1.LoadCatalogResponse"
Cohesion: 0.14
Nodes (4): StreamObserver<>, StreamObserver<>, StreamObserver<>, StreamObserver<>

### Community 168 - "cpu"
Cohesion: 1.00
Nodes (3): CPU usage vs load chart (Uso de CPU segun la carga), Java CPU series: ~50% at 1000 rps rising to 120% at 8000 rps, Container CPU limit of 2 cores (200%)

## Knowledge Gaps
- **177 isolated node(s):** `DUPLICATE`, `NEXT`, `DOCKER_GID`, `HOST_GID`, `HOST_UID` (+172 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 949 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **54 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `Módulo domain` connect `Conceptos base` to `CourseId`, `ADR 0002: la institución empuja todos los datos`, `Main (comandos del simulador)`?**
  _High betweenness centrality (0.121) - this node is a cross-community bridge._
- **Are the 11 inferred relationships involving `CourseId` (e.g. with `.courseIdsListsCoursesWithSectionsSortedById()` and `.courseWithoutKnownCreditsCountsZeroAndRepeatedCountOnce()`) actually correct?**
  _`CourseId` has 11 INFERRED edges - model-reasoned connections that need verification._
- **What connects `DUPLICATE`, `NEXT`, `DOCKER_GID` to the rest of the system?**
  _177 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `history.py` be split into smaller, more focused modules?**
  _Cohesion score 0.050793650793650794 - nodes in this community are weakly interconnected._
- **Why does `CourseId` connect `CourseId` to `CourseId`, `CatalogEvent`, `Ingesta gRPC del catálogo`, `.penaltyOf`, `Backtracking Solver Test`, `EngineEndToEndTest.java`, `SuggestAlternatives.java`, `ForwardCheckingSolver`, `CombinationsController`, `Solver y propiedades`, `.execute`, `Calentamiento JVM`, `CatalogReplica`, `Readiness`, `IngestGrpcMutualTlsTest`, `JwtVerifyBenchmark.java`, `.execute`, `AssistedStudent`, `.alternatives`, `.loadCatalog`, `Forward Checking Solver Test`, `Slot Bitmaps Test`, `IngestUseCasesTest`, `Warmup End To End Test`, `.runCondition`, `java.util.SplittableRandom`, `Export Solver Cases`, `Time Limit Test`?**
  _High betweenness centrality (0.053) - this node is a cross-community bridge._
- **Are the 11 inferred relationships involving `SectionId` (e.g. with `.appliesEventsInOrder()` and `.courseIdsListsCoursesWithSectionsSortedById()`) actually correct?**
  _`SectionId` has 11 INFERRED edges - model-reasoned connections that need verification._
- **Should `CourseId` be split into smaller, more focused modules?**
  _Cohesion score 0.09802012333657903 - nodes in this community are weakly interconnected._