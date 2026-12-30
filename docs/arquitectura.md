# Arquitectura

> **Términos técnicos.** Si alguno de estos términos es nuevo, cada enlace lo explica desde cero en [conceptos-base.md](conceptos-base.md), y el [glosario](glosario.md) traduce el vocabulario del dominio: [NATS/JetStream](conceptos-base.md#nats-y-jetstream) (mensajería que guarda en orden el historial del catálogo); [gRPC](conceptos-base.md#grpc-y-protocol-buffers) (llamadas remotas entre programas con mensajes binarios); [protobuf](conceptos-base.md#grpc-y-protocol-buffers) (formato binario de esos mensajes); [TLS/mTLS](conceptos-base.md#tls-mtls-certificados-ca-y-openssl) (conexión cifrada; en mTLS el servidor también exige certificado al cliente); [CA](conceptos-base.md#tls-mtls-certificados-ca-y-openssl) (autoridad que firma certificados); [JWT/Bearer](conceptos-base.md#jwt-y-bearer) (token firmado enviado en `Authorization: Bearer`); [EdDSA/Ed25519](conceptos-base.md#firma-eddsa-ed25519-y-llaves-pública-y-privada) (algoritmo de firma con llave pública y privada); [kid](conceptos-base.md#kid-el-identificador-de-la-llave) (nombre de la llave con que se firmó el token); [SDK](conceptos-base.md#piezas-del-sdk-propuesto-sql-jdbc-postgresql-yaml-y-cdc) (agente que cada universidad instalaría para enviar su catálogo; todavía no existe); [ADR](conceptos-base.md#adr-decisiones-de-arquitectura) (registro de una decisión de arquitectura); [JVM/JIT](conceptos-base.md#jit-y-calentamiento) (la máquina virtual de Java y su compilador que optimiza el código mientras corre); [Traefik](conceptos-base.md#traefik) (balanceador de carga); [p99/SLO](conceptos-base.md#prometheus-micrometer-y-métricas) (p99 es el valor bajo el cual está el 99 % de las mediciones; SLO es la meta de calidad fijada); [Prometheus/Micrometer](conceptos-base.md#prometheus-micrometer-y-métricas) (recolector y librería de métricas); [ECS/MDC](conceptos-base.md#logs-y-formato-ecs) (estándar de campos de los logs en JSON y contexto de cada línea de log); [MRV](conceptos-base.md#mrv) (decidir primero el curso con menos grupos posibles); [ArchUnit](conceptos-base.md#archunit) (reglas de arquitectura escritas como pruebas); [JaCoCo](conceptos-base.md#jacoco-y-la-cobertura) (mide la cobertura de las pruebas); [Testcontainers](conceptos-base.md#testcontainers) (levanta contenedores reales desde las pruebas); [JMH](conceptos-base.md#jmh) (microbenchmarks de Java); [CI](conceptos-base.md#github-actions-integración-continua) (integración continua: compila y prueba cada cambio); [Actuator](conceptos-base.md#actuator) (módulo de Spring Boot que publica estado y métricas).

Cómo está armado el motor y cómo fluyen los datos. El porqué de cada decisión está en los
[ADRs](adr/); aquí se explica cómo encajan las piezas.

## La idea en una frase

La institución **empuja** su catálogo (grupos, horarios y cupos) al motor. El motor guarda una
**réplica en memoria** y, cuando un estudiante pregunta, calcula al instante qué combinaciones
de grupos son compatibles. Nunca consulta a la institución durante una solicitud
([ADR 0002](adr/0002-roles-de-la-institucion.md)).

## Despliegue

```mermaid
flowchart LR
    subgraph U["Universidad"]
        BD[("Sistema académico")]
        SDK["SDK / agente<br/>(sdk/)"]
        WEB["Portal de matrícula"]
    end

    subgraph M["Motor"]
        ING["ingest<br/>SCHED_ROLE=ingest<br/>(una sola)"]
        NATS[("NATS JetStream<br/>historial del catálogo")]
        E1["engine #1<br/>SCHED_ROLE=query"]
        E2["engine #2"]
        EN["engine #N"]
        LB["Traefik"]
    end

    EST(("Estudiante"))

    BD --> SDK
    SDK -- "gRPC :50051<br/>carga completa y cambios" --> ING
    ING -- "escribe" --> NATS
    NATS -- "lee" --> ING
    NATS -- "lee" --> E1
    NATS -- "lee" --> E2
    NATS -- "lee" --> EN
    EST --> WEB
    WEB -- "HTTP :8080<br/>POST /combinations" --> LB
    LB --> E1
    LB --> E2
    LB --> EN
```

- **Una sola instancia de ingesta** recibe los datos de la institución, valida el orden de los
  cambios (`seq`) y los escribe en el historial. Tener un solo escritor evita coordinar la
  numeración entre varias instancias ([ADR 0005](adr/0005-varias-instancias-con-historial-compartido.md)).
- **NATS JetStream** guarda el historial: la última carga completa y los cambios posteriores.
  Al escribir una carga completa se borra lo anterior, así que el historial nunca crece sin
  límite.
- **Todas las instancias**, la de ingesta incluida, leen el historial en orden y lo aplican a
  su réplica local. Mismas entradas en el mismo orden producen el mismo catálogo en todas.
- **Las instancias de consulta** se escalan horizontalmente detrás de Traefik, que solo les
  envía tráfico cuando `/ready` responde 200, es decir, cuando su réplica ya está al día y la JVM ya se calentó
  (consultas sintéticas en proceso, 10-60 s la primera vez; ver [Calentamiento de la JVM](inicio-rapido.md#calentamiento-de-la-jvm)).
- Con `SCHED_ROLE=all`, un solo proceso hace ingesta y consultas. Sirve para desarrollo y
  despliegues pequeños, pero igual necesita NATS.

El SDK es el agente de [`sdk/`](../sdk/README.md) (diseño en [sdk.md](sdk.md)); el simulador cumple su papel con escenarios sintéticos.

## Seguridad

El motor se despliega en la infraestructura de la institución y maneja datos académicos, así que
cada frontera tiene su control. Los valores por defecto son los seguros; relajarlos es siempre
una decisión explícita y el motor lo advierte en el log.

| Frontera | Control | Configuración |
|---|---|---|
| Institución → ingesta (gRPC) | TLS con **autenticación mutua**: solo conecta un cliente con certificado firmado por la CA de la institución | `SCHED_GRPC_TLS=required` (defecto), `SCHED_GRPC_TLS_CERT/KEY/CLIENT_CA`. Sin los archivos no arranca |
| Estudiante → consultas (HTTP) | **Token firmado** (JWT EdDSA/Ed25519) por la institución, con vida corta; el contexto del estudiante sale del token ([ADR 0004](adr/0004-contexto-del-estudiante-en-token-firmado.md)) | `SCHED_AUTH=jwt` (defecto), `SCHED_JWT_*`. Sin llaves no arranca. Con `SCHED_AUTH=none`, los roles que atienden consultas tampoco arrancan, salvo con `SCHED_ALLOW_INSECURE_AUTH=true` (solo desarrollo y pruebas). `/health` y `/ready` quedan sin token |
| Motor → NATS | Usuario y contraseña (o token), TLS opcional y permisos mínimos: el usuario `ingest` solo publica en `<prefijo>.catalog.>` y usa la API de su stream; el usuario `query` solo lee | `SCHED_NATS_USER/PASSWORD/TOKEN`, `SCHED_NATS_TLS_CA`, `deploy/nats/nats.conf` |
| Motor → NATS (dos usuarios) | `ingest` publica y depura el historial; `query` (las réplicas de consulta) solo lo lee, así que una réplica comprometida no puede alterarlo | `NATS_INGEST_PASSWORD`, `NATS_QUERY_PASSWORD`, `deploy/nats/nats.conf` |
| Internet → balanceador | Traefik sin panel, con límite de solicitudes por IP y simultáneas, y de tamaño del cuerpo | etiquetas de `engine` en `deploy/docker-compose.yml` |
| Traefik → Docker | Traefik **no** monta el socket de Docker: un `docker-socket-proxy` de solo lectura (solo `CONTAINERS`) le deja ver qué réplicas hay | servicio `docker-socket-proxy` en `deploy/docker-compose.yml` |
| Puertos del equipo | Los puertos publicados escuchan solo en `127.0.0.1`; abrirlos a la red es una decisión explícita | `SCHED_BIND` en `deploy/.env` |
| Dentro del motor | Límites de cursos, ventanas e ids por solicitud, tamaño de cuerpo y tiempo máximo de búsqueda | `SCHED_MAX_*`, `SCHED_SEARCH_TIMEOUT_MS` |

```mermaid
flowchart LR
    SDK["SDK / institución"] -- "gRPC · mTLS" --> ING["ingest"]
    EST(("Estudiante")) -- "HTTP · Bearer JWT EdDSA" --> LB["Traefik<br/>(límites por IP y de cuerpo)"]
    LB --> Q["engine (query)<br/>verifica la firma"]
    ING -- "TLS + usuario" --> NATS[("NATS<br/>permisos mínimos")]
    Q -- "TLS + usuario" --> NATS
```

Criterios que guían estos controles:

- **Confidencialidad:** los canales entre partes distintas van cifrados. El TLS del HTTP de los
  estudiantes se termina en el ingress de la institución (o en Traefik con su propio
  certificado): el despliegue de desarrollo lo sirve en claro. La autenticación mutua evita que
  un tercero se haga pasar por la institución al enviar el catálogo.
- **El motor no conserva datos personales:** no tiene base de datos; el catálogo está en memoria
  y en el historial de NATS (sin estudiantes); el contexto del estudiante vive solo durante la
  solicitud y los logs nunca incluyen el token ni su contenido (solo un motivo genérico y el
  `kid`).
- **Integridad del contexto:** el estudiante no puede alterar sus cursos habilitados porque salen
  de un token cuya firma solo la institución puede producir. La verificación vive en el adaptador
  HTTP (`JwtAuthFilter`, `JwtVerifier`); los casos de uso reciben el contexto ya verificado y no
  saben de tokens.
- **Secretos fuera del repositorio:** certificados, llaves y contraseñas de desarrollo los genera
  `deploy/setup-dev.sh` y están en `.gitignore`. En producción los entrega el gestor de secretos
  de la institución.

Los contenedores de `deploy/` también llevan límites de memoria y CPU, comprobaciones de salud
(*healthchecks*) y versiones de imagen fijas (`nats:2.15.4-alpine`, `traefik:v3.8.3`): detalle en
[`deploy/README.md`](../deploy/README.md). Las revisiones automáticas de seguridad de la CI (CodeQL,
Trivy, Dependabot) están en [CONTRIBUTING.md](../CONTRIBUTING.md#revisiones-automáticas-ci) y la política para reportar fallos en
[SECURITY.md](../SECURITY.md).

Pendiente (no cubierto aquí): el WebSocket de avisos en vivo, cuando exista, debe verificar el
mismo token al abrirse; y la rotación automática de certificados.

## Recorrido de los datos

```mermaid
sequenceDiagram
    autonumber
    participant SDK as SDK / simulador
    participant ING as ingest
    participant LOG as NATS JetStream
    participant Q as engine (query)
    participant EST as Estudiante

    Note over Q: Al arrancar lee el historial.<br/>Cuando no queda nada pendiente y hay catálogo fresco, calienta la JVM (una vez) y entonces /ready = 200
    SDK->>ING: LoadCatalog(seq=1, grupos…)
    ING->>LOG: Snapshot(seq=1) y purga lo anterior
    LOG-->>Q: Snapshot(seq=1)
    Note over Q: Réplica recargada (seq=1)
    SDK->>ING: SyncChanges: SeatsChanged(seq=2)
    ING->>ING: ¿seq == último + 1?
    ING->>LOG: Change(seq=2)
    ING-->>SDK: Ack(seq=2)
    LOG-->>Q: Change(seq=2)
    EST->>Q: POST /combinations
    Q->>Q: Grupos con cupo de sus cursos y búsqueda sin cruces
    Q-->>EST: catalog_seq=2, stale=false, schedules…
```

Si llega un `seq` con hueco (por ejemplo 5 cuando se esperaba 3), la ingesta responde
`ResyncRequired`, escribe `SyncLost` en el historial y todas las réplicas pasan a marcar sus
respuestas con `stale = true` hasta la siguiente carga completa. Lo mismo ocurre si se cierra
la conexión de cambios. El protocolo completo está en
[contrato-institucion.md](contrato-institucion.md). Los grupos sin horario fijo (virtuales asincrónicos) se envían
con `slots` vacío ([ADR 0022](adr/0022-grupos-sin-horario.md)). Los que duran solo parte del periodo llevan `start_date` y
`end_date` ([ADR 0025](adr/0025-grupos-con-fechas.md)); dos de ellos pueden compartir hora si no coinciden en fechas. Lo que hoy no soporta (semanas alternas,
rotación de llaves sin reiniciar, etc.) está en sus
[limitaciones conocidas para otras universidades](contrato-institucion.md#limitaciones-conocidas-para-otras-universidades).

## Capas (arquitectura hexagonal)

Cada capa es un módulo Maven. Las dependencias solo apuntan hacia adentro y Maven impide lo
contrario: el dominio no puede importar Spring, gRPC ni NATS porque no los tiene como
dependencia ([ADR 0001](adr/0001-arquitectura-hexagonal.md)). Además, las reglas de ArchUnit de
[`quality`](../quality/src/test/java/sched/architecture/ArchitectureTest.java) lo vigilan en cada
`verify` (ver [Pruebas y calidad](#pruebas-y-calidad)): una dependencia indebida, aunque
compile, rompe la build.

```mermaid
flowchart TB
    subgraph IN["Adaptadores de entrada"]
        HTTP["gateway-http<br/>Spring MVC"]
        GC["grpc-catalog"]
        GE["grpc-events"]
    end
    subgraph OUT["Adaptadores de salida"]
        NB["nats-bus<br/>JetStream"]
        IM["in-memory"]
    end
    subgraph CORE["Núcleo"]
        APP["application<br/>casos de uso y puertos"]
        SOL["solver"]
        DOM["domain"]
    end
    SRV["server<br/>composición (Spring Boot)"]
    PROTO["proto<br/>contrato .proto"]

    HTTP --> APP
    GC --> APP
    GE --> APP
    GC --> PROTO
    GE --> PROTO
    NB --> APP
    NB --> PROTO
    IM --> APP
    APP --> SOL
    APP --> DOM
    SOL --> DOM
    SRV --> HTTP
    SRV --> GC
    SRV --> GE
    SRV --> NB
```

Cada carpeta tiene su propio README con qué contiene, de qué depende y cómo probarla sola: [domain](../domain/README.md), [solver](../solver/README.md), [application](../application/README.md), [proto](../proto/README.md), [adapters](../adapters/README.md), [server](../server/README.md), [sdk](../sdk/README.md), [simulation](../simulation/README.md), [benchmarks](../benchmarks/README.md), [comparison](../comparison/README.md), [quality](../quality/README.md) y [deploy](../deploy/README.md).

| Módulo | Qué contiene | Depende de |
|---|---|---|
| `domain` | Modelo puro: `Catalog`, `Section`, `TimeSlot`, `CatalogEvent`. Sin dependencias externas | nada |
| `solver` | `ForwardCheckingSolver` y `BacktrackingSolver`: búsqueda de combinaciones sin cruces; con criterios ordenados del estudiante, `RankedSearch` (ramificación y poda con vector de costos; sus piezas están en [solver/README.md](../solver/README.md)) | `domain` |
| `application` | Casos de uso, `CatalogReplica` y los puertos `CatalogLog` y `EngineMetrics` | `domain`, `solver` |
| `proto` | Los `.proto` y `Convert`, que traduce entre protobuf y el dominio | `domain` |
| `adapters/*` | Traducen el mundo exterior (HTTP, gRPC, NATS) a llamadas a los casos de uso | `application`, `proto` |
| `server` | Crea los adaptadores y los conecta según `SCHED_ROLE`. Es el único que conoce todo | todos |
| `simulation` | Institución simulada y simulador de escenarios | `application`, `solver`, `proto`, `in-memory` |
| `sdk` | Agente que la universidad instala para enviar su catálogo ([sdk.md](sdk.md)) | `proto` (sin su `domain`) |
| `benchmarks` | Microbenchmarks JMH del solver, del catálogo y de la verificación del token | `solver`, `domain`, `adapters/gateway-http` |
| `comparison` | Compara el solver con buscadores externos (OR-Tools CP-SAT y Choco). Solo se construye con `-Pcomparacion` y no se despliega | `domain`, `solver`, `application`, `in-memory`, `simulation` |
| `quality` | Reglas de arquitectura (ArchUnit) y reporte agregado de cobertura (JaCoCo). Sin código de producción | todos (solo lee sus clases) |

## Qué clase hace qué

Para entender el código, conviene leerlo en este orden:

1. **Modelo** — [`Catalog`](../domain/src/main/java/sched/domain/Catalog.java): el catálogo
   en memoria. `apply` aplica un cambio respetando el orden de `seq` y `openSectionsOf`
   devuelve los grupos con cupo de unos cursos.
2. **Búsqueda** — [`ForwardCheckingSolver`](../solver/src/main/java/sched/solver/ForwardCheckingSolver.java)
   (por defecto, `SCHED_SOLVER=forward-checking`): búsqueda con retroceso donde cada curso es
   una variable y sus grupos son su dominio. Cada grupo trae sus franjas ya
   ordenadas como intervalos ([`WeekSpans`](../domain/src/main/java/sched/domain/WeekSpans.java),
   calculadas una sola vez cuando el grupo entra al catálogo) y los cruces entre grupos se
   calculan de forma perezosa: la fila de cruces de un grupo se arma la primera vez que la
   búsqueda lo prueba (ver [armado del solver](../bench/results/armado-del-solver.md)). Al elegir un grupo se quitan de los demás cursos los que chocan con
   él (forward checking); si un dominio queda vacío se retrocede de inmediato. Se asigna
   primero el curso con menos grupos restantes (MRV) y sus grupos se prueban por menor costo y
   luego por id, de modo que la salida es determinista.

   `Problem` admite un `SectionCost` opcional (no negativo, aditivo por curso). Con costo, el
   solver devuelve las `SCHED_MAX_COMBINATIONS` combinaciones de menor costo total con
   ramificación y poda (cota = costo parcial + menor costo posible de cada curso pendiente);
   sin costo se detiene en cuanto reúne las primeras. `solveScored` expone el costo de cada
   resultado. [`BacktrackingSolver`](../solver/src/main/java/sched/solver/BacktrackingSolver.java)
   (`SCHED_SOLVER=backtracking`) es la línea base: enumera y poda por cruce par a par; con costo
   enumera todo y ordena. Los microbenchmarks los comparan
   ([`SolverComparisonBenchmark`](../benchmarks/src/main/java/sched/benchmarks/SolverComparisonBenchmark.java);
   ver [bench/README.md](../bench/README.md#comparar-los-solvers)).
3. **Casos de uso** (en [`application`](../application/src/main/java/sched/application/)):

   | Clase | Cuándo se ejecuta | Qué hace |
   |---|---|---|
   | `GenerateCombinations` | `POST /combinations` | Lee la réplica y llama al solver |
   | `SuggestAlternatives` | `POST /alternatives` | Con la selección actual del estudiante, propone combinaciones que cambian lo mínimo (distancia, luego penalización), codificadas en un solo costo aditivo para el solver |
   | `IngestCatalog` | `LoadCatalog` (gRPC) | Escribe la carga completa en el historial |
   | `IngestCatalogEvent` | `SyncChanges` (gRPC) | Valida el `seq` con `IngestState` y escribe el cambio |
   | `ApplyLogEntry` | Por cada entrada del historial | Aplica la entrada a la réplica local |

4. **Estado compartido** — `CatalogReplica` (réplica con lectura concurrente y bandera
   `stale`), `IngestState` (último `seq` aceptado, solo en la ingesta) y `Readiness` (si la
   réplica ya está al día).
5. **Composición** — [`EngineConfig`](../server/src/main/java/sched/server/EngineConfig.java):
   qué se crea según el rol. Es el mejor punto de partida para ver cómo se conecta todo.

## Observabilidad

El motor se mide por fuera del núcleo: `domain`, `solver` y `application` no conocen Micrometer
(una regla de ArchUnit lo exige). `application` define el puerto
[`EngineMetrics`](../application/src/main/java/sched/application/ports/EngineMetrics.java), con
una implementación que no hace nada por defecto, y `server` lo implementa con Micrometer
(`MicrometerEngineMetrics`). Así el mismo código de los casos de uso corre con o sin medición.

**Puerto de administración.** `/actuator/prometheus` y `/actuator/health` se sirven en
`SCHED_MANAGEMENT_PORT` (por defecto `8081`), aparte del `8080` de los estudiantes. Ese puerto no
pasa por Traefik (que solo enruta el `8080`), no exige token y no expone ningún otro endpoint de
actuator (`env`, `beans`, `heapdump`... responden 404). **Solo debe alcanzarse desde la red
interna** (Prometheus): no lo publique al host ni lo ponga detrás del balanceador. Las sondas
`/health` y `/ready` siguen en el `8080` y son las que usa el orquestador.

**Métricas** (los nombres de Prometheus llevan el sufijo de su unidad: `_seconds`, `_total`):

| Métrica | Tipo | Qué mide |
|---|---|---|
| `sched_http_latency_seconds{endpoint,status}` | histograma | Latencia de `/combinations` y `/alternatives`, con cubetas de 10, 25, 50, 100, **200** (el SLO del [escenario E2](calidad/04-escenarios.md#e2-una-búsqueda-que-explota)), 500 ms y 1 s. De él salen los percentiles de todo el servicio con `histogram_quantile` |
| `sched_http_latency_quantiles_seconds{endpoint,status,quantile}` | resumen | p50, p95 y p99 de esa réplica (no se promedian entre réplicas; use el histograma para eso) |
| `sched_http_rejected_total{status}` | contador | Rechazos 4xx del motor: `401` (sin token o inválido), `400` (cuerpo inválido o contradice al token), `413` (cuerpo grande), `422` (tope de créditos) |
| `sched_search_duration_seconds{operation}` y `..._quantiles_seconds` | histograma y resumen | Solo la búsqueda del solver, sin la lectura de la réplica ni el HTTP; `operation` es `combinations` o `alternatives` |
| `sched_search_nodes{operation}` | resumen de distribución | Nodos explorados por búsqueda (solo `forward-checking`; el solver `backtracking` no los informa) |
| `sched_search_incomplete_total{operation}` | contador | Búsquedas cortadas por `SCHED_SEARCH_TIMEOUT_MS` (respuesta con `complete=false`): la medida que deja pendiente el [ADR 0009](adr/0009-tiempo-maximo-de-la-busqueda.md) |
| `sched_search_empty_total{operation}` | contador | Búsquedas sin ninguna combinación |
| `sched_replica_seq` | gauge | `seq` del catálogo de la réplica (`-1` si aún no hay carga completa) |
| `sched_replica_stale` | gauge 0/1 | `1` si la réplica está desactualizada ([ADR 0003](adr/0003-replica-del-catalogo.md)) |
| `sched_replica_ready` | gauge 0/1 | Lo mismo que `/ready`: `1` si la instancia recibe tráfico (incluye que ya se calentó) |
| `sched_warmup_duration_seconds` | gauge | Segundos que duró el calentamiento de la JVM; `-1` mientras no ha terminado (solo roles `query` y `all` con `SCHED_WARMUP=on`) |
| `sched_warmup_failed` | gauge 0/1 | `1` si el calentamiento terminó con una excepción: la instancia queda lista igualmente, pero conviene mirar el log |
| `sched_warmup_searches` | gauge | Solicitudes sintéticas que ejecutó el calentamiento. No cuentan en `sched_search_*` ni en `sched_http_*` |
| `sched_follower_lag` | gauge | Mensajes del historial que el follower aún no lee (`0` = al día) |
| `sched_follower_resyncs_total` | contador | Veces que el follower perdió NATS y empezó a releer el historial |
| `sched_ingest_events_total{outcome}` | contador | Cambios de la institución: `applied`, `duplicate`, `gap` (rechazado, pide carga completa) y `failed` (no se pudo escribir) |
| `sched_ingest_snapshots_total` | contador | Cargas completas escritas |
| `sched_ingest_sync_lost_total` | contador | Avisos de pérdida de sincronía con la institución |

Además salen las métricas estándar de la JVM y de Tomcat que publica Spring Boot. Todas llevan la
etiqueta `application="sched-engine"`; Prometheus añade `instance`. Las etiquetas son de cardinalidad
fija: ninguna lleva ids de estudiante, de curso ni de grupo.

Para verlas, en el despliegue de desarrollo: `docker compose -f deploy/docker-compose.yml --profile
observability up -d` y abrir <http://localhost:9090> (ver [inicio-rapido.md](inicio-rapido.md#métricas-y-logs)).
[`deploy/prometheus/rules.yml`](../deploy/prometheus/rules.yml) trae reglas de ejemplo: percentiles del
servicio, fracción de solicitudes dentro de 200 ms y alertas de p99, búsquedas cortadas y réplica
desactualizada.

**Logs.** `SCHED_LOG_FORMAT=text` (por defecto) o `json` (un objeto JSON por línea, formato ECS de
Spring Boot, para un recolector de logs). Cada solicitud HTTP lleva un **id de correlación**: se acepta
la cabecera `X-Request-Id` si es segura (letras, dígitos, `.`, `_`, `-`; hasta 64 caracteres), si no se
genera un UUID; se devuelve en la respuesta y va en el MDC como `request_id`, así que aparece en cada
línea de log de esa solicitud (en `json`, como campo; en `text`, entre corchetes). También lo llevan
los 401. Lo aplica [`RequestIdFilter`](../adapters/gateway-http/src/main/java/sched/adapters/http/RequestIdFilter.java),
el primero de la cadena de filtros.

**Política de confidencialidad de los logs.** El motor no conserva datos personales y los logs no
deben convertirse en un lugar donde sí se conserven:

- Nunca se registran el token (ni la cabecera `Authorization`, ni sus tramos), el cuerpo de la
  solicitud ni el id o los cursos del estudiante. Un rechazo registra solo el motivo genérico
  (`firma_invalida`, `token_mal_formado`...) y el `kid` de la llave, que es público.
- Las etiquetas de las métricas no llevan datos del estudiante.
- Si algún día hiciera falta correlacionar con un estudiante, use un identificador truncado y con
  hash, nunca el id (hay que decidirlo con la institución, porque aun así es un seudónimo).
- Spring MVC, en nivel DEBUG, registra el cuerpo ya leído (`Read "application/json" to [...]`). Por
  eso `application.properties` fija `org.springframework.web` en INFO aunque el nivel raíz sea DEBUG.
  **No lo baje en producción.**
- Lo comprueban [`LogConfidentialityTest`](../server/src/test/java/sched/server/LogConfidentialityTest.java)
  y la prueba de extremo a extremo, que capturan los logs con nivel DEBUG y verifican que no aparece
  ningún token, trozo de token, cuerpo ni id de estudiante.

## Pruebas y calidad

`./mvnw verify` ejecuta, además de las pruebas unitarias de cada módulo:

| Qué | Dónde | Cómo |
|---|---|---|
| **Reglas de arquitectura** (ArchUnit) | [`quality`](../quality/src/test/java/sched/architecture/ArchitectureTest.java) | `domain` solo depende de `java.*`; `solver`, solo de `domain`; `application`, de `domain`, `solver` y SLF4J (nada de adaptadores, `server`, Spring, gRPC, protobuf, NATS, Jackson ni Micrometer); los adaptadores no dependen entre sí; nada depende de `server`, `simulation` ni `benchmarks`; sin ciclos entre los paquetes de primer nivel. Del SDK: solo depende de sí mismo, del contrato generado para la institución (`sched.proto.institution`) y de sus librerías (Java, gRPC, protobuf, SLF4J, PostgreSQL, Prometheus y el servidor HTTP del JDK); su `dominio` solo usa `java.*`; `dominio` y `aplicacion` no conocen adaptadores, gRPC, protobuf, bases de datos ni Prometheus; y solo el paquete raíz `sched.sdk` arma las piezas (el resto no lo usa) |
| **Cobertura** (JaCoCo) | `target/site/jacoco` de cada módulo y `quality/target/site/jacoco-aggregate` (agregado) | `domain`, `solver` y `application` tienen un umbral mínimo de cobertura (líneas y ramas) que hace fallar `verify` si baja; el código generado de protobuf no cuenta. Umbrales y cómo subirlos: [CONTRIBUTING.md](../CONTRIBUTING.md#cobertura) |
| **Integración con NATS real** (Testcontainers) | [`JetStreamIntegrationTest`](../adapters/nats-bus/src/test/java/sched/adapters/nats/JetStreamIntegrationTest.java) | `JetStreamCatalogLog` escribe una carga completa troceada (más de 500 grupos, con créditos y reglas) y cambios; `CatalogFollower` la sigue y la réplica queda igual; un hueco la deja desactualizada y no lista; una carga completa la recupera; NATS se cae y vuelve y el follower se reconecta |
| **Extremo a extremo** | [`EngineEndToEndTest`](../server/src/test/java/sched/server/EngineEndToEndTest.java) | El motor completo arrancado con Spring Boot y puerto real, NATS real, mTLS en la ingesta y token Ed25519: carga por gRPC, consultas HTTP con JSON real, 401, 400, 413, 422, hueco y recuperación, métricas en el puerto de administración, id de correlación y logs sin datos |

Las pruebas con Testcontainers usan `@Testcontainers(disabledWithoutDocker = true)`: sin Docker se
saltan (no fallan) y el resto de la build pasa. En la CI (`ubuntu-latest` trae Docker) siempre
corren. Todas caben en `verify` (la más lenta tarda unos 10 s); no hizo falta un perfil aparte.

## Licencias de lo que usamos

Todo lo que se necesita para ponerlo en producción se puede usar **sin pagar**. Resumen (no reemplaza
el texto de cada licencia):

| Componente | Licencia | Qué tener en cuenta |
|---|---|---|
| La mayoría de las librerías Java (Spring, gRPC, Tomcat, Jackson, protobuf, cliente de NATS, SLF4J, BouncyCastle...) | Apache-2.0, MIT, BSD o equivalentes permisivas | Conservar los avisos de licencia al redistribuir |
| Logback (logs del motor) | EPL-2.0 o LGPL-2.1, a elegir | Se usa como librería, sin modificar |
| APIs de Jakarta y `javax.annotation` | Doble licencia: EPL-2.0 (Jakarta) o CDDL (`javax`), o bien GPL-2.0 con excepción de Classpath | La excepción permite usarlas sin que nuestro código pase a ser GPL |
| Java (Eclipse Temurin) | GPL-2.0 con excepción de Classpath | Igual que arriba |
| NATS y Prometheus | Apache-2.0 | |
| Traefik | MIT | |
| PostgreSQL (universidad simulada) | Licencia propia de PostgreSQL, permisiva | |
| psycopg (conexión de Python a PostgreSQL, universidad simulada) | LGPL-3.0 | Se usa como librería, sin modificar |
| Grafana y k6 | AGPL-3.0 | **Opcionales**, solo para medir. Si alguien los modifica y ofrece esa versión a terceros, también por red, debe entregarles el código fuente modificado |
| Controladores JDBC de PostgreSQL y SQL Server | BSD-2 y MIT | Van dentro del jar del SDK |
| Controladores JDBC de MySQL, MariaDB y Oracle | GPL-2.0 con excepción FOSS, LGPL-2.1 y licencia propia de Oracle (FUTC) | Van **aparte** del jar ([ADR 0018](adr/0018-controladores-jdbc-aparte.md)). El de Oracle es gratuito pero **no es software libre**: ver [su licencia](../sdk/src/drivers-licencias/LICENSE-ojdbc11.txt) |

El jar del SDK incluye la lista de sus componentes con la licencia de cada uno (`THIRD-PARTY.txt`). Las
herramientas que solo se usan para probar o construir (por ejemplo JUnit, jqwik o JMH) no se despliegan.

Tampoco se despliega el módulo [`comparison`](../comparison/README.md), que solo se construye a pedido y usa:

| Componente (solo `comparison/`) | Licencia |
|---|---|
| OR-Tools 9.15.6755 (con sus binarios nativos) | Apache-2.0 |
| Choco 6.0.5 | BSD-3-Clause |
| Que traen consigo: trove4j | LGPL-2.1 |
| jgrapht | LGPL-2.1 o EPL-2.0, a elegir |
| JNA | LGPL-2.1 o Apache-2.0, a elegir |
| automaton y protobuf | BSD-3-Clause |
| jheaps y sizeof | Apache-2.0 |
| apfloat, args4j y SLF4J | MIT |

**La licencia de este repositorio todavía está por definir.** Esta sección es un resumen técnico, **no es
asesoría legal**: antes de distribuir el producto, quien corresponda en la institución debe revisarlo.

## Dónde agregar cosas

| Quiero… | Lo hago en… |
|---|---|
| Cambiar una regla del horario (por ejemplo, tiempo mínimo entre clases) | `domain` o `solver`, con su prueba |
| Agregar un filtro del estudiante ([ADR 0006](adr/0006-mejores-combinaciones-con-ramificacion-y-poda.md)) | `solver` (`Problem`), y exponerlo en `gateway-http` |
| Exponer un endpoint nuevo | `gateway-http`, que llame a un caso de uso de `application` |
| Cambiar el contrato con la institución | `proto/src/main/proto/institution/v1/`, más `Convert` y el adaptador gRPC |
| Cambiar cómo se guarda el historial | Una nueva implementación de `CatalogLog`, conectada en `server` |
| Medir algo nuevo del núcleo | Un método en el puerto `EngineMetrics` (`application`), llamado desde el caso de uso, e implementado con Micrometer en `server` (`MicrometerEngineMetrics`); documentarlo en [Observabilidad](#observabilidad) |
| Agregar una regla de arquitectura | `quality/src/test/java/sched/architecture/ArchitectureTest.java` (los adaptadores nuevos bajo `sched.adapters` se descubren solos; no hay que registrarlos) |
| Agregar un módulo Maven nuevo | Declararlo en el `pom.xml` raíz y añadir su línea `COPY <módulo>/pom.xml <módulo>/` en la etapa `deps` del [`Dockerfile`](../Dockerfile); si falta, la imagen no compila ([CONTRIBUTING](../CONTRIBUTING.md#módulos-nuevos-y-el-dockerfile)). No aplica a un módulo que va en un perfil, como `comparison` |

Para las convenciones de trabajo, ver [CONTRIBUTING.md](../CONTRIBUTING.md).
