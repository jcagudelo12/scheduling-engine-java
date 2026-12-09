# Graph Report - master-wt  (2026-12-08)

## Corpus Check
- 443 files · ~394,380 words
- Verdict: corpus is large enough that graph structure adds value.
- Unclassified: 80 file(s) not represented in the graph (top: .csv 44, .log 10, (none) 7)

## Summary
- 5360 nodes · 16027 edges · 242 communities (162 shown, 80 thin omitted)
- Extraction: 91% EXTRACTED · 9% INFERRED · 0% AMBIGUOUS · INFERRED: 1383 edges (avg confidence: 0.85)
- Token cost: 0 input · 0 output

## Graph Freshness
- Built from commit: `cb9e0c02`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- Criterion
- history.py
- RankedSearch
- ExperimentConfig
- CourseId
- Convert
- time
- Cliente web /app
- import_planes.py
- Override
- LectorIncrementalTest
- Lab: corrida en vivo
- Calibration
- FotoCatalogo
- JetStreamIntegrationTest
- Verificador JWT
- Scripts k6
- Documentos de calidad y ADR
- .load
- Experimento y flujos A/B
- parsear_palabras
- scenarios.py
- Compose de observación
- semilla.py
- Compose del laboratorio
- test_generate_scenario.py
- io.micrometer.core.instrument.MeterRegistry
- Pruebas de filtros y arquitectura
- with
- Exportador de casos HTTP
- RequestLimits
- CatalogReplica
- Razones de rechazo JWT
- Problem
- .experiment
- AotTraining
- Exportador vectores JWT
- EngineConfig.java
- Prueba de extremo a extremo
- .run
- Gráficas de bench
- crear_app
- WarmupTest
- Compose de bench
- streamlit
- Forward Checking Solver
- history_tab.py
- duration
- Readiness
- TestPki.java
- run pico
- Engine Metrics
- org.springframework.http.ResponseEntity
- .execute
- Schedule
- Outcome
- WeekSpansTest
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
- .assertFalse
- Architecture Test
- docker compose (2)
- JwtVerifier
- leer_caja
- Forward Checking Solver Test
- .penaltyOf
- Jwt Auth Filter Test
- environment
- POST /combinations
- .doFilterInternal
- sched.sdk.dominio.FotoCatalogo
- Shapiro Wilk
- experiments.py
- docker compose.pico
- LogConfidentialityTest.java
- Warmup End To End Test
- Search
- main
- Distance Test
- .runCondition
- Override
- Analysis
- benchmarks README
- docker compose (3)
- AlternativesController
- environment
- normalizar
- .run
- EngineEndToEndTest.java
- Export Solver Cases
- docker compose (4)
- 2.2 Pruebas
- conceptos base
- pom
- RequestValidationTest
- JWT y Bearer
- docker compose.pico (2)
- demo.py
- prometheus (2)
- rules
- Conceptos base
- Importador de planes de estudio del ITM (prototipo)
- Time Limit Test
- Public Keys Test
- services
- bench README (load test)
- Warmup
- Módulos adapters/* (HTTP, gRPC, NATS, in-memory)
- Role
- run-demo.sh
- Cambio
- Override
- profile server
- docker compose (5)
- docker compose (6)
- dashboards
- Summary
- SeatStream
- WarmupSettings
- .execute
- gateway-http adapter (HTTP student API)
- Sincronizador
- .options
- run
- CONTRIBUTING guide
- Por qué el motor rinde menos con materias reales del ITM
- java.util.SplittableRandom
- test app
- StudentFiltersHttpTest
- E2: una busqueda que explota
- Alternative
- docker compose.pico (3)
- overflow run
- DevAuth
- docker compose (7)
- docker compose (8)
- AnalysisReport
- pytest
- jakarta.servlet.http.HttpServletRequest
- json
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
- JetStreamCatalogLog
- FuentePostgresTest
- conceptos base (2)
- run-experiment.sh
- report_pico.py
- list
- package
- cpu
- latency p99
- micro
- conceptos base (3)
- bench README (3)
- conceptos base (4)
- conceptos base (5)
- pom (2)
- _pdf
- Override
- 0014. Construir una universidad simulada y desarrollar el SDK contra ella
- EstadoArchivo
- CatalogFollower
- prometheus
- StreamObserver<>
- Check
- university/start.sh
- .read
- Pair
- Mediciones del SDK sobre la base de la universidad
- EventStream
- BacktrackingSolver
- AppSecurityHeadersFilter
- SDK como agente instalado en la universidad (sdk/)
- sdk/start.sh
- 0013. Aplicar filtros estrictos del estudiante (jornada, sede y franjas) antes de buscar
- FuentePostgres
- S3: leer el catalogo cuesta 200 ms de CPU de la base
- GrpcCredentials
- .combinations
- LogConfidentialityTest
- StreamObserver<>
- .row
- assertequals
- overflow-summary.py
- test_experiments.py
- HttpOnlyConfig
- AotTrainingTest.java
- SensitivityMarkdown
- Anclas firmes (demanda, catalogo, busqueda, sistema academico, otras universidades)
- first-requests.js
- Alternativa (POST /alternatives, distancia)
- .prepare
- Caché AOT de la JVM: arranque, calentamiento y primeras solicitudes de una réplica
- deploy (despliegue local con Docker Compose)
- matrix
- sched.proto.institution.v1.SyncStatus
- load.js
- ci.yml
- steps
- python
- aot-compare.sh
- docker
- on
- Catalog

## God Nodes (most connected - your core abstractions)
1. `CourseId` - 171 edges
2. `SectionId` - 160 edges
3. `Section` - 150 edges
4. `SectionSeats` - 92 edges
5. `ExperimentConfig` - 81 edges
6. `CatalogReplica` - 80 edges
7. `ForwardCheckingSolver` - 78 edges
8. `TimeSlot` - 62 edges
9. `EnrollmentRules` - 59 edges
10. `Problem` - 58 edges

## Surprising Connections (you probably didn't know these)
- `3. Exactitud con criterios` --references--> `CriteriaUseCasesTest`  [INFERRED]
  bench/results/criterios-de-orden.md → application/src/test/java/sched/application/CriteriaUseCasesTest.java
- `2.2 Pruebas` --references--> `BacktrackingSolver`  [INFERRED]
  bench/results/armado-del-solver.md → solver/src/main/java/sched/solver/BacktrackingSolver.java
- `3. Exactitud con criterios` --references--> `BacktrackingSolver`  [INFERRED]
  bench/results/criterios-de-orden.md → solver/src/main/java/sched/solver/BacktrackingSolver.java
- `6. Propuestas ordenadas` --references--> `BacktrackingSolver`  [INFERRED]
  bench/results/perfil-materias-reales.md → solver/src/main/java/sched/solver/BacktrackingSolver.java
- `1.1 Matriz de cruces perezosa` --references--> `ForwardCheckingSolver`  [INFERRED]
  bench/results/armado-del-solver.md → solver/src/main/java/sched/solver/ForwardCheckingSolver.java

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

## Communities (242 total, 80 thin omitted)

### Community 0 - "Criterion"
Cohesion: 0.12
Nodes (9): ScoredSchedule, CriteriaUseCasesTest, Criterion, AVOID, CAMPUS_CHANGES, DAYS, GAPS, SEATS (+1 more)

### Community 1 - "history.py"
Cohesion: 0.06
Nodes (51): all_runs(), base_folder(), clean_note(), compare_experiments(), config_diff(), delete_run(), describe_experiment(), describe_load() (+43 more)

### Community 2 - "RankedSearch"
Cohesion: 0.09
Nodes (7): 4.2 Qué queda en el solver (real, 29 us), WeekSpans, Metrics, Interval, RankedSearch, Entry, Ranking

### Community 3 - "ExperimentConfig"
Cohesion: 0.09
Nodes (15): ExperimentConfig, ArrivalParams, EngineParams, PlatformParams, TimeParams, SensitivityCli, Outcome, SensitivityRunner (+7 more)

### Community 4 - "CourseId"
Cohesion: 0.05
Nodes (28): HealthControllerTest, Snapshot, GenerateCombinationsTest, SuggestAlternativesPropertiesTest, Eval, Scenario, 6. Propuestas ordenadas, Course (+20 more)

### Community 5 - "Convert"
Cohesion: 0.16
Nodes (3): Convert, ConversionException, ConvertTest

### Community 6 - "time"
Cohesion: 0.07
Nodes (27): main(), line(), load(), pct(), test_cli_rejects_inconsistent_total(), test_jornada_sede_cli(), fmt(), main() (+19 more)

### Community 7 - "Cliente web /app"
Cohesion: 0.07
Nodes (76): base64UrlToText(), buildAlternativesRequest(), buildCombinationsRequest(), callEngine(), cellKey(), cellsToAvoid, cellsToWindows(), conflictsText() (+68 more)

### Community 8 - "import_planes.py"
Cohesion: 0.12
Nodes (38): caja(), _con_total(), encabezados(), pie(), _pie(), plano(), test_agrupar_en_cadena(), test_caja_de_cero_creditos_o_con_pocos_numeros_no_es_problema() (+30 more)

### Community 9 - "Override"
Cohesion: 0.22
Nodes (4): CatalogEventsServiceGrpc.CatalogEventsServiceImplBase, StreamObserver<>, CatalogServiceGrpc.CatalogServiceImplBase, StreamObserver<>

### Community 10 - "LectorIncrementalTest"
Cohesion: 0.11
Nodes (8): LectorIncremental, OrigenIncremental, LecturaCambios, LectorIncrementalTest, BaseFalsa, Reloj, OrigenIncremental, Reloj

### Community 11 - "Lab: corrida en vivo"
Cohesion: 0.05
Nodes (54): live_panel(), number(), show_live(), show_preview(), show_results(), bench/run-pico.sh (usado por el laboratorio), report_markdown(), active_run() (+46 more)

### Community 12 - "Calibration"
Cohesion: 0.10
Nodes (7): Calibrator, Objective, Calibration, Category, CalibrationReport, Comparison, Seeds

### Community 13 - "FotoCatalogo"
Cohesion: 0.11
Nodes (5): MotorGrpc, FotoCatalogo, Franja, Grupo, MotorGrpcTest

### Community 14 - "JetStreamIntegrationTest"
Cohesion: 0.26
Nodes (4): JetStreamIntegrationTest, Instance, Recorder, SeatsChanged

### Community 16 - "Scripts k6"
Cohesion: 0.06
Nodes (31): ALT_SHARE, alts, combos, DOWN, drain, drainedAt, E1_SAMPLE, fullAge (+23 more)

### Community 17 - "Documentos de calidad y ADR"
Cohesion: 0.09
Nodes (25): ADR 0008 grupos llenos en el pico de matricula (E1), ADR 0009 tiempo maximo de la busqueda (E2), ADR 0010 deteccion de cambios en el SDK (E3), ADR 0011 repartir la demanda entre grupos (E4), Escenarios de calidad E1 a E5, Backtracking, CSP problema de satisfaccion de restricciones, Forward checking (+17 more)

### Community 18 - ".load"
Cohesion: 0.22
Nodes (3): SectionRemoved, SectionUpserted, CatalogTest

### Community 19 - "Experimento y flujos A/B"
Cohesion: 0.07
Nodes (31): docs/simulador.md, Calibración del flujo A con la consulta a estudiantes, base.json, calibrated.json, Flujo A (reactivo), Flujo B (asistido, sin datos empíricos), Piso de ruido (n=135), Parámetros no identificables (+23 more)

### Community 20 - "parsear_palabras"
Cohesion: 0.10
Nodes (14): agrupar(), columna_de(), encontrar_encabezados(), encontrar_pie(), encontrar_total_programa(), es_entero(), es_icono(), limites_columnas() (+6 more)

### Community 21 - "scenarios.py"
Cohesion: 0.13
Nodes (22): default_semester_counts(), generate(), list_scenarios(), load(), new_id(), plans_info(), ScenarioConfig, ScenarioInfo (+14 more)

### Community 22 - "Compose de observación"
Cohesion: 0.05
Nodes (36): command, container_name, cpuset, image, volumes, GF_ANALYTICS_CHECK_FOR_PLUGIN_UPDATES, GF_ANALYTICS_CHECK_FOR_UPDATES, GF_ANALYTICS_FEEDBACK_LINKS_ENABLED (+28 more)

### Community 23 - "semilla.py"
Cohesion: 0.18
Nodes (9): _bench(), cargar(), _generador(), generar(), _hhmm(), huella(), jornada(), _nombres_asignaturas() (+1 more)

### Community 24 - "Compose del laboratorio"
Cohesion: 0.05
Nodes (36): GID, UID, args, context, LAB_REPO_DIR, STREAMLIT_BROWSER_GATHER_USAGE_STATS, STREAMLIT_SERVER_ADDRESS, STREAMLIT_SERVER_FILE_WATCHER_TYPE (+28 more)

### Community 25 - "test_generate_scenario.py"
Cohesion: 0.04
Nodes (61): allowed_windows(), canonical_name(), FilterIndex, filters_of(), fit_credits(), hhmm(), hhmm_minutes(), itm() (+53 more)

### Community 26 - "io.micrometer.core.instrument.MeterRegistry"
Cohesion: 0.21
Nodes (3): JwtAuthFilter, RequestIdFilter, HttpMetricsFilter

### Community 27 - "Pruebas de filtros y arquitectura"
Cohesion: 0.09
Nodes (7): AppSecurityHeadersFilterTest, HttpLayerTest, HttpServletRequestWrapper, RequestIdFilterTest, Result, ArchitectureTest, HttpMetricsFilterTest

### Community 28 - "with"
Cohesion: 0.13
Nodes (15): with, cache, cache-dependency-path, cache-from, cache-to, context, distribution, if-no-files-found (+7 more)

### Community 29 - "Exportador de casos HTTP"
Cohesion: 0.17
Nodes (5): ExportRequestCasesTest, Cases, Catalog, Profile, Req

### Community 30 - "RequestLimits"
Cohesion: 0.16
Nodes (8): CombinationsController, CombinationsResponse, ScheduleDto, SectionDto, SlotDto, RequestLimits, WarmupCases, Case

### Community 31 - "CatalogReplica"
Cohesion: 0.07
Nodes (22): HttpExceptionHandler, InMemoryCatalogLog, AppException, CatalogUnavailable, ApplyLogEntry, CatalogLogEntry, Change, CatalogReplica (+14 more)

### Community 32 - "Razones de rechazo JWT"
Cohesion: 0.09
Nodes (13): Reason, AUDIENCE, BAD_SIGNATURE, EXPIRED, ISSUER, LIFETIME, MALFORMED, MISSING_CLAIM (+5 more)

### Community 33 - "Problem"
Cohesion: 0.14
Nodes (5): Solver, Problem, SectionCost, ForwardCheckingSolverPropertiesTest, SolverPropertiesTest

### Community 34 - ".experiment"
Cohesion: 0.15
Nodes (6): Observation, Result, ExperimentCli, ResultRow, ResultsCsv, StudentResult

### Community 40 - "Gráficas de bench"
Cohesion: 0.09
Nodes (19): cpu_chart(), end_label(), es_num(), hbars(), latency_chart(), legend(), line_series(), main() (+11 more)

### Community 41 - "crear_app"
Cohesion: 0.05
Nodes (30): Config, desde_entorno(), crear_app(), admin_borrar(), admin_cambiar(), admin_crear(), admin_creditos(), admin_tope() (+22 more)

### Community 43 - "Compose de bench"
Cohesion: 0.08
Nodes (23): context, LOGGING_LEVEL_ROOT, LOGGING_LEVEL_SCHED_SERVER, SCHED_AUTH, SCHED_GRPC_TLS, SCHED_MAX_COMBINATIONS, SCHED_NATS_URL, SCHED_ROLE (+15 more)

### Community 44 - "streamlit"
Cohesion: 0.08
Nodes (31): fmt_eta(), form(), glossary(), live_panel(), render(), run_label(), runs_list(), semester_variant_section() (+23 more)

### Community 45 - "Forward Checking Solver"
Cohesion: 0.13
Nodes (3): Budget, Entry, Search

### Community 46 - "history_tab.py"
Cohesion: 0.19
Nodes (13): aligned_load_table(), load_notes(), cached_baseline(), cached_table(), compare_experiments(), compare_loads(), delete_section(), entry_label() (+5 more)

### Community 48 - "Readiness"
Cohesion: 0.15
Nodes (4): HealthController, SyncLost, Readiness, ReadinessTest

### Community 50 - "run pico"
Cohesion: 0.11
Nodes (16): check_port(), data_file(), ENGINE1_CPUS, ENGINE2_CPUS, ENGINE3_CPUS, GRAFANA_PORT, LB_CPUS, NATS_CPUS (+8 more)

### Community 51 - "Engine Metrics"
Cohesion: 0.15
Nodes (9): IngestOutcome, APPLIED, DUPLICATE, FAILED, GAP, Operation, ALTERNATIVES, COMBINATIONS (+1 more)

### Community 52 - "org.springframework.http.ResponseEntity"
Cohesion: 0.13
Nodes (5): CreditLimitErrorDto, InvalidRequestDto, HttpErrors, CreditLimitExceeded, InvalidSelection

### Community 53 - ".execute"
Cohesion: 0.10
Nodes (18): Alternatives, Alternative, Change, Choice, Clash, Conflicts, Reason, CLASH (+10 more)

### Community 54 - "Schedule"
Cohesion: 0.08
Nodes (17): CriteriaHttpTest, 4.3 JMH (`SolverComparisonBenchmark`, solo `forward-checking`; `-wi 2 -w 1 -i 4 -r 2 -f 1`, us por operación), 1. Evidencia de que sin `criteria` es idéntico, 2.1 Qué dicen, 2.2 Qué se hizo para acotar el costo, y qué no sirvió, 2. Costo con criterios (`SearchEffort`, 150 ms, 3 pasadas, una JVM y un hilo), 3. Exactitud con criterios, 4. JMH (`SolverComparisonBenchmark`, solo `forward-checking`; `-wi 2 -w 1 -i 4 -r 2 -f 1`, us por operación) (+9 more)

### Community 55 - "Outcome"
Cohesion: 0.14
Nodes (6): CalibrationCli, CalibrationMarkdown, Outcome, Sensitivity, Fit, CalibratorTest

### Community 57 - "Body Size Limit Filter"
Cohesion: 0.12
Nodes (4): BodySizeLimitFilter, Counting, Limited, BodyTooLargeException

### Community 58 - "IngestGrpcMutualTlsTest"
Cohesion: 0.15
Nodes (3): IngestGrpcServer, IngestGrpcMutualTlsTest, Pem

### Community 59 - "AssistedStudent"
Cohesion: 0.07
Nodes (16): AssistedStudent, EngineBridge, Answer, EventQueue, Event, Dist, Platform, Outcome (+8 more)

### Community 61 - "Universidad simulada"
Cohesion: 0.08
Nodes (26): ascii_slug(), course_id(), Con Docker (la demo completa), Configuración, Cómo ejecutarlo, Cómo está hecho, Detección de cambios: modo `incremental` y modo `completa`, En su máquina (+18 more)

### Community 62 - "InvalidRequestException"
Cohesion: 0.19
Nodes (4): InvalidRequestException, RequestIdentity, RequestValidation, VerifiedStudent

### Community 63 - ".execute"
Cohesion: 0.08
Nodes (6): SuggestAlternativesTest, UseCasesTest, CatalogReplicaHolder, IngestReliabilityTest, FakeLog, IngestUseCasesTest

### Community 64 - "docker compose"
Cohesion: 0.12
Nodes (15): command, image, ports, restart, volumes, name, services, lb (+7 more)

### Community 65 - "prometheus"
Cohesion: 0.11
Nodes (17): names, port, refresh_interval, type, global, evaluation_interval, scrape_interval, replacement (+9 more)

### Community 66 - "prometheus bench"
Cohesion: 0.11
Nodes (17): names, port, refresh_interval, type, global, evaluation_interval, scrape_interval, replacement (+9 more)

### Community 67 - ".assertFalse"
Cohesion: 0.22
Nodes (3): StudentFilters, StudentFiltersTest, DemoCatalogTest

### Community 69 - "docker compose (2)"
Cohesion: 0.17
Nodes (17): environment, SCHED_AUTH, SCHED_GRPC_TLS, SCHED_GRPC_TLS_CERT, SCHED_GRPC_TLS_CLIENT_CA, SCHED_GRPC_TLS_KEY, SCHED_JWT_AUDIENCE, SCHED_JWT_ISSUER (+9 more)

### Community 70 - "JwtVerifier"
Cohesion: 0.14
Nodes (5): JwtVerifier, Claims, Settings, WarmupTokens, WarmupTokensTest

### Community 71 - "leer_caja"
Cohesion: 0.13
Nodes (7): es_coherente(), es_coherente_basico(), leer_caja(), leer_pie(), nombre_de(), ordenar_enteros(), ordenar_por_filas()

### Community 72 - "Forward Checking Solver Test"
Cohesion: 0.22
Nodes (3): Stats, ForwardCheckingSolverTest, LazyClashAndRankTest

### Community 75 - "environment"
Cohesion: 0.06
Nodes (38): build, depends_on, environment, healthcheck, image, ports, user, volumes (+30 more)

### Community 76 - "POST /combinations"
Cohesion: 0.18
Nodes (10): SCHED_SEARCH_TIMEOUT_MS (150 ms por defecto), SearchResult y bandera complete, Problem.timeLimit y solvers (ForwardCheckingSolver, BacktrackingSolver), Autenticacion con token JWT EdDSA, avoid como restriccion suave y penalizacion, Campo complete de la respuesta, Limites de la solicitud (SCHED_MAX_*), POST /alternatives (+2 more)

### Community 78 - "sched.sdk.dominio.FotoCatalogo"
Cohesion: 0.08
Nodes (7): FuenteAcademica, Motor, CargaRechazada, Reloj, RelojReal, Parametros, Main

### Community 79 - "Shapiro Wilk"
Cohesion: 0.25
Nodes (3): ShapiroWilk, Result, ShapiroWilkTest

### Community 80 - "experiments.py"
Cohesion: 0.12
Nodes (24): active_run(), analysis_markdown(), analysis_summary(), blocking_reason(), group_processes(), _is_alive(), list_runs(), out_folder() (+16 more)

### Community 81 - "docker compose.pico"
Cohesion: 0.40
Nodes (15): environment, environment, environment, JAVA_TOOL_OPTIONS, LOGGING_LEVEL_ROOT, LOGGING_LEVEL_SCHED_SERVER, SCHED_AUTH, SCHED_GRPC_TLS (+7 more)

### Community 82 - "LogConfidentialityTest.java"
Cohesion: 0.11
Nodes (3): Scored, SearchResult, Solver

### Community 84 - "Search"
Cohesion: 0.16
Nodes (5): ParameterSpace, ParamSpec, Search, Point, Result

### Community 85 - "main"
Cohesion: 0.18
Nodes (5): Cliente, main(), marcar_mallas_compartidas(), resumen(), urls_de_programas()

### Community 87 - ".runCondition"
Cohesion: 0.12
Nodes (10): Condition, ASSISTED, REACTIVE, Experiment, Progress, Setup, BehaviorParams, OfferParams (+2 more)

### Community 88 - "Override"
Cohesion: 0.11
Nodes (10): Canal, StreamObserver<>, Fin, StreamObserver<>, CanalDeCambios, RespuestaMotor, Ack, Rechazado (+2 more)

### Community 89 - "Analysis"
Cohesion: 0.29
Nodes (10): Analysis, ClashCheck, MainHypothesis, Normality, PairedComparison, Params, Result, SubgroupRow (+2 more)

### Community 90 - "benchmarks README"
Cohesion: 0.11
Nodes (16): benchmarks (microbenchmarks JMH), BacktrackingBenchmark, CatalogLookupBenchmark, ExportSolverCases (herramienta de comparación con Rust), JMH, JwtVerifyBenchmark, SolverComparisonBenchmark, JwtAuthFilter (adapters/gateway-http) (+8 more)

### Community 91 - "docker compose (3)"
Cohesion: 0.13
Nodes (15): labels, sched.stack, traefik.enable, traefik.http.middlewares.engine-bodylimit.buffering.maxrequestbodybytes, traefik.http.middlewares.engine-bodylimit.buffering.memrequestbodybytes, traefik.http.middlewares.engine-inflight.inflightreq.amount, traefik.http.middlewares.engine-inflight.inflightreq.sourcecriterion.ipstrategy.depth, traefik.http.middlewares.engine-ratelimit.ratelimit.average (+7 more)

### Community 92 - "AlternativesController"
Cohesion: 0.29
Nodes (8): AlternativesController, AlternativeDto, AlternativesRequestDto, AlternativesResponse, ChangeDto, ChoiceDto, ClashDto, ConflictsDto

### Community 93 - "environment"
Cohesion: 0.06
Nodes (33): context, target, SDK_DB_CLAVE, SDK_DB_URL, SDK_DB_USUARIO, SDK_DETECCION, SDK_INTERVALO_MS, SDK_LECTURA_COMPLETA_CADA_MS (+25 more)

### Community 94 - "normalizar"
Cohesion: 0.17
Nodes (8): encontrar_enlace_malla(), encontrar_inicio_propedeutico(), leer_cabecera(), limpiar(), normalizar(), procesar_programa(), sha256_de(), titulo_de_pagina()

### Community 95 - ".run"
Cohesion: 0.21
Nodes (5): SeatStorm, Result, Sender, SeatStormTest, Sent

### Community 96 - "EngineEndToEndTest.java"
Cohesion: 0.04
Nodes (4): CatalogGrpcService, CanalCaido, FuenteNoDisponible, MotorNoDisponible

### Community 98 - "docker compose (4)"
Cohesion: 0.15
Nodes (13): GF_ANALYTICS_CHECK_FOR_PLUGIN_UPDATES, GF_ANALYTICS_CHECK_FOR_UPDATES, GF_ANALYTICS_FEEDBACK_LINKS_ENABLED, GF_ANALYTICS_REPORTING_ENABLED, GF_AUTH_ANONYMOUS_ENABLED, GF_AUTH_DISABLE_LOGIN_FORM, GF_DASHBOARDS_DEFAULT_HOME_DASHBOARD_PATH, GF_NEWS_NEWS_FEED_ENABLED (+5 more)

### Community 99 - "2.2 Pruebas"
Cohesion: 0.13
Nodes (14): 1.1 Matriz de cruces perezosa, 1.2 `penaltyOf` sin streams y penalización calculada una vez, 1.3 Máscaras de franjas una vez por grupo (dominio), 1.4 Rangos sin comparar textos, 1. Qué cambió y por qué es exacto, 2.1 Comparación diferencial (misma salida, byte a byte), 2.2 Pruebas, 2. Prueba de exactitud (+6 more)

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
Nodes (65): active_run(), blocking_for_demo(), blocking_for_tests(), busy_ports(), cached_containers(), catalog_info(), classify(), compose_cmd() (+57 more)

### Community 106 - "prometheus (2)"
Cohesion: 0.17
Nodes (11): apiVersion, datasources, access, editable, isDefault, jsonData, name, type (+3 more)

### Community 107 - "rules"
Cohesion: 0.17
Nodes (11): summary, groups, name, rules, severity, alert, annotations, expr (+3 more)

### Community 108 - "Conceptos base"
Cohesion: 0.12
Nodes (53): gateway-http README, adapters README, application README, ADR 0000: plantilla, ADR 0001: arquitectura hexagonal con un módulo Maven por capa, ADR 0002: la institución empuja todos los datos, Adaptadores grpc-catalog y grpc-events (LoadCatalog, SyncChanges), ADR 0003: réplica en memoria del catálogo (+45 more)

### Community 109 - "Importador de planes de estudio del ITM (prototipo)"
Cohesion: 0.17
Nodes (11): Cómo lee el PDF, Cómo se ejecuta, De dónde salen los datos, Importador de planes de estudio del ITM (prototipo), Limitaciones, Por qué hay un certificado extra, Quién usa `planes.json`, Qué cambió para pasar de 21 a 35 validados (+3 more)

### Community 112 - "services"
Cohesion: 0.29
Nodes (6): ports, ports, name, services, ingest, lb

### Community 113 - "bench README (load test)"
Cohesion: 0.05
Nodes (46): EngineMetrics port, bench README (load test), async-profiler, Controlled conditions (fixed seed, pinned cores, 3 reps), Quality scenarios E1 and E2, generate_scenario.py (--profile itm), ITM data profile (24 programs x 9 semesters, 29,755 students), Measurement conditions table (token, warmup, catalog, date) (+38 more)

### Community 114 - "Warmup"
Cohesion: 0.17
Nodes (4): ReplicaMeters, Warmup, Report, WarmupMeters

### Community 115 - "Módulos adapters/* (HTTP, gRPC, NATS, in-memory)"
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
Nodes (7): Cambio, GrupoActualizado, Diferencias, Cambios, RecargaCompleta, Resultado, DiferenciasTest

### Community 119 - "Override"
Cohesion: 0.15
Nodes (6): EstadoFalso, FuenteFalsa, Guion, MotorFalso, CanalDeCambios, RelojFalso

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

### Community 124 - "Summary"
Cohesion: 0.19
Nodes (3): Descriptive, Summary, BootstrapTest

### Community 126 - "WarmupSettings"
Cohesion: 0.20
Nodes (3): AotCache, WarmupSettings, WarmupSettingsTest

### Community 129 - "gateway-http adapter (HTTP student API)"
Cohesion: 0.05
Nodes (43): CombinationsController and AlternativesController, ExportJwtVectorsTest (Rust comparison tool), RequestIdFilter, BodySizeLimitFilter, AppSecurityHeadersFilter, gateway-http adapter (HTTP student API), HealthController (/health, /ready), JwtAuthFilter / JwtVerifier / PublicKeys, Demo web client page (Asistente de horarios), Avoid-slots grid (franjas a evitar) (+35 more)

### Community 130 - "Sincronizador"
Cohesion: 0.10
Nodes (9): EstadoLocal, InfoLectura, Resumen, Retroceso, Sincronizador, CuposCambiados, SincronizadorIncrementalTest, SincronizadorTest (+1 more)

### Community 132 - "run"
Cohesion: 0.33
Nodes (8): ENGINE_CPUS, MAX_COMBINATIONS, NATS_CPUS, record_environment(), run_k6(), sample(), run.sh script, wait_http()

### Community 133 - "CONTRIBUTING guide"
Cohesion: 0.07
Nodes (32): El repositorio, Grafo del proyecto (graphify), Instrucciones para Claude en este repositorio, CONTRIBUTING guide, ADR process (Propuesto -> Aceptado, dated notes), Conventional Commits convention, gRPC proto compatibility rules (v1 vs v2), JaCoCo coverage thresholds for domain, solver, application (+24 more)

### Community 134 - "Por qué el motor rinde menos con materias reales del ITM"
Cohesion: 0.18
Nodes (11): 1. Qué se corrió y cómo reproducirlo, 2. CPU y memoria por solicitud a 3.000/s, 3. Dónde se va el tiempo del solver, 4.1 En el motor durante el pico (`pico_r1_t8000_prom_engine1.txt`, métricas `sched_search_*`), 4.2 Sin red, con el mismo solver y configuración (150 ms, 5 resultados; ~34.500 solicitudes por escenario), 4.3 El árbol sí puede crecer (cola, no promedio), 4. Esfuerzo de búsqueda medido directamente, 5. ¿Es realista que un curso tenga hasta 100 grupos? (+3 more)

### Community 135 - "java.util.SplittableRandom"
Cohesion: 0.10
Nodes (9): Curriculum, PopulationParams, ShiftWeights, OfferGenerator, ProfileGenerator, Shift, MANANA, NOCHE (+1 more)

### Community 136 - "test app"
Cohesion: 0.12
Nodes (7): ExperimentRunConfig, fake_finished_run(), sandbox(), test_experiment_tab_marks_variant_runs(), test_experiment_tab_shows_results_of_a_finished_run(), test_history_tab_delete_needs_the_confirmation_checkbox(), test_history_tab_lists_runs_and_compares_experiments()

### Community 138 - "E2: una busqueda que explota"
Cohesion: 0.20
Nodes (10): BacktrackingSolver, Casos de uso: GenerateCombinations, SuggestAlternatives, IngestCatalog, IngestCatalogEvent, ApplyLogEntry, CatalogReplica, Puerto EngineMetrics y MicrometerEngineMetrics, ForwardCheckingSolver, Observabilidad: metricas Prometheus, logs y confidencialidad, S2: motor dispone de 200 ms p99, S6: respuestas no garantizadas aceptables si se avisa (+2 more)

### Community 139 - "Alternative"
Cohesion: 0.12
Nodes (6): Tests, Alternative, GREATER, LESS, TWO_SIDED, TestsTest

### Community 140 - "docker compose.pico (3)"
Cohesion: 0.56
Nodes (9): labels, labels, labels, sched.stack, traefik.enable, traefik.http.routers.engine.entrypoints, traefik.http.routers.engine.rule, traefik.http.services.engine.loadbalancer.server.port (+1 more)

### Community 141 - "overflow run"
Cohesion: 0.39
Nodes (6): LC_ALL, poll_start(), overflow-run.sh script, sleep_until_ms(), snap(), wait_until()

### Community 143 - "docker compose (7)"
Cohesion: 0.25
Nodes (8): replicas, depends_on, deploy, image, pull_policy, restart, volumes, engine

### Community 144 - "docker compose (8)"
Cohesion: 0.25
Nodes (8): depends_on, entrypoint, image, ports, profiles, restart, volumes, grafana

### Community 146 - "pytest"
Cohesion: 0.05
Nodes (36): demo_is_off(), crear_rol_lector(), migrar(), main(), base(), cfg(), _docker(), llave_pem() (+28 more)

### Community 148 - "json"
Cohesion: 0.09
Nodes (22): b64(), main(), token(), load_run(), cum(), jit_between(), _cpu_in_window(), step_results() (+14 more)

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

### Community 160 - "JetStreamCatalogLog"
Cohesion: 0.20
Nodes (6): JetStreamCatalogLog, PortFailure, PortException, Kind, INVALID_DATA, UNAVAILABLE

### Community 162 - "conceptos base (2)"
Cohesion: 0.33
Nodes (5): Docker y Docker Compose, Healthcheck y sondas (/health, /ready), Kubernetes (solo guia), Recolector de basura Serial, Traefik (balanceador con limites)

### Community 166 - "list"
Cohesion: 0.09
Nodes (5): Combinations, ApplyOutcome, APPLIED, DUPLICATE, TimeSlot

### Community 168 - "cpu"
Cohesion: 1.00
Nodes (3): CPU usage vs load chart (Uso de CPU segun la carga), Java CPU series: ~50% at 1000 rps rising to 120% at 8000 rps, Container CPU limit of 2 cores (200%)

### Community 182 - "_pdf"
Cohesion: 0.38
Nodes (6): _pdf(), test_pdf_real_con_reglas_nuevas(), test_pdf_real_financiera_separa_las_propedeuticas(), test_pdf_real_fisica_se_valida_con_el_total_del_programa(), test_pdf_real_inconsistente_no_se_valida(), test_pdf_real_valida_contra_el_pie()

### Community 183 - "Override"
Cohesion: 0.21
Nodes (3): StreamObserver<>, StreamObserver<>, StreamObserver<>

### Community 184 - "0014. Construir una universidad simulada y desarrollar el SDK contra ella"
Cohesion: 0.29
Nodes (7): 0014. Construir una universidad simulada y desarrollar el SDK contra ella, Alternativas consideradas, Consecuencias, Contexto, Decisión, Nota (2026-12-03): fase 2 hecha, Nota (2026-12-05): la universidad simulada ahora sirve para medir

### Community 187 - "prometheus"
Cohesion: 0.25
Nodes (8): command, depends_on, image, ports, profiles, restart, volumes, prometheus

### Community 190 - "university/start.sh"
Cohesion: 0.47
Nodes (5): esperar_api(), HOST_GID, HOST_UID, preparar_env(), start.sh script

### Community 191 - ".read"
Cohesion: 0.16
Nodes (5): SequenceGap, Admission, DUPLICATE, NEXT, SequenceGapException

### Community 192 - "Pair"
Cohesion: 0.28
Nodes (3): PairedResults, Pair, AnalysisTest

### Community 193 - "Mediciones del SDK sobre la base de la universidad"
Cohesion: 0.33
Nodes (6): Límites de estas mediciones, Mediciones del SDK sobre la base de la universidad, Qué se concluye, Qué se midió y cómo, Resultados: universidad grande (`--estudiantes 30000`: unos 4 440 grupos y 6 988 franjas horarias), Resultados: universidad simulada de tamaño por defecto (1 871 grupos, 2 000 estudiantes)

### Community 194 - "EventStream"
Cohesion: 0.22
Nodes (3): EventStream, StreamObserver<>, StreamObserver<>

### Community 195 - "BacktrackingSolver"
Cohesion: 0.18
Nodes (4): BacktrackingSolver, BacktrackingSolverTest, RankingTest, Case

### Community 197 - "SDK como agente instalado en la universidad (sdk/)"
Cohesion: 0.40
Nodes (3): Contrato proto/ (institution/v1), Detección de cambios por consulta periódica (v1), Puertos del SDK: FuenteAcademica, Motor, EstadoLocal

### Community 199 - "0013. Aplicar filtros estrictos del estudiante (jornada, sede y franjas) antes de buscar"
Cohesion: 0.40
Nodes (5): 0013. Aplicar filtros estrictos del estudiante (jornada, sede y franjas) antes de buscar, Alternativas consideradas, Consecuencias, Contexto, Decisión

### Community 200 - "FuentePostgres"
Cohesion: 0.09
Nodes (7): FuentePostgres, Lectura, LecturaCompleta, ConstructorDeFoto, Acumulado, FilaGrupo, ConstructorDeFotoTest

### Community 211 - "overflow-summary.py"
Cohesion: 0.11
Nodes (9): prom(), alloc(), classify(), classify_frame(), cpu(), frame_name(), own_methods(), read() (+1 more)

### Community 212 - "test_experiments.py"
Cohesion: 0.13
Nodes (26): build_config(), is_variant(), list_base_configs(), load_analysis(), metadata(), start(), validate(), fake_script() (+18 more)

### Community 216 - "AotTrainingTest.java"
Cohesion: 0.12
Nodes (9): 0015. Arrancar cada réplica con una caché AOT de la JVM entrenada al construir la imagen, Alternativas consideradas, Consecuencias, Contexto, Decisión, Medidas, SchedServer, AotTrainingTest (+1 more)

### Community 219 - "first-requests.js"
Cohesion: 0.17
Nodes (10): all, alts, bad, combos, FIRST, options, RATE, rest (+2 more)

### Community 226 - "Caché AOT de la JVM: arranque, calentamiento y primeras solicitudes de una réplica"
Cohesion: 0.20
Nodes (9): 1. Arranque y primeras solicitudes a 400/s (`aot_runs_400_arranque.tsv`), 2. Topes del calentamiento con caché, a 400/s (`aot_runs_400_topes.tsv`), 3. A 1.200/s: donde se ve la diferencia (`aot_runs_1200_a.tsv` y `aot_runs_1200_b.tsv`), 4. A 3.000/s no se puede comparar (`aot_runs_3000_saturado.tsv`), 5. Comprobación final con la imagen definitiva y el tope automático (`aot_runs_1200_final.tsv`), Caché AOT de la JVM: arranque, calentamiento y primeras solicitudes de una réplica, Condiciones (iguales en todas las corridas), Qué no se midió o amenaza la validez (+1 more)

### Community 232 - "deploy (despliegue local con Docker Compose)"
Cohesion: 0.18
Nodes (9): deploy (despliegue local con Docker Compose), docker-compose.yml del despliegue, NATS / JetStream, Perfil observability (Prometheus, Grafana, cAdvisor), setup-dev.sh (secretos y certificados), Traefik (balanceador), Traefik como balanceador (descartado nginx), Solución de problemas (+1 more)

### Community 233 - "matrix"
Cohesion: 0.29
Nodes (8): strategy, nombre, target, include, suite, strategy, fail-fast, matrix

### Community 237 - "load.js"
Cohesion: 0.33
Nodes (3): options, RATE, students

### Community 238 - "ci.yml"
Cohesion: 0.33
Nodes (5): concurrency, cancel-in-progress, group, jobs, name

### Community 239 - "steps"
Cohesion: 0.33
Nodes (6): name, runs-on, steps, build, if, name

### Community 240 - "python"
Cohesion: 0.33
Nodes (6): python, name, runs-on, steps, run, working-directory

### Community 243 - "aot-compare.sh"
Cohesion: 0.70
Nodes (4): cleanup(), run_one(), aot-compare.sh script, ts_of()

### Community 244 - "docker"
Cohesion: 0.40
Nodes (5): name, runs-on, steps, docker, uses

### Community 245 - "on"
Cohesion: 0.40
Nodes (5): on, pull_request, push, workflow_dispatch, branches

### Community 249 - "Catalog"
Cohesion: 0.16
Nodes (3): Reader, Catalog, Entry

## Knowledge Gaps
- **190 isolated node(s):** `ADR-0006`, `NO_SEATS`, `CLASH`, `NOT_SELECTED`, `FILTERED` (+185 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 1289 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **80 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `Módulo domain` connect `CONTRIBUTING guide` to `EngineEndToEndTest.java`, `Conceptos base`?**
  _High betweenness centrality (0.049) - this node is a cross-community bridge._
- **Are the 38 inferred relationships involving `CourseId` (e.g. with `.engine()` and `.section()`) actually correct?**
  _`CourseId` has 38 INFERRED edges - model-reasoned connections that need verification._
- **What connects `ADR-0006`, `NO_SEATS`, `CLASH` to the rest of the system?**
  _190 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `Criterion` be split into smaller, more focused modules?**
  _Cohesion score 0.1206896551724138 - nodes in this community are weakly interconnected._
- **Why does `Section` connect `CourseId` to `RankedSearch`, `Convert`, `java.util.SplittableRandom`, `JetStreamIntegrationTest`, `.load`, `RequestLimits`, `CatalogReplica`, `Problem`, `list`, `WarmupTest`, `duration`, `Readiness`, `.execute`, `Schedule`, `WeekSpansTest`, `IngestGrpcMutualTlsTest`, `AssistedStudent`, `.execute`, `.assertFalse`, `BacktrackingSolver`, `Forward Checking Solver Test`, `.penaltyOf`, `.combinations`, `LogConfidentialityTest.java`, `Warmup End To End Test`, `assertequals`, `.runCondition`, `EngineEndToEndTest.java`, `Export Solver Cases`, `.prepare`, `2.2 Pruebas`, `Time Limit Test`, `Catalog`?**
  _High betweenness centrality (0.042) - this node is a cross-community bridge._
- **Are the 43 inferred relationships involving `SectionId` (e.g. with `.section()` and `.engine()`) actually correct?**
  _`SectionId` has 43 INFERRED edges - model-reasoned connections that need verification._
- **Should `history.py` be split into smaller, more focused modules?**
  _Cohesion score 0.06103286384976526 - nodes in this community are weakly interconnected._