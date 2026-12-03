# Graph Report - scheduling-engine-java  (2026-12-03)

## Corpus Check
- 353 files · ~308,907 words
- Verdict: corpus is large enough that graph structure adds value.
- Unclassified: 18 file(s) not represented in the graph (top: (none) 5, .properties 5, .proto 4)

## Summary
- 4201 nodes · 12669 edges · 188 communities (127 shown, 61 thin omitted)
- Extraction: 93% EXTRACTED · 7% INFERRED · 0% AMBIGUOUS · INFERRED: 949 edges (avg confidence: 0.85)
- Token cost: 815,147 input · 0 output

## Graph Freshness
- Built from commit: `18163498`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- .identifiersRejectNullCompareByValueAndPrintTheirValue
- history.py
- TimeSlot
- ExperimentConfig
- ParameterSpace
- JetStreamIntegrationTest
- CatalogReplica
- Cliente web /app
- import_planes.py
- SeatStream
- CatalogReplica.java
- Lab: corrida en vivo
- Calibration
- list
- EngineEndToEndTest.java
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
- Generador de escenarios
- io.micrometer.core.instrument.MeterRegistry
- Pruebas de filtros y arquitectura
- CI de GitHub Actions
- Exportador de casos HTTP
- CombinationsController
- RequestLimits
- Razones de rechazo JWT
- Solver y propiedades
- .run
- streamlit
- Exportador vectores JWT
- EngineConfig
- Prueba de extremo a extremo
- Herramienta de llaves dev
- Gráficas de bench
- ForwardCheckingSolver
- Convert
- Compose de bench
- experiments.py
- Forward Checking Solver
- LogConfidentialityTest.java
- java.util.random.RandomGenerator
- HealthController
- TestPki.java
- run pico
- Engine Metrics
- org.springframework.http.ResponseEntity
- .execute
- JwtVerifyBenchmark.java
- Outcome
- json
- Body Size Limit Filter
- IngestGrpcMutualTlsTest
- AssistedStudent
- .alternatives
- Results
- InvalidRequestException
- MainHypothesis
- docker compose
- prometheus
- prometheus bench
- ProfileGeneratorTest
- Architecture Test
- docker compose (2)
- JwtVerifier
- Forward Checking Solver Test
- Slot Bitmaps Test
- Jwt Auth Filter Test
- Http Layer Test
- POST /combinations
- Http Metrics Filter
- .combinations
- Shapiro Wilk
- Schedule
- docker compose.pico
- Log Confidentiality Test
- Warmup End To End Test
- StudentFilters
- main
- Distance Test
- CourseId
- Summary
- JwtAuthFilter
- benchmarks README
- docker compose (3)
- PortException
- leer_caja
- IngestReliabilityTest
- SensitivityRunner
- warmup-summary.py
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
- WarmupMeters
- 0001 arquitectura hexagonal
- Role
- run-demo.sh
- GrpcCredentials
- Importador de planes de estudio del ITM (prototipo)
- profile server
- docker compose (5)
- docker compose (6)
- dashboards
- deploy README
- Instrucciones para Claude en este repositorio
- Analysis.java
- StudentFiltersUseCasesTest
- gateway-http adapter (HTTP student API)
- Pair
- NatsConnector.java
- run
- Conceptos base
- Main (comandos del simulador)
- java.util.SplittableRandom
- test app
- StudentFiltersHttpTest
- profile-breakdown.py
- Search
- docker compose.pico (3)
- overflow run
- Analysis
- docker compose (7)
- docker compose (8)
- JetStreamCatalogLog.java
- Power
- .load
- AnalysisReport
- docker compose.pico (4)
- docker compose.pico (5)
- docker compose.pico (6)
- docker compose.pico (7)
- docker compose (9)
- .handleCreditLimit
- LatencyProbe.java
- docker compose.pico (8)
- Experimento pareado reactivo (A) vs asistido (B)
- generate
- docker compose (10)
- docker compose (11)
- AuthMode
- conceptos base (2)
- run-experiment.sh
- Scenario.java
- Condition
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
- 0013-filtros-estrictos-del-estudiante.md
- SDK como agente instalado en la universidad (sdk/)
- StreamObserver<>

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

## Communities (188 total, 61 thin omitted)

### Community 1 - "history.py"
Cohesion: 0.05
Nodes (64): aligned_load_table(), all_runs(), base_folder(), clean_note(), compare_experiments(), config_diff(), delete_run(), describe_experiment() (+56 more)

### Community 2 - "TimeSlot"
Cohesion: 0.09
Nodes (15): ApplyOutcome, APPLIED, DUPLICATE, Preferences, StudentContext, StudentId, TimeSlot, Weekday (+7 more)

### Community 3 - "ExperimentConfig"
Cohesion: 0.10
Nodes (13): ExperimentConfig, ArrivalParams, BehaviorParams, Dist, EngineParams, PlatformParams, PopulationParams, TimeParams (+5 more)

### Community 4 - "ParameterSpace"
Cohesion: 0.16
Nodes (4): Calibrator, Sensitivity, ParameterSpace, ParamSpec

### Community 5 - "JetStreamIntegrationTest"
Cohesion: 0.15
Nodes (7): JetStreamIntegrationTest, Recorder, Change, SeatsChanged, SectionUpserted, CatalogEvent, SectionId

### Community 6 - "CatalogReplica"
Cohesion: 0.06
Nodes (25): HttpExceptionHandler, HealthControllerTest, CatalogGrpcService, InMemoryCatalogLog, CatalogFollower, Instance, AppException, CatalogUnavailable (+17 more)

### Community 7 - "Cliente web /app"
Cohesion: 0.07
Nodes (67): base64UrlToText(), buildAlternativesRequest(), buildCombinationsRequest(), callEngine(), cellKey(), cellsToAvoid, cellsToWindows(), conflictsText() (+59 more)

### Community 8 - "import_planes.py"
Cohesion: 0.11
Nodes (39): caja(), encabezados(), _pdf(), pie(), _pie(), plano(), test_agrupar_en_cadena(), test_caja_de_cero_creditos_o_con_pocos_numeros_no_es_problema() (+31 more)

### Community 9 - "SeatStream"
Cohesion: 0.06
Nodes (10): CatalogEventsGrpcService, StreamObserver<>, EventStream, StreamObserver<>, StreamObserver<>, FakeInstitution, StreamObserver<>, StreamObserver<> (+2 more)

### Community 10 - "CatalogReplica.java"
Cohesion: 0.14
Nodes (6): SequenceGap, Admission, DUPLICATE, NEXT, SequenceGapException, StreamObserver<>

### Community 11 - "Lab: corrida en vivo"
Cohesion: 0.05
Nodes (51): live_panel(), show_live(), bench/run-pico.sh (usado por el laboratorio), active_run(), build_env(), busy_ports(), cleanup_containers(), cpu_warning() (+43 more)

### Community 12 - "Calibration"
Cohesion: 0.21
Nodes (6): Fit, Objective, Calibration, Category, CalibrationReport, Comparison

### Community 13 - "list"
Cohesion: 0.07
Nodes (3): Combinations, AnalysisCli, Bootstrap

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
Cohesion: 0.08
Nodes (20): agrupar(), columna_de(), encontrar_encabezados(), encontrar_enlace_malla(), encontrar_inicio_propedeutico(), encontrar_pie(), encontrar_total_programa(), es_entero() (+12 more)

### Community 21 - "scenarios.py"
Cohesion: 0.13
Nodes (17): default_semester_counts(), generate(), list_scenarios(), load(), new_id(), ScenarioConfig, ScenarioInfo, slug() (+9 more)

### Community 22 - "Compose de observación"
Cohesion: 0.05
Nodes (36): command, container_name, cpuset, image, volumes, GF_ANALYTICS_CHECK_FOR_PLUGIN_UPDATES, GF_ANALYTICS_CHECK_FOR_UPDATES, GF_ANALYTICS_FEEDBACK_LINKS_ENABLED (+28 more)

### Community 23 - "pathlib"
Cohesion: 0.07
Nodes (4): prom(), cpu_in_window(), mem_max(), demo_is_off()

### Community 24 - "Compose del laboratorio"
Cohesion: 0.05
Nodes (36): GID, UID, args, context, LAB_REPO_DIR, STREAMLIT_BROWSER_GATHER_USAGE_STATS, STREAMLIT_SERVER_ADDRESS, STREAMLIT_SERVER_FILE_WATCHER_TYPE (+28 more)

### Community 25 - "Generador de escenarios"
Cohesion: 0.09
Nodes (26): hhmm(), itm(), avoid_for(), worst(), parse_capacities(), parse_pairs(), semester_plan(), uniform() (+18 more)

### Community 27 - "Pruebas de filtros y arquitectura"
Cohesion: 0.09
Nodes (8): AppSecurityHeadersFilterTest, RequestIdFilterTest, Result, TimeSlotTest, ArchitectureTest, HttpMetricsFilterTest, DemoCatalogTest, SimulationTest

### Community 28 - "CI de GitHub Actions"
Cohesion: 0.06
Nodes (33): name, runs-on, steps, concurrency, cancel-in-progress, group, name, runs-on (+25 more)

### Community 29 - "Exportador de casos HTTP"
Cohesion: 0.16
Nodes (5): ExportRequestCasesTest, Cases, Catalog, Profile, Req

### Community 30 - "CombinationsController"
Cohesion: 0.28
Nodes (6): AlternativesRequestDto, CombinationsController, CombinationsResponse, ScheduleDto, SectionDto, SlotDto

### Community 32 - "Razones de rechazo JWT"
Cohesion: 0.06
Nodes (14): InvalidTokenException, Reason, AUDIENCE, BAD_SIGNATURE, EXPIRED, ISSUER, LIFETIME, MALFORMED (+6 more)

### Community 33 - "Solver y propiedades"
Cohesion: 0.13
Nodes (4): Problem, SectionCost, ForwardCheckingSolverPropertiesTest, SolverPropertiesTest

### Community 34 - ".run"
Cohesion: 0.11
Nodes (5): Result, ExperimentCli, ResultRow, ResultsCsv, StudentResult

### Community 35 - "streamlit"
Cohesion: 0.07
Nodes (33): number(), show_preview(), show_results(), fmt_eta(), form(), glossary(), live_panel(), render() (+25 more)

### Community 39 - "Herramienta de llaves dev"
Cohesion: 0.08
Nodes (9): DevAuth, Main, Cli, SeatStorm, Result, Sender, DevAuthTest, SeatStormTest (+1 more)

### Community 40 - "Gráficas de bench"
Cohesion: 0.19
Nodes (16): cpu_chart(), end_label(), es_num(), hbars(), latency_chart(), legend(), line_series(), main() (+8 more)

### Community 41 - "ForwardCheckingSolver"
Cohesion: 0.06
Nodes (13): SnapshotBuffer, SyncLost, GenerateCombinationsTest, ReadinessTest, Warmup, Report, WarmupCases, Case (+5 more)

### Community 42 - "Convert"
Cohesion: 0.09
Nodes (5): StreamObserver<>, Section, Convert, ConversionException, ConvertTest

### Community 43 - "Compose de bench"
Cohesion: 0.08
Nodes (23): context, LOGGING_LEVEL_ROOT, LOGGING_LEVEL_SCHED_SERVER, SCHED_AUTH, SCHED_GRPC_TLS, SCHED_MAX_COMBINATIONS, SCHED_NATS_URL, SCHED_ROLE (+15 more)

### Community 44 - "experiments.py"
Cohesion: 0.07
Nodes (53): active_run(), analysis_summary(), blocking_reason(), build_config(), csv_row_count(), ExperimentRunConfig, group_processes(), _is_alive() (+45 more)

### Community 45 - "Forward Checking Solver"
Cohesion: 0.16
Nodes (3): Budget, Entry, Search

### Community 46 - "LogConfidentialityTest.java"
Cohesion: 0.12
Nodes (3): Scored, SearchResult, Solver

### Community 47 - "java.util.random.RandomGenerator"
Cohesion: 0.13
Nodes (3): Popularity, Seeds, StudentTraits

### Community 50 - "run pico"
Cohesion: 0.11
Nodes (16): check_port(), data_file(), ENGINE1_CPUS, ENGINE2_CPUS, ENGINE3_CPUS, GRAFANA_PORT, LB_CPUS, NATS_CPUS (+8 more)

### Community 51 - "Engine Metrics"
Cohesion: 0.14
Nodes (9): IngestOutcome, APPLIED, DUPLICATE, FAILED, GAP, Operation, ALTERNATIVES, COMBINATIONS (+1 more)

### Community 52 - "org.springframework.http.ResponseEntity"
Cohesion: 0.19
Nodes (3): InvalidRequestDto, HttpErrors, InvalidSelection

### Community 53 - ".execute"
Cohesion: 0.05
Nodes (22): SuggestAlternativesTest, UseCasesTest, CatalogReplicaHolder, Alternatives, Alternative, Change, Choice, Clash (+14 more)

### Community 54 - "JwtVerifyBenchmark.java"
Cohesion: 0.14
Nodes (3): BacktrackingBenchmark, CatalogLookupBenchmark, JwtVerifyBenchmark

### Community 55 - "Outcome"
Cohesion: 0.13
Nodes (4): CalibrationCli, CalibrationMarkdown, Outcome, CalibratorTest

### Community 56 - "json"
Cohesion: 0.18
Nodes (11): b64(), main(), token(), _cpu_in_window(), report_markdown(), step_results(), _val(), k6_summary() (+3 more)

### Community 57 - "Body Size Limit Filter"
Cohesion: 0.12
Nodes (4): BodySizeLimitFilter, Counting, Limited, BodyTooLargeException

### Community 59 - "AssistedStudent"
Cohesion: 0.08
Nodes (12): AssistedStudent, Answer, EventQueue, Event, Platform, Outcome, ACCEPTED, CLASH (+4 more)

### Community 60 - ".alternatives"
Cohesion: 0.25
Nodes (8): AlternativesController, AlternativeDto, AlternativesResponse, ChangeDto, ChoiceDto, ClashDto, ConflictsDto, AlternativesControllerTest

### Community 61 - "Results"
Cohesion: 0.20
Nodes (3): median(), mem_mib(), Results

### Community 62 - "InvalidRequestException"
Cohesion: 0.19
Nodes (4): InvalidRequestException, RequestIdentity, RequestValidation, VerifiedStudent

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

### Community 70 - "JwtVerifier"
Cohesion: 0.14
Nodes (5): JwtVerifier, Claims, Settings, WarmupTokens, WarmupTokensTest

### Community 76 - "POST /combinations"
Cohesion: 0.18
Nodes (10): SCHED_SEARCH_TIMEOUT_MS (150 ms por defecto), SearchResult y bandera complete, Problem.timeLimit y solvers (ForwardCheckingSolver, BacktrackingSolver), Autenticacion con token JWT EdDSA, avoid como restriccion suave y penalizacion, Campo complete de la respuesta, Limites de la solicitud (SCHED_MAX_*), POST /alternatives (+2 more)

### Community 79 - "Shapiro Wilk"
Cohesion: 0.25
Nodes (3): ShapiroWilk, Result, ShapiroWilkTest

### Community 80 - "Schedule"
Cohesion: 0.30
Nodes (3): ScoredSchedule, SolverComparisonBenchmark, Schedule

### Community 81 - "docker compose.pico"
Cohesion: 0.40
Nodes (15): environment, environment, environment, JAVA_TOOL_OPTIONS, LOGGING_LEVEL_ROOT, LOGGING_LEVEL_SCHED_SERVER, SCHED_AUTH, SCHED_GRPC_TLS (+7 more)

### Community 85 - "main"
Cohesion: 0.18
Nodes (5): Cliente, main(), marcar_mallas_compartidas(), resumen(), urls_de_programas()

### Community 87 - "CourseId"
Cohesion: 0.09
Nodes (10): Snapshot, Course, CourseId, EnrollmentRules, Experiment, Progress, Setup, Offer (+2 more)

### Community 88 - "Summary"
Cohesion: 0.20
Nodes (3): Descriptive, Summary, BootstrapTest

### Community 90 - "benchmarks README"
Cohesion: 0.11
Nodes (16): benchmarks (microbenchmarks JMH), BacktrackingBenchmark, CatalogLookupBenchmark, ExportSolverCases (herramienta de comparación con Rust), JMH, JwtVerifyBenchmark, SolverComparisonBenchmark, JwtAuthFilter (adapters/gateway-http) (+8 more)

### Community 91 - "docker compose (3)"
Cohesion: 0.14
Nodes (14): labels, traefik.enable, traefik.http.middlewares.engine-bodylimit.buffering.maxrequestbodybytes, traefik.http.middlewares.engine-bodylimit.buffering.memrequestbodybytes, traefik.http.middlewares.engine-inflight.inflightreq.amount, traefik.http.middlewares.engine-inflight.inflightreq.sourcecriterion.ipstrategy.depth, traefik.http.middlewares.engine-ratelimit.ratelimit.average, traefik.http.middlewares.engine-ratelimit.ratelimit.burst (+6 more)

### Community 92 - "PortException"
Cohesion: 0.31
Nodes (5): PortFailure, PortException, Kind, INVALID_DATA, UNAVAILABLE

### Community 93 - "leer_caja"
Cohesion: 0.15
Nodes (6): es_coherente(), es_coherente_basico(), leer_caja(), leer_pie(), ordenar_enteros(), ordenar_por_filas()

### Community 95 - "SensitivityRunner"
Cohesion: 0.20
Nodes (6): SensitivityCli, Outcome, SensitivityMarkdown, SensitivityRunner, Replicas, Row

### Community 96 - "warmup-summary.py"
Cohesion: 0.21
Nodes (7): limites_columnas(), normalizar_escala(), fmt(), load_run(), cum(), jit_between(), main()

### Community 97 - "Export Solver Cases"
Cohesion: 0.18
Nodes (4): ExportSolverCases, Case, BacktrackingSolver, BacktrackingSolverTest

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
Nodes (64): active_run(), blocking_for_demo(), blocking_for_tests(), busy_ports(), cached_containers(), catalog_info(), classify(), compose_cmd() (+56 more)

### Community 106 - "prometheus (2)"
Cohesion: 0.17
Nodes (11): apiVersion, datasources, access, editable, isDefault, jsonData, name, type (+3 more)

### Community 107 - "rules"
Cohesion: 0.17
Nodes (11): summary, groups, name, rules, severity, alert, annotations, expr (+3 more)

### Community 108 - "ADR 0009 Tiempo maximo de la busqueda"
Cohesion: 0.07
Nodes (43): CONTRIBUTING guide, ADR process (Propuesto -> Aceptado, dated notes), Conventional Commits convention, gRPC proto compatibility rules (v1 vs v2), JaCoCo coverage thresholds for domain, solver, application, Testing policy (JUnit 5, Testcontainers, Docker-optional), ADR 0000: plantilla, ADR 0006: mejores combinaciones con ramificación y poda (+35 more)

### Community 109 - "Laboratorio de pruebas"
Cohesion: 0.20
Nodes (9): Laboratorio de pruebas, lab/app.py (página Streamlit), Dependencias del laboratorio (streamlit, pytest), pytest==9.2.0, streamlit==1.68.0, DOCKER_GID, HOST_GID, HOST_UID (+1 more)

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
Cohesion: 0.15
Nodes (6): Role, ALL, INGEST, QUERY, WarmupSettings, WarmupSettingsTest

### Community 117 - "run-demo.sh"
Cohesion: 0.70
Nodes (4): fail(), port_busy(), say(), run-demo.sh script

### Community 119 - "Importador de planes de estudio del ITM (prototipo)"
Cohesion: 0.17
Nodes (11): Cómo lee el PDF, Cómo se ejecuta, De dónde salen los datos, Importador de planes de estudio del ITM (prototipo), Limitaciones, Por qué hay un certificado extra, Qué cambió para pasar de 21 a 35 validados, Qué trae `planes.json` (+3 more)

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

### Community 126 - "Analysis.java"
Cohesion: 0.15
Nodes (4): Alternative, GREATER, LESS, TWO_SIDED

### Community 129 - "gateway-http adapter (HTTP student API)"
Cohesion: 0.06
Nodes (41): CombinationsController and AlternativesController, ExportJwtVectorsTest (Rust comparison tool), RequestIdFilter, BodySizeLimitFilter, AppSecurityHeadersFilter, gateway-http adapter (HTTP student API), HealthController (/health, /ready), JwtAuthFilter / JwtVerifier / PublicKeys, Demo web client page (Asistente de horarios), Avoid-slots grid (franjas a evitar) (+33 more)

### Community 130 - "Pair"
Cohesion: 0.29
Nodes (4): PairedResults, Observation, Pair, AnalysisTest

### Community 132 - "run"
Cohesion: 0.33
Nodes (8): ENGINE_CPUS, MAX_COMBINATIONS, NATS_CPUS, record_environment(), run_k6(), sample(), run.sh script, wait_http()

### Community 133 - "Conceptos base"
Cohesion: 0.12
Nodes (45): gateway-http README, adapters README, application README, ADR 0001: arquitectura hexagonal con un módulo Maven por capa, ADR 0002: la institución empuja todos los datos, Adaptadores grpc-catalog y grpc-events (LoadCatalog, SyncChanges), ADR 0003: réplica en memoria del catálogo, Eventos SeatsChanged, SectionUpserted, SectionRemoved (+37 more)

### Community 134 - "Main (comandos del simulador)"
Cohesion: 0.08
Nodes (27): Camino A: simulación en memoria, Camino B: sistema completo con Docker, Camino C: desarrollo local, Cliente web de demostración (/app/), Variables de configuración SCHED_*, Guía para Kubernetes (probes, HPA), Observabilidad: Prometheus, Grafana y cAdvisor, Seguridad: JWT EdDSA y mTLS (+19 more)

### Community 135 - "java.util.SplittableRandom"
Cohesion: 0.10
Nodes (9): Curriculum, OfferParams, ShiftWeights, OfferGenerator, ProfileGenerator, Shift, MANANA, NOCHE (+1 more)

### Community 136 - "test app"
Cohesion: 0.13
Nodes (6): fake_finished_run(), sandbox(), test_experiment_tab_marks_variant_runs(), test_experiment_tab_shows_results_of_a_finished_run(), test_history_tab_delete_needs_the_confirmation_checkbox(), test_history_tab_lists_runs_and_compares_experiments()

### Community 138 - "profile-breakdown.py"
Cohesion: 0.35
Nodes (8): alloc(), classify(), classify_frame(), cpu(), frame_name(), own_methods(), read(), thread_category()

### Community 139 - "Search"
Cohesion: 0.42
Nodes (3): Search, Point, Result

### Community 140 - "docker compose.pico (3)"
Cohesion: 0.57
Nodes (8): labels, labels, labels, traefik.enable, traefik.http.routers.engine.entrypoints, traefik.http.routers.engine.rule, traefik.http.services.engine.loadbalancer.server.port, labels

### Community 141 - "overflow run"
Cohesion: 0.39
Nodes (6): LC_ALL, poll_start(), overflow-run.sh script, sleep_until_ms(), snap(), wait_until()

### Community 142 - "Analysis"
Cohesion: 0.31
Nodes (6): Analysis, ClashCheck, Params, Result, SubgroupRow, Validity

### Community 143 - "docker compose (7)"
Cohesion: 0.25
Nodes (8): replicas, depends_on, deploy, image, pull_policy, restart, volumes, engine

### Community 144 - "docker compose (8)"
Cohesion: 0.25
Nodes (8): depends_on, entrypoint, image, ports, profiles, restart, volumes, grafana

### Community 147 - ".load"
Cohesion: 0.42
Nodes (3): SuggestAlternativesPropertiesTest, Eval, Scenario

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

### Community 157 - "Experimento pareado reactivo (A) vs asistido (B)"
Cohesion: 0.22
Nodes (9): Análisis estadístico (analyze), Calibración del flujo A con la consulta, Condición A: reactiva (línea base), Condición B: asistida por el motor, Experimento pareado reactivo (A) vs asistido (B), Heterogeneidad entre estudiantes, Oferta sintética estilo ITM, Plataforma simulada (+1 more)

### Community 158 - "generate"
Cohesion: 0.53
Nodes (4): issue(), new_key(), generate.sh script, setup-dev.sh script

### Community 159 - "docker compose (10)"
Cohesion: 0.33
Nodes (6): command, image, profiles, restart, volumes, cadvisor

### Community 160 - "docker compose (11)"
Cohesion: 0.33
Nodes (6): command, image, ports, restart, volumes, lb

### Community 161 - "AuthMode"
Cohesion: 0.29
Nodes (4): AuthMode, JWT, NONE, AuthModeTest

### Community 162 - "conceptos base (2)"
Cohesion: 0.33
Nodes (5): Docker y Docker Compose, Healthcheck y sondas (/health, /ready), Kubernetes (solo guia), Recolector de basura Serial, Traefik (balanceador con limites)

### Community 166 - "Condition"
Cohesion: 0.33
Nodes (3): Condition, ASSISTED, REACTIVE

### Community 168 - "cpu"
Cohesion: 1.00
Nodes (3): CPU usage vs load chart (Uso de CPU segun la carga), Java CPU series: ~50% at 1000 rps rising to 120% at 8000 rps, Container CPU limit of 2 cores (200%)

### Community 184 - "0013-filtros-estrictos-del-estudiante.md"
Cohesion: 0.33
Nodes (5): 0013. Aplicar filtros estrictos del estudiante (jornada, sede y franjas) antes de buscar, Alternativas consideradas, Consecuencias, Contexto, Decisión

### Community 186 - "SDK como agente instalado en la universidad (sdk/)"
Cohesion: 0.40
Nodes (3): Contrato proto/ (institution/v1), Detección de cambios por consulta periódica (v1), Puertos del SDK: FuenteAcademica, Motor, EstadoLocal

## Knowledge Gaps
- **178 isolated node(s):** `DUPLICATE`, `NEXT`, `DOCKER_GID`, `HOST_GID`, `HOST_UID` (+173 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 1006 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **61 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `Módulo domain` connect `Conceptos base` to `ADR 0009 Tiempo maximo de la busqueda`, `Main (comandos del simulador)`, `EngineEndToEndTest.java`?**
  _High betweenness centrality (0.084) - this node is a cross-community bridge._
- **Are the 26 inferred relationships involving `CourseId` (e.g. with `.engine()` and `.section()`) actually correct?**
  _`CourseId` has 26 INFERRED edges - model-reasoned connections that need verification._
- **What connects `DUPLICATE`, `NEXT`, `DOCKER_GID` to the rest of the system?**
  _178 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `history.py` be split into smaller, more focused modules?**
  _Cohesion score 0.050793650793650794 - nodes in this community are weakly interconnected._
- **Why does `Section` connect `Convert` to `.identifiersRejectNullCompareByValueAndPrintTheirValue`, `TimeSlot`, `JetStreamIntegrationTest`, `CatalogReplica`, `java.util.SplittableRandom`, `list`, `EngineEndToEndTest.java`, `SectionSeats`, `.load`, `Pruebas de filtros y arquitectura`, `CombinationsController`, `Solver y propiedades`, `Scenario.java`, `ForwardCheckingSolver`, `Forward Checking Solver`, `LogConfidentialityTest.java`, `.execute`, `JwtVerifyBenchmark.java`, `IngestGrpcMutualTlsTest`, `AssistedStudent`, `ProfileGeneratorTest`, `ExportRequestCasesTest.java`, `Forward Checking Solver Test`, `Slot Bitmaps Test`, `.combinations`, `Schedule`, `StudentFilters`, `CourseId`, `IngestReliabilityTest`, `Export Solver Cases`, `Time Limit Test`?**
  _High betweenness centrality (0.065) - this node is a cross-community bridge._
- **Are the 30 inferred relationships involving `SectionId` (e.g. with `.engine()` and `.section()`) actually correct?**
  _`SectionId` has 30 INFERRED edges - model-reasoned connections that need verification._
- **Should `TimeSlot` be split into smaller, more focused modules?**
  _Cohesion score 0.09261261261261261 - nodes in this community are weakly interconnected._