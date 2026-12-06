# SDK de integración

El **SDK** es un programa pequeño (un "agente") que **la universidad instala** en su propia infraestructura. Cada pocos
segundos mira su base de datos académica, detecta qué cambió (un grupo nuevo, un grupo borrado, un cupo que bajó...) y
se lo **cuenta al motor de horarios** por el [contrato gRPC](../docs/contrato-institucion.md). El motor nunca
consulta la base de la universidad: la universidad le **empuja** los datos ([ADR 0002](../docs/adr/0002-roles-de-la-institucion.md)),
y el SDK es quien lo hace por ella ([ADR 0007](../docs/adr/0007-sdk-de-integracion-propio.md)).

```text
  Base de datos académica            SDK (este módulo)                  Motor de horarios
  (PostgreSQL)                       agente en Java                     (puerto de ingesta :50051)
 +-----------------------+   SQL    +-----------------------+   gRPC   +-----------------------+
 | vistas sdk_grupos,    | <------- | cada 2 s lee y compara| -------> | LoadCatalog (carga    |
 | sdk_asignaturas,      |  (solo   | con la foto anterior  |  con     |   completa)           |
 | sdk_reglas            |  lectura)|                       |  mTLS    | SyncChanges (cambios, |
 +-----------------------+          | guarda el último seq  |          |   un stream abierto)  |
                                    +-----------+-----------+          +-----------------------+
                                                |
                                       estado.json (último seq)
```

El SDK **solo depende de [`proto/`](../proto)** (las clases Java generadas del contrato): no usa ningún módulo del
motor (`domain`, `application`, adaptadores, `server`). Una regla de arquitectura de [`quality/`](../quality) lo vigila.

## Qué necesita

- **Para ejecutarlo en Docker** (lo recomendado para probar): Docker con Compose v2, y el motor y la universidad simulada
  ya encendidos (ver abajo).
- **Para ejecutarlo en su máquina:** Java 25 y haber compilado el repositorio.
- **Una base de datos PostgreSQL** con las tres vistas de abajo (o consultas propias con esas mismas columnas) y un
  usuario de **solo lectura**.
- **Certificados mTLS** del motor (certificado y llave del cliente, y la CA): `deploy/certs/client/` en desarrollo.

## Qué lee

El SDK no lee las tablas internas: lee tres **vistas** que son el contrato entre la universidad y el SDK
([university/db/002_vistas_sdk.sql](../university/db/002_vistas_sdk.sql)), con un rol que solo puede hacer `SELECT`
sobre ellas. Las tres lecturas ocurren en **una sola transacción** de solo lectura para que la "foto" sea consistente.

| Vista | Columnas | Una fila por |
|---|---|---|
| `sdk_grupos` | `section_id`, `course_id`, `capacity`, `available_seats`, `shift`, `campus`, `day` (1 lunes a 7 domingo), `start_minute`, `end_minute` | franja horaria de cada grupo |
| `sdk_asignaturas` | `course_id`, `credits` | asignatura con grupos |
| `sdk_reglas` | `max_credits` (0 = sin tope) | periodo activo |

Una universidad real puede apuntar a **sus propias tablas** sin tocar el código: basta darle al SDK sus tres consultas
(`SDK_SQL_GRUPOS`, `SDK_SQL_ASIGNATURAS`, `SDK_SQL_REGLAS`) con **las mismas columnas** (se leen por nombre; `shift` y
`campus` pueden ser `NULL`).

Antes de enviar, el SDK **valida** cada grupo con las mismas reglas del motor (identificadores `[A-Za-z0-9._-]{1,64}`,
día de 1 a 7, `0 <= inicio < fin <= 1440`, jornada y sede de hasta 64 caracteres sin caracteres de control, cupos no
negativos). Un grupo inválido se **deja fuera y se avisa en el registro** (una vez, no en cada ciclo): si no, el motor
rechazaría la carga completa entera por un solo dato malo.

## Configuración

Todo por variables de entorno (en Docker, en `sdk/docker-compose.yml`).

| Variable | Obligatoria | Por defecto | Qué es |
|---|---|---|---|
| `SDK_DB_URL` | sí | - | URL JDBC, por ejemplo `jdbc:postgresql://db:5432/universidad` |
| `SDK_DB_USUARIO` | sí | - | Usuario de solo lectura (en la universidad simulada, `sdk_lector`) |
| `SDK_DB_CLAVE` | una de las dos | - | Contraseña de ese usuario |
| `SDK_DB_CLAVE_ARCHIVO` | una de las dos | - | Ruta de un archivo con la contraseña (por ejemplo, un secreto de Docker). Se usa si no hay `SDK_DB_CLAVE` |
| `SDK_MOTOR` | sí | - | `host:puerto` de la ingesta del motor, por ejemplo `ingest:50051` |
| `SDK_TLS` | no | `required` | `required` = mTLS (lo exige el motor); `disabled` = sin cifrar, **solo** para un motor de pruebas con `SCHED_GRPC_TLS=disabled` |
| `SDK_TLS_CERT`, `SDK_TLS_KEY`, `SDK_TLS_CA` | con `required` | - | Certificado del cliente, su llave (formato PKCS#8) y la CA que firmó el certificado del motor |
| `SDK_INTERVALO_MS` | no | `2000` | Cada cuántos milisegundos se lee la base |
| `SDK_GRUPOS_POR_BLOQUE` | no | `200` | Grupos (y asignaturas) por bloque de la carga completa |
| `SDK_ESTADO` | no | `sdk-estado.json` | Archivo donde se guarda el último `seq` confirmado (en Docker, `/var/lib/sched-sdk/estado.json`, en un volumen) |
| `SDK_TIMEOUT_RESPUESTA_MS` | no | `10000` | Cuánto espera la respuesta del motor a cada cambio antes de dar el stream por caído |
| `SDK_TIMEOUT_CARGA_MS` | no | `60000` | Cuánto espera a que termine una carga completa |
| `SDK_SQL_GRUPOS`, `SDK_SQL_ASIGNATURAS`, `SDK_SQL_REGLAS` | no | las tres vistas | Consultas propias (mismas columnas) |

La contraseña **nunca se imprime** en el registro ni se guarda en la imagen de Docker.

## Cómo ejecutarlo

### Con Docker (la demo completa)

Hacen falta tres cosas encendidas, **en este orden**, desde la raíz del repositorio:

```sh
SIN_CATALOGO_DEMO=1 lab/run-demo.sh   # 1. el motor, sin cargarle el catálogo de demostración (lo pondrá el SDK)
university/start.sh                   # 2. la universidad simulada (PostgreSQL + API)
sdk/start.sh                          # 3. el SDK: construye la imagen, la levanta y empieza a sincronizar
```

Sin catálogo el motor responde `503` en `/ready` y no está "listo": `run-demo.sh` con `SIN_CATALOGO_DEMO=1` termina sin
esperar a `/app/`. Cuando el SDK hace su primera carga, el motor queda listo y <http://127.0.0.1:8080/app/> responde.
(Si ya tenía la demo encendida con su catálogo, no importa: la primera carga del SDK lo **reemplaza**.)

```sh
sdk/start.sh logs     # ver qué hace
sdk/start.sh stop     # apagarlo (el volumen con el último seq se conserva)
```

`sdk/start.sh` comprueba antes que el motor y la universidad estén en marcha y, si no, le dice qué ejecutar. El
contenedor se une a las **dos redes** de Docker (`sched-engine_default` para llegar a `ingest:50051` y
`universidad_default` para llegar a `db:5432`), monta `deploy/certs/client` de solo lectura y no publica puertos.

Para ver que funciona: entre a <http://127.0.0.1:8070/docs>, inicie sesión y consulte `POST /combinations` del
motor con ese token ([README de la universidad](../university/README.md)); luego, con `PUT /admin/grupos/{codigo}` y
`{"cupo_libre": 0}`, el grupo deja de ofrecerse en unos segundos.

### En su máquina

```sh
./mvnw -q package -DskipTests -pl sdk -am      # genera sdk/target/sched-sdk.jar

SDK_DB_URL=jdbc:postgresql://127.0.0.1:5433/universidad \
SDK_DB_USUARIO=sdk_lector \
SDK_DB_CLAVE_ARCHIVO=/ruta/a/un/archivo/con/la/clave \
SDK_MOTOR=localhost:50051 \
SDK_TLS_CERT=deploy/certs/client/client.crt SDK_TLS_KEY=deploy/certs/client/client.key SDK_TLS_CA=deploy/certs/client/ca.crt \
java -jar sdk/target/sched-sdk.jar
```

(El puerto de la base, `5433`, y el del motor, `50051`, son los que publican la universidad simulada y la demo en
`127.0.0.1`.)
El certificado del motor es válido para `localhost`, `127.0.0.1` e `ingest`, así que cualquiera de esos nombres sirve en `SDK_MOTOR`.

## Qué hace, paso a paso

1. **Arranque:** lee la base y hace una **carga completa** (`LoadCatalog`) con `seq = último guardado + 1` (o `1`).
   Siempre se hace carga completa al arrancar: es simple y segura, porque el motor acepta cualquier `seq` en una carga.
   Si la base o el motor aún no responden, reintenta con espera creciente (1, 2, 4... hasta 30 s).
2. Abre **un solo stream** `SyncChanges` y **lo mantiene** durante toda la vida del agente.
3. **Cada intervalo** (2 s) lee la base y compara con lo último que el motor confirmó. Cada diferencia es un evento:

   | Qué pasó con el grupo | Evento |
   |---|---|
   | Es nuevo | `section_upserted` |
   | Ya no está | `section_removed` |
   | Solo cambió el cupo libre | `seats_changed` |
   | Cambió el horario, la asignatura, el cupo total, la jornada o la sede | `section_upserted` |

   Los eventos salen en orden fijo (primero los borrados, luego los nuevos o modificados, al final los cupos, cada grupo
   por su identificador), con `seq` consecutivos, **de uno en uno**: espera la respuesta del motor antes de enviar el
   siguiente.
4. **Si cambian los créditos de una asignatura o el tope de créditos**, no hay evento que lo exprese: hace una
   **carga completa**.
5. **Un registro por ciclo con actividad**: cuántos cambios envió (cupos, actualizados, borrados), cuántas cargas
   completas y el `seq`. Los ciclos sin cambios solo aparecen en nivel `DEBUG` y cada minuto como un latido.

### Qué pasa cuando algo falla

| Situación | Qué hace el SDK |
|---|---|
| La base no responde en un ciclo | Lo avisa (`WARN`) y lo intenta de nuevo en el siguiente. No toca al motor |
| El motor no está listo al arrancar (`UNAVAILABLE`, conexión rechazada) | Reintenta la carga con espera creciente hasta lograrla |
| El motor responde `resync_required` (hay un hueco, por ejemplo se reinició sin catálogo) | **Carga completa** con `seq` nuevo, releyendo la base |
| El motor responde `rejected` (datos inválidos o fallo al escribir en NATS) | Avisa el motivo (`WARN`) y hace **carga completa**. El `seq` rechazado **no se consumió**: la carga usa uno nuevo, que reinicia la secuencia del motor |
| Se cae el stream (error, cierre o sin respuesta en 10 s) | Reconecta con espera 1, 2, 4... 30 s y **reenvía el último cambio sin confirmar con el MISMO `seq`**. Si el motor ya lo había aplicado, responde `ack` sin efecto; si pide resincronizar, carga completa |
| Se interrumpe un ciclo a la mitad | El siguiente ciclo compara contra lo que el motor **sí confirmó** (la foto "anterior" se actualiza por cada `ack`), así no se pierde ni se duplica nada |
| Llega SIGTERM (apagar el contenedor) | Termina el cambio en curso, cierra el stream, guarda el estado y sale |

**Por qué reenviar y no cargar completo tras una caída:** [el diagrama del contrato](../docs/contrato-institucion.md)
sugiere carga completa ante la duda. Las dos opciones son seguras; reenviar con el mismo `seq` evita volver a mandar todo
el catálogo por un corte breve, y si el motor no está de acuerdo (hueco), cae en la carga completa de todas formas.

## Limitaciones

- **Retraso por consulta periódica:** un cambio en la base llega al motor en hasta **~2 s** (el intervalo) más el tiempo
  del motor para propagarlo a sus réplicas. Medido en la demo local: entre 0,2 y 2,3 s hasta que la primera réplica lo
  refleja y ~3,5 s hasta que todas lo hacen. Es la opción A del [ADR 0010](../docs/adr/0010-deteccion-de-cambios-en-el-sdk.md);
  esa decisión sigue **abierta** para producción (leer todo cada 2 s es barato con miles de grupos, pero con una base
  grande habría que pasar a lectura incremental o a CDC).
- **Carga completa en cada arranque:** simple y segura, pero reenvía todo el catálogo.
- **Al apagar el SDK, las réplicas del motor quedan "desactualizadas"** (`stale`) hasta el siguiente cambio aplicado:
  cerrar un `SyncChanges` las marca así. Es una propiedad del contrato; por eso el SDK lo cierra solo al apagarse.
- **Cambios de créditos o del tope de créditos** fuerzan una carga completa (no hay evento para ellos).
- Un **solo** SDK por motor: dos agentes distintos empujando al mismo motor se pisarían los `seq`.
- Solo PostgreSQL por ahora (las consultas sí son configurables); otras bases requieren agregar su driver.

## Cómo está hecho

Arquitectura hexagonal propia (un solo módulo Maven, `sched-sdk`):

```
sdk/src/main/java/sched/sdk/
  dominio/       lógica pura: Grupo, Franja, FotoCatalogo, Cambio, Diferencias (de dos fotos a eventos), ConstructorDeFoto
  aplicacion/    el ciclo (Sincronizador) y sus puertos: FuenteAcademica, Motor, CanalDeCambios, EstadoLocal, Reloj
  adaptadores/
    postgres/    FuentePostgres: JDBC con consultas configurables
    grpc/        MotorGrpc: LoadCatalog en bloques y un SyncChanges persistente (mTLS o sin TLS)
    archivo/     EstadoArchivo: el último seq en un JSON, escrito de forma atómica (archivo temporal + renombrar)
  Configuracion  variables de entorno      Main  composición y apagado ordenado
```

Pruebas (`./mvnw -pl sdk test`): `Diferencias` y la agrupación de filas (puras), el ciclo con puertos falsos
(arranque, secuencia, resincronización, rechazo, reconexión, ciclo interrumpido), el adaptador gRPC contra un servidor
falso en el mismo proceso (bloques, un solo stream) y el adaptador PostgreSQL contra una base real en un contenedor
(Testcontainers; se salta sin Docker, y crea las vistas con los SQL de `university/db/`).
