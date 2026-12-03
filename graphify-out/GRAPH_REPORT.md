# Graph Report - scheduling-engine-java  (2026-12-03)

## Corpus Check
- 405 files · ~334,297 words
- Verdict: corpus is large enough that graph structure adds value.
- Unclassified: 19 file(s) not represented in the graph (top: (none) 6, .properties 5, .proto 4)

## Summary
- 4809 nodes · 14260 edges · 203 communities (137 shown, 66 thin omitted)
- Extraction: 92% EXTRACTED · 8% INFERRED · 0% AMBIGUOUS · INFERRED: 1120 edges (avg confidence: 0.85)
- Token cost: 815,147 input · 0 output

## Graph Freshness
- Built from commit: `028dd7ff`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- Section
- history.py
- list
- ExperimentConfig
- ParameterSpace
- CatalogLogEntry
- TimeSlot
- Cliente web /app
- import_planes.py
- sched.proto.institution.v1.SyncStatus
- SequenceGapException
- Lab: corrida en vivo
- Calibration
- Path
- Verificador JWT
- Scripts k6
- Documentos de calidad y ADR
- SectionSeats
- Experimento y flujos A/B
- re
- scenarios.py
- Compose de observación
- pathlib
- Compose del laboratorio
- test_generate_scenario.py
- JwtAuthFilter.java
- Pruebas de filtros y arquitectura
- CI de GitHub Actions
- Exportador de casos HTTP
- CombinationsController
- CatalogReplica
- Razones de rechazo JWT
- Solver y propiedades
- StudentResult
- streamlit
- Exportador vectores JWT
- EngineConfig.java
- Prueba de extremo a extremo
- .run
- Gráficas de bench
- crear_app
- io.grpc.stub.StreamObserver
- Compose de bench
- experiments.py
- Forward Checking Solver
- LogConfidentialityTest.java
- ForwardCheckingSolver
- IngestGrpcMutualTlsTest
- run pico
- Engine Metrics
- org.springframework.http.ResponseEntity
- sched.domain.CourseId
- JwtVerifyBenchmark.java
- Outcome
- pytest
- Body Size Limit Filter
- IngestGrpcServer
- AssistedStudent
- .alternatives
- generate_scenario.py
- InvalidRequestException
- .execute
- docker compose
- prometheus
- prometheus bench
- .write
- Architecture Test
- docker compose (2)
- JwtVerifier
- ExportRequestCasesTest.java
- Forward Checking Solver Test
- Slot Bitmaps Test
- Jwt Auth Filter Test
- environment
- POST /combinations
- Http Metrics Filter
- Sincronizador
- Shapiro Wilk
- Schedule
- docker compose.pico
- Log Confidentiality Test
- Warmup End To End Test
- StudentFilters
- main
- Distance Test
- EnrollmentRules
- Override
- Grupo
- benchmarks README
- docker compose (3)
- .execute
- environment
- IngestReliabilityTest
- SensitivityRunner
- MotorGrpcTest.java
- Export Solver Cases
- docker compose (4)
- Calentamiento de la JVM (SCHED_WARMUP)
- conceptos base
- pom
- RequestValidationTest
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
- Warmup
- 0001 arquitectura hexagonal
- Role
- run-demo.sh
- Cambio
- FotoCatalogo
- profile server
- docker compose (5)
- docker compose (6)
- dashboards
- .execute
- Instrucciones para Claude en este repositorio
- Analysis
- StudentFiltersUseCasesTest
- gateway-http adapter (HTTP student API)
- SincronizadorTest
- NatsConnector.java
- run
- Conceptos base
- Main (comandos del simulador)
- .prepare
- test app
- StudentFiltersHttpTest
- profile-breakdown.py
- Search
- docker compose.pico (3)
- overflow run
- Shift
- docker compose (7)
- docker compose (8)
- PortException
- test_inscripcion.py
- .load
- tokens.py
- docker compose.pico (4)
- docker compose.pico (5)
- docker compose.pico (6)
- docker compose.pico (7)
- docker compose (9)
- .desde
- NatsConnector.java
- docker compose.pico (8)
- Experimento pareado reactivo (A) vs asistido (B)
- generate
- docker compose (10)
- WarmupSettings
- SectionCost
- conceptos base (2)
- run-experiment.sh
- SDK de integración
- MicrometerEngineMetricsTest
- package
- cpu
- latency p99
- micro
- conceptos base (3)
- bench README (3)
- conceptos base (4)
- conceptos base (5)
- pom (2)
- AppWebConfig
- io.grpc.ChannelCredentials
- ADR 0002: la institución empuja todos los datos
- EstadoArchivo
- Módulo server
- prometheus
- .slot
- .penaltyOf
- university/start.sh
- RequestIdFilterTest
- .identifiersRejectNullCompareByValueAndPrintTheirValue
- .exceeds
- sched.proto.institution.v1.LoadCatalogResponse
- BacktrackingSolver
- .of
- sdk/start.sh
- FuentePostgres.java

## God Nodes (most connected - your core abstractions)
1. `CourseId` - 166 edges
2. `Section` - 157 edges
3. `SectionId` - 150 edges
4. `SectionSeats` - 87 edges
5. `ExperimentConfig` - 81 edges
6. `CatalogReplica` - 78 edges
7. `TimeSlot` - 66 edges
8. `EnrollmentRules` - 59 edges
9. `Weekday` - 58 edges
10. `ForwardCheckingSolver` - 54 edges

## Surprising Connections (you probably didn't know these)
- `Qué lee` --references--> `course_id()`  [INFERRED]
  sdk/README.md → bench/generate_scenario.py
- `Lo que leerá el SDK` --references--> `course_id()`  [INFERRED]
  university/README.md → bench/generate_scenario.py
- `Laboratorio de pruebas` --references--> `Observabilidad: Prometheus, Grafana y cAdvisor`  [INFERRED]
  lab/README.md → docs/inicio-rapido.md
- `In-memory catalog replica with seq numbering` --semantically_similar_to--> `CatalogReplica`  [INFERRED] [semantically similar]
  README.md → application/README.md
- `ArchUnit architecture rules (ArchitectureTest)` --references--> `application README`  [INFERRED]
  CONTRIBUTING.md → application/README.md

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

## Communities (203 total, 66 thin omitted)

### Community 0 - "Section"
Cohesion: 0.07
Nodes (8): HealthControllerTest, Snapshot, Section, SectionId, Convert, ConversionException, ConvertTest, Scenario

### Community 1 - "history.py"
Cohesion: 0.05
Nodes (64): aligned_load_table(), all_runs(), base_folder(), clean_note(), compare_experiments(), config_diff(), delete_run(), describe_experiment() (+56 more)

### Community 3 - "ExperimentConfig"
Cohesion: 0.11
Nodes (11): ExperimentConfig, ArrivalParams, BehaviorParams, Dist, EngineParams, PlatformParams, PopulationParams, TimeParams (+3 more)

### Community 4 - "ParameterSpace"
Cohesion: 0.14
Nodes (7): Calibrator, Sensitivity, Fit, Objective, ParameterSpace, ParamSpec, Comparison

### Community 5 - "CatalogLogEntry"
Cohesion: 0.07
Nodes (10): CatalogFollower, SnapshotBuffer, JetStreamCatalogLog, JetStreamIntegrationTest, Instance, Recorder, CatalogLogEntry, Change (+2 more)

### Community 6 - "TimeSlot"
Cohesion: 0.12
Nodes (14): ApplyOutcome, APPLIED, DUPLICATE, CatalogChange, SectionUpserted, TimeSlot, Weekday, FRIDAY (+6 more)

### Community 7 - "Cliente web /app"
Cohesion: 0.07
Nodes (67): base64UrlToText(), buildAlternativesRequest(), buildCombinationsRequest(), callEngine(), cellKey(), cellsToAvoid, cellsToWindows(), conflictsText() (+59 more)

### Community 8 - "import_planes.py"
Cohesion: 0.08
Nodes (50): es_coherente(), es_coherente_basico(), leer_caja(), leer_pie(), ordenar_enteros(), ordenar_por_filas(), caja(), _con_total() (+42 more)

### Community 9 - "sched.proto.institution.v1.SyncStatus"
Cohesion: 0.20
Nodes (3): CatalogEventsGrpcService, StreamObserver<>, EventStream

### Community 10 - "SequenceGapException"
Cohesion: 0.18
Nodes (5): SequenceGap, Admission, DUPLICATE, NEXT, SequenceGapException

### Community 11 - "Lab: corrida en vivo"
Cohesion: 0.05
Nodes (49): live_panel(), show_live(), bench/run-pico.sh (usado por el laboratorio), active_run(), build_env(), busy_ports(), cleanup_containers(), cpu_warning() (+41 more)

### Community 12 - "Calibration"
Cohesion: 0.17
Nodes (3): Calibration, Category, Seeds

### Community 16 - "Scripts k6"
Cohesion: 0.05
Nodes (34): options, ALT_SHARE, alts, combos, DOWN, drain, drainedAt, E1_SAMPLE (+26 more)

### Community 17 - "Documentos de calidad y ADR"
Cohesion: 0.09
Nodes (25): ADR 0008 grupos llenos en el pico de matricula (E1), ADR 0009 tiempo maximo de la busqueda (E2), ADR 0010 deteccion de cambios en el SDK (E3), ADR 0011 repartir la demanda entre grupos (E4), Escenarios de calidad E1 a E5, Backtracking, CSP problema de satisfaccion de restricciones, Forward checking (+17 more)

### Community 18 - "SectionSeats"
Cohesion: 0.14
Nodes (6): Reader, Catalog, Entry, SectionRemoved, SectionSeats, CatalogTest

### Community 19 - "Experimento y flujos A/B"
Cohesion: 0.07
Nodes (31): docs/simulador.md, Calibración del flujo A con la consulta a estudiantes, base.json, calibrated.json, Flujo A (reactivo), Flujo B (asistido, sin datos empíricos), Piso de ruido (n=135), Parámetros no identificables (+23 more)

### Community 20 - "re"
Cohesion: 0.06
Nodes (28): agrupar(), columna_de(), encontrar_encabezados(), encontrar_enlace_malla(), encontrar_inicio_propedeutico(), encontrar_pie(), encontrar_total_programa(), es_entero() (+20 more)

### Community 21 - "scenarios.py"
Cohesion: 0.13
Nodes (20): default_semester_counts(), generate(), list_scenarios(), load(), new_id(), plans_info(), ScenarioConfig, ScenarioInfo (+12 more)

### Community 22 - "Compose de observación"
Cohesion: 0.05
Nodes (36): command, container_name, cpuset, image, volumes, GF_ANALYTICS_CHECK_FOR_PLUGIN_UPDATES, GF_ANALYTICS_CHECK_FOR_UPDATES, GF_ANALYTICS_FEEDBACK_LINKS_ENABLED (+28 more)

### Community 23 - "pathlib"
Cohesion: 0.06
Nodes (12): prom(), cpu_in_window(), mem_max(), demo_is_off(), _bench(), cargar(), _generador(), generar() (+4 more)

### Community 24 - "Compose del laboratorio"
Cohesion: 0.05
Nodes (36): GID, UID, args, context, LAB_REPO_DIR, STREAMLIT_BROWSER_GATHER_USAGE_STATS, STREAMLIT_SERVER_ADDRESS, STREAMLIT_SERVER_FILE_WATCHER_TYPE (+28 more)

### Community 25 - "test_generate_scenario.py"
Cohesion: 0.09
Nodes (36): fixture(), load_scenario(), plans_run(), program(), sha(), small(), subject(), test_capacities_and_full_share() (+28 more)

### Community 26 - "JwtAuthFilter.java"
Cohesion: 0.09
Nodes (6): AppSecurityHeadersFilter, InvalidTokenException, BodySizeLimitFilter, JwtAuthFilter, PublicPaths, RequestIdFilter

### Community 27 - "Pruebas de filtros y arquitectura"
Cohesion: 0.08
Nodes (7): AppSecurityHeadersFilterTest, HttpLayerTest, HttpServletRequestWrapper, ValueObjectsTest, ArchitectureTest, HttpMetricsFilterTest, DemoCatalogTest

### Community 28 - "CI de GitHub Actions"
Cohesion: 0.06
Nodes (33): name, runs-on, steps, concurrency, cancel-in-progress, group, name, runs-on (+25 more)

### Community 29 - "Exportador de casos HTTP"
Cohesion: 0.16
Nodes (5): ExportRequestCasesTest, Cases, Catalog, Profile, Req

### Community 30 - "CombinationsController"
Cohesion: 0.19
Nodes (8): AlternativesRequestDto, CombinationsController, CombinationsResponse, ScheduleDto, SectionDto, SlotDto, StudentContextDto, CombinationsControllerTest

### Community 31 - "CatalogReplica"
Cohesion: 0.10
Nodes (16): HttpExceptionHandler, InMemoryCatalogLog, AppException, CatalogUnavailable, ApplyLogEntry, CatalogReplica, GenerateCombinations, IngestCatalog (+8 more)

### Community 32 - "Razones de rechazo JWT"
Cohesion: 0.09
Nodes (13): Reason, AUDIENCE, BAD_SIGNATURE, EXPIRED, ISSUER, LIFETIME, MALFORMED, MISSING_CLAIM (+5 more)

### Community 34 - "StudentResult"
Cohesion: 0.10
Nodes (9): Observation, Condition, ASSISTED, REACTIVE, Result, ExperimentCli, ResultRow, ResultsCsv (+1 more)

### Community 35 - "streamlit"
Cohesion: 0.08
Nodes (31): number(), show_preview(), show_results(), fmt_eta(), form(), glossary(), live_panel(), render() (+23 more)

### Community 39 - ".run"
Cohesion: 0.08
Nodes (9): DevAuth, Main, Cli, SeatStorm, Result, Sender, DevAuthTest, SeatStormTest (+1 more)

### Community 40 - "Gráficas de bench"
Cohesion: 0.09
Nodes (19): cpu_chart(), end_label(), es_num(), hbars(), latency_chart(), legend(), line_series(), main() (+11 more)

### Community 41 - "crear_app"
Cohesion: 0.06
Nodes (29): Config, desde_entorno(), crear_app(), admin_borrar(), admin_cambiar(), admin_crear(), admin_creditos(), admin_tope() (+21 more)

### Community 42 - "io.grpc.stub.StreamObserver"
Cohesion: 0.15
Nodes (5): StreamObserver<>, CatalogEventsServiceGrpc.CatalogEventsServiceImplBase, StreamObserver<>, CatalogServiceGrpc.CatalogServiceImplBase, StreamObserver<>

### Community 43 - "Compose de bench"
Cohesion: 0.08
Nodes (23): context, LOGGING_LEVEL_ROOT, LOGGING_LEVEL_SCHED_SERVER, SCHED_AUTH, SCHED_GRPC_TLS, SCHED_MAX_COMBINATIONS, SCHED_NATS_URL, SCHED_ROLE (+15 more)

### Community 44 - "experiments.py"
Cohesion: 0.06
Nodes (57): active_run(), analysis_markdown(), analysis_summary(), blocking_reason(), build_config(), calibrated_semester_weights(), csv_row_count(), ExperimentRunConfig (+49 more)

### Community 45 - "Forward Checking Solver"
Cohesion: 0.15
Nodes (3): Budget, Entry, Search

### Community 48 - "ForwardCheckingSolver"
Cohesion: 0.07
Nodes (9): HealthController, SyncLost, Readiness, GenerateCombinationsTest, ReadinessTest, WarmupTest, Solver, Solver (+1 more)

### Community 49 - "IngestGrpcMutualTlsTest"
Cohesion: 0.16
Nodes (4): IngestGrpcMutualTlsTest, TestPki, Identity, Pem

### Community 50 - "run pico"
Cohesion: 0.11
Nodes (16): check_port(), data_file(), ENGINE1_CPUS, ENGINE2_CPUS, ENGINE3_CPUS, GRAFANA_PORT, LB_CPUS, NATS_CPUS (+8 more)

### Community 51 - "Engine Metrics"
Cohesion: 0.14
Nodes (9): IngestOutcome, APPLIED, DUPLICATE, FAILED, GAP, Operation, ALTERNATIVES, COMBINATIONS (+1 more)

### Community 52 - "org.springframework.http.ResponseEntity"
Cohesion: 0.13
Nodes (5): CreditLimitErrorDto, InvalidRequestDto, HttpErrors, CreditLimitExceeded, InvalidSelection

### Community 53 - "sched.domain.CourseId"
Cohesion: 0.16
Nodes (14): Alternatives, Alternative, Change, Choice, Clash, Conflicts, Reason, CLASH (+6 more)

### Community 54 - "JwtVerifyBenchmark.java"
Cohesion: 0.17
Nodes (3): BacktrackingBenchmark, CatalogLookupBenchmark, JwtVerifyBenchmark

### Community 55 - "Outcome"
Cohesion: 0.17
Nodes (4): CalibrationCli, CalibrationMarkdown, Outcome, CalibratorTest

### Community 56 - "pytest"
Cohesion: 0.07
Nodes (18): b64(), main(), token(), crear_rol_lector(), migrar(), main(), base(), cfg() (+10 more)

### Community 57 - "Body Size Limit Filter"
Cohesion: 0.16
Nodes (3): Counting, Limited, BodyTooLargeException

### Community 58 - "IngestGrpcServer"
Cohesion: 0.13
Nodes (3): CatalogGrpcService, GrpcCredentials, IngestGrpcServer

### Community 59 - "AssistedStudent"
Cohesion: 0.06
Nodes (17): Power, Check, AssistedStudent, EngineBridge, Answer, EventQueue, Event, Platform (+9 more)

### Community 60 - ".alternatives"
Cohesion: 0.24
Nodes (8): AlternativesController, AlternativeDto, AlternativesResponse, ChangeDto, ChoiceDto, ClashDto, ConflictsDto, AlternativesControllerTest

### Community 61 - "generate_scenario.py"
Cohesion: 0.07
Nodes (32): ascii_slug(), canonical_name(), fit_credits(), hhmm(), itm(), avoid_for(), worst(), parse_capacities() (+24 more)

### Community 62 - "InvalidRequestException"
Cohesion: 0.22
Nodes (4): InvalidRequestException, RequestIdentity, RequestLimits, RequestValidation

### Community 64 - "docker compose"
Cohesion: 0.12
Nodes (15): command, image, ports, restart, volumes, name, services, lb (+7 more)

### Community 65 - "prometheus"
Cohesion: 0.11
Nodes (17): names, port, refresh_interval, type, global, evaluation_interval, scrape_interval, replacement (+9 more)

### Community 66 - "prometheus bench"
Cohesion: 0.11
Nodes (17): names, port, refresh_interval, type, global, evaluation_interval, scrape_interval, replacement (+9 more)

### Community 69 - "docker compose (2)"
Cohesion: 0.17
Nodes (17): environment, SCHED_AUTH, SCHED_GRPC_TLS, SCHED_GRPC_TLS_CERT, SCHED_GRPC_TLS_CLIENT_CA, SCHED_GRPC_TLS_KEY, SCHED_JWT_AUDIENCE, SCHED_JWT_ISSUER (+9 more)

### Community 70 - "JwtVerifier"
Cohesion: 0.19
Nodes (4): JwtVerifier, Claims, Settings, WarmupTokensTest

### Community 75 - "environment"
Cohesion: 0.06
Nodes (37): build, depends_on, environment, healthcheck, image, ports, user, volumes (+29 more)

### Community 76 - "POST /combinations"
Cohesion: 0.22
Nodes (7): SCHED_SEARCH_TIMEOUT_MS (150 ms por defecto), SearchResult y bandera complete, Problem.timeLimit y solvers (ForwardCheckingSolver, BacktrackingSolver), avoid como restriccion suave y penalizacion, Campo complete de la respuesta, Limites de la solicitud (SCHED_MAX_*), POST /combinations

### Community 77 - "Http Metrics Filter"
Cohesion: 0.11
Nodes (4): HttpMetricsFilter, LatencyTimer, ReplicaMeters, WarmupMeters

### Community 78 - "Sincronizador"
Cohesion: 0.10
Nodes (7): EstadoLocal, Reloj, RelojReal, Retroceso, Sincronizador, Parametros, Main

### Community 79 - "Shapiro Wilk"
Cohesion: 0.25
Nodes (3): ShapiroWilk, Result, ShapiroWilkTest

### Community 80 - "Schedule"
Cohesion: 0.23
Nodes (4): ScoredSchedule, SolverComparisonBenchmark, Schedule, Scored

### Community 81 - "docker compose.pico"
Cohesion: 0.40
Nodes (15): environment, environment, environment, JAVA_TOOL_OPTIONS, LOGGING_LEVEL_ROOT, LOGGING_LEVEL_SCHED_SERVER, SCHED_AUTH, SCHED_GRPC_TLS (+7 more)

### Community 85 - "main"
Cohesion: 0.18
Nodes (5): Cliente, main(), marcar_mallas_compartidas(), resumen(), urls_de_programas()

### Community 87 - "EnrollmentRules"
Cohesion: 0.14
Nodes (6): Snapshot, Course, CourseId, EnrollmentRules, Offer, ExperimentTest

### Community 88 - "Override"
Cohesion: 0.09
Nodes (10): Canal, StreamObserver<>, Fin, StreamObserver<>, CanalDeCambios, RespuestaMotor, Ack, Rechazado (+2 more)

### Community 89 - "Grupo"
Cohesion: 0.11
Nodes (4): MotorGrpc, Franja, Grupo, MotorGrpcTest

### Community 90 - "benchmarks README"
Cohesion: 0.11
Nodes (16): benchmarks (microbenchmarks JMH), BacktrackingBenchmark, CatalogLookupBenchmark, ExportSolverCases (herramienta de comparación con Rust), JMH, JwtVerifyBenchmark, SolverComparisonBenchmark, JwtAuthFilter (adapters/gateway-http) (+8 more)

### Community 91 - "docker compose (3)"
Cohesion: 0.13
Nodes (15): labels, sched.stack, traefik.enable, traefik.http.middlewares.engine-bodylimit.buffering.maxrequestbodybytes, traefik.http.middlewares.engine-bodylimit.buffering.memrequestbodybytes, traefik.http.middlewares.engine-inflight.inflightreq.amount, traefik.http.middlewares.engine-inflight.inflightreq.sourcecriterion.ipstrategy.depth, traefik.http.middlewares.engine-ratelimit.ratelimit.average (+7 more)

### Community 93 - "environment"
Cohesion: 0.06
Nodes (30): context, target, SDK_DB_CLAVE, SDK_DB_URL, SDK_DB_USUARIO, SDK_INTERVALO_MS, SDK_MOTOR, SDK_TLS (+22 more)

### Community 95 - "SensitivityRunner"
Cohesion: 0.17
Nodes (8): SensitivityCli, Outcome, SensitivityMarkdown, SensitivityRunner, Breakpoint, BrowseBreakpoint, Replicas, Row

### Community 96 - "MotorGrpcTest.java"
Cohesion: 0.10
Nodes (4): CanalCaido, FuenteNoDisponible, CargaRechazada, MotorNoDisponible

### Community 98 - "docker compose (4)"
Cohesion: 0.15
Nodes (13): GF_ANALYTICS_CHECK_FOR_PLUGIN_UPDATES, GF_ANALYTICS_CHECK_FOR_UPDATES, GF_ANALYTICS_FEEDBACK_LINKS_ENABLED, GF_ANALYTICS_REPORTING_ENABLED, GF_AUTH_ANONYMOUS_ENABLED, GF_AUTH_DISABLE_LOGIN_FORM, GF_DASHBOARDS_DEFAULT_HOME_DASHBOARD_PATH, GF_NEWS_NEWS_FEED_ENABLED (+5 more)

### Community 99 - "Calentamiento de la JVM (SCHED_WARMUP)"
Cohesion: 0.33
Nodes (4): Compilación JIT (C1/C2) y desborde en arranque en frío, SCHED_WARMUP_HTTP (calentar Tomcat, apagado por defecto), Respuestas con stale = true, Readiness (/ready)

### Community 100 - "conceptos base"
Cohesion: 0.15
Nodes (11): Actuator (puerto de administracion 8081), cAdvisor, GitHub Actions (CI), Grafana (tablero Motor de horarios), Hilos virtuales, Maven, mvnw y modulos, Medicion de rendimiento (JMH, k6, async-profiler), Prometheus, Micrometer y metricas (p99) (+3 more)

### Community 101 - "pom"
Cohesion: 0.42
Nodes (14): sched:sched-adapter-gateway-http, sched:sched-adapter-grpc-catalog, sched:sched-adapter-grpc-events, sched:sched-adapter-in-memory, sched:sched-adapter-nats-bus, sched:sched-application, sched:sched-benchmarks, sched:sched-domain (+6 more)

### Community 103 - "JWT y Bearer"
Cohesion: 0.29
Nodes (7): BouncyCastle, Firma EdDSA Ed25519 y llaves, gRPC y Protocol Buffers, JWT y Bearer, kid (rotacion de llaves), TLS, mTLS, certificados y CA, Seguridad: mTLS y token del estudiante

### Community 104 - "docker compose.pico (2)"
Cohesion: 0.17
Nodes (11): name, command, cpuset, image, services, nats, x-engine, depends_on (+3 more)

### Community 105 - "demo.py"
Cohesion: 0.04
Nodes (64): active_run(), blocking_for_demo(), blocking_for_tests(), busy_ports(), cached_containers(), catalog_info(), classify(), compose_cmd() (+56 more)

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
Nodes (20): Cómo lee el PDF, Cómo se ejecuta, De dónde salen los datos, Importador de planes de estudio del ITM (prototipo), Limitaciones, Por qué hay un certificado extra, Quién usa `planes.json`, Qué cambió para pasar de 21 a 35 validados (+12 more)

### Community 112 - "services"
Cohesion: 0.29
Nodes (6): ports, ports, name, services, ingest, lb

### Community 113 - "bench README (load test)"
Cohesion: 0.06
Nodes (44): EngineMetrics port, bench README (load test), async-profiler, Controlled conditions (fixed seed, pinned cores, 3 reps), Quality scenarios E1 and E2, generate_scenario.py (--profile itm), ITM data profile (24 programs x 9 semesters, 29,755 students), k6 load generator (+36 more)

### Community 114 - "Warmup"
Cohesion: 0.12
Nodes (6): VerifiedStudent, Warmup, Report, WarmupCases, Case, WarmupTokens

### Community 115 - "0001 arquitectura hexagonal"
Cohesion: 0.18
Nodes (10): Módulos adapters/* (HTTP, gRPC, NATS, in-memory), Módulo application (casos de uso y puertos), Módulo domain (sched-domain), Módulo server (Spring Boot), Módulo solver (sched-solver), CatalogReplica, CatalogFollower y ApplyLogEntry, Puerto CatalogLog (JetStream y en memoria) (+2 more)

### Community 116 - "Role"
Cohesion: 0.14
Nodes (8): AuthMode, JWT, NONE, Role, ALL, INGEST, QUERY, AuthModeTest

### Community 117 - "run-demo.sh"
Cohesion: 0.70
Nodes (4): fail(), port_busy(), say(), run-demo.sh script

### Community 118 - "Cambio"
Cohesion: 0.19
Nodes (9): Cambio, CuposCambiados, GrupoActualizado, GrupoBorrado, Diferencias, Cambios, RecargaCompleta, Resultado (+1 more)

### Community 119 - "FotoCatalogo"
Cohesion: 0.12
Nodes (8): FuenteAcademica, Motor, FotoCatalogo, EstadoFalso, FuenteFalsa, MotorFalso, CanalDeCambios, RelojFalso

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

### Community 125 - "Instrucciones para Claude en este repositorio"
Cohesion: 0.67
Nodes (3): El repositorio, Grafo del proyecto (graphify), Instrucciones para Claude en este repositorio

### Community 126 - "Analysis"
Cohesion: 0.05
Nodes (24): Analysis, ClashCheck, MainHypothesis, Normality, PairedComparison, Params, Result, SubgroupRow (+16 more)

### Community 129 - "gateway-http adapter (HTTP student API)"
Cohesion: 0.06
Nodes (41): CombinationsController and AlternativesController, ExportJwtVectorsTest (Rust comparison tool), RequestIdFilter, BodySizeLimitFilter, AppSecurityHeadersFilter, gateway-http adapter (HTTP student API), HealthController (/health, /ready), JwtAuthFilter / JwtVerifier / PublicKeys, Demo web client page (Asistente de horarios), Avoid-slots grid (franjas a evitar) (+33 more)

### Community 130 - "SincronizadorTest"
Cohesion: 0.25
Nodes (3): Resumen, SincronizadorTest, Envio

### Community 132 - "run"
Cohesion: 0.33
Nodes (8): ENGINE_CPUS, MAX_COMBINATIONS, NATS_CPUS, record_environment(), run_k6(), sample(), run.sh script, wait_http()

### Community 133 - "Conceptos base"
Cohesion: 0.10
Nodes (51): gateway-http README, adapters README, application README, CONTRIBUTING guide, ADR process (Propuesto -> Aceptado, dated notes), Conventional Commits convention, gRPC proto compatibility rules (v1 vs v2), JaCoCo coverage thresholds for domain, solver, application (+43 more)

### Community 134 - "Main (comandos del simulador)"
Cohesion: 0.11
Nodes (20): Camino A: simulación en memoria, Camino B: sistema completo con Docker, Camino C: desarrollo local, Cliente web de demostración (/app/), Observabilidad: Prometheus, Grafana y cAdvisor, Seguridad: JWT EdDSA y mTLS, Agente SDK, Ciclo de sincronización del SDK (+12 more)

### Community 135 - ".prepare"
Cohesion: 0.10
Nodes (7): Curriculum, Experiment, Progress, Setup, Profile, ProfileGenerator, ProfileGeneratorTest

### Community 136 - "test app"
Cohesion: 0.14
Nodes (6): fake_finished_run(), sandbox(), test_experiment_tab_marks_variant_runs(), test_experiment_tab_shows_results_of_a_finished_run(), test_history_tab_delete_needs_the_confirmation_checkbox(), test_history_tab_lists_runs_and_compares_experiments()

### Community 138 - "profile-breakdown.py"
Cohesion: 0.35
Nodes (8): alloc(), classify(), classify_frame(), cpu(), frame_name(), own_methods(), read(), thread_category()

### Community 139 - "Search"
Cohesion: 0.42
Nodes (3): Search, Point, Result

### Community 140 - "docker compose.pico (3)"
Cohesion: 0.56
Nodes (9): labels, labels, labels, sched.stack, traefik.enable, traefik.http.routers.engine.entrypoints, traefik.http.routers.engine.rule, traefik.http.services.engine.loadbalancer.server.port (+1 more)

### Community 141 - "overflow run"
Cohesion: 0.39
Nodes (6): LC_ALL, poll_start(), overflow-run.sh script, sleep_until_ms(), snap(), wait_until()

### Community 142 - "Shift"
Cohesion: 0.12
Nodes (7): OfferParams, ShiftWeights, OfferGenerator, Shift, MANANA, NOCHE, TARDE

### Community 143 - "docker compose (7)"
Cohesion: 0.25
Nodes (8): replicas, depends_on, deploy, image, pull_policy, restart, volumes, engine

### Community 144 - "docker compose (8)"
Cohesion: 0.25
Nodes (8): depends_on, entrypoint, image, ports, profiles, restart, volumes, grafana

### Community 145 - "PortException"
Cohesion: 0.31
Nodes (5): PortFailure, PortException, Kind, INVALID_DATA, UNAVAILABLE

### Community 146 - "test_inscripcion.py"
Cohesion: 0.18
Nodes (10): entrar(), libre(), test_administracion(), test_consultas_del_estudiante(), test_inscribir_cancelar_y_cupo(), test_mismo_estudiante_en_paralelo_no_rompe_choques(), test_reglas_de_inscripcion(), test_sin_cupo() (+2 more)

### Community 147 - ".load"
Cohesion: 0.24
Nodes (4): SuggestAlternativesPropertiesTest, Eval, Scenario, SimulationTest

### Community 148 - "tokens.py"
Cohesion: 0.15
Nodes (9): estudiante_actual(), vida(), _b64(), cargar_llave(), _desb64(), firmar(), _json(), TokenInvalido (+1 more)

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

### Community 154 - ".desde"
Cohesion: 0.28
Nodes (3): Configuracion, ConfiguracionInvalida, ConfiguracionTest

### Community 156 - "docker compose.pico (8)"
Cohesion: 0.33
Nodes (6): cpuset, depends_on, image, mem_limit, pull_policy, engine1

### Community 157 - "Experimento pareado reactivo (A) vs asistido (B)"
Cohesion: 0.16
Nodes (13): Análisis estadístico (analyze), Calibración del flujo A con la consulta, Condición A: reactiva (línea base), Condición B: asistida por el motor, Experimento pareado reactivo (A) vs asistido (B), Heterogeneidad entre estudiantes, Oferta sintética estilo ITM, Plataforma simulada (+5 more)

### Community 158 - "generate"
Cohesion: 0.53
Nodes (4): issue(), new_key(), generate.sh script, setup-dev.sh script

### Community 159 - "docker compose (10)"
Cohesion: 0.33
Nodes (6): command, image, profiles, restart, volumes, cadvisor

### Community 162 - "conceptos base (2)"
Cohesion: 0.33
Nodes (5): Docker y Docker Compose, Healthcheck y sondas (/health, /ready), Kubernetes (solo guia), Recolector de basura Serial, Traefik (balanceador con limites)

### Community 165 - "SDK de integración"
Cohesion: 0.20
Nodes (10): Con Docker (la demo completa), Configuración, Cómo ejecutarlo, Cómo está hecho, En su máquina, Limitaciones, Qué hace, paso a paso, Qué necesita (+2 more)

### Community 168 - "cpu"
Cohesion: 1.00
Nodes (3): CPU usage vs load chart (Uso de CPU segun la carga), Java CPU series: ~50% at 1000 rps rising to 120% at 8000 rps, Container CPU limit of 2 cores (200%)

### Community 183 - "io.grpc.ChannelCredentials"
Cohesion: 0.10
Nodes (5): FakeInstitution, StreamObserver<>, StreamObserver<>, SeatStream, StreamObserver<>

### Community 184 - "ADR 0002: la institución empuja todos los datos"
Cohesion: 0.08
Nodes (22): ADR 0002: la institución empuja todos los datos, Adaptadores grpc-catalog y grpc-events (LoadCatalog, SyncChanges), Contrato proto/ (institution/v1), ADR 0003: réplica en memoria del catálogo, Eventos SeatsChanged, SectionUpserted, SectionRemoved, ADR 0007: SDK de integración como agente propio, Detección de cambios por consulta periódica (v1), Puertos del SDK: FuenteAcademica, Motor, EstadoLocal (+14 more)

### Community 186 - "Módulo server"
Cohesion: 0.25
Nodes (8): Variables de configuración SCHED_*, Guía para Kubernetes (probes, HPA), Módulo server, EngineConfig, ExportRequestCasesTest (comparación histórica con Rust), IngestGrpcServer / GrpcCredentials, MicrometerEngineMetrics, Warmup (WarmupCases, WarmupSettings, WarmupTokens)

### Community 187 - "prometheus"
Cohesion: 0.25
Nodes (8): command, depends_on, image, ports, profiles, restart, volumes, prometheus

### Community 190 - "university/start.sh"
Cohesion: 0.47
Nodes (5): esperar_api(), HOST_GID, HOST_UID, preparar_env(), start.sh script

### Community 194 - "sched.proto.institution.v1.LoadCatalogResponse"
Cohesion: 0.14
Nodes (4): StreamObserver<>, StreamObserver<>, StreamObserver<>, StreamObserver<>

### Community 200 - "FuentePostgres.java"
Cohesion: 0.10
Nodes (6): FuentePostgres, ConstructorDeFoto, Acumulado, FilaGrupo, FuentePostgresTest, ConstructorDeFotoTest

## Knowledge Gaps
- **181 isolated node(s):** `sched:sched-engine`, `sched:sched-sdk`, `HOST_UID`, `HOST_GID`, `DOCKER_GID` (+176 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 1158 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **66 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `Módulo domain` connect `Conceptos base` to `ADR 0002: la institución empuja todos los datos`, `Section`, `Main (comandos del simulador)`?**
  _High betweenness centrality (0.094) - this node is a cross-community bridge._
- **Are the 26 inferred relationships involving `CourseId` (e.g. with `.engine()` and `.section()`) actually correct?**
  _`CourseId` has 26 INFERRED edges - model-reasoned connections that need verification._
- **What connects `sched:sched-engine`, `sched:sched-sdk`, `HOST_UID` to the rest of the system?**
  _181 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `Section` be split into smaller, more focused modules?**
  _Cohesion score 0.06965174129353234 - nodes in this community are weakly interconnected._
- **Why does `Section` connect `Section` to `list`, `CatalogLogEntry`, `TimeSlot`, `Path`, `Shift`, `SectionSeats`, `.load`, `CombinationsController`, `CatalogReplica`, `Solver y propiedades`, `SectionCost`, `MicrometerEngineMetricsTest`, `Forward Checking Solver`, `LogConfidentialityTest.java`, `assertequals`, `ForwardCheckingSolver`, `IngestGrpcMutualTlsTest`, `sched.domain.CourseId`, `JwtVerifyBenchmark.java`, `AssistedStudent`, `.penaltyOf`, `.execute`, `.write`, `.of`, `BacktrackingSolver`, `ExportRequestCasesTest.java`, `Forward Checking Solver Test`, `Slot Bitmaps Test`, `Schedule`, `StudentFilters`, `EnrollmentRules`, `IngestReliabilityTest`, `Export Solver Cases`, `Time Limit Test`, `.execute`?**
  _High betweenness centrality (0.047) - this node is a cross-community bridge._
- **Are the 30 inferred relationships involving `SectionId` (e.g. with `.engine()` and `.section()`) actually correct?**
  _`SectionId` has 30 INFERRED edges - model-reasoned connections that need verification._
- **Should `history.py` be split into smaller, more focused modules?**
  _Cohesion score 0.05143570536828964 - nodes in this community are weakly interconnected._