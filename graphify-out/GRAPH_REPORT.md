# Graph Report - scheduling-engine-java  (2026-12-05)

## Corpus Check
- 424 files · ~360,394 words
- Verdict: corpus is large enough that graph structure adds value.
- Unclassified: 73 file(s) not represented in the graph (top: .csv 44, .log 10, (none) 6)

## Summary
- 5029 nodes · 14938 edges · 216 communities (141 shown, 75 thin omitted)
- Extraction: 92% EXTRACTED · 8% INFERRED · 0% AMBIGUOUS · INFERRED: 1221 edges (avg confidence: 0.85)
- Token cost: 815,147 input · 0 output

## Graph Freshness
- Built from commit: `54994832`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- CourseId
- history.py
- list
- ExperimentConfig
- Search
- CatalogFollower.java
- subprocess
- Cliente web /app
- import_planes.py
- sched.proto.institution.v1.SyncStatus
- LectorIncrementalTest
- Lab: corrida en vivo
- Calibration
- Results
- .AssistedStudent
- Verificador JWT
- Scripts k6
- Documentos de calidad y ADR
- Catalog
- Experimento y flujos A/B
- re
- scenarios.py
- Compose de observación
- semilla.py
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
- GenerateCombinations
- ForwardCheckingSolver
- TestPki.java
- run pico
- Engine Metrics
- org.springframework.http.ResponseEntity
- sched.domain.CourseId
- JwtVerifyBenchmark.java
- Outcome
- pytest
- Body Size Limit Filter
- IngestGrpcMutualTlsTest
- AssistedStudent
- .alternatives
- Universidad simulada
- InvalidRequestException
- .execute
- docker compose
- prometheus
- prometheus bench
- .write
- Architecture Test
- docker compose (2)
- JwtVerifier
- HttpLayerTest
- Forward Checking Solver Test
- Preferences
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
- .runCondition
- Override
- Analysis
- benchmarks README
- docker compose (3)
- .execute
- environment
- IngestReliabilityTest
- .run
- EngineEndToEndTest.java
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
- Conceptos base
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
- Descriptive
- SeatStream
- Alternative
- StudentFiltersUseCasesTest
- gateway-http adapter (HTTP student API)
- SincronizadorTest
- NatsConnector.java
- run
- CONTRIBUTING guide
- Módulo domain
- .prepare
- test app
- StudentFiltersHttpTest
- overflow-summary.py
- MainHypothesis
- docker compose.pico (3)
- overflow run
- results.py
- docker compose (7)
- docker compose (8)
- AnalysisReport
- main.py
- jakarta.servlet.http.HttpServletRequest
- tokens.py
- docker compose.pico (4)
- docker compose.pico (5)
- docker compose.pico (6)
- docker compose.pico (7)
- docker compose (9)
- .desde
- LatencyProbe.java
- docker compose.pico (8)
- Simulador e institución simulada
- generate
- docker compose (10)
- deploy (despliegue local con Docker Compose)
- SectionCost
- conceptos base (2)
- run-experiment.sh
- E1: un grupo recomendado se llena durante el pico
- Analysis.java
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
- 0014. Construir una universidad simulada y desarrollar el SDK contra ella
- EstadoArchivo
- E2: una busqueda que explota
- prometheus
- .slot
- Check
- university/start.sh
- RequestIdFilterTest
- .parse
- .exceeds
- EventStream
- BacktrackingSolver
- .of
- sdk/start.sh
- .main
- FuentePostgres.java
- Mediciones del SDK sobre la base de la universidad
- GrpcCredentials
- 0013. Aplicar filtros estrictos del estudiante (jornada, sede y franjas) antes de buscar
- StreamObserver<>
- StreamObserver<>
- Anclas firmes (demanda, catalogo, busqueda, sistema academico, otras universidades)
- sandbox
- Alternativa (POST /alternatives, distancia)

## God Nodes (most connected - your core abstractions)
1. `CourseId` - 168 edges
2. `Section` - 157 edges
3. `SectionId` - 152 edges
4. `SectionSeats` - 87 edges
5. `ExperimentConfig` - 81 edges
6. `CatalogReplica` - 78 edges
7. `TimeSlot` - 66 edges
8. `EnrollmentRules` - 59 edges
9. `Weekday` - 58 edges
10. `ForwardCheckingSolver` - 57 edges

## Surprising Connections (you probably didn't know these)
- `2. CPU y memoria por solicitud a 3.000/s` --references--> `ForwardCheckingSolver`  [INFERRED]
  bench/results/perfil-materias-reales.md → solver/src/main/java/sched/solver/ForwardCheckingSolver.java
- `6. Propuestas ordenadas` --references--> `SectionId`  [INFERRED]
  bench/results/perfil-materias-reales.md → domain/src/main/java/sched/domain/SectionId.java
- `6. Propuestas ordenadas` --references--> `BacktrackingSolver`  [INFERRED]
  bench/results/perfil-materias-reales.md → solver/src/main/java/sched/solver/BacktrackingSolver.java
- `6. Propuestas ordenadas` --references--> `ForwardCheckingSolver`  [INFERRED]
  bench/results/perfil-materias-reales.md → solver/src/main/java/sched/solver/ForwardCheckingSolver.java
- `Qué lee` --references--> `course_id()`  [INFERRED]
  sdk/README.md → bench/generate_scenario.py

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

## Communities (216 total, 75 thin omitted)

### Community 0 - "CourseId"
Cohesion: 0.05
Nodes (21): HealthControllerTest, Snapshot, GenerateCombinationsTest, IngestUseCasesTest, SuggestAlternativesPropertiesTest, Eval, Scenario, SectionUpserted (+13 more)

### Community 1 - "history.py"
Cohesion: 0.06
Nodes (52): all_runs(), base_folder(), clean_note(), compare_experiments(), config_diff(), delete_run(), describe_experiment(), describe_load() (+44 more)

### Community 3 - "ExperimentConfig"
Cohesion: 0.07
Nodes (19): ExperimentConfig, ArrivalParams, BehaviorParams, Dist, EngineParams, PlatformParams, PopulationParams, TimeParams (+11 more)

### Community 4 - "Search"
Cohesion: 0.16
Nodes (5): ParameterSpace, ParamSpec, Search, Point, Result

### Community 5 - "CatalogFollower.java"
Cohesion: 0.06
Nodes (6): CatalogFollower, SnapshotBuffer, Convert, ConversionException, ConvertTest, Scenario

### Community 6 - "subprocess"
Cohesion: 0.07
Nodes (23): line(), load(), pct(), test_cli_rejects_inconsistent_total(), csv_row_count(), main(), muestrear_cpu(), psql() (+15 more)

### Community 7 - "Cliente web /app"
Cohesion: 0.07
Nodes (67): base64UrlToText(), buildAlternativesRequest(), buildCombinationsRequest(), callEngine(), cellKey(), cellsToAvoid, cellsToWindows(), conflictsText() (+59 more)

### Community 8 - "import_planes.py"
Cohesion: 0.08
Nodes (50): es_coherente(), es_coherente_basico(), leer_caja(), leer_pie(), ordenar_enteros(), ordenar_por_filas(), caja(), _con_total() (+42 more)

### Community 10 - "LectorIncrementalTest"
Cohesion: 0.11
Nodes (10): LectorIncremental, OrigenIncremental, Huellas, LecturaCambios, LecturaCompleta, LectorIncrementalTest, BaseFalsa, Reloj (+2 more)

### Community 11 - "Lab: corrida en vivo"
Cohesion: 0.05
Nodes (49): live_panel(), show_live(), bench/run-pico.sh (usado por el laboratorio), active_run(), build_env(), busy_ports(), cleanup_containers(), cpu_warning() (+41 more)

### Community 12 - "Calibration"
Cohesion: 0.13
Nodes (9): Calibrator, Sensitivity, Fit, Objective, Calibration, Category, CalibrationReport, Comparison (+1 more)

### Community 13 - "Results"
Cohesion: 0.15
Nodes (3): median(), mem_mib(), Results

### Community 14 - ".AssistedStudent"
Cohesion: 0.15
Nodes (3): Popularity, Seeds, Tally

### Community 15 - "Verificador JWT"
Cohesion: 0.16
Nodes (3): Settings, JwtVerifierTest, TestTokens

### Community 16 - "Scripts k6"
Cohesion: 0.05
Nodes (34): options, ALT_SHARE, alts, combos, DOWN, drain, drainedAt, E1_SAMPLE (+26 more)

### Community 17 - "Documentos de calidad y ADR"
Cohesion: 0.09
Nodes (25): ADR 0008 grupos llenos en el pico de matricula (E1), ADR 0009 tiempo maximo de la busqueda (E2), ADR 0010 deteccion de cambios en el SDK (E3), ADR 0011 repartir la demanda entre grupos (E4), Escenarios de calidad E1 a E5, Backtracking, CSP problema de satisfaccion de restricciones, Forward checking (+17 more)

### Community 18 - "Catalog"
Cohesion: 0.05
Nodes (20): JetStreamCatalogLog, JetStreamIntegrationTest, Instance, Recorder, PortFailure, SequenceGap, Reader, Admission (+12 more)

### Community 19 - "Experimento y flujos A/B"
Cohesion: 0.07
Nodes (31): docs/simulador.md, Calibración del flujo A con la consulta a estudiantes, base.json, calibrated.json, Flujo A (reactivo), Flujo B (asistido, sin datos empíricos), Piso de ruido (n=135), Parámetros no identificables (+23 more)

### Community 20 - "re"
Cohesion: 0.05
Nodes (30): agrupar(), columna_de(), encontrar_encabezados(), encontrar_enlace_malla(), encontrar_inicio_propedeutico(), encontrar_pie(), encontrar_total_programa(), es_entero() (+22 more)

### Community 21 - "scenarios.py"
Cohesion: 0.13
Nodes (20): default_semester_counts(), generate(), list_scenarios(), load(), new_id(), plans_info(), ScenarioConfig, ScenarioInfo (+12 more)

### Community 22 - "Compose de observación"
Cohesion: 0.05
Nodes (36): command, container_name, cpuset, image, volumes, GF_ANALYTICS_CHECK_FOR_PLUGIN_UPDATES, GF_ANALYTICS_CHECK_FOR_UPDATES, GF_ANALYTICS_FEEDBACK_LINKS_ENABLED (+28 more)

### Community 23 - "semilla.py"
Cohesion: 0.22
Nodes (8): _bench(), cargar(), _generador(), generar(), _hhmm(), jornada(), _nombres_asignaturas(), planes_por_defecto()

### Community 24 - "Compose del laboratorio"
Cohesion: 0.05
Nodes (36): GID, UID, args, context, LAB_REPO_DIR, STREAMLIT_BROWSER_GATHER_USAGE_STATS, STREAMLIT_SERVER_ADDRESS, STREAMLIT_SERVER_FILE_WATCHER_TYPE (+28 more)

### Community 25 - "test_generate_scenario.py"
Cohesion: 0.07
Nodes (46): canonical_name(), fit_credits(), hhmm(), itm(), avoid_for(), worst(), parse_capacities(), parse_pairs() (+38 more)

### Community 26 - "JwtAuthFilter.java"
Cohesion: 0.17
Nodes (3): InvalidTokenException, JwtAuthFilter, RequestIdFilter

### Community 27 - "Pruebas de filtros y arquitectura"
Cohesion: 0.11
Nodes (4): AppSecurityHeadersFilterTest, ArchitectureTest, FuentePostgresTest, HttpMetricsFilterTest

### Community 28 - "CI de GitHub Actions"
Cohesion: 0.06
Nodes (33): name, runs-on, steps, concurrency, cancel-in-progress, group, name, runs-on (+25 more)

### Community 29 - "Exportador de casos HTTP"
Cohesion: 0.17
Nodes (5): ExportRequestCasesTest, Cases, Catalog, Profile, Req

### Community 30 - "CombinationsController"
Cohesion: 0.18
Nodes (8): AlternativesRequestDto, CombinationsController, CombinationsResponse, ScheduleDto, SectionDto, SlotDto, StudentContextDto, CombinationsControllerTest

### Community 31 - "CatalogReplica"
Cohesion: 0.07
Nodes (32): CatalogGrpcService, InMemoryCatalogLog, AppException, CatalogUnavailable, ApplyLogEntry, CatalogLogEntry, Change, CatalogReplica (+24 more)

### Community 32 - "Razones de rechazo JWT"
Cohesion: 0.09
Nodes (13): Reason, AUDIENCE, BAD_SIGNATURE, EXPIRED, ISSUER, LIFETIME, MALFORMED, MISSING_CLAIM (+5 more)

### Community 33 - "Solver y propiedades"
Cohesion: 0.18
Nodes (3): Solver, Problem, SolverPropertiesTest

### Community 34 - "StudentResult"
Cohesion: 0.12
Nodes (5): Result, ExperimentCli, ResultRow, ResultsCsv, StudentResult

### Community 35 - "streamlit"
Cohesion: 0.06
Nodes (40): number(), show_preview(), show_results(), fmt_eta(), glossary(), live_panel(), render(), run_label() (+32 more)

### Community 39 - ".run"
Cohesion: 0.14
Nodes (4): DevAuth, Main, Cli, DevAuthTest

### Community 40 - "Gráficas de bench"
Cohesion: 0.19
Nodes (16): cpu_chart(), end_label(), es_num(), hbars(), latency_chart(), legend(), line_series(), main() (+8 more)

### Community 41 - "crear_app"
Cohesion: 0.07
Nodes (30): Config, desde_entorno(), crear_app(), admin_borrar(), admin_cambiar(), admin_crear(), admin_creditos(), admin_tope() (+22 more)

### Community 42 - "io.grpc.stub.StreamObserver"
Cohesion: 0.22
Nodes (4): CatalogEventsServiceGrpc.CatalogEventsServiceImplBase, StreamObserver<>, CatalogServiceGrpc.CatalogServiceImplBase, StreamObserver<>

### Community 43 - "Compose de bench"
Cohesion: 0.08
Nodes (23): context, LOGGING_LEVEL_ROOT, LOGGING_LEVEL_SCHED_SERVER, SCHED_AUTH, SCHED_GRPC_TLS, SCHED_MAX_COMBINATIONS, SCHED_NATS_URL, SCHED_ROLE (+15 more)

### Community 44 - "experiments.py"
Cohesion: 0.07
Nodes (56): form(), show_analysis(), show_results(), active_run(), analysis_markdown(), analysis_summary(), build_config(), calibrated_semester_weights() (+48 more)

### Community 45 - "Forward Checking Solver"
Cohesion: 0.15
Nodes (3): Budget, Entry, Search

### Community 46 - "GenerateCombinations"
Cohesion: 0.10
Nodes (7): HttpExceptionHandler, GenerateCombinations, Snapshot, SuggestAlternatives, Scored, SearchResult, Solver

### Community 48 - "ForwardCheckingSolver"
Cohesion: 0.10
Nodes (4): SyncLost, ReadinessTest, WarmupTest, Solver

### Community 50 - "run pico"
Cohesion: 0.11
Nodes (16): check_port(), data_file(), ENGINE1_CPUS, ENGINE2_CPUS, ENGINE3_CPUS, GRAFANA_PORT, LB_CPUS, NATS_CPUS (+8 more)

### Community 51 - "Engine Metrics"
Cohesion: 0.13
Nodes (9): IngestOutcome, APPLIED, DUPLICATE, FAILED, GAP, Operation, ALTERNATIVES, COMBINATIONS (+1 more)

### Community 52 - "org.springframework.http.ResponseEntity"
Cohesion: 0.11
Nodes (6): CreditLimitErrorDto, InvalidRequestDto, HealthController, HttpErrors, CreditLimitExceeded, InvalidSelection

### Community 53 - "sched.domain.CourseId"
Cohesion: 0.17
Nodes (14): Alternatives, Alternative, Change, Choice, Clash, Conflicts, Reason, CLASH (+6 more)

### Community 54 - "JwtVerifyBenchmark.java"
Cohesion: 0.14
Nodes (3): BacktrackingBenchmark, CatalogLookupBenchmark, JwtVerifyBenchmark

### Community 55 - "Outcome"
Cohesion: 0.17
Nodes (4): CalibrationCli, CalibrationMarkdown, Outcome, CalibratorTest

### Community 56 - "pytest"
Cohesion: 0.08
Nodes (14): b64(), main(), token(), demo_is_off(), cfg(), _docker(), llave_pem(), pg_conninfo() (+6 more)

### Community 57 - "Body Size Limit Filter"
Cohesion: 0.12
Nodes (4): BodySizeLimitFilter, Counting, Limited, BodyTooLargeException

### Community 58 - "IngestGrpcMutualTlsTest"
Cohesion: 0.18
Nodes (3): IngestGrpcServer, IngestGrpcMutualTlsTest, Pem

### Community 59 - "AssistedStudent"
Cohesion: 0.09
Nodes (10): AssistedStudent, EngineBridge, Answer, Platform, Outcome, ACCEPTED, CLASH, FULL (+2 more)

### Community 60 - ".alternatives"
Cohesion: 0.25
Nodes (8): AlternativesController, AlternativeDto, AlternativesResponse, ChangeDto, ChoiceDto, ClashDto, ConflictsDto, AlternativesControllerTest

### Community 61 - "Universidad simulada"
Cohesion: 0.08
Nodes (26): ascii_slug(), course_id(), Con Docker (la demo completa), Configuración, Cómo ejecutarlo, Cómo está hecho, Detección de cambios: modo `incremental` y modo `completa`, En su máquina (+18 more)

### Community 62 - "InvalidRequestException"
Cohesion: 0.22
Nodes (5): InvalidRequestException, RequestIdentity, RequestLimits, RequestValidation, VerifiedStudent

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
Cohesion: 0.16
Nodes (4): JwtVerifier, Claims, WarmupTokens, WarmupTokensTest

### Community 73 - "Preferences"
Cohesion: 0.11
Nodes (15): 1. Qué se corrió y cómo reproducirlo, 2. CPU y memoria por solicitud a 3.000/s, 3. Dónde se va el tiempo del solver, 4.1 En el motor durante el pico (`pico_r1_t8000_prom_engine1.txt`, métricas `sched_search_*`), 4.2 Sin red, con el mismo solver y configuración (150 ms, 5 resultados; ~34.500 solicitudes por escenario), 4.3 El árbol sí puede crecer (cola, no promedio), 4. Esfuerzo de búsqueda medido directamente, 5. ¿Es realista que un curso tenga hasta 100 grupos? (+7 more)

### Community 75 - "environment"
Cohesion: 0.06
Nodes (38): build, depends_on, environment, healthcheck, image, ports, user, volumes (+30 more)

### Community 76 - "POST /combinations"
Cohesion: 0.18
Nodes (10): SCHED_SEARCH_TIMEOUT_MS (150 ms por defecto), SearchResult y bandera complete, Problem.timeLimit y solvers (ForwardCheckingSolver, BacktrackingSolver), Autenticacion con token JWT EdDSA, avoid como restriccion suave y penalizacion, Campo complete de la respuesta, Limites de la solicitud (SCHED_MAX_*), POST /alternatives (+2 more)

### Community 78 - "Sincronizador"
Cohesion: 0.07
Nodes (10): EstadoLocal, FuenteAcademica, InfoLectura, Motor, CargaRechazada, Reloj, RelojReal, Retroceso (+2 more)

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

### Community 87 - ".runCondition"
Cohesion: 0.10
Nodes (9): Condition, ASSISTED, REACTIVE, EventQueue, Event, Progress, Profile, ProfileGenerator (+1 more)

### Community 88 - "Override"
Cohesion: 0.07
Nodes (12): MotorGrpc, Canal, StreamObserver<>, Fin, StreamObserver<>, CanalDeCambios, RespuestaMotor, Ack (+4 more)

### Community 89 - "Analysis"
Cohesion: 0.26
Nodes (7): Analysis, ClashCheck, Params, Result, SubgroupRow, Validity, AnalysisCli

### Community 90 - "benchmarks README"
Cohesion: 0.11
Nodes (16): benchmarks (microbenchmarks JMH), BacktrackingBenchmark, CatalogLookupBenchmark, ExportSolverCases (herramienta de comparación con Rust), JMH, JwtVerifyBenchmark, SolverComparisonBenchmark, JwtAuthFilter (adapters/gateway-http) (+8 more)

### Community 91 - "docker compose (3)"
Cohesion: 0.13
Nodes (15): labels, sched.stack, traefik.enable, traefik.http.middlewares.engine-bodylimit.buffering.maxrequestbodybytes, traefik.http.middlewares.engine-bodylimit.buffering.memrequestbodybytes, traefik.http.middlewares.engine-inflight.inflightreq.amount, traefik.http.middlewares.engine-inflight.inflightreq.sourcecriterion.ipstrategy.depth, traefik.http.middlewares.engine-ratelimit.ratelimit.average (+7 more)

### Community 93 - "environment"
Cohesion: 0.06
Nodes (33): context, target, SDK_DB_CLAVE, SDK_DB_URL, SDK_DB_USUARIO, SDK_DETECCION, SDK_INTERVALO_MS, SDK_LECTURA_COMPLETA_CADA_MS (+25 more)

### Community 95 - ".run"
Cohesion: 0.21
Nodes (5): SeatStorm, Result, Sender, SeatStormTest, Sent

### Community 96 - "EngineEndToEndTest.java"
Cohesion: 0.04
Nodes (5): StreamObserver<>, CanalCaido, FuenteNoDisponible, MotorNoDisponible, Main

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
Nodes (66): active_run(), blocking_for_demo(), blocking_for_tests(), busy_ports(), cached_containers(), catalog_info(), classify(), compose_cmd() (+58 more)

### Community 106 - "prometheus (2)"
Cohesion: 0.17
Nodes (11): apiVersion, datasources, access, editable, isDefault, jsonData, name, type (+3 more)

### Community 107 - "rules"
Cohesion: 0.17
Nodes (11): summary, groups, name, rules, severity, alert, annotations, expr (+3 more)

### Community 108 - "Conceptos base"
Cohesion: 0.15
Nodes (43): gateway-http README, adapters README, ADR 0002: la institución empuja todos los datos, Adaptadores grpc-catalog y grpc-events (LoadCatalog, SyncChanges), ADR 0003: réplica en memoria del catálogo, Eventos SeatsChanged, SectionUpserted, SectionRemoved, ADR 0004: contexto del estudiante en token firmado, ADR 0005: historial compartido en NATS JetStream (+35 more)

### Community 109 - "Laboratorio de pruebas"
Cohesion: 0.17
Nodes (11): Cómo lee el PDF, Cómo se ejecuta, De dónde salen los datos, Importador de planes de estudio del ITM (prototipo), Limitaciones, Por qué hay un certificado extra, Quién usa `planes.json`, Qué cambió para pasar de 21 a 35 validados (+3 more)

### Community 112 - "services"
Cohesion: 0.29
Nodes (6): ports, ports, name, services, ingest, lb

### Community 113 - "bench README (load test)"
Cohesion: 0.06
Nodes (42): bench README (load test), async-profiler, Controlled conditions (fixed seed, pinned cores, 3 reps), Quality scenarios E1 and E2, generate_scenario.py (--profile itm), ITM data profile (24 programs x 9 semesters, 29,755 students), k6 load generator, load-pico.js (ramping-arrival-rate) (+34 more)

### Community 114 - "Warmup"
Cohesion: 0.19
Nodes (5): Warmup, Report, WarmupCases, Case, WarmupMeters

### Community 115 - "0001 arquitectura hexagonal"
Cohesion: 0.18
Nodes (10): Módulos adapters/* (HTTP, gRPC, NATS, in-memory), Módulo application (casos de uso y puertos), Módulo domain (sched-domain), Módulo server (Spring Boot), Módulo solver (sched-solver), CatalogReplica, CatalogFollower y ApplyLogEntry, Puerto CatalogLog (JetStream y en memoria) (+2 more)

### Community 116 - "Role"
Cohesion: 0.10
Nodes (10): AuthMode, JWT, NONE, Role, ALL, INGEST, QUERY, WarmupSettings (+2 more)

### Community 117 - "run-demo.sh"
Cohesion: 0.70
Nodes (4): fail(), port_busy(), say(), run-demo.sh script

### Community 118 - "Cambio"
Cohesion: 0.12
Nodes (10): Cambio, GrupoActualizado, GrupoBorrado, Diferencias, Cambios, RecargaCompleta, Resultado, Franja (+2 more)

### Community 119 - "FotoCatalogo"
Cohesion: 0.17
Nodes (6): FotoCatalogo, EstadoFalso, FuenteFalsa, MotorFalso, CanalDeCambios, RelojFalso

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

### Community 126 - "Alternative"
Cohesion: 0.14
Nodes (6): Tests, Alternative, GREATER, LESS, TWO_SIDED, TestsTest

### Community 129 - "gateway-http adapter (HTTP student API)"
Cohesion: 0.06
Nodes (39): CombinationsController and AlternativesController, ExportJwtVectorsTest (Rust comparison tool), RequestIdFilter, BodySizeLimitFilter, AppSecurityHeadersFilter, gateway-http adapter (HTTP student API), HealthController (/health, /ready), JwtAuthFilter / JwtVerifier / PublicKeys, Demo web client page (Asistente de horarios), Avoid-slots grid (franjas a evitar) (+31 more)

### Community 130 - "SincronizadorTest"
Cohesion: 0.20
Nodes (5): Resumen, CuposCambiados, SincronizadorIncrementalTest, SincronizadorTest, Envio

### Community 132 - "run"
Cohesion: 0.33
Nodes (8): ENGINE_CPUS, MAX_COMBINATIONS, NATS_CPUS, record_environment(), run_k6(), sample(), run.sh script, wait_http()

### Community 133 - "CONTRIBUTING guide"
Cohesion: 0.08
Nodes (23): application README, EngineMetrics port, CPU per request breakdown (Tomcat/IO 41%, Spring MVC 11%, solver 7.5%), El repositorio, Grafo del proyecto (graphify), Instrucciones para Claude en este repositorio, CONTRIBUTING guide, ADR process (Propuesto -> Aceptado, dated notes) (+15 more)

### Community 134 - "Módulo domain"
Cohesion: 0.11
Nodes (20): Variables de configuración SCHED_*, Guía para Kubernetes (probes, HPA), Agente SDK, Ciclo de sincronización del SDK, Diferencias.entre (foto anterior vs actual a eventos), Puertos del SDK (FuenteAcademica, Motor, EstadoLocal), Módulo domain, Catalog (+12 more)

### Community 135 - ".prepare"
Cohesion: 0.08
Nodes (11): Curriculum, Experiment, Setup, OfferParams, ShiftWeights, OfferGenerator, Shift, MANANA (+3 more)

### Community 136 - "test app"
Cohesion: 0.14
Nodes (6): fake_finished_run(), sandbox(), test_experiment_tab_marks_variant_runs(), test_experiment_tab_shows_results_of_a_finished_run(), test_history_tab_delete_needs_the_confirmation_checkbox(), test_history_tab_lists_runs_and_compares_experiments()

### Community 138 - "overflow-summary.py"
Cohesion: 0.11
Nodes (9): prom(), alloc(), classify(), classify_frame(), cpu(), frame_name(), own_methods(), read() (+1 more)

### Community 139 - "MainHypothesis"
Cohesion: 0.28
Nodes (4): MainHypothesis, Normality, PairedComparison, Outcome

### Community 140 - "docker compose.pico (3)"
Cohesion: 0.56
Nodes (9): labels, labels, labels, sched.stack, traefik.enable, traefik.http.routers.engine.entrypoints, traefik.http.routers.engine.rule, traefik.http.services.engine.loadbalancer.server.port (+1 more)

### Community 141 - "overflow run"
Cohesion: 0.39
Nodes (6): LC_ALL, poll_start(), overflow-run.sh script, sleep_until_ms(), snap(), wait_until()

### Community 142 - "results.py"
Cohesion: 0.26
Nodes (8): _cpu_in_window(), report_markdown(), step_results(), _val(), k6_summary(), test_e2_fails_with_slow_p99_errors_or_dropped(), test_step_results_reads_k6_and_docker_stats(), test_steps_sorted_and_missing_files_tolerated()

### Community 143 - "docker compose (7)"
Cohesion: 0.25
Nodes (8): replicas, depends_on, deploy, image, pull_policy, restart, volumes, engine

### Community 144 - "docker compose (8)"
Cohesion: 0.25
Nodes (8): depends_on, entrypoint, image, ports, profiles, restart, volumes, grafana

### Community 146 - "main.py"
Cohesion: 0.06
Nodes (25): crear_rol_lector(), migrar(), main(), base(), mini(), entrar(), envejecer(), huellas() (+17 more)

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
Cohesion: 0.19
Nodes (6): Configuracion, ConfiguracionInvalida, Deteccion, COMPLETA, INCREMENTAL, ConfiguracionTest

### Community 156 - "docker compose.pico (8)"
Cohesion: 0.33
Nodes (6): cpuset, depends_on, image, mem_limit, pull_policy, engine1

### Community 157 - "Simulador e institución simulada"
Cohesion: 0.06
Nodes (36): Camino A: simulación en memoria, Camino B: sistema completo con Docker, Camino C: desarrollo local, Cliente web de demostración (/app/), Observabilidad: Prometheus, Grafana y cAdvisor, Seguridad: JWT EdDSA y mTLS, Simulador e institución simulada, Análisis estadístico (analyze) (+28 more)

### Community 158 - "generate"
Cohesion: 0.53
Nodes (4): issue(), new_key(), generate.sh script, setup-dev.sh script

### Community 159 - "docker compose (10)"
Cohesion: 0.33
Nodes (6): command, image, profiles, restart, volumes, cadvisor

### Community 160 - "deploy (despliegue local con Docker Compose)"
Cohesion: 0.18
Nodes (9): deploy (despliegue local con Docker Compose), docker-compose.yml del despliegue, NATS / JetStream, Perfil observability (Prometheus, Grafana, cAdvisor), setup-dev.sh (secretos y certificados), Traefik (balanceador), Traefik como balanceador (descartado nginx), Solución de problemas (+1 more)

### Community 162 - "conceptos base (2)"
Cohesion: 0.33
Nodes (5): Docker y Docker Compose, Healthcheck y sondas (/health, /ready), Kubernetes (solo guia), Recolector de basura Serial, Traefik (balanceador con limites)

### Community 165 - "E1: un grupo recomendado se llena durante el pico"
Cohesion: 0.22
Nodes (7): S1: grupo lleno deja de ofrecerse en 5 s, S3: leer el catalogo cuesta 200 ms de CPU de la base, S4: no se puede apartar un cupo, Puntos por atributo: adecuacion funcional 5; desempeno, compatibilidad, usabilidad 3, E1: un grupo recomendado se llena durante el pico, E3: el SDK detecta cambios sin cargar la base, E5: el motor no responde a tiempo

### Community 166 - "Analysis.java"
Cohesion: 0.33
Nodes (4): Summary, PairedResults, Observation, Pair

### Community 168 - "cpu"
Cohesion: 1.00
Nodes (3): CPU usage vs load chart (Uso de CPU segun la carga), Java CPU series: ~50% at 1000 rps rising to 120% at 8000 rps, Container CPU limit of 2 cores (200%)

### Community 183 - "io.grpc.ChannelCredentials"
Cohesion: 0.19
Nodes (3): StreamObserver<>, StreamObserver<>, StreamObserver<>

### Community 184 - "0014. Construir una universidad simulada y desarrollar el SDK contra ella"
Cohesion: 0.29
Nodes (7): 0014. Construir una universidad simulada y desarrollar el SDK contra ella, Alternativas consideradas, Consecuencias, Contexto, Decisión, Nota (2026-12-03): fase 2 hecha, Nota (2026-12-05): la universidad simulada ahora sirve para medir

### Community 186 - "E2: una busqueda que explota"
Cohesion: 0.20
Nodes (10): BacktrackingSolver, Casos de uso: GenerateCombinations, SuggestAlternatives, IngestCatalog, IngestCatalogEvent, ApplyLogEntry, CatalogReplica, Puerto EngineMetrics y MicrometerEngineMetrics, ForwardCheckingSolver, Observabilidad: metricas Prometheus, logs y confidencialidad, S2: motor dispone de 200 ms p99, S6: respuestas no garantizadas aceptables si se avisa (+2 more)

### Community 187 - "prometheus"
Cohesion: 0.25
Nodes (8): command, depends_on, image, ports, profiles, restart, volumes, prometheus

### Community 190 - "university/start.sh"
Cohesion: 0.47
Nodes (5): esperar_api(), HOST_GID, HOST_UID, preparar_env(), start.sh script

### Community 194 - "EventStream"
Cohesion: 0.22
Nodes (3): EventStream, StreamObserver<>, StreamObserver<>

### Community 200 - "FuentePostgres.java"
Cohesion: 0.10
Nodes (6): FuentePostgres, Lectura, ConstructorDeFoto, Acumulado, FilaGrupo, ConstructorDeFotoTest

### Community 203 - "Mediciones del SDK sobre la base de la universidad"
Cohesion: 0.33
Nodes (6): Límites de estas mediciones, Mediciones del SDK sobre la base de la universidad, Qué se concluye, Qué se midió y cómo, Resultados: universidad grande (`--estudiantes 30000`: unos 4 440 grupos y 6 988 franjas horarias), Resultados: universidad simulada de tamaño por defecto (1 871 grupos, 2 000 estudiantes)

### Community 205 - "0013. Aplicar filtros estrictos del estudiante (jornada, sede y franjas) antes de buscar"
Cohesion: 0.40
Nodes (5): 0013. Aplicar filtros estrictos del estudiante (jornada, sede y franjas) antes de buscar, Alternativas consideradas, Consecuencias, Contexto, Decisión

## Knowledge Gaps
- **183 isolated node(s):** `LC_ALL`, `INCREMENTAL`, `COMPLETA`, `DUPLICATE`, `NEXT` (+178 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 1218 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **75 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `Módulo domain` connect `Módulo domain` to `CatalogFollower.java`, `Conceptos base`, `CONTRIBUTING guide`?**
  _High betweenness centrality (0.098) - this node is a cross-community bridge._
- **Are the 28 inferred relationships involving `CourseId` (e.g. with `.engine()` and `.section()`) actually correct?**
  _`CourseId` has 28 INFERRED edges - model-reasoned connections that need verification._
- **What connects `LC_ALL`, `INCREMENTAL`, `COMPLETA` to the rest of the system?**
  _183 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `CourseId` be split into smaller, more focused modules?**
  _Cohesion score 0.04556664709336465 - nodes in this community are weakly interconnected._
- **Why does `Section` connect `CourseId` to `list`, `CatalogFollower.java`, `.prepare`, `.AssistedStudent`, `Catalog`, `CombinationsController`, `CatalogReplica`, `Solver y propiedades`, `SectionCost`, `Forward Checking Solver`, `GenerateCombinations`, `ExportRequestCasesTest.java`, `ForwardCheckingSolver`, `sched.domain.CourseId`, `JwtVerifyBenchmark.java`, `IngestGrpcMutualTlsTest`, `AssistedStudent`, `.execute`, `.write`, `.of`, `BacktrackingSolver`, `Forward Checking Solver Test`, `Preferences`, `Schedule`, `Warmup End To End Test`, `StudentFilters`, `.runCondition`, `EngineEndToEndTest.java`, `Export Solver Cases`, `Time Limit Test`?**
  _High betweenness centrality (0.037) - this node is a cross-community bridge._
- **Are the 32 inferred relationships involving `SectionId` (e.g. with `.engine()` and `.section()`) actually correct?**
  _`SectionId` has 32 INFERRED edges - model-reasoned connections that need verification._
- **Should `history.py` be split into smaller, more focused modules?**
  _Cohesion score 0.05974124809741248 - nodes in this community are weakly interconnected._