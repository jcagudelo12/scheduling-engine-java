# Graph Report - scheduling-engine-java  (2026-12-02)

## Corpus Check
- 329 files · ~231,269 words
- Verdict: corpus is large enough that graph structure adds value.
- Unclassified: 18 file(s) not represented in the graph (top: (none) 5, .properties 5, .proto 4)

## Summary
- 3586 nodes · 10770 edges · 184 communities (128 shown, 56 thin omitted)
- Extraction: 92% EXTRACTED · 8% INFERRED · 0% AMBIGUOUS · INFERRED: 820 edges (avg confidence: 0.85)
- Token cost: 815,147 input · 0 output

## Graph Freshness
- Built from commit: `21bb436f`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- .execute
- CatalogEvent
- CourseId
- ExperimentConfig
- Outcome
- JetStreamCatalogLog.java
- Ingesta gRPC del catálogo
- Cliente web /app
- SeatStream
- LogConfidentialityTest.java
- Lab: corrida en vivo
- Calibration
- list
- Carga y Readiness
- Verificador JWT
- Scripts k6
- Documentos de calidad y ADR
- Section
- Experimento y flujos A/B
- StudentContext
- MicrometerEngineMetricsTest
- Compose de observación
- Resúmenes de bench (Python)
- Compose del laboratorio
- Generador de escenarios
- io.micrometer.core.instrument.MeterRegistry
- Pruebas de filtros y arquitectura
- CI de GitHub Actions
- Exportador de casos HTTP
- Errores HTTP de la app
- Configuración web del servidor
- Razones de rechazo JWT
- Solver y propiedades
- Reporte de calibración
- Lab: escenarios
- Exportador vectores JWT
- .execute
- Prueba de extremo a extremo
- Herramienta de llaves dev
- Gráficas de bench
- Calentamiento JVM
- Controlador de alternativas
- Compose de bench
- Lab: lanzar corridas
- Forward Checking Solver
- Health Controller
- Tests
- Readiness Test
- Grpc Credentials
- run pico
- Engine Metrics
- results lib
- results
- Analysis
- Search
- Jwt Verifier
- Body Size Limit Filter
- Warmup
- AssistedStudent
- Request Validation
- Descriptive
- java.util.SplittableRandom
- MainHypothesis
- docker compose
- prometheus
- prometheus bench
- Request Validation Test
- Architecture Test
- docker compose (2)
- arquitectura
- Role
- Forward Checking Solver Test
- Slot Bitmaps Test
- Jwt Auth Filter Test
- Http Layer Test
- api http
- Http Metrics Filter
- Analysis Test
- Shapiro Wilk
- Schedule
- docker compose.pico
- Log Confidentiality Test
- Warmup End To End Test
- Test Pki
- Seat Storm
- Distance Test
- .defaults
- gateway http README
- Public Paths
- benchmarks README
- docker compose (3)
- Analysis Report
- java.util.random.RandomGenerator
- Combinations Controller
- Catalog Follower
- sched.proto.institution.v1.SyncStatus
- Export Solver Cases
- docker compose (4)
- 0002 roles de la institucion
- conceptos base
- pom
- ExperimentTest
- Combinations Controller Test
- docker compose.pico (2)
- profile breakdown
- prometheus (2)
- rules
- 0006 mejores combinaciones con ramificac
- start
- Time Limit Test
- Public Keys Test
- adapters README
- bench README
- bench README (2)
- 0001 arquitectura hexagonal
- 04 escenarios
- experiments README
- README
- Alternatives
- profile server
- docker compose (5)
- docker compose (6)
- dashboards
- deploy README
- proto README
- simulador
- IngestUseCasesTest
- profile server (2)
- application README
- NatsConnector.java
- run
- CONTRIBUTING guide
- inicio rapido
- server README
- test app
- ForwardCheckingSolverPropertiesTest
- .penaltyOf
- Backtracking Solver Test
- docker compose.pico (3)
- overflow run
- profile server (3)
- docker compose (7)
- docker compose (8)
- domain README
- Power
- PortException
- profile tokens
- docker compose.pico (4)
- docker compose.pico (5)
- docker compose.pico (6)
- docker compose.pico (7)
- docker compose (9)
- 01 ficha de contexto
- JwtAuthFilter
- docker compose.pico (8)
- warmup
- generate
- docker compose (10)
- docker compose (11)
- 0009 tiempo maximo de la busqueda
- conceptos base (2)
- .loadCatalog
- GenerateCombinationsTest
- Ingest Grpc Mutual Tls Test (2)
- GrpcCredentials
- package
- cpu
- latency p99
- micro
- conceptos base (3)
- bench README (3)
- conceptos base (4)
- conceptos base (5)
- pom (2)
- SchedServer

## God Nodes (most connected - your core abstractions)
1. `CourseId` - 175 edges
2. `SectionId` - 151 edges
3. `Section` - 139 edges
4. `SectionSeats` - 90 edges
5. `CatalogReplica` - 85 edges
6. `ExperimentConfig` - 78 edges
7. `EnrollmentRules` - 68 edges
8. `Weekday` - 64 edges
9. `Course` - 59 edges
10. `TimeSlot` - 57 edges

## Surprising Connections (you probably didn't know these)
- `Traefik (balanceador)` --semantically_similar_to--> `Traefik como balanceador (descartado nginx)`  [INFERRED] [semantically similar]
  deploy/README.md → docs/adr/0005-varias-instancias-con-historial-compartido.md
- `Diferencias.entre (foto anterior vs actual a eventos)` --semantically_similar_to--> `CatalogEvent / CatalogChange`  [INFERRED] [semantically similar]
  docs/sdk.md → domain/README.md
- `In-memory catalog replica with seq numbering` --semantically_similar_to--> `CatalogReplica`  [INFERRED] [semantically similar]
  README.md → application/README.md
- `Inward dependency rule (adapters -> application -> solver -> domain)` --conceptually_related_to--> `Adapters (inbound/outbound, no business rules)`  [INFERRED]
  CONTRIBUTING.md → adapters/README.md
- `Scheduling Engine README` --references--> `adapters README`  [EXTRACTED]
  README.md → adapters/README.md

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

## Communities (184 total, 56 thin omitted)

### Community 0 - ".execute"
Cohesion: 0.13
Nodes (6): UseCasesTest, CatalogReplicaHolder, CreditCheck, Admission, DUPLICATE, NEXT

### Community 1 - "CatalogEvent"
Cohesion: 0.05
Nodes (15): JetStreamIntegrationTest, Instance, Recorder, SequenceGap, Reader, IngestReliabilityTest, FakeLog, Catalog (+7 more)

### Community 2 - "CourseId"
Cohesion: 0.10
Nodes (16): HealthControllerTest, AppException, CatalogUnavailable, CatalogLogEntry, Snapshot, ApplyOutcome, APPLIED, DUPLICATE (+8 more)

### Community 3 - "ExperimentConfig"
Cohesion: 0.10
Nodes (13): ExperimentConfig, EngineParams, SensitivityCli, Outcome, SensitivityMarkdown, SensitivityRunner, Breakpoint, BrowseBreakpoint (+5 more)

### Community 4 - "Outcome"
Cohesion: 0.12
Nodes (6): CalibrationCli, CalibrationMarkdown, Outcome, Sensitivity, DemoCatalog, CalibratorTest

### Community 6 - "Ingesta gRPC del catálogo"
Cohesion: 0.08
Nodes (17): HttpExceptionHandler, CatalogGrpcService, InMemoryCatalogLog, CatalogFollower, ApplyLogEntry, CatalogReplica, GenerateCombinations, Snapshot (+9 more)

### Community 7 - "Cliente web /app"
Cohesion: 0.09
Nodes (57): base64UrlToText(), buildAlternativesRequest(), buildCombinationsRequest(), callEngine(), cellKey(), cellsToAvoid(), conflictsText(), courseColors() (+49 more)

### Community 9 - "SeatStream"
Cohesion: 0.10
Nodes (5): FakeInstitution, StreamObserver<>, StreamObserver<>, SeatStream, StreamObserver<>

### Community 10 - "LogConfidentialityTest.java"
Cohesion: 0.12
Nodes (4): Change, Scored, SearchResult, Solver

### Community 11 - "Lab: corrida en vivo"
Cohesion: 0.07
Nodes (32): live_panel(), show_live(), bench/run-pico.sh (usado por el laboratorio), busy_ports(), cleanup_containers(), cpu_warning(), current_step(), _docker() (+24 more)

### Community 12 - "Calibration"
Cohesion: 0.17
Nodes (7): Calibrator, Fit, Objective, Calibration, Category, CalibrationReport, Comparison

### Community 14 - "Carga y Readiness"
Cohesion: 0.06
Nodes (4): StreamObserver<>, Convert, ConversionException, ConvertTest

### Community 16 - "Scripts k6"
Cohesion: 0.05
Nodes (34): options, ALT_SHARE, alts, combos, DOWN, drain, drainedAt, E1_SAMPLE (+26 more)

### Community 17 - "Documentos de calidad y ADR"
Cohesion: 0.06
Nodes (41): Atributos de calidad (README calidad), ADR 0008 grupos llenos en el pico de matricula (E1), ADR 0009 tiempo maximo de la busqueda (E2), ADR 0010 deteccion de cambios en el SDK (E3), ADR 0011 repartir la demanda entre grupos (E4), Escenarios de calidad E1 a E5, Priorizacion de 8 atributos ISO/IEC 25010, Conceptos base (+33 more)

### Community 18 - "Section"
Cohesion: 0.08
Nodes (16): Selected, Snapshot, BacktrackingBenchmark, CatalogLookupBenchmark, SolverComparisonBenchmark, Section, Weekday, FRIDAY (+8 more)

### Community 19 - "Experimento y flujos A/B"
Cohesion: 0.06
Nodes (36): docs/simulador.md, Calibración del flujo A con la consulta a estudiantes, base.json, calibrated.json, Flujo A (reactivo), Flujo B (asistido, sin datos empíricos), Piso de ruido (n=135), Parámetros no identificables (+28 more)

### Community 20 - "StudentContext"
Cohesion: 0.09
Nodes (7): Combinations, SuggestAlternativesPropertiesTest, Eval, Scenario, Preferences, StudentContext, StudentId

### Community 22 - "Compose de observación"
Cohesion: 0.05
Nodes (36): command, container_name, cpuset, image, volumes, GF_ANALYTICS_CHECK_FOR_PLUGIN_UPDATES, GF_ANALYTICS_CHECK_FOR_UPDATES, GF_ANALYTICS_FEEDBACK_LINKS_ENABLED (+28 more)

### Community 23 - "Resúmenes de bench (Python)"
Cohesion: 0.07
Nodes (10): prom(), cpu_in_window(), mem_max(), fmt(), load_run(), cum(), jit_between(), main() (+2 more)

### Community 24 - "Compose del laboratorio"
Cohesion: 0.05
Nodes (36): GID, UID, args, context, LAB_REPO_DIR, STREAMLIT_BROWSER_GATHER_USAGE_STATS, STREAMLIT_SERVER_ADDRESS, STREAMLIT_SERVER_FILE_WATCHER_TYPE (+28 more)

### Community 25 - "Generador de escenarios"
Cohesion: 0.10
Nodes (25): hhmm(), itm(), avoid_for(), worst(), parse_capacities(), parse_pairs(), semester_plan(), uniform() (+17 more)

### Community 27 - "Pruebas de filtros y arquitectura"
Cohesion: 0.10
Nodes (6): AppSecurityHeadersFilterTest, TimeSlotTest, ArchitectureTest, HttpMetricsFilterTest, DemoCatalogTest, SimulationTest

### Community 28 - "CI de GitHub Actions"
Cohesion: 0.06
Nodes (33): name, runs-on, steps, concurrency, cancel-in-progress, group, name, runs-on (+25 more)

### Community 29 - "Exportador de casos HTTP"
Cohesion: 0.16
Nodes (5): ExportRequestCasesTest, Cases, Catalog, Profile, Req

### Community 30 - "Errores HTTP de la app"
Cohesion: 0.14
Nodes (5): CreditLimitErrorDto, InvalidRequestDto, HttpErrors, CreditLimitExceeded, InvalidSelection

### Community 31 - "Configuración web del servidor"
Cohesion: 0.10
Nodes (4): AppWebConfig, RequestLimits, EngineConfig, HttpOnlyConfig

### Community 32 - "Razones de rechazo JWT"
Cohesion: 0.09
Nodes (14): InvalidTokenException, Reason, AUDIENCE, BAD_SIGNATURE, EXPIRED, ISSUER, LIFETIME, MALFORMED (+6 more)

### Community 34 - "Reporte de calibración"
Cohesion: 0.11
Nodes (8): Condition, ASSISTED, REACTIVE, Result, ExperimentCli, ResultRow, ResultsCsv, StudentResult

### Community 35 - "Lab: escenarios"
Cohesion: 0.13
Nodes (17): default_semester_counts(), generate(), list_scenarios(), load(), new_id(), ScenarioConfig, ScenarioInfo, slug() (+9 more)

### Community 39 - "Herramienta de llaves dev"
Cohesion: 0.14
Nodes (4): DevAuth, Main, Cli, DevAuthTest

### Community 40 - "Gráficas de bench"
Cohesion: 0.19
Nodes (16): cpu_chart(), end_label(), es_num(), hbars(), latency_chart(), legend(), line_series(), main() (+8 more)

### Community 41 - "Calentamiento JVM"
Cohesion: 0.20
Nodes (4): WarmupTest, Solver, Solver, ForwardCheckingSolver

### Community 42 - "Controlador de alternativas"
Cohesion: 0.22
Nodes (9): AlternativesController, AlternativeDto, AlternativesRequestDto, AlternativesResponse, ChangeDto, ChoiceDto, ClashDto, ConflictsDto (+1 more)

### Community 43 - "Compose de bench"
Cohesion: 0.08
Nodes (23): context, LOGGING_LEVEL_ROOT, LOGGING_LEVEL_SCHED_SERVER, SCHED_AUTH, SCHED_GRPC_TLS, SCHED_MAX_COMBINATIONS, SCHED_NATS_URL, SCHED_ROLE (+15 more)

### Community 44 - "Lab: lanzar corridas"
Cohesion: 0.17
Nodes (16): active_run(), build_env(), RunConfig, start(), validate(), fake_script(), sandbox(), test_build_env_maps_the_form_to_run_pico_variables() (+8 more)

### Community 45 - "Forward Checking Solver"
Cohesion: 0.16
Nodes (3): Budget, Entry, Search

### Community 46 - "Health Controller"
Cohesion: 0.15
Nodes (4): HealthController, Readiness, ReplicaMeters, WarmupMeters

### Community 47 - "Tests"
Cohesion: 0.15
Nodes (4): Alternative, GREATER, LESS, TWO_SIDED

### Community 49 - "Grpc Credentials"
Cohesion: 0.15
Nodes (3): IngestGrpcServer, IngestGrpcMutualTlsTest, Pem

### Community 50 - "run pico"
Cohesion: 0.11
Nodes (16): check_port(), data_file(), ENGINE1_CPUS, ENGINE2_CPUS, ENGINE3_CPUS, GRAFANA_PORT, LB_CPUS, NATS_CPUS (+8 more)

### Community 51 - "Engine Metrics"
Cohesion: 0.14
Nodes (9): IngestOutcome, APPLIED, DUPLICATE, FAILED, GAP, Operation, ALTERNATIVES, COMBINATIONS (+1 more)

### Community 52 - "results lib"
Cohesion: 0.15
Nodes (3): median(), mem_mib(), Results

### Community 53 - "results"
Cohesion: 0.19
Nodes (11): number(), show_preview(), show_results(), _cpu_in_window(), report_markdown(), step_results(), _val(), k6_summary() (+3 more)

### Community 54 - "Analysis"
Cohesion: 0.31
Nodes (6): Analysis, ClashCheck, Params, Result, SubgroupRow, Validity

### Community 55 - "Search"
Cohesion: 0.16
Nodes (5): ParameterSpace, ParamSpec, Search, Point, Result

### Community 56 - "Jwt Verifier"
Cohesion: 0.16
Nodes (5): JwtVerifier, Claims, Settings, WarmupTokens, WarmupTokensTest

### Community 57 - "Body Size Limit Filter"
Cohesion: 0.12
Nodes (4): BodySizeLimitFilter, Counting, Limited, BodyTooLargeException

### Community 59 - "AssistedStudent"
Cohesion: 0.08
Nodes (12): AssistedStudent, EngineBridge, Answer, EventQueue, Event, Platform, Outcome, ACCEPTED (+4 more)

### Community 60 - "Request Validation"
Cohesion: 0.21
Nodes (4): InvalidRequestException, RequestIdentity, RequestValidation, VerifiedStudent

### Community 61 - "Descriptive"
Cohesion: 0.20
Nodes (3): Descriptive, Summary, BootstrapTest

### Community 62 - "java.util.SplittableRandom"
Cohesion: 0.18
Nodes (4): Curriculum, OfferParams, OfferGenerator, ProfileGenerator

### Community 63 - "MainHypothesis"
Cohesion: 0.19
Nodes (6): MainHypothesis, Normality, PairedComparison, Tests, Outcome, TestsTest

### Community 64 - "docker compose"
Cohesion: 0.11
Nodes (17): name, command, depends_on, image, ports, profiles, restart, volumes (+9 more)

### Community 65 - "prometheus"
Cohesion: 0.11
Nodes (17): names, port, refresh_interval, type, global, evaluation_interval, scrape_interval, replacement (+9 more)

### Community 66 - "prometheus bench"
Cohesion: 0.11
Nodes (17): names, port, refresh_interval, type, global, evaluation_interval, scrape_interval, replacement (+9 more)

### Community 69 - "docker compose (2)"
Cohesion: 0.17
Nodes (17): environment, SCHED_AUTH, SCHED_GRPC_TLS, SCHED_GRPC_TLS_CERT, SCHED_GRPC_TLS_CLIENT_CA, SCHED_GRPC_TLS_KEY, SCHED_JWT_AUDIENCE, SCHED_JWT_ISSUER (+9 more)

### Community 70 - "arquitectura"
Cohesion: 0.12
Nodes (16): ADR 0000: plantilla, ADR 0001: arquitectura hexagonal con un módulo Maven por capa, Puertos del SDK: FuenteAcademica, Motor, EstadoLocal, Arquitectura del motor, Pruebas y calidad: ArchUnit, JaCoCo, Testcontainers, e2e, BacktrackingSolver, Casos de uso: GenerateCombinations, SuggestAlternatives, IngestCatalog, IngestCatalogEvent, ApplyLogEntry, CatalogReplica (+8 more)

### Community 71 - "Role"
Cohesion: 0.10
Nodes (10): AuthMode, JWT, NONE, Role, ALL, INGEST, QUERY, WarmupSettings (+2 more)

### Community 75 - "Http Layer Test"
Cohesion: 0.15
Nodes (4): HttpLayerTest, HttpServletRequestWrapper, RequestIdFilterTest, Result

### Community 76 - "api http"
Cohesion: 0.16
Nodes (15): Informe de carga del motor (report.md), Resultados de carga 200 a 8000 req/s (p99, CPU, memoria), Calentamiento de la JVM antes de /ready (warmup.md), profile-server.md (perfil del servidor), SLO de 200 ms (E2), ADR 0004: contexto del estudiante en token firmado, SCHED_MAX_COMBINATIONS (por defecto 200), API HTTP (+7 more)

### Community 78 - "Analysis Test"
Cohesion: 0.29
Nodes (4): PairedResults, Observation, Pair, AnalysisTest

### Community 79 - "Shapiro Wilk"
Cohesion: 0.25
Nodes (3): ShapiroWilk, Result, ShapiroWilkTest

### Community 80 - "Schedule"
Cohesion: 0.14
Nodes (3): ScoredSchedule, JwtVerifyBenchmark, Schedule

### Community 81 - "docker compose.pico"
Cohesion: 0.40
Nodes (15): environment, environment, environment, JAVA_TOOL_OPTIONS, LOGGING_LEVEL_ROOT, LOGGING_LEVEL_SCHED_SERVER, SCHED_AUTH, SCHED_GRPC_TLS (+7 more)

### Community 85 - "Seat Storm"
Cohesion: 0.21
Nodes (5): SeatStorm, Result, Sender, SeatStormTest, Sent

### Community 87 - ".defaults"
Cohesion: 0.13
Nodes (7): ArrivalParams, PopulationParams, ShiftWeights, Shift, MANANA, NOCHE, TARDE

### Community 88 - "gateway http README"
Cohesion: 0.25
Nodes (9): gateway-http README, CombinationsController and AlternativesController, RequestIdFilter, BodySizeLimitFilter, AppSecurityHeadersFilter, gateway-http adapter (HTTP student API), HealthController (/health, /ready), Demo web client page (Asistente de horarios), Avoid-slots grid (franjas a evitar), Token stored in sessionStorage (+1 more)

### Community 90 - "benchmarks README"
Cohesion: 0.14
Nodes (11): benchmarks (microbenchmarks JMH), BacktrackingBenchmark, CatalogLookupBenchmark, ExportSolverCases (herramienta de comparación con Rust), JMH, JwtVerifyBenchmark, SolverComparisonBenchmark, JwtAuthFilter (adapters/gateway-http) (+3 more)

### Community 91 - "docker compose (3)"
Cohesion: 0.14
Nodes (14): labels, traefik.enable, traefik.http.middlewares.engine-bodylimit.buffering.maxrequestbodybytes, traefik.http.middlewares.engine-bodylimit.buffering.memrequestbodybytes, traefik.http.middlewares.engine-inflight.inflightreq.amount, traefik.http.middlewares.engine-inflight.inflightreq.sourcecriterion.ipstrategy.depth, traefik.http.middlewares.engine-ratelimit.ratelimit.average, traefik.http.middlewares.engine-ratelimit.ratelimit.burst (+6 more)

### Community 93 - "java.util.random.RandomGenerator"
Cohesion: 0.11
Nodes (5): Dist, Popularity, Seeds, StudentTraits, Tally

### Community 94 - "Combinations Controller"
Cohesion: 0.24
Nodes (7): CombinationsController, CombinationsResponse, ScheduleDto, SectionDto, SlotDto, WarmupCases, Case

### Community 97 - "Export Solver Cases"
Cohesion: 0.24
Nodes (3): ExportSolverCases, Case, BacktrackingSolver

### Community 98 - "docker compose (4)"
Cohesion: 0.15
Nodes (13): GF_ANALYTICS_CHECK_FOR_PLUGIN_UPDATES, GF_ANALYTICS_CHECK_FOR_UPDATES, GF_ANALYTICS_FEEDBACK_LINKS_ENABLED, GF_ANALYTICS_REPORTING_ENABLED, GF_AUTH_ANONYMOUS_ENABLED, GF_AUTH_DISABLE_LOGIN_FORM, GF_DASHBOARDS_DEFAULT_HOME_DASHBOARD_PATH, GF_NEWS_NEWS_FEED_ENABLED (+5 more)

### Community 99 - "0002 roles de la institucion"
Cohesion: 0.18
Nodes (9): ADR 0002: la institución empuja todos los datos, Adaptadores grpc-catalog y grpc-events (LoadCatalog, SyncChanges), Contrato proto/ (institution/v1), ADR 0003: réplica en memoria del catálogo, Eventos SeatsChanged, SectionUpserted, SectionRemoved, ADR 0007: SDK de integración como agente propio, Detección de cambios por consulta periódica (v1), Bandera stale (replica desactualizada) (+1 more)

### Community 100 - "conceptos base"
Cohesion: 0.15
Nodes (11): Actuator (puerto de administracion 8081), cAdvisor, GitHub Actions (CI), Grafana (tablero Motor de horarios), Hilos virtuales, Maven, mvnw y modulos, Medicion de rendimiento (JMH, k6, async-profiler), Prometheus, Micrometer y metricas (p99) (+3 more)

### Community 101 - "pom"
Cohesion: 0.47
Nodes (13): sched:sched-adapter-gateway-http, sched:sched-adapter-grpc-catalog, sched:sched-adapter-grpc-events, sched:sched-adapter-in-memory, sched:sched-adapter-nats-bus, sched:sched-application, sched:sched-benchmarks, sched:sched-domain (+5 more)

### Community 102 - "ExperimentTest"
Cohesion: 0.13
Nodes (8): Experiment, Setup, BehaviorParams, PlatformParams, TimeParams, Offer, Profile, ExperimentTest

### Community 104 - "docker compose.pico (2)"
Cohesion: 0.17
Nodes (11): name, command, cpuset, image, services, nats, x-engine, depends_on (+3 more)

### Community 105 - "profile breakdown"
Cohesion: 0.35
Nodes (8): alloc(), classify(), classify_frame(), cpu(), frame_name(), own_methods(), read(), thread_category()

### Community 106 - "prometheus (2)"
Cohesion: 0.17
Nodes (11): apiVersion, datasources, access, editable, isDefault, jsonData, name, type (+3 more)

### Community 107 - "rules"
Cohesion: 0.17
Nodes (11): summary, groups, name, rules, severity, alert, annotations, expr (+3 more)

### Community 108 - "0006 mejores combinaciones con ramificac"
Cohesion: 0.32
Nodes (12): ADR 0006: mejores combinaciones con ramificación y poda, Alternativas cuando no hay solución, Criterios ordenados por el estudiante (orden lexicográfico), Filtros estrictos del estudiante, ADR 0008 Grupos llenos en el pico de matricula, ADR 0009 Tiempo maximo de la busqueda, ADR 0010 Deteccion de cambios en el SDK, ADR 0011 Repartir la demanda entre grupos (+4 more)

### Community 109 - "start"
Cohesion: 0.18
Nodes (10): Observabilidad: Prometheus, Grafana y cAdvisor, Laboratorio de pruebas, lab/app.py (página Streamlit), Dependencias del laboratorio (streamlit, pytest), pytest==9.2.0, streamlit==1.68.0, DOCKER_GID, HOST_GID (+2 more)

### Community 112 - "adapters README"
Cohesion: 0.28
Nodes (9): adapters README, Adapters (inbound/outbound, no business rules), grpc-catalog adapter (LoadCatalog), grpc-events adapter (SyncChanges), in-memory adapter (InMemoryCatalogLog), CatalogLog port, IngestCatalog use case, IngestCatalogEvent use case (+1 more)

### Community 113 - "bench README"
Cohesion: 0.15
Nodes (18): bench README (load test), async-profiler, Controlled conditions (fixed seed, pinned cores, 3 reps), Quality scenarios E1 and E2, Measurement conditions table (token, warmup, catalog, date), profile-server.sh and companions, SolverComparisonBenchmark (forward-checking vs backtracking), bench Python requirements (+10 more)

### Community 114 - "bench README (2)"
Cohesion: 0.18
Nodes (11): generate_scenario.py (--profile itm), ITM data profile (24 programs x 9 semesters, 29,755 students), k6 load generator, load-pico.js (ramping-arrival-rate), Live observation (OBSERVE=1, K6_DASHBOARD=1; Grafana, Prometheus, cAdvisor), run-pico.sh (enrollment peak test), SCENARIO_DIR (reuse generated scenario), seat-storm (seat-drain burst) (+3 more)

### Community 115 - "0001 arquitectura hexagonal"
Cohesion: 0.18
Nodes (10): Módulos adapters/* (HTTP, gRPC, NATS, in-memory), Módulo application (casos de uso y puertos), Módulo domain (sched-domain), Módulo server (Spring Boot), Módulo solver (sched-solver), CatalogReplica, CatalogFollower y ApplyLogEntry, Puerto CatalogLog (JetStream y en memoria) (+2 more)

### Community 116 - "04 escenarios"
Cohesion: 0.27
Nodes (8): S1: grupo lleno deja de ofrecerse en 5 s, S3: leer el catalogo cuesta 200 ms de CPU de la base, Priorizacion con presupuesto de puntos (ISO 25010), Puntos por atributo: adecuacion funcional 5; desempeno, compatibilidad, usabilidad 3, Escenarios de calidad E1-E5, E1: un grupo recomendado se llena durante el pico, E3: el SDK detecta cambios sin cargar la base, E5: el motor no responde a tiempo

### Community 117 - "experiments README"
Cohesion: 0.20
Nodes (10): Simulador e institución simulada, Formato del escenario JSON, seat-storm (ráfaga de cupos), Solución de problemas, Respuestas con stale: true, Experimento pareado: cómo reproducirlo, base.json (parámetros sin calibrar), calibrated.json (+2 more)

### Community 118 - "README"
Cohesion: 0.25
Nodes (8): nats-bus adapter (JetStreamCatalogLog, CatalogFollower, NatsConnector), Ingesta (single ingest instance), NATS JetStream shared catalog history, Instancias de consulta (query replicas), Scheduling Engine (pre-validation of academic schedules), SDK / agent (not yet built; simulator stands in), Simulator (simulated institution), Traefik load balancer

### Community 119 - "Alternatives"
Cohesion: 0.25
Nodes (11): Alternatives, Alternative, Change, Choice, Clash, Conflicts, Reason, CLASH (+3 more)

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
Cohesion: 0.22
Nodes (9): deploy (despliegue local con Docker Compose), docker-compose.yml del despliegue, NATS / JetStream, Perfil observability (Prometheus, Grafana, cAdvisor), setup-dev.sh (secretos y certificados), Traefik (balanceador), ADR 0005: historial compartido en NATS JetStream, Traefik como balanceador (descartado nginx) (+1 more)

### Community 125 - "proto README"
Cohesion: 0.27
Nodes (9): SDK de integración (propuesta), Agente SDK, Ciclo de sincronización del SDK, Puertos del SDK (FuenteAcademica, Motor, EstadoLocal), Módulo proto, catalog_events.proto (SyncChanges), catalog.proto (CatalogService.LoadCatalog), Módulo simulation (+1 more)

### Community 126 - "simulador"
Cohesion: 0.22
Nodes (9): Análisis estadístico (analyze), Calibración del flujo A con la consulta, Condición A: reactiva (línea base), Condición B: asistida por el motor, Experimento pareado reactivo (A) vs asistido (B), Heterogeneidad entre estudiantes, Oferta sintética estilo ITM, Plataforma simulada (+1 more)

### Community 129 - "profile server (2)"
Cohesion: 0.20
Nodes (11): ExportJwtVectorsTest (Rust comparison tool), JwtAuthFilter / JwtVerifier / PublicKeys, BouncyCastle Ed25519 optimization and early cheap rejects, Low-utilization CPU frequency effect (schedutil), JDK Ed25519 verification cost (~790 us/request, 70.6% of CPU), Steady-state capacity with token (4,000-4,500/s warm replica), Token verification cache (candidate optimization), Replica capacity: ~5,000/s one replica, 8,000/s three replicas (no token) (+3 more)

### Community 130 - "application README"
Cohesion: 0.20
Nodes (9): application README, ApplyLogEntry, CatalogReplica, EngineMetrics port, GenerateCombinations use case, CPU per request breakdown (Tomcat/IO 41%, Spring MVC 11%, solver 7.5%), ArchUnit architecture rules (ArchitectureTest), In-memory catalog replica with seq numbering (+1 more)

### Community 131 - "NatsConnector.java"
Cohesion: 0.07
Nodes (3): NatsConnector, NatsConnectorTest, LatencyProbe

### Community 132 - "run"
Cohesion: 0.33
Nodes (8): ENGINE_CPUS, MAX_COMBINATIONS, NATS_CPUS, record_environment(), run_k6(), sample(), run.sh script, wait_http()

### Community 133 - "CONTRIBUTING guide"
Cohesion: 0.18
Nodes (11): El repositorio, Grafo del proyecto (graphify), Instrucciones para Claude en este repositorio, CONTRIBUTING guide, ADR process (Propuesto -> Aceptado, dated notes), Conventional Commits convention, gRPC proto compatibility rules (v1 vs v2), JaCoCo coverage thresholds for domain, solver, application (+3 more)

### Community 134 - "inicio rapido"
Cohesion: 0.28
Nodes (9): Inicio rápido, Camino A: simulación en memoria, Camino B: sistema completo con Docker, Camino C: desarrollo local, Cliente web de demostración (/app/), Seguridad: JWT EdDSA y mTLS, DevAuth (keygen y token), Main (comandos del simulador) (+1 more)

### Community 135 - "server README"
Cohesion: 0.25
Nodes (8): Variables de configuración SCHED_*, Guía para Kubernetes (probes, HPA), Módulo server, EngineConfig, ExportRequestCasesTest (comparación histórica con Rust), IngestGrpcServer / GrpcCredentials, MicrometerEngineMetrics, Warmup (WarmupCases, WarmupSettings, WarmupTokens)

### Community 140 - "docker compose.pico (3)"
Cohesion: 0.57
Nodes (8): labels, labels, labels, traefik.enable, traefik.http.routers.engine.entrypoints, traefik.http.routers.engine.rule, traefik.http.services.engine.loadbalancer.server.port, labels

### Community 141 - "overflow run"
Cohesion: 0.39
Nodes (6): LC_ALL, poll_start(), overflow-run.sh script, sleep_until_ms(), snap(), wait_until()

### Community 142 - "profile server (3)"
Cohesion: 0.25
Nodes (7): overflow-run.sh, overflow-summary.py, LatencyProbe.java, Cold-start latency overflow (C2 JIT with 2 cores), Hypotheses H1-H4 (carriers, GC, CPU limit, follower/storm), In-flight request limit with 503 Retry-After (recommended, not implemented), UseSerialGC configuration fix, Pre-warm before accepting traffic (SCHED_WARMUP), warmup-compare.sh script

### Community 143 - "docker compose (7)"
Cohesion: 0.25
Nodes (8): replicas, depends_on, deploy, image, pull_policy, restart, volumes, engine

### Community 144 - "docker compose (8)"
Cohesion: 0.25
Nodes (8): depends_on, entrypoint, image, ports, profiles, restart, volumes, grafana

### Community 145 - "domain README"
Cohesion: 0.25
Nodes (8): Diferencias.entre (foto anterior vs actual a eventos), Módulo domain, Catalog, CatalogEvent / CatalogChange, Schedule, Módulo quality, ArchitectureTest (ArchUnit), Reporte agregado de JaCoCo

### Community 147 - "PortException"
Cohesion: 0.27
Nodes (5): PortFailure, PortException, Kind, INVALID_DATA, UNAVAILABLE

### Community 148 - "profile tokens"
Cohesion: 0.43
Nodes (3): b64(), main(), token()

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

### Community 154 - "01 ficha de contexto"
Cohesion: 0.29
Nodes (3): Ficha de contexto, Anclas firmes (demanda, catalogo, busqueda, sistema academico, otras universidades), Supuestos declarados S1-S7

### Community 156 - "docker compose.pico (8)"
Cohesion: 0.33
Nodes (6): cpuset, depends_on, image, mem_limit, pull_policy, engine1

### Community 157 - "warmup"
Cohesion: 0.33
Nodes (4): Compilación JIT (C1/C2) y desborde en arranque en frío, SCHED_WARMUP_HTTP (calentar Tomcat, apagado por defecto), Respuestas con stale = true, Readiness (/ready)

### Community 158 - "generate"
Cohesion: 0.53
Nodes (4): issue(), new_key(), generate.sh script, setup-dev.sh script

### Community 159 - "docker compose (10)"
Cohesion: 0.33
Nodes (6): command, image, profiles, restart, volumes, cadvisor

### Community 160 - "docker compose (11)"
Cohesion: 0.33
Nodes (6): command, image, ports, restart, volumes, lb

### Community 161 - "0009 tiempo maximo de la busqueda"
Cohesion: 0.33
Nodes (4): SCHED_SEARCH_TIMEOUT_MS (150 ms por defecto), SearchResult y bandera complete, Problem.timeLimit y solvers (ForwardCheckingSolver, BacktrackingSolver), Campo complete de la respuesta

### Community 162 - "conceptos base (2)"
Cohesion: 0.33
Nodes (5): Docker y Docker Compose, Healthcheck y sondas (/health, /ready), Kubernetes (solo guia), Recolector de basura Serial, Traefik (balanceador con limites)

### Community 163 - ".loadCatalog"
Cohesion: 0.14
Nodes (3): EventStream, StreamObserver<>, StreamObserver<>

### Community 168 - "cpu"
Cohesion: 1.00
Nodes (3): CPU usage vs load chart (Uso de CPU segun la carga), Java CPU series: ~50% at 1000 rps rising to 120% at 8000 rps, Container CPU limit of 2 cores (200%)

## Knowledge Gaps
- **178 isolated node(s):** `CLASH`, `NO_SEATS`, `NOT_SELECTED`, `REARRANGED`, `ASSISTED` (+173 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 859 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **56 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `run-pico.sh (enrollment peak test)` connect `bench README (2)` to `bench README`, `Resúmenes de bench (Python)`?**
  _High betweenness centrality (0.108) - this node is a cross-community bridge._
- **Are the 11 inferred relationships involving `CourseId` (e.g. with `.courseIdsListsCoursesWithSectionsSortedById()` and `.courseWithoutKnownCreditsCountsZeroAndRepeatedCountOnce()`) actually correct?**
  _`CourseId` has 11 INFERRED edges - model-reasoned connections that need verification._
- **What connects `CLASH`, `NO_SEATS`, `NOT_SELECTED` to the rest of the system?**
  _178 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `.execute` be split into smaller, more focused modules?**
  _Cohesion score 0.1253968253968254 - nodes in this community are weakly interconnected._
- **Why does `bench README (load test)` connect `bench README` to `bench README (2)`, `CONTRIBUTING guide`, `profile server (3)`?**
  _High betweenness centrality (0.071) - this node is a cross-community bridge._
- **Are the 11 inferred relationships involving `SectionId` (e.g. with `.appliesEventsInOrder()` and `.courseIdsListsCoursesWithSectionsSortedById()`) actually correct?**
  _`SectionId` has 11 INFERRED edges - model-reasoned connections that need verification._
- **Should `CatalogEvent` be split into smaller, more focused modules?**
  _Cohesion score 0.05467856325783574 - nodes in this community are weakly interconnected._