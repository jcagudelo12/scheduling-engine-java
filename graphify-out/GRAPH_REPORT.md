# Graph Report - scheduling-engine-java  (2026-12-05)

## Corpus Check
- 426 files · ~368,498 words
- Verdict: corpus is large enough that graph structure adds value.
- Unclassified: 73 file(s) not represented in the graph (top: .csv 44, .log 10, (none) 6)

## Summary
- 5093 nodes · 15124 edges · 223 communities (145 shown, 78 thin omitted)
- Extraction: 92% EXTRACTED · 8% INFERRED · 0% AMBIGUOUS · INFERRED: 1273 edges (avg confidence: 0.85)
- Token cost: 815,147 input · 0 output

## Graph Freshness
- Built from commit: `4c783c08`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- CourseId
- history.py
- Section
- ExperimentConfig
- assertequals
- Convert
- subprocess
- Cliente web /app
- import_planes.py
- sched.proto.institution.v1.SyncStatus
- LectorIncrementalTest
- Lab: corrida en vivo
- Calibration
- FotoCatalogo
- SectionId
- Verificador JWT
- Scripts k6
- Documentos de calidad y ADR
- SectionSeats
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
- IngestGrpcMutualTlsTest.java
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
- ForwardCheckingSolver
- Compose de bench
- experiments.py
- Forward Checking Solver
- GenerateCombinations
- ExportRequestCasesTest.java
- CatalogReplica
- TestPki.java
- run pico
- Engine Metrics
- org.springframework.http.ResponseEntity
- sched.domain.CourseId
- JwtVerifyBenchmark.java
- .calibrate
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
- .section
- docker compose.pico
- Log Confidentiality Test
- Warmup End To End Test
- StudentFilters
- main
- Distance Test
- ExperimentTest
- Override
- Analysis
- benchmarks README
- docker compose (3)
- .execute
- environment
- .execute
- .run
- Export Solver Cases
- docker compose (4)
- Por qué el motor rinde menos con materias reales del ITM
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
- Warmup.java
- ADR 0003: réplica en memoria del catálogo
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
- Conceptos base
- Módulo domain
- .prepare
- test app
- StudentFiltersHttpTest
- profile-breakdown.py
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
- Experimento pareado: cómo reproducirlo
- generate
- docker compose (10)
- JetStreamCatalogLog.java
- FuentePostgresTest
- conceptos base (2)
- run-experiment.sh
- WeekSpansTest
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
- CatalogFollower
- prometheus
- Course
- Check
- university/start.sh
- SequenceGapException
- .parse
- Shift
- EventStream
- BacktrackingSolver
- WeekSpans
- MicrometerEngineMetricsTest
- sdk/start.sh
- sdk/Main.java
- FuentePostgres.java
- Mediciones del SDK sobre la base de la universidad
- GrpcCredentials
- DevAuth
- StreamObserver<>
- StreamObserver<>
- duration
- warmup-summary.py
- sandbox
- HealthController
- WarmupMeters
- SensitivityMarkdown
- AppSecurityHeadersFilter
- SDK como agente instalado en la universidad (sdk/)
- Instrucciones para Claude en este repositorio
- Calentamiento de la JVM (warmup)

## God Nodes (most connected - your core abstractions)
1. `Section` - 173 edges
2. `CourseId` - 165 edges
3. `SectionId` - 153 edges
4. `SectionSeats` - 89 edges
5. `ExperimentConfig` - 81 edges
6. `CatalogReplica` - 78 edges
7. `TimeSlot` - 65 edges
8. `ForwardCheckingSolver` - 63 edges
9. `EnrollmentRules` - 59 edges
10. `Weekday` - 58 edges

## Surprising Connections (you probably didn't know these)
- `2.2 Pruebas` --references--> `CatalogTest`  [INFERRED]
  bench/results/armado-del-solver.md → domain/src/test/java/sched/domain/CatalogTest.java
- `2.2 Pruebas` --references--> `WeekSpansTest`  [INFERRED]
  bench/results/armado-del-solver.md → domain/src/test/java/sched/domain/WeekSpansTest.java
- `1.1 Matriz de cruces perezosa` --references--> `ForwardCheckingSolver`  [INFERRED]
  bench/results/armado-del-solver.md → solver/src/main/java/sched/solver/ForwardCheckingSolver.java
- `2. CPU y memoria por solicitud a 3.000/s` --references--> `ForwardCheckingSolver`  [INFERRED]
  bench/results/perfil-materias-reales.md → solver/src/main/java/sched/solver/ForwardCheckingSolver.java
- `6. Propuestas ordenadas` --references--> `ForwardCheckingSolver`  [INFERRED]
  bench/results/perfil-materias-reales.md → solver/src/main/java/sched/solver/ForwardCheckingSolver.java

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

## Communities (223 total, 78 thin omitted)

### Community 0 - "CourseId"
Cohesion: 0.08
Nodes (6): CourseId, StudentContext, StudentId, Scenario, SearchEffort, Capture

### Community 1 - "history.py"
Cohesion: 0.05
Nodes (64): aligned_load_table(), all_runs(), base_folder(), clean_note(), compare_experiments(), config_diff(), delete_run(), describe_experiment() (+56 more)

### Community 2 - "Section"
Cohesion: 0.08
Nodes (3): Combinations, ScoredSchedule, Section

### Community 3 - "ExperimentConfig"
Cohesion: 0.08
Nodes (18): ExperimentConfig, ArrivalParams, BehaviorParams, Dist, EngineParams, PlatformParams, PopulationParams, TimeParams (+10 more)

### Community 4 - "assertequals"
Cohesion: 0.11
Nodes (9): TimeSlot, Weekday, FRIDAY, MONDAY, SATURDAY, SUNDAY, THURSDAY, TUESDAY (+1 more)

### Community 5 - "Convert"
Cohesion: 0.10
Nodes (4): StreamObserver<>, Convert, ConversionException, ConvertTest

### Community 6 - "subprocess"
Cohesion: 0.08
Nodes (22): line(), load(), pct(), csv_row_count(), main(), muestrear_cpu(), psql(), reiniciar_sdk() (+14 more)

### Community 7 - "Cliente web /app"
Cohesion: 0.07
Nodes (67): base64UrlToText(), buildAlternativesRequest(), buildCombinationsRequest(), callEngine(), cellKey(), cellsToAvoid, cellsToWindows(), conflictsText() (+59 more)

### Community 8 - "import_planes.py"
Cohesion: 0.07
Nodes (51): es_coherente(), es_coherente_basico(), leer_caja(), leer_pie(), nombre_de(), ordenar_enteros(), ordenar_por_filas(), caja() (+43 more)

### Community 9 - "sched.proto.institution.v1.SyncStatus"
Cohesion: 0.11
Nodes (7): CatalogEventsGrpcService, StreamObserver<>, CatalogEventsServiceGrpc.CatalogEventsServiceImplBase, StreamObserver<>, CatalogServiceGrpc.CatalogServiceImplBase, StreamObserver<>, EventStream

### Community 10 - "LectorIncrementalTest"
Cohesion: 0.11
Nodes (8): LectorIncremental, OrigenIncremental, LecturaCambios, LectorIncrementalTest, BaseFalsa, Reloj, OrigenIncremental, Reloj

### Community 11 - "Lab: corrida en vivo"
Cohesion: 0.05
Nodes (50): live_panel(), show_live(), bench/run-pico.sh (usado por el laboratorio), active_run(), build_env(), busy_ports(), cleanup_containers(), cpu_warning() (+42 more)

### Community 12 - "Calibration"
Cohesion: 0.10
Nodes (6): Calibration, Category, CalibrationReport, Popularity, Seeds, StudentTraits

### Community 13 - "FotoCatalogo"
Cohesion: 0.09
Nodes (6): MotorGrpc, FotoCatalogo, Franja, Grupo, MotorGrpcTest, FuenteFalsa

### Community 14 - "SectionId"
Cohesion: 0.17
Nodes (9): JetStreamIntegrationTest, Recorder, Change, CatalogChange, SeatsChanged, SectionRemoved, SectionUpserted, CatalogEvent (+1 more)

### Community 16 - "Scripts k6"
Cohesion: 0.05
Nodes (34): options, ALT_SHARE, alts, combos, DOWN, drain, drainedAt, E1_SAMPLE (+26 more)

### Community 17 - "Documentos de calidad y ADR"
Cohesion: 0.09
Nodes (25): ADR 0008 grupos llenos en el pico de matricula (E1), ADR 0009 tiempo maximo de la busqueda (E2), ADR 0010 deteccion de cambios en el SDK (E3), ADR 0011 repartir la demanda entre grupos (E4), Escenarios de calidad E1 a E5, Backtracking, CSP problema de satisfaccion de restricciones, Forward checking (+17 more)

### Community 18 - "SectionSeats"
Cohesion: 0.11
Nodes (9): Snapshot, Reader, SuggestAlternativesPropertiesTest, Eval, Scenario, Catalog, Entry, SectionSeats (+1 more)

### Community 19 - "Experimento y flujos A/B"
Cohesion: 0.07
Nodes (31): docs/simulador.md, Calibración del flujo A con la consulta a estudiantes, base.json, calibrated.json, Flujo A (reactivo), Flujo B (asistido, sin datos empíricos), Piso de ruido (n=135), Parámetros no identificables (+23 more)

### Community 20 - "re"
Cohesion: 0.04
Nodes (25): agrupar(), columna_de(), encontrar_encabezados(), encontrar_enlace_malla(), encontrar_inicio_propedeutico(), encontrar_pie(), encontrar_total_programa(), es_entero() (+17 more)

### Community 21 - "scenarios.py"
Cohesion: 0.13
Nodes (20): default_semester_counts(), generate(), list_scenarios(), load(), new_id(), plans_info(), ScenarioConfig, ScenarioInfo (+12 more)

### Community 22 - "Compose de observación"
Cohesion: 0.05
Nodes (36): command, container_name, cpuset, image, volumes, GF_ANALYTICS_CHECK_FOR_PLUGIN_UPDATES, GF_ANALYTICS_CHECK_FOR_UPDATES, GF_ANALYTICS_FEEDBACK_LINKS_ENABLED (+28 more)

### Community 23 - "semilla.py"
Cohesion: 0.16
Nodes (8): _bench(), cargar(), _generador(), generar(), _hhmm(), jornada(), _nombres_asignaturas(), planes_por_defecto()

### Community 24 - "Compose del laboratorio"
Cohesion: 0.05
Nodes (36): GID, UID, args, context, LAB_REPO_DIR, STREAMLIT_BROWSER_GATHER_USAGE_STATS, STREAMLIT_SERVER_ADDRESS, STREAMLIT_SERVER_FILE_WATCHER_TYPE (+28 more)

### Community 25 - "test_generate_scenario.py"
Cohesion: 0.06
Nodes (47): canonical_name(), fit_credits(), hhmm(), itm(), avoid_for(), worst(), parse_capacities(), parse_pairs() (+39 more)

### Community 27 - "Pruebas de filtros y arquitectura"
Cohesion: 0.09
Nodes (7): AppSecurityHeadersFilterTest, RequestIdFilterTest, Result, TimeSlotTest, ArchitectureTest, HttpMetricsFilterTest, SimulationTest

### Community 28 - "CI de GitHub Actions"
Cohesion: 0.06
Nodes (33): name, runs-on, steps, concurrency, cancel-in-progress, group, name, runs-on (+25 more)

### Community 29 - "Exportador de casos HTTP"
Cohesion: 0.16
Nodes (5): ExportRequestCasesTest, Cases, Catalog, Profile, Req

### Community 30 - "CombinationsController"
Cohesion: 0.21
Nodes (8): AlternativesRequestDto, CombinationsController, CombinationsResponse, ScheduleDto, SectionDto, SlotDto, WarmupCases, Case

### Community 31 - "IngestGrpcMutualTlsTest.java"
Cohesion: 0.07
Nodes (18): CatalogGrpcService, InMemoryCatalogLog, AppException, CatalogUnavailable, ApplyLogEntry, CatalogLogEntry, IngestCatalog, IngestCatalogEvent (+10 more)

### Community 32 - "Razones de rechazo JWT"
Cohesion: 0.09
Nodes (14): InvalidTokenException, Reason, AUDIENCE, BAD_SIGNATURE, EXPIRED, ISSUER, LIFETIME, MALFORMED (+6 more)

### Community 33 - "Solver y propiedades"
Cohesion: 0.13
Nodes (4): Problem, SectionCost, ForwardCheckingSolverPropertiesTest, SolverPropertiesTest

### Community 34 - "StudentResult"
Cohesion: 0.10
Nodes (9): Condition, ASSISTED, REACTIVE, Progress, Result, ExperimentCli, ResultRow, ResultsCsv (+1 more)

### Community 35 - "streamlit"
Cohesion: 0.08
Nodes (28): fmt_eta(), form(), glossary(), live_panel(), render(), run_label(), runs_list(), semester_variant_section() (+20 more)

### Community 37 - "EngineConfig.java"
Cohesion: 0.08
Nodes (3): EngineConfig, WarmupSettings, HttpOnlyConfig

### Community 40 - "Gráficas de bench"
Cohesion: 0.09
Nodes (19): cpu_chart(), end_label(), es_num(), hbars(), latency_chart(), legend(), line_series(), main() (+11 more)

### Community 41 - "crear_app"
Cohesion: 0.08
Nodes (28): Config, desde_entorno(), crear_app(), admin_borrar(), admin_cambiar(), admin_crear(), admin_creditos(), admin_tope() (+20 more)

### Community 42 - "ForwardCheckingSolver"
Cohesion: 0.19
Nodes (4): WarmupTest, Solver, Solver, ForwardCheckingSolver

### Community 43 - "Compose de bench"
Cohesion: 0.08
Nodes (23): context, LOGGING_LEVEL_ROOT, LOGGING_LEVEL_SCHED_SERVER, SCHED_AUTH, SCHED_GRPC_TLS, SCHED_MAX_COMBINATIONS, SCHED_NATS_URL, SCHED_ROLE (+15 more)

### Community 44 - "experiments.py"
Cohesion: 0.07
Nodes (54): test_cli_rejects_inconsistent_total(), active_run(), analysis_markdown(), analysis_summary(), build_config(), calibrated_semester_weights(), ExperimentRunConfig, group_processes() (+46 more)

### Community 45 - "Forward Checking Solver"
Cohesion: 0.13
Nodes (4): 3. Dónde se va el tiempo del solver, Budget, Entry, Search

### Community 46 - "GenerateCombinations"
Cohesion: 0.13
Nodes (3): Scored, SearchResult, Solver

### Community 48 - "CatalogReplica"
Cohesion: 0.09
Nodes (11): HttpExceptionHandler, HealthControllerTest, Instance, SyncLost, CatalogReplica, GenerateCombinations, Snapshot, Readiness (+3 more)

### Community 50 - "run pico"
Cohesion: 0.11
Nodes (16): check_port(), data_file(), ENGINE1_CPUS, ENGINE2_CPUS, ENGINE3_CPUS, GRAFANA_PORT, LB_CPUS, NATS_CPUS (+8 more)

### Community 51 - "Engine Metrics"
Cohesion: 0.13
Nodes (9): IngestOutcome, APPLIED, DUPLICATE, FAILED, GAP, Operation, ALTERNATIVES, COMBINATIONS (+1 more)

### Community 52 - "org.springframework.http.ResponseEntity"
Cohesion: 0.13
Nodes (5): CreditLimitErrorDto, InvalidRequestDto, HttpErrors, CreditLimitExceeded, InvalidSelection

### Community 53 - "sched.domain.CourseId"
Cohesion: 0.09
Nodes (13): Alternatives, Alternative, Change, Reason, CLASH, FILTERED, NO_SEATS, NOT_SELECTED (+5 more)

### Community 54 - "JwtVerifyBenchmark.java"
Cohesion: 0.10
Nodes (6): 4.3 JMH (`SolverComparisonBenchmark`, solo `forward-checking`; `-wi 2 -w 1 -i 4 -r 2 -f 1`, us por operación), BacktrackingBenchmark, CatalogLookupBenchmark, JwtVerifyBenchmark, SolverComparisonBenchmark, Schedule

### Community 55 - ".calibrate"
Cohesion: 0.07
Nodes (14): CalibrationCli, CalibrationMarkdown, Calibrator, Outcome, Sensitivity, Fit, Objective, ParameterSpace (+6 more)

### Community 56 - "pytest"
Cohesion: 0.11
Nodes (10): b64(), main(), token(), demo_is_off(), test_carga_vistas_y_rol_de_solo_lectura(), test_firma_con_la_llave_de_desarrollo_si_existe(), test_formato_y_claims(), test_limites_del_motor() (+2 more)

### Community 57 - "Body Size Limit Filter"
Cohesion: 0.13
Nodes (4): BodySizeLimitFilter, Counting, Limited, BodyTooLargeException

### Community 58 - "IngestGrpcMutualTlsTest"
Cohesion: 0.17
Nodes (3): IngestGrpcServer, IngestGrpcMutualTlsTest, Pem

### Community 59 - "AssistedStudent"
Cohesion: 0.08
Nodes (13): AssistedStudent, EngineBridge, Answer, EventQueue, Event, Platform, Outcome, ACCEPTED (+5 more)

### Community 60 - ".alternatives"
Cohesion: 0.25
Nodes (8): AlternativesController, AlternativeDto, AlternativesResponse, ChangeDto, ChoiceDto, ClashDto, ConflictsDto, AlternativesControllerTest

### Community 61 - "Universidad simulada"
Cohesion: 0.08
Nodes (26): ascii_slug(), course_id(), Con Docker (la demo completa), Configuración, Cómo ejecutarlo, Cómo está hecho, Detección de cambios: modo `incremental` y modo `completa`, En su máquina (+18 more)

### Community 62 - "InvalidRequestException"
Cohesion: 0.15
Nodes (4): InvalidRequestException, RequestIdentity, RequestLimits, RequestValidation

### Community 63 - ".execute"
Cohesion: 0.29
Nodes (4): SuggestAlternativesTest, Choice, Clash, Conflicts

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
Nodes (5): JwtVerifier, Claims, Settings, WarmupTokens, WarmupTokensTest

### Community 72 - "Forward Checking Solver Test"
Cohesion: 0.22
Nodes (3): Stats, ForwardCheckingSolverTest, LazyClashAndRankTest

### Community 75 - "environment"
Cohesion: 0.06
Nodes (38): build, depends_on, environment, healthcheck, image, ports, user, volumes (+30 more)

### Community 76 - "POST /combinations"
Cohesion: 0.20
Nodes (9): SCHED_SEARCH_TIMEOUT_MS (150 ms por defecto), SearchResult y bandera complete, Problem.timeLimit y solvers (ForwardCheckingSolver, BacktrackingSolver), Autenticacion con token JWT EdDSA, avoid como restriccion suave y penalizacion, Campo complete de la respuesta, Limites de la solicitud (SCHED_MAX_*), POST /alternatives (+1 more)

### Community 78 - "Sincronizador"
Cohesion: 0.08
Nodes (10): EstadoLocal, FuenteAcademica, InfoLectura, Motor, CargaRechazada, MotorNoDisponible, Reloj, Retroceso (+2 more)

### Community 79 - "Shapiro Wilk"
Cohesion: 0.25
Nodes (3): ShapiroWilk, Result, ShapiroWilkTest

### Community 81 - "docker compose.pico"
Cohesion: 0.40
Nodes (15): environment, environment, environment, JAVA_TOOL_OPTIONS, LOGGING_LEVEL_ROOT, LOGGING_LEVEL_SCHED_SERVER, SCHED_AUTH, SCHED_GRPC_TLS (+7 more)

### Community 85 - "main"
Cohesion: 0.18
Nodes (5): Cliente, main(), marcar_mallas_compartidas(), resumen(), urls_de_programas()

### Community 88 - "Override"
Cohesion: 0.07
Nodes (12): Canal, StreamObserver<>, Fin, StreamObserver<>, CanalDeCambios, CanalCaido, RespuestaMotor, Ack (+4 more)

### Community 89 - "Analysis"
Cohesion: 0.31
Nodes (6): Analysis, ClashCheck, Params, Result, SubgroupRow, Validity

### Community 90 - "benchmarks README"
Cohesion: 0.07
Nodes (26): benchmarks (microbenchmarks JMH), BacktrackingBenchmark, CatalogLookupBenchmark, ExportSolverCases (herramienta de comparación con Rust), JMH, JwtVerifyBenchmark, SolverComparisonBenchmark, JwtAuthFilter (adapters/gateway-http) (+18 more)

### Community 91 - "docker compose (3)"
Cohesion: 0.13
Nodes (15): labels, sched.stack, traefik.enable, traefik.http.middlewares.engine-bodylimit.buffering.maxrequestbodybytes, traefik.http.middlewares.engine-bodylimit.buffering.memrequestbodybytes, traefik.http.middlewares.engine-inflight.inflightreq.amount, traefik.http.middlewares.engine-inflight.inflightreq.sourcecriterion.ipstrategy.depth, traefik.http.middlewares.engine-ratelimit.ratelimit.average (+7 more)

### Community 92 - ".execute"
Cohesion: 0.16
Nodes (4): UseCasesTest, CatalogReplicaHolder, CreditCheck, EnrollmentRules

### Community 93 - "environment"
Cohesion: 0.06
Nodes (33): context, target, SDK_DB_CLAVE, SDK_DB_URL, SDK_DB_USUARIO, SDK_DETECCION, SDK_INTERVALO_MS, SDK_LECTURA_COMPLETA_CADA_MS (+25 more)

### Community 94 - ".execute"
Cohesion: 0.14
Nodes (3): IngestReliabilityTest, FakeLog, IngestUseCasesTest

### Community 95 - ".run"
Cohesion: 0.21
Nodes (5): SeatStorm, Result, Sender, SeatStormTest, Sent

### Community 98 - "docker compose (4)"
Cohesion: 0.15
Nodes (13): GF_ANALYTICS_CHECK_FOR_PLUGIN_UPDATES, GF_ANALYTICS_CHECK_FOR_UPDATES, GF_ANALYTICS_FEEDBACK_LINKS_ENABLED, GF_ANALYTICS_REPORTING_ENABLED, GF_AUTH_ANONYMOUS_ENABLED, GF_AUTH_DISABLE_LOGIN_FORM, GF_DASHBOARDS_DEFAULT_HOME_DASHBOARD_PATH, GF_NEWS_NEWS_FEED_ENABLED (+5 more)

### Community 99 - "Por qué el motor rinde menos con materias reales del ITM"
Cohesion: 0.08
Nodes (22): 1.1 Matriz de cruces perezosa, 1.2 `penaltyOf` sin streams y penalización calculada una vez, 1.3 Máscaras de franjas una vez por grupo (dominio), 1.4 Rangos sin comparar textos, 1. Qué cambió y por qué es exacto, 2.1 Comparación diferencial (misma salida, byte a byte), 2.2 Pruebas, 2. Prueba de exactitud (+14 more)

### Community 100 - "conceptos base"
Cohesion: 0.15
Nodes (11): Actuator (puerto de administracion 8081), cAdvisor, GitHub Actions (CI), Grafana (tablero Motor de horarios), Hilos virtuales, Maven, mvnw y modulos, Medicion de rendimiento (JMH, k6, async-profiler), Prometheus, Micrometer y metricas (p99) (+3 more)

### Community 101 - "pom"
Cohesion: 0.42
Nodes (14): sched:sched-adapter-gateway-http, sched:sched-adapter-grpc-catalog, sched:sched-adapter-grpc-events, sched:sched-adapter-in-memory, sched:sched-adapter-nats-bus, sched:sched-application, sched:sched-benchmarks, sched:sched-domain (+6 more)

### Community 102 - "RequestValidationTest"
Cohesion: 0.18
Nodes (3): StudentContextDto, CombinationsControllerTest, RequestValidationTest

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
Cohesion: 0.12
Nodes (28): ADR 0002: la institución empuja todos los datos, ADR 0007: SDK de integración como agente propio, ADR 0008 Grupos llenos en el pico de matricula, ADR 0009 Tiempo maximo de la busqueda, ADR 0010 Deteccion de cambios en el SDK, ADR 0011 Repartir la demanda entre grupos, ADR 0012 Laboratorio de pruebas, Indice de ADR (+20 more)

### Community 109 - "Laboratorio de pruebas"
Cohesion: 0.09
Nodes (20): Cómo lee el PDF, Cómo se ejecuta, De dónde salen los datos, Importador de planes de estudio del ITM (prototipo), Limitaciones, Por qué hay un certificado extra, Quién usa `planes.json`, Qué cambió para pasar de 21 a 35 validados (+12 more)

### Community 112 - "services"
Cohesion: 0.29
Nodes (6): ports, ports, name, services, ingest, lb

### Community 113 - "bench README (load test)"
Cohesion: 0.06
Nodes (44): EngineMetrics port, bench README (load test), async-profiler, Controlled conditions (fixed seed, pinned cores, 3 reps), Quality scenarios E1 and E2, generate_scenario.py (--profile itm), ITM data profile (24 programs x 9 semesters, 29,755 students), k6 load generator (+36 more)

### Community 114 - "Warmup.java"
Cohesion: 0.12
Nodes (4): VerifiedStudent, Warmup, Report, WarmupSettingsTest

### Community 115 - "ADR 0003: réplica en memoria del catálogo"
Cohesion: 0.07
Nodes (23): Compilación JIT (C1/C2) y desborde en arranque en frío, SCHED_WARMUP_HTTP (calentar Tomcat, apagado por defecto), Módulos adapters/* (HTTP, gRPC, NATS, in-memory), Módulo application (casos de uso y puertos), Módulo domain (sched-domain), Módulo server (Spring Boot), Módulo solver (sched-solver), Adaptadores grpc-catalog y grpc-events (LoadCatalog, SyncChanges) (+15 more)

### Community 116 - "Role"
Cohesion: 0.14
Nodes (8): AuthMode, JWT, NONE, Role, ALL, INGEST, QUERY, AuthModeTest

### Community 117 - "run-demo.sh"
Cohesion: 0.70
Nodes (4): fail(), port_busy(), say(), run-demo.sh script

### Community 118 - "Cambio"
Cohesion: 0.21
Nodes (7): GrupoActualizado, GrupoBorrado, Diferencias, Cambios, RecargaCompleta, Resultado, DiferenciasTest

### Community 119 - "FotoCatalogo"
Cohesion: 0.20
Nodes (4): EstadoFalso, MotorFalso, CanalDeCambios, RelojFalso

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
Cohesion: 0.25
Nodes (4): Alternative, GREATER, LESS, TWO_SIDED

### Community 129 - "gateway-http adapter (HTTP student API)"
Cohesion: 0.06
Nodes (41): CombinationsController and AlternativesController, ExportJwtVectorsTest (Rust comparison tool), RequestIdFilter, BodySizeLimitFilter, AppSecurityHeadersFilter, gateway-http adapter (HTTP student API), HealthController (/health, /ready), JwtAuthFilter / JwtVerifier / PublicKeys, Demo web client page (Asistente de horarios), Avoid-slots grid (franjas a evitar) (+33 more)

### Community 130 - "SincronizadorTest"
Cohesion: 0.20
Nodes (5): Resumen, CuposCambiados, SincronizadorIncrementalTest, SincronizadorTest, Envio

### Community 132 - "run"
Cohesion: 0.33
Nodes (8): ENGINE_CPUS, MAX_COMBINATIONS, NATS_CPUS, record_environment(), run_k6(), sample(), run.sh script, wait_http()

### Community 133 - "Conceptos base"
Cohesion: 0.10
Nodes (52): gateway-http README, adapters README, application README, CONTRIBUTING guide, ADR process (Propuesto -> Aceptado, dated notes), Conventional Commits convention, gRPC proto compatibility rules (v1 vs v2), JaCoCo coverage thresholds for domain, solver, application (+44 more)

### Community 134 - "Módulo domain"
Cohesion: 0.10
Nodes (23): Camino A: simulación en memoria, Camino B: sistema completo con Docker, Camino C: desarrollo local, Cliente web de demostración (/app/), Variables de configuración SCHED_*, Observabilidad: Prometheus, Grafana y cAdvisor, Seguridad: JWT EdDSA y mTLS, Agente SDK (+15 more)

### Community 135 - ".prepare"
Cohesion: 0.09
Nodes (8): Curriculum, Experiment, Setup, OfferParams, OfferGenerator, Profile, ProfileGenerator, ProfileGeneratorTest

### Community 136 - "test app"
Cohesion: 0.14
Nodes (6): fake_finished_run(), sandbox(), test_experiment_tab_marks_variant_runs(), test_experiment_tab_shows_results_of_a_finished_run(), test_history_tab_delete_needs_the_confirmation_checkbox(), test_history_tab_lists_runs_and_compares_experiments()

### Community 138 - "profile-breakdown.py"
Cohesion: 0.35
Nodes (8): alloc(), classify(), classify_frame(), cpu(), frame_name(), own_methods(), read(), thread_category()

### Community 139 - "MainHypothesis"
Cohesion: 0.16
Nodes (6): MainHypothesis, Normality, PairedComparison, Tests, Outcome, TestsTest

### Community 140 - "docker compose.pico (3)"
Cohesion: 0.56
Nodes (9): labels, labels, labels, sched.stack, traefik.enable, traefik.http.routers.engine.entrypoints, traefik.http.routers.engine.rule, traefik.http.services.engine.loadbalancer.server.port (+1 more)

### Community 141 - "overflow run"
Cohesion: 0.39
Nodes (6): LC_ALL, poll_start(), overflow-run.sh script, sleep_until_ms(), snap(), wait_until()

### Community 142 - "results.py"
Cohesion: 0.19
Nodes (11): number(), show_preview(), show_results(), _cpu_in_window(), report_markdown(), step_results(), _val(), k6_summary() (+3 more)

### Community 143 - "docker compose (7)"
Cohesion: 0.25
Nodes (8): replicas, depends_on, deploy, image, pull_policy, restart, volumes, engine

### Community 144 - "docker compose (8)"
Cohesion: 0.25
Nodes (8): depends_on, entrypoint, image, ports, profiles, restart, volumes, grafana

### Community 146 - "main.py"
Cohesion: 0.05
Nodes (30): crear_rol_lector(), migrar(), main(), base(), cfg(), _docker(), llave_pem(), mini() (+22 more)

### Community 148 - "tokens.py"
Cohesion: 0.14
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

### Community 157 - "Experimento pareado: cómo reproducirlo"
Cohesion: 0.16
Nodes (13): Análisis estadístico (analyze), Calibración del flujo A con la consulta, Condición A: reactiva (línea base), Condición B: asistida por el motor, Experimento pareado reactivo (A) vs asistido (B), Heterogeneidad entre estudiantes, Oferta sintética estilo ITM, Plataforma simulada (+5 more)

### Community 158 - "generate"
Cohesion: 0.53
Nodes (4): issue(), new_key(), generate.sh script, setup-dev.sh script

### Community 159 - "docker compose (10)"
Cohesion: 0.33
Nodes (6): command, image, profiles, restart, volumes, cadvisor

### Community 160 - "JetStreamCatalogLog.java"
Cohesion: 0.12
Nodes (6): JetStreamCatalogLog, PortFailure, PortException, Kind, INVALID_DATA, UNAVAILABLE

### Community 162 - "conceptos base (2)"
Cohesion: 0.33
Nodes (5): Docker y Docker Compose, Healthcheck y sondas (/health, /ready), Kubernetes (solo guia), Recolector de basura Serial, Traefik (balanceador con limites)

### Community 166 - "Analysis.java"
Cohesion: 0.33
Nodes (4): Summary, PairedResults, Observation, Pair

### Community 168 - "cpu"
Cohesion: 1.00
Nodes (3): CPU usage vs load chart (Uso de CPU segun la carga), Java CPU series: ~50% at 1000 rps rising to 120% at 8000 rps, Container CPU limit of 2 cores (200%)

### Community 183 - "io.grpc.ChannelCredentials"
Cohesion: 0.21
Nodes (3): StreamObserver<>, StreamObserver<>, StreamObserver<>

### Community 184 - "0014. Construir una universidad simulada y desarrollar el SDK contra ella"
Cohesion: 0.29
Nodes (7): 0014. Construir una universidad simulada y desarrollar el SDK contra ella, Alternativas consideradas, Consecuencias, Contexto, Decisión, Nota (2026-12-03): fase 2 hecha, Nota (2026-12-05): la universidad simulada ahora sirve para medir

### Community 187 - "prometheus"
Cohesion: 0.25
Nodes (8): command, depends_on, image, ports, profiles, restart, volumes, prometheus

### Community 188 - "Course"
Cohesion: 0.23
Nodes (3): GenerateCombinationsTest, Course, Offer

### Community 190 - "university/start.sh"
Cohesion: 0.47
Nodes (5): esperar_api(), HOST_GID, HOST_UID, preparar_env(), start.sh script

### Community 191 - "SequenceGapException"
Cohesion: 0.19
Nodes (5): SequenceGap, Admission, DUPLICATE, NEXT, SequenceGapException

### Community 193 - "Shift"
Cohesion: 0.19
Nodes (5): ShiftWeights, Shift, MANANA, NOCHE, TARDE

### Community 196 - "WeekSpans"
Cohesion: 0.23
Nodes (4): 4.1 Perfil a 3.000 solicitudes/s (`bench/profile-server.sh`, 1 réplica, mismos parámetros que el diagnóstico), 4.2 Qué queda en el solver (real, 29 us), 4. Motor completo y microbenchmarks, WeekSpans

### Community 200 - "FuentePostgres.java"
Cohesion: 0.09
Nodes (7): FuentePostgres, Lectura, LecturaCompleta, ConstructorDeFoto, Acumulado, FilaGrupo, ConstructorDeFotoTest

### Community 203 - "Mediciones del SDK sobre la base de la universidad"
Cohesion: 0.33
Nodes (6): Límites de estas mediciones, Mediciones del SDK sobre la base de la universidad, Qué se concluye, Qué se midió y cómo, Resultados: universidad grande (`--estudiantes 30000`: unos 4 440 grupos y 6 988 franjas horarias), Resultados: universidad simulada de tamaño por defecto (1 871 grupos, 2 000 estudiantes)

### Community 211 - "warmup-summary.py"
Cohesion: 0.36
Nodes (5): fmt(), load_run(), cum(), jit_between(), main()

### Community 219 - "SDK como agente instalado en la universidad (sdk/)"
Cohesion: 0.40
Nodes (3): Contrato proto/ (institution/v1), Detección de cambios por consulta periódica (v1), Puertos del SDK: FuenteAcademica, Motor, EstadoLocal

### Community 220 - "Instrucciones para Claude en este repositorio"
Cohesion: 0.67
Nodes (3): El repositorio, Grafo del proyecto (graphify), Instrucciones para Claude en este repositorio

## Knowledge Gaps
- **183 isolated node(s):** `sched:sched-sdk`, `JWT`, `NONE`, `ALL`, `INGEST` (+178 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 1226 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **78 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `Módulo domain` connect `Conceptos base` to `EngineEndToEndTest.java`, `ADR 0003: réplica en memoria del catálogo`, `Módulo domain`?**
  _High betweenness centrality (0.078) - this node is a cross-community bridge._
- **Are the 31 inferred relationships involving `CourseId` (e.g. with `.engine()` and `.section()`) actually correct?**
  _`CourseId` has 31 INFERRED edges - model-reasoned connections that need verification._
- **What connects `sched:sched-sdk`, `JWT`, `NONE` to the rest of the system?**
  _183 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `CourseId` be split into smaller, more focused modules?**
  _Cohesion score 0.07678075855689177 - nodes in this community are weakly interconnected._
- **Why does `Section` connect `Section` to `CourseId`, `ExperimentConfig`, `assertequals`, `Convert`, `.prepare`, `SectionId`, `SectionSeats`, `Exportador de casos HTTP`, `CombinationsController`, `IngestGrpcMutualTlsTest.java`, `Solver y propiedades`, `WeekSpansTest`, `ForwardCheckingSolver`, `Forward Checking Solver`, `GenerateCombinations`, `ExportRequestCasesTest.java`, `CatalogReplica`, `sched.domain.CourseId`, `JwtVerifyBenchmark.java`, `IngestGrpcMutualTlsTest`, `AssistedStudent`, `Course`, `.alternatives`, `.execute`, `Shift`, `.write`, `WeekSpans`, `MicrometerEngineMetricsTest`, `BacktrackingSolver`, `Forward Checking Solver Test`, `Preferences`, `.section`, `Warmup End To End Test`, `StudentFilters`, `ExperimentTest`, `.execute`, `EngineEndToEndTest.java`, `Export Solver Cases`, `Por qué el motor rinde menos con materias reales del ITM`, `RequestValidationTest`, `Time Limit Test`?**
  _High betweenness centrality (0.045) - this node is a cross-community bridge._
- **Are the 36 inferred relationships involving `SectionId` (e.g. with `.engine()` and `.section()`) actually correct?**
  _`SectionId` has 36 INFERRED edges - model-reasoned connections that need verification._
- **Should `history.py` be split into smaller, more focused modules?**
  _Cohesion score 0.05143570536828964 - nodes in this community are weakly interconnected._