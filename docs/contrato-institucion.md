# Contrato gRPC con la institución

> **Términos técnicos.** Si alguno de estos términos es nuevo, cada enlace lo explica desde cero en [conceptos-base.md](conceptos-base.md), y el [glosario](glosario.md) traduce el vocabulario del dominio: [gRPC](conceptos-base.md#grpc-y-protocol-buffers) (llamadas remotas entre programas con mensajes binarios); [protobuf](conceptos-base.md#grpc-y-protocol-buffers) (formato binario de esos mensajes); [TLS/mTLS](conceptos-base.md#tls-mtls-certificados-ca-y-openssl) (conexión cifrada; en mTLS el servidor también exige certificado al cliente); [CA](conceptos-base.md#tls-mtls-certificados-ca-y-openssl) (autoridad que firma certificados); [PEM/PKCS#8/SAN](conceptos-base.md#tls-mtls-certificados-ca-y-openssl) (formato de texto de llaves y certificados, tipo de llave privada y lista de nombres válidos de un certificado); [JWT/Bearer](conceptos-base.md#jwt-y-bearer) (token firmado enviado en `Authorization: Bearer`); [EdDSA/Ed25519](conceptos-base.md#firma-eddsa-ed25519-y-llaves-pública-y-privada) (algoritmo de firma con llave pública y privada); [kid](conceptos-base.md#kid-el-identificador-de-la-llave) (nombre de la llave con que se firmó el token); [NATS/JetStream](conceptos-base.md#nats-y-jetstream) (mensajería que guarda en orden el historial del catálogo); [ADR](conceptos-base.md#adr-decisiones-de-arquitectura) (registro de una decisión de arquitectura); [SDK](conceptos-base.md#piezas-del-sdk-sql-jdbc-postgresql-yaml-y-cdc) (agente que cada universidad instala para enviar su catálogo).

Cómo entra la información de la universidad al motor. Este contrato lo implementa el
[SDK](sdk.md) (módulo [`sdk/`](../sdk/README.md)) y, para pruebas, el simulador
([`FakeInstitution`](../simulation/src/main/java/sched/simulation/FakeInstitution.java)).

- **Definición:** [`proto/src/main/proto/institution/v1/`](../proto/src/main/proto/institution/v1/).
  Los `.proto` son la fuente de verdad; este documento explica cómo usarlos.
- **Dónde escucha:** la instancia con rol `ingest` o `all`, en `SCHED_GRPC_PORT` (por defecto
  `50051`). El puerto se abre solo cuando la réplica local está al día con el historial.
- **Sentido:** siempre de la institución hacia el motor. El motor nunca llama a la institución
  ([ADR 0002](adr/0002-roles-de-la-institucion.md)).
- **Seguridad:** TLS con **autenticación mutua** (mTLS) obligatorio por defecto. Ver
  [Seguridad: qué debe hacer la institución](#seguridad-qué-debe-hacer-la-institución).

> `engine/v1/catalog_log.proto` es un contrato **interno** entre instancias del motor (el
> historial en NATS). La institución no lo usa.

## Seguridad: qué debe hacer la institución

La ingesta lleva datos de la institución y solo debe aceptar a la institución. Por eso el motor
exige, por defecto (`SCHED_GRPC_TLS=required`), un canal cifrado con autenticación mutua, y el
contexto de cada estudiante viaja en un token que solo la institución puede firmar.

### 1. Canal gRPC: TLS con autenticación mutua

- La institución **genera su propia llave privada** y obtiene un **certificado de cliente**
  (`extendedKeyUsage = clientAuth`) firmado por la CA que se acuerde con quien opera el motor. La
  llave privada no sale de la institución.
- Quien opera el motor configura esa CA en `SCHED_GRPC_TLS_CLIENT_CA`: el servidor **rechaza**
  cualquier cliente sin certificado, o con uno firmado por otra CA.
- El motor presenta su certificado de servidor (`SCHED_GRPC_TLS_CERT` y `SCHED_GRPC_TLS_KEY`). La
  institución debe confiar en la CA que lo firmó y conectarse con un nombre que figure en el SAN
  del certificado (en desarrollo: `ingest` y `localhost`).
- El SDK debe usar los tres archivos PEM (certificado y llave de cliente, y la CA del servidor)
  con su cliente gRPC. Llaves en PKCS#8 (`BEGIN PRIVATE KEY`). Renueve los certificados antes de
  que venzan: un certificado vencido es rechazado.
- En desarrollo, `deploy/certs/generate.sh` (o `deploy/setup-dev.sh`) genera una CA y los
  certificados de servidor y de cliente. El simulador los usa con `--tls-cert`, `--tls-key` y
  `--tls-ca`.
- `SCHED_GRPC_TLS=disabled` quita el TLS y no autentica a nadie: solo para desarrollo, y el motor
  lo advierte al arrancar.

Se verifica con la prueba de integración
[`IngestGrpcMutualTlsTest`](../server/src/test/java/sched/server/IngestGrpcMutualTlsTest.java):
conecta quien tiene un certificado válido; falla el cliente sin certificado, el de otra CA y el
que no usa TLS.

### 2. Token del estudiante (API HTTP)

Este contrato gRPC no lleva datos de estudiantes. En la API HTTP, la institución firma un **JWT
con EdDSA (Ed25519)** cuando carga la vista del estudiante, y el navegador lo envía en
`Authorization: Bearer`. Lo que debe hacer:

- Generar un par Ed25519 y entregar al operador del motor **solo la llave pública** (PEM
  `BEGIN PUBLIC KEY`), con un `kid` que la identifique. Para rotar la llave, el operador
  configura las dos (`SCHED_JWT_PUBLIC_KEYS`) y **reinicia** las instancias que atienden consultas
  (las llaves se leen solo al arrancar), la institución empieza a firmar con la nueva y
  después se retira la anterior, con otro reinicio.
- Firmar tokens con `alg=EdDSA`, `kid`, `iss` (el acordado con el operador, `SCHED_JWT_ISSUER`),
  `aud` (`SCHED_JWT_AUDIENCE`), `sub` (id del estudiante), `courses` (sus cursos habilitados),
  `iat` y `exp`, con una vida corta (el motor rechaza más de `SCHED_JWT_MAX_TTL_S`, 15 minutos
  por defecto).
- Opcionalmente, `max_credits`: el tope de créditos **de ese estudiante** (entero de 1 a 500), que reemplaza al
  del periodo. Sin el claim vale el del periodo. Para dejar a alguien sin tope, envíe un número alto. Un valor
  inválido (0, negativo, decimal, texto, mayor que 500) hace que el motor rechace el token con `401`
  ([ADR 0024](adr/0024-tope-de-creditos-por-estudiante.md)). El cambio se nota al emitir un token nuevo, y su
  sistema debe seguir comprobando el tope al inscribir.
- Emitir un token nuevo cuando cambie la situación del estudiante.

Detalle de los claims y de las respuestas `401` en [api-http.md](api-http.md#autenticación).

### 3. Datos personales

El motor no guarda datos personales en disco: el catálogo y los cupos viven en una réplica en
memoria y en el historial de NATS (que no contiene estudiantes), y el contexto del estudiante
llega en cada solicitud y no se conserva. Los logs no registran el token ni su contenido.

## Servicios

| Servicio | RPC | Tipo | Para qué |
|---|---|---|---|
| `CatalogService` | `LoadCatalog(stream CatalogChunk) → LoadCatalogResponse` | streaming del cliente | Carga completa del catálogo |
| `CatalogEventsService` | `SyncChanges(stream CatalogEvent) → stream SyncStatus` | bidireccional | Cambios incrementales, con un acuse por evento |

### Datos

Un **grupo** (`Section`) es la unidad del catálogo:

| Campo | Descripción |
|---|---|
| `section_id` | Identificador único del grupo, por ejemplo `MAT101-01`. Obligatorio |
| `course_id` | Curso al que pertenece. Obligatorio |
| `slots` | Franjas semanales: `day` (`WEEKDAY_MONDAY` … `WEEKDAY_SUNDAY`), `start_minute` y `end_minute` en minutos desde la medianoche, con `0 ≤ inicio < fin ≤ 1440`. **Vacío** = grupo sin horario (ver [Grupos sin horario](#grupos-sin-horario-virtuales)) |
| `capacity` | Cupo total |
| `available_seats` | Cupo disponible ahora. Con 0 el grupo no se ofrece a los estudiantes |
| `shift` | **Opcional.** Jornada del grupo, en texto libre y con los nombres que use la institución (por ejemplo `diurna`, `nocturna`, `sabatina`). Sirve para que el estudiante filtre por jornada; un grupo sin jornada no aparece cuando lo hace (salvo que sea un [grupo sin horario](#grupos-sin-horario-virtuales)). Hasta 64 caracteres, sin caracteres de control |
| `campus` | **Opcional.** Sede del grupo, en texto libre (por ejemplo `Sede Norte`). Igual que la jornada: sirve para filtrar por sede y, sin ella, el grupo queda fuera de esos filtros (salvo que no tenga horario). Hasta 64 caracteres |
| `start_date`, `end_date` | **Opcionales.** Primer y último día de clases del grupo, ambos incluidos, como texto `AAAA-MM-DD`. Van los dos o ninguno; sin ellos el grupo dura todo el periodo (ver [Grupos que duran solo parte del periodo](#grupos-que-duran-solo-parte-del-periodo)) |

`shift` y `campus` son campos nuevos (números 6 y 7 de `Section`, marcados `optional`), así que
una carga sin ellos sigue siendo válida y equivale a «sin jornada ni sede»; los mensajes viejos que ya
están en el historial se leen igual. El motor no calcula la jornada desde las horas ni conoce una lista
de nombres: usa lo que envíe la institución, sin distinguir mayúsculas ni espacios en los extremos
([ADR 0013](adr/0013-filtros-estrictos-del-estudiante.md)). Cambiar la jornada o la sede de un grupo se
envía como un `section_upserted` del grupo.

### Grupos sin horario (virtuales)

Un grupo sin clases a una hora fija (virtual asincrónico) se envía con `slots` vacío
([ADR 0022](adr/0022-grupos-sin-horario.md)). Nunca se cruza con otro grupo y cuenta cupo y créditos como cualquiera. No hay
que inventar franjas: crearían cruces falsos.

- **Con un cliente gRPC propio:** envíe la `Section` sin `slots`.
- **Con el [SDK](sdk.md):** marque el grupo en la vista de grupos (y en la de cambios) con la columna opcional
  `no_schedule = 1`; llega en una sola fila con `day`, `start_minute` y `end_minute` en `NULL`. Sin la marca, el SDK no lo
  envía (ver [`sdk/README.md`](../sdk/README.md#grupos-sin-horario-virtuales)).

### Grupos que duran solo parte del periodo

Algunas materias duran medio semestre o se ven por módulos. Para esos grupos se envían `start_date` y `end_date`
([ADR 0025](adr/0025-grupos-con-fechas.md)):

- Las dos fechas o ninguna, con `start_date` anterior o igual a `end_date`. Un grupo sin fechas dura todo el periodo, como siempre.
- Dos grupos **se cruzan** solo si tienen franjas que se pisan en el mismo día y a la misma hora **y** además hay al menos
  una fecha en la que los dos tienen clase que cae en ese día de la semana.
- Los créditos se suman todos, coincidan o no las fechas.

Ejemplo: dos grupos los lunes de 08:00 a 10:00.

| Grupo A | Grupo B | ¿Se cruzan? |
|---|---|---|
| 2027-01-18 a 2027-03-14 | 2027-03-15 a 2027-05-23 | No: nunca tienen clase el mismo lunes |
| 2027-01-18 a 2027-03-15 | 2027-03-15 a 2027-05-23 | Sí: comparten el lunes 15 de marzo |
| 2027-01-18 a 2027-03-14 | 2027-03-14 a 2027-05-23 | No: solo comparten un domingo y la clase es los lunes |
| 2027-01-18 a 2027-03-14 | sin fechas | Sí: B dura todo el periodo |

Si usa fechas, conviene **ponerlas a todos los grupos parciales**: a uno que se quede sin ellas se le trata como si durara
todo el periodo y se cruza con las dos mitades.

- **Con un cliente gRPC propio:** envíe los dos campos en la `Section`, por ejemplo
  `"start_date": "2027-01-18", "end_date": "2027-03-14"`.
- **Con el [SDK](sdk.md):** añada a la vista de grupos (y a la de cambios) las columnas opcionales `start_date` y `end_date`,
  de tipo `DATE`, con el mismo valor en todas las filas del grupo ([`sdk/README.md`](../sdk/README.md#grupos-con-fechas-parte-del-periodo)).
- Su sistema de matrícula debe aplicar la misma regla al inscribir.

### Créditos y reglas del periodo

La carga completa (`CatalogChunk`) lleva, además de los grupos, los créditos de cada asignatura
y las reglas de matrícula del periodo. Se cargan una vez por periodo junto con la oferta, así
que cambiar el máximo de créditos no requiere tocar el motor: basta enviar una nueva carga.

| Campo del bloque | Descripción |
|---|---|
| `courses[]` (`Course`) | `course_id` (obligatorio) y `credits` (≥ 0). Los créditos dependen de la asignatura, no del grupo. Pueden repartirse en cualquier bloque. Un curso sin entrada cuenta 0 créditos |
| `rules` (`EnrollmentRules`) | `max_credits`: tope **por defecto** de créditos que un estudiante puede matricular; el claim `max_credits` del [token](#2-token-del-estudiante-api-http) lo reemplaza para quien lo traiga. **0 o ausente = sin tope**. Va una sola vez en toda la carga, en cualquier bloque (se recomienda el primero) |

Los campos son nuevos (números 3 y 4 de `CatalogChunk`), así que una carga sin ellos sigue siendo
válida y equivale a «sin créditos ni tope». Los eventos de `SyncChanges` no cambian créditos ni
reglas: para modificarlos hay que hacer una carga completa. El motor usa estos datos para
rechazar, antes de buscar, las solicitudes que superan el tope
([`422`](api-http.md#errores)).

## El número de secuencia `seq`

Todo lo que envía la institución lleva un `seq`, y es lo que permite al motor detectar si se
perdió algo ([ADR 0003](adr/0003-replica-del-catalogo.md)).

- **Lo asigna la institución** (es decir, el SDK) y debe crecer de uno en uno con cada cambio.
- Una **carga completa** fija el punto de partida: todos sus bloques llevan el mismo `seq`, y el
  primer cambio posterior debe llevar `seq + 1`. La carga se acepta con cualquier `seq`, incluso
  menor al actual, y reemplaza todo el catálogo.
- Cada **cambio** se aplica solo si su `seq` es exactamente el último aceptado más uno.
- Cada respuesta al estudiante incluye el `seq` con que se calculó (`catalog_seq`).

## Flujo

```mermaid
stateDiagram-v2
    [*] --> Carga: el SDK arranca
    Carga: LoadCatalog(seq = N)
    Sincronizado: SyncChanges abierto
    Carga --> Sincronizado: LoadCatalogResponse
    Sincronizado --> Sincronizado: CatalogEvent(seq = último + 1) → Ack
    Sincronizado --> Sincronizado: seq repetido → Ack (sin efecto)
    Sincronizado --> Carga: ResyncRequired
    Sincronizado --> Reconexion: se cae la conexión
    Reconexion: Reintento
    Reconexion --> Sincronizado: reabre SyncChanges y sigue con el siguiente seq
    Reconexion --> Carga: no sabe qué alcanzó a llegar
```

### 1. Carga completa: `LoadCatalog`

El cliente envía el catálogo en uno o varios bloques (`CatalogChunk`) y luego cierra el stream.
El motor responde una sola vez:

```json
{ "seq": "10", "sections_loaded": 2 }
```

| Error gRPC | Cuándo |
|---|---|
| `INVALID_ARGUMENT` | Bloques con `seq` distinto, un grupo sin `section_id` o `course_id`, una franja inválida, un curso sin `course_id` o con créditos fuera de rango, reglas repetidas en la carga, o una carga vacía. **La carga completa se descarta** |
| `INTERNAL` | No se pudo escribir en el historial, por ejemplo porque NATS no está disponible |

Partir en bloques evita mensajes enormes. Un tamaño razonable es de unos cientos de grupos por
bloque.

Se usa al conectarse por primera vez, cada vez que el motor responde `ResyncRequired` y, si se
quiere, periódicamente como red de seguridad.

### 2. Cambios: `SyncChanges`

Stream bidireccional que el SDK mantiene **abierto** mientras corre. Por cada `CatalogEvent` el
motor responde un `SyncStatus`, en el mismo orden.

| Cambio | Cuándo enviarlo |
|---|---|
| `seats_changed { section_id, available_seats }` | Cambió el cupo disponible de un grupo |
| `section_upserted { section }` | Grupo nuevo, o cambió su horario, sus fechas o su cupo total. Reemplaza el grupo entero |
| `section_removed { section_id }` | Se cerró o canceló el grupo |

Respuestas posibles:

| Respuesta | Significado | Qué debe hacer el SDK |
|---|---|---|
| `ack { seq }` | Aplicado, o ya estaba aplicado si el `seq` era repetido | Avanzar al siguiente |
| `resync_required { expected_seq, received_seq }` | Hay un hueco: se esperaba `expected_seq`. Con `expected_seq = 0`, el motor no tiene catálogo | Hacer una carga completa |
| `rejected { seq, reason }` | Datos inválidos (franja con fin antes del inicio) o fallo al escribir en el historial (por ejemplo, NATS no disponible) | Registrar el error. El `seq` **no se consume**: hay que corregir el dato y reenviar ese mismo `seq`, o hacer una carga completa |

Detalles a tener en cuenta:

- **El `seq` solo se consume tras escribir:** si el motor no pudo escribir el cambio en el
  historial, responde `rejected` y el `seq` queda libre; al reenviarlo se escribe de verdad y se
  responde `ack`. Un `ack` siempre significa que el cambio está en el historial.
- **Orden con varios flujos:** si el SDK reabre `SyncChanges` mientras el anterior sigue abierto,
  el motor serializa la validación y la escritura de todos los flujos, así que el historial
  queda en orden de `seq`. Aun así conviene cerrar el flujo anterior.
- **Idempotencia:** reenviar un `seq` ya aceptado responde `ack` y no cambia nada. Ante la duda
  tras una reconexión, el SDK puede reenviar lo último sin riesgo.
- **Grupo desconocido:** `seats_changed` sobre un grupo que el motor no tiene responde `ack` y
  avanza el `seq`, pero no crea el grupo, porque no tiene sus datos. Para un grupo nuevo se usa
  `section_upserted`.
- **Cerrar el stream** marca todas las réplicas como desactualizadas (`stale = true` en las
  respuestas a estudiantes) hasta que llega el siguiente `seq` o una carga completa (`/ready` pasa a `503` mientras tanto). Por eso el
  SDK debe mantenerlo abierto y reconectarse rápido si se cae.
- **Tras un hueco**, la ingesta rechaza todo cambio con `resync_required` hasta recibir una carga
  completa.

### Ejemplo de una sesión

```
LoadCatalog(seq=10, 2 grupos)                → seq=10 sections_loaded=2
SyncChanges:
  seq=11 seats_changed MAT101-01 → 11        → ack 11
  seq=11 seats_changed MAT101-01 → 11        → ack 11            (repetido: sin efecto)
  seq=12 section_removed FIS101-01           → ack 12
  seq=15 seats_changed MAT101-01 → 3         → resync_required esperado=13 recibido=15
LoadCatalog(seq=15, …)                       → vuelve a estar sincronizado
```

## Limitaciones conocidas para otras universidades

Lo que hoy **no** se soporta. Conviene revisarlo antes de adoptar el motor en otra universidad.

| Qué no soporta hoy | Qué efecto tiene | Qué puede hacer la universidad |
|---|---|---|
| **Elegir o evitar grupos virtuales** con un filtro propio | Los [grupos sin horario](#grupos-sin-horario-virtuales) se ofrecen junto a los demás; el estudiante no puede pedir solo virtuales ni excluirlos. Además, el SDK solo envía los que estén marcados con `no_schedule = 1` | Marcarlos en la vista. Si hace falta distinguirlos, ponerles una sede como `Virtual`: el estudiante la incluye o la deja fuera con el filtro por sede |
| **Un solo grupo por materia** en cada combinación | No se puede exigir "un grupo de teoría y uno de laboratorio" como elecciones separadas (hay una propuesta sin implementar: [ADR 0023](adr/0023-teoria-y-laboratorio-por-separado.md)) | Si se inscriben juntos, enviar cada pareja válida como un grupo combinado: todas las franjas en el mismo `section_id`, con un solo cupo. Su sistema debe saber traducir ese identificador a las dos inscripciones |
| **Clases en semanas alternas** (una semana sí y otra no): una franja solo tiene día, hora y, si el grupo las trae, sus [fechas de inicio y fin](#grupos-que-duran-solo-parte-del-periodo) | Cuentan como si fueran todas las semanas: dos clases que nunca coinciden de verdad se tratan como un cruce. El medio semestre y los módulos **sí** se pueden expresar, con fechas | No hay forma de expresar la alternancia. Esos casos hay que resolverlos en el sistema de matrícula. Si usa fechas, póngalas a todos los grupos parciales |
| **Medios créditos**: los créditos y los topes son números enteros | No se puede expresar una materia de 1,5 créditos | Multiplicar por 2 todos los créditos y los topes (el del periodo y el del token), y dividir al mostrarlos |
| **Traslados entre sedes**: no se exige tiempo para desplazarse | El motor puede proponer dos clases seguidas en sedes distintas. `campus_changes` solo sirve para ordenar (menos cambios primero) | Ofrecer ese criterio o el filtro por sede al estudiante |
| **Clases que cruzan la medianoche**: cada franja cumple `0 ≤ inicio < fin ≤ 1440` | Hay que partirlas en dos franjas. El motor une las que se tocan a medianoche y **cuenta la clase completa en el día en que empieza** (criterio `days`, huecos y máximo de minutos por día). En cambio, los filtros de días libres y de ventanas permitidas revisan cada parte en su propio día | Partirlas (por ejemplo lunes 1320 a 1440 y martes 0 a 120) sabiendo que, para los criterios, el martes no cuenta como día con clase |
| **Una institución y un periodo activo** por despliegue, con **un solo emisor** de tokens (`SCHED_JWT_ISSUER`) | Una carga completa reemplaza todo el catálogo; no hay separación por institución ni por periodo | Desplegar un motor (y un SDK) por institución o por periodo que deba estar abierto a la vez |
| **Prerrequisitos y correquisitos** | El motor no los conoce ni los comprueba | Resolverlos en su sistema al decidir las materias (`courses`) que firma en el token |
| **Zonas horarias** | El motor no las usa: las horas son solo día y minuto | Enviar las horas en la hora local de la universidad |
| **Rotar las llaves del token sin reiniciar** | Las llaves públicas se leen una sola vez, al arrancar (`PublicKeys`, desde `EngineConfig`) | Configurar la llave nueva junto a la anterior y reiniciar las instancias que atienden consultas, de una en una, antes de firmar con ella |

## Probar el contrato a mano

La ingesta tiene **gRPC Server Reflection** habilitado, así que las herramientas descubren los
servicios y mensajes sin necesidad de los `.proto`. Los ejemplos usan las imágenes de Docker
para no tener que instalar nada; `--network host` permite llegar a `localhost:50051`.

> **`--network host` solo funciona en Linux.** En Docker Desktop (Windows y macOS) el contenedor
> corre dentro de una máquina virtual y no ve el `localhost` de tu equipo. Allí quita
> `--network host`, publica el puerto de la interfaz web (`-p 8085:8085` en grpcui) y apunta a
> `host.docker.internal:50051` en lugar de `localhost:50051`. Como el certificado del servidor
> nombra `localhost` y no `host.docker.internal`, añade también `-servername localhost` a
> grpcurl o grpcui para que la verificación del nombre pase.

Primero levanta el motor ([inicio-rapido.md](inicio-rapido.md), camino B o C). Los ejemplos
presentan el certificado de cliente de desarrollo (`deploy/certs/client`, generado por
`deploy/setup-dev.sh`); contra un motor con `SCHED_GRPC_TLS=disabled` (camino C) sustituya esas
tres opciones por `-plaintext`.

### grpcui: interfaz web

```sh
docker run --rm --network host -v "$PWD/deploy/certs/client:/certs:ro" fullstorydev/grpcui \
  -cacert /certs/ca.crt -cert /certs/client.crt -key /certs/client.key -port 8085 localhost:50051
```

Abre <http://localhost:8085>. Ahí puedes elegir el servicio y el método, llenar el mensaje en un
formulario y ver la respuesta, como en Swagger UI.

### grpcurl: línea de comandos

```sh
G="docker run --rm -i --network host -v $PWD/deploy/certs/client:/certs:ro fullstorydev/grpcurl \
  -cacert /certs/ca.crt -cert /certs/client.crt -key /certs/client.key"

# Qué servicios hay y cómo son
$G localhost:50051 list
$G localhost:50051 describe institution.v1.CatalogEventsService
$G localhost:50051 describe institution.v1.Section

# Carga completa en dos bloques (cada objeto JSON es un mensaje del stream)
$G -d @ localhost:50051 institution.v1.CatalogService/LoadCatalog <<'EOF'
{"seq": 10, "sections": [
  {"section_id": "MAT101-01", "course_id": "MAT101", "capacity": 35, "available_seats": 12,
   "slots": [{"day": "WEEKDAY_MONDAY", "start_minute": 360, "end_minute": 480}]}
]}
{"seq": 10, "sections": [
  {"section_id": "FIS101-01", "course_id": "FIS101", "capacity": 30, "available_seats": 5,
   "slots": [{"day": "WEEKDAY_TUESDAY", "start_minute": 420, "end_minute": 540}]}
]}
EOF

# Cambios
$G -d @ localhost:50051 institution.v1.CatalogEventsService/SyncChanges <<'EOF'
{"seq": 11, "seats_changed": {"section_id": "MAT101-01", "available_seats": 11}}
{"seq": 12, "section_removed": {"section_id": "FIS101-01"}}
EOF
```

En JSON, los campos `uint64` como `seq` llegan entre comillas (`"seq": "11"`); es la
representación estándar de protobuf.

### Postman

Postman también soporta gRPC: *New → gRPC*, URL `localhost:50051` y, en *Service definition*,
*Use server reflection*. Con mTLS, configure en *Settings → Certificates* la CA y el certificado y
la llave de cliente para ese host.

## Generar un cliente en otro lenguaje

Con `protoc` o [`buf`](https://buf.build) se generan clientes desde
`proto/src/main/proto/institution/v1/` para cualquier lenguaje que soporte gRPC (Python, C#,
Go, Node.js, PHP…). Es útil para pruebas o integraciones puntuales; la vía prevista para las
universidades es el [SDK](sdk.md).
