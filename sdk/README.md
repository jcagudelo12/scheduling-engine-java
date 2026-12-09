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
 | vistas sdk_grupos,    | <------- | cada 2 s lee lo que   | -------> | LoadCatalog (carga    |
 | sdk_asignaturas,      |  (solo   | cambió y compara con  |  con     |   completa)           |
 | sdk_reglas,           |  lectura)| la foto anterior      |  mTLS    | SyncChanges (cambios, |
 | sdk_grupos_cambios,   |          | guarda el último seq  |          |   un stream abierto)  |
 | sdk_huellas           |          +-----------+-----------+          +-----------------------+
 +-----------------------+                      |
                                       estado.json (último seq)
```

El SDK **solo depende de [`proto/`](../proto)** (las clases Java generadas del contrato): no usa ningún módulo del
motor (`domain`, `application`, adaptadores, `server`). Una regla de arquitectura de [`quality/`](../quality) lo vigila.

## Qué necesita

- **Para ejecutarlo en Docker** (lo recomendado para probar): Docker con Compose v2, y el motor y la universidad simulada
  ya encendidos (ver abajo).
- **Para ejecutarlo en su máquina:** Java 25 y haber compilado el repositorio.
- **Una base de datos PostgreSQL** con las vistas de abajo (o consultas propias con esas mismas columnas) y un
  usuario de **solo lectura**.
- **Certificados mTLS** del motor (certificado y llave del cliente, y la CA): `deploy/certs/client/` en desarrollo.

## Qué lee

El SDK no lee las tablas internas: lee **vistas** que son el contrato entre la universidad y el SDK
([002](../university/db/002_vistas_sdk.sql) y [004](../university/db/004_lectura_incremental.sql)), con un rol que solo
puede hacer `SELECT` sobre ellas. Las lecturas de un ciclo ocurren en **una sola transacción** de solo lectura para que la
"foto" sea consistente.

| Vista | Columnas | Una fila por |
|---|---|---|
| `sdk_grupos` | `section_id`, `course_id`, `capacity`, `available_seats`, `shift`, `campus`, `day` (1 lunes a 7 domingo), `start_minute`, `end_minute` | franja horaria de cada grupo |
| `sdk_asignaturas` | `course_id`, `credits` | asignatura con grupos |
| `sdk_reglas` | `max_credits` (0 = sin tope) | periodo activo |
| `sdk_grupos_cambios` | las de `sdk_grupos` más `updated_at` (la última modificación del grupo) | franja horaria de cada grupo (solo para el modo incremental) |
| `sdk_huellas` | `group_count`, `group_id_hash`, `credits_hash`, `max_credits` | una sola fila (solo para el modo incremental) |

Una universidad real puede apuntar a **sus propias tablas** sin tocar el código: basta darle al SDK sus tres consultas
(`SDK_SQL_GRUPOS`, `SDK_SQL_ASIGNATURAS`, `SDK_SQL_REGLAS`) con **las mismas columnas** (se leen por nombre; `shift` y
`campus` pueden ser `NULL`). Para el modo incremental, además `SDK_SQL_CAMBIOS` (igual que grupos, más `updated_at`, con
`WHERE updated_at > ?`; el SDK lee `updated_at` para medir el retraso de publicación y, si una consulta propia no la trae, solo se deja de medir) y `SDK_SQL_HUELLAS` (`group_count, group_id_hash, credits_hash, max_credits` y `db_now`, la hora
de la base: `now()`). Si cambia las tres primeras y no estas dos, el SDK lee todo cada vez (modo `completa`) y lo avisa.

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
| `SDK_DETECCION` | no | `incremental` | `incremental` = lee solo los grupos modificados (con solape, huellas y lectura completa periódica, ver abajo); `completa` = lee **todo** en cada ciclo, como la v1 |
| `SDK_SOLAPE_MS` | no | `10000` | Solo `incremental`: cuánto hacia atrás de la última marca se vuelve a pedir. Debe ser mayor que la transacción de escritura más larga de la universidad |
| `SDK_LECTURA_COMPLETA_CADA_MS` | no | `60000` | Solo `incremental`: cada cuánto se hace una lectura completa de respaldo (solo compara). `0` = nunca |
| `SDK_HUELLA_CADA` | no | `5` | Solo `incremental`: la huella del catálogo (ver abajo) se calcula en 1 de cada N ciclos; `1` = en todos (el comportamiento anterior). Cuanto mayor, menos trabajo para la base y más tarda en verse un **borrado** o un cambio de **créditos**: peor caso `N × SDK_INTERVALO_MS`, y nunca más que `SDK_LECTURA_COMPLETA_CADA_MS` (ver [Retraso de lo que solo ve la huella](#retraso-de-lo-que-solo-ve-la-huella)) |
| `SDK_DB_TIMEOUT_CONSULTA_MS` | no | `5000` | Tiempo máximo de cada consulta; pasado ese tiempo la base la cancela y el SDK lo reintenta en el siguiente ciclo |
| `SDK_METRICAS_PUERTO` | no | `9464` | Puerto del endpoint `GET /metrics` para Prometheus (ver [Métricas](#métricas-para-prometheus)). `0` lo desactiva |
| `SDK_METRICAS_DIRECCION` | no | `0.0.0.0` | Interfaz en la que escucha `/metrics` (en Docker no se publica al equipo; fuera de Docker conviene `127.0.0.1`) |
| `SDK_SQL_GRUPOS`, `SDK_SQL_ASIGNATURAS`, `SDK_SQL_REGLAS` | no | las tres vistas | Consultas propias (mismas columnas) |
| `SDK_SQL_CAMBIOS`, `SDK_SQL_HUELLAS` | no | `sdk_grupos_cambios` y `sdk_huellas` | Consultas propias para el modo incremental (ver "Qué lee") |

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

Todo esto junto, de punta a punta y sin dejar rastro, lo comprueba solo
[`scripts/e2e-universidad.sh`](../README.md#prueba-de-punta-a-punta-universidad--sdk--motor) (es la prueba de integración continua).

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
3. **Cada intervalo** (2 s) lee la base (ver "Detección de cambios") y compara con lo último que el motor confirmó. Cada diferencia es un evento:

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
5. **Un registro por ciclo con actividad** (`INFO`): cuántos cambios envió (cupos, actualizados, borrados), cuántas cargas
   completas, el `seq` y cómo fue la lectura: el modo (`incremental` o `completa` y por qué), cuántas filas leyó y cuántos
   milisegundos tardó la base. Los ciclos sin cambios solo aparecen en nivel `DEBUG` (con los mismos datos de la lectura) y
   cada minuto como un latido.

## Detección de cambios: modo `incremental` y modo `completa`

Es lo único que el SDK hace **todo el tiempo**, así que es lo que más importa que sea barato
([ADR 0010](../docs/adr/0010-deteccion-de-cambios-en-el-sdk.md)).

| | `completa` (v1, opción A) | `incremental` (v2, opción B; el predeterminado) |
|---|---|---|
| Cada ciclo lee | todos los grupos (con sus franjas), todas las asignaturas, las reglas | una fila de "huellas" y solo los grupos modificados en los últimos `solape` segundos |
| Qué necesita de la base | las tres vistas de siempre | además `sdk_grupos_cambios`, `sdk_huellas` y un índice en `grupos(actualizado_en)`, y que la aplicación académica actualice esa marca en **cada** cambio de un grupo |
| Costo | crece con el tamaño del catálogo | crece con la cantidad de cambios recientes |

**Cómo funciona el incremental** (detalle en [docs/sdk.md](../docs/sdk.md#cómo-detecta-los-cambios-lectura-incremental-adr-0010-opción-b)):

1. Guarda la última foto leída y la **marca** (la hora de la base, `now()`, de la última lectura).
2. Cada ciclo, en una transacción: lee las **huellas** y los grupos con `updated_at > marca - solape`; reemplaza esos grupos en
   la foto. El resultado es la foto completa, así que el resto del ciclo (comparar, enviar eventos) es idéntico al modo completo.
3. **Por qué el solape:** `updated_at` es la hora en que *empezó* la transacción que cambió el grupo, no la de su
   confirmación. Una matrícula que se demora (esperando el candado de un grupo muy pedido) puede confirmarse después de que
   el SDK tomó su marca, con una hora anterior a ella. Sin solape, ese cambio no se vería **nunca**. Releer 10 s hacia
   atrás cuesta unas pocas filas más y es inofensivo: un grupo sin cambios respecto de lo que el motor confirmó no genera evento.
4. **Por qué las huellas:** un grupo borrado no deja ninguna fila con marca nueva, y los créditos y el tope de créditos no
   tienen marca. `sdk_huellas` da, con un solo recorrido barato, el número de grupos, una huella de sus identificadores
   (un XOR de hashes de 64 bits, que no depende del orden), una huella de los créditos y el tope. Si el conjunto de grupos cambió, o
   los créditos o el tope, el SDK hace una **lectura completa** (y, si son créditos o tope, una carga completa al motor, como siempre).
5. **Lectura completa periódica** (`SDK_LECTURA_COMPLETA_CADA_MS`, 60 s): por si algo cambió sin tocar la marca (un script que
   escribe directo en la tabla, un reloj atrasado). Solo compara con lo que el motor confirmó; no fuerza ninguna carga.
6. El SDK **nunca** pide más de lo que su rol de solo lectura permite: las vistas nuevas tienen el mismo permiso `SELECT`.
   No instala disparadores ni tablas ([ADR 0010](../docs/adr/0010-deteccion-de-cambios-en-el-sdk.md), opción D, descartada).

**Una sola conexión:** el SDK abre una conexión de solo lectura y la **reutiliza** entre ciclos (en la v1 abría una nueva
cada 2 s). Cada lectura es una transacción corta; la conexión no queda "en transacción" entre ciclos. Se identifica como
`ApplicationName=sched-sdk` en `pg_stat_activity` (para que el DBA la reconozca) y cada consulta tiene un tiempo máximo
(`SDK_DB_TIMEOUT_CONSULTA_MS`). Si la conexión se cae (la base se reinició, un cortafuegos la cortó), la reabre y reintenta
en el acto; otros fallos se avisan (`WARN`) y se reintentan en el siguiente ciclo, como antes.

### Retraso de lo que solo ve la huella

La huella es lo más caro de un ciclo incremental (recorre las tablas de grupos, horarios y asignaturas), así que con
`SDK_HUELLA_CADA=N` solo se calcula en 1 de cada N ciclos; los otros ciclos hacen una consulta trivial (`SELECT now()`) para tener la marca y
leen los grupos modificados, igual que siempre. Qué cambia y qué no:

| Qué ocurre en la base | Quién lo ve | Retraso máximo hasta que el motor lo sabe |
|---|---|---|
| Cambio de **cupo**, horario, sede... de un grupo (la aplicación actualiza `updated_at`) | la lectura de cambios, en **cada** ciclo | el de siempre: un intervalo (2 s) más lo que tarda el motor; **no depende de N** |
| Un grupo **nuevo** (alta) | la lectura de cambios, en cada ciclo (tiene marca) | igual que el cupo; la huella lo "confirma" después con una lectura completa redundante que no envía nada |
| Un grupo **borrado** o que deja de tener horario | solo la huella (no deja fila que leer) | hasta **N ciclos**: `N × (SDK_INTERVALO_MS + lo que tarda la lectura)`, unos 10 s con N = 5 |
| Cambio de **créditos** de una asignatura o del tope de créditos | solo la huella (no tienen marca) | igual: hasta N ciclos |
| Cualquier cambio sin tocar `updated_at` | la lectura completa de respaldo | hasta `SDK_LECTURA_COMPLETA_CADA_MS` (60 s), no cambia |

Como la lectura completa de respaldo también compara todo, **el retraso de un borrado o de un cambio de créditos nunca pasa de lo que
valga `SDK_LECTURA_COMPLETA_CADA_MS`** (60 s por defecto, 30 ciclos), aunque `SDK_HUELLA_CADA` sea enorme. El peor caso con el valor por
defecto se da cuando el borrado ocurre justo después de calcular una huella: se ve en la huella del 5.º ciclo siguiente, a ~10 s
(5 ciclos de 2 s; algo más si la base tarda) y, en promedio, a la mitad. Para quien necesite verlo en el siguiente ciclo, basta
`SDK_HUELLA_CADA=1`. Las métricas `sdk_huellas_total{estado="calculada"|"omitida"}` (ver [Métricas](#métricas-para-prometheus)) dicen
cuántas se calcularon y cuántas se omitieron.

### Medidas (2026-12-05, universidad simulada)

Tres minutos por corrida, en reposo y con 5 matrículas por segundo; consultas del SDK según `pg_stat_statements`
(tiempo de ejecución dentro de la base). Detalle, método y cómo repetirlo en [medidas/](medidas/README.md).

| Catálogo | Escenario | Modo | Consultas del SDK (ms/min) | % de 1 CPU | Filas leídas/min | Retraso a la 1.ª réplica (mediana / máx) | Pérdidas |
|---|---|---|---|---|---|---|---|
| 1 871 grupos | reposo | completa | 563 | 0,94 % | 113 652 | 1,08 s / 2,15 s | ninguna |
| 1 871 grupos | reposo | **incremental** | **117** | **0,20 %** | **3 915** | 1,00 s / 2,00 s | ninguna |
| 1 871 grupos | 5 matrículas/s | completa | 570 | 0,95 % | 112 368 | 1,00 s / 2,14 s | ninguna |
| 1 871 grupos | 5 matrículas/s | **incremental** | **156** | **0,26 %** | **6 043** | 1,30 s / 2,14 s | ninguna |
| ~4 440 grupos | reposo | completa | 1 212 | 2,02 % | 227 781 | 1,30 s / 2,14 s | ninguna |
| ~4 440 grupos | reposo | **incremental** | **241** | **0,40 %** | **7 912** | 1,07 s / 2,14 s | ninguna |
| ~4 440 grupos | 5 matrículas/s | completa | 1 266 | 2,11 % | 225 192 | 1,15 s / 2,14 s | ninguna |
| ~4 440 grupos | 5 matrículas/s | **incremental** | **281** | **0,47 %** | **10 081** | 1,22 s / 2,14 s | ninguna |

El incremental lee de 19 a 29 veces menos filas y gasta de 3,7 a 5 veces menos tiempo de base; el retraso no cambia (lo domina
el intervalo de 2 s). "Pérdidas ninguna" = al terminar, el motor y la base coinciden en cada asignatura revisada (unas 250 a 290).
Con una base pequeña como esta los dos modos están muy por debajo del tope de TI del ADR 0010 (5 % de CPU); lo que decide en
producción es el tamaño real de la base y que exista una marca de modificación confiable. Lo que queda del costo incremental
es casi todo la consulta de huellas (que recorre las tablas de grupos y horarios); por eso la huella se calcula solo cada
`SDK_HUELLA_CADA` ciclos (5 por defecto): en una corrida del 2026-12-09 (1 871 grupos, en reposo) el tiempo de consultas del SDK bajó de
149 a 47 ms por minuto (-68 %), y con 5 matrículas por segundo de 172 a 83 (-51 %), sin cambiar el retraso de los cambios de
cupo. Resultados y límites: [`bench/results/2026-12-09-huella-cada-n.md`](../bench/results/2026-12-09-huella-cada-n.md).

## Métricas para Prometheus

El SDK sirve `GET /metrics` (puerto `SDK_METRICAS_PUERTO`, 9464 por defecto) en el formato de texto de Prometheus, para saber
**sin leer el registro** si está sincronizando, cuánto le cuesta a la base y cuánto tardan los cambios en llegar al motor.
Usa el cliente oficial `prometheus-metrics-core` (sin Micrometer) y el servidor HTTP que ya trae el JDK: ninguna otra
dependencia. Si el puerto no se puede abrir, el SDK **sigue sincronizando** sin métricas (avisa en el registro).

| Métrica | Tipo | Qué cuenta |
|---|---|---|
| `sdk_ciclos_total{tipo}` | contador | Lecturas de la base, por `tipo`: `incremental` o `completo` |
| `sdk_lectura_duracion_seconds{tipo}` | histograma | Cuánto tarda cada lectura de la base, por `tipo` |
| `sdk_filas_leidas_total{tipo}` | contador | Filas que devolvió la base (el costo que el SDK le pone a la universidad) |
| `sdk_cambios_publicados_total{tipo}` | contador | Cambios que el motor confirmó: `cupos`, `actualizado` (grupo nuevo o con horario, sede, jornada o cupo total distinto) y `borrado` |
| `sdk_huellas_total{estado}` | contador | Huellas del catálogo, `calculada` u `omitida` (ver `SDK_HUELLA_CADA`). Cuentan las de las lecturas completas y las de los ciclos incrementales: con N = 5 y un catálogo quieto, `omitida` crece cuatro veces más rápido que `calculada` |
| `sdk_cargas_completas_total` | contador | Cargas completas del catálogo al motor (arranque, resincronización, créditos...) |
| `sdk_retraso_publicacion_seconds` | histograma | Segundos entre el cambio en la base (su marca `updated_at`) y la confirmación del motor. Solo en modo `incremental`; incluye el intervalo de lectura. Si el reloj de la base y el del SDK difieren, se ve como sesgo |
| `sdk_errores_total{origen}` | contador | Errores recuperables: `base` (no se pudo leer), `motor` (no responde o rechazó una carga) y `stream` (se cayó el flujo de cambios) |
| `sdk_reconexiones_jdbc_total` | contador | Veces que se reabrió la conexión JDBC porque se había caído |
| `sdk_ultima_sincronizacion_ok` | gauge | `1` si el último ciclo terminó sin errores de la base ni del motor, `0` si no |
| `sdk_ultima_sincronizacion_exitosa_seconds` | gauge | Hora (segundos desde 1970) del último ciclo sin errores: `time() - ...` es "cuánto hace que está bien" |
| `sdk_ultimo_seq` | gauge | Último `seq` confirmado por el motor |
| `sdk_stream_abierto` | gauge | `1` si el flujo `SyncChanges` hacia el motor está abierto |

**Costo.** Todos los medidores (y cada combinación de etiquetas) se crean una sola vez al arrancar; medir es sumar un número a
un objeto que ya existe. Las filas se cuentan **de una vez al final de cada lectura**, nunca fila por fila, y las métricas no
agregan nada al recorrido de las filas. Lo único por fila es guardar, en las lecturas **incrementales** (unas pocas filas, las
modificadas) y solo con métricas activas, la marca `updated_at` de cada grupo para medir el retraso; las lecturas completas no
la leen. Una prueba ([`MetricasPrometheusTest`](src/test/java/sched/sdk/adaptadores/metricas/MetricasPrometheusTest.java)) comprueba que
medir no asigna memoria por fila ni busca etiquetas en el camino caliente. Sin "exemplars" (enlaces a trazas): el SDK no tiene trazas.

**Verlas.** En el despliegue de [`deploy/`](../deploy/README.md) con el perfil `observability`, Prometheus ya raspa al SDK
(trabajo `sched-sdk`, `sdk:9464` por la red de Docker; el SDK **no publica** el puerto al equipo) y Grafana trae el tablero
**"SDK de integración"**. Dos alertas de ejemplo: `SdkSinSincronizar` (más de 2 minutos sin un ciclo bueno) y
`SdkRetrasoDePublicacionAlto`. A mano, con el SDK corriendo en su máquina: `curl http://127.0.0.1:9464/metrics`.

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
  del motor para propagarlo a sus réplicas (medidas abajo). La v2 implementa la opción B del
  [ADR 0010](../docs/adr/0010-deteccion-de-cambios-en-el-sdk.md) y la mide en la universidad simulada; esa decisión sigue
  **abierta** para producción: depende de que TI confirme el supuesto S3 y de que la base real tenga (o pueda tener) la marca
  de modificación con índice y la actualice en toda escritura.
- **El modo incremental depende de la marca de la universidad.** Si alguna parte del sistema académico cambia un grupo sin
  actualizar `updated_at`, el cambio llega hasta la siguiente lectura completa (hasta 60 s). Las escrituras que duran más que
  el solape (10 s) tienen el mismo riesgo. Los **borrados** y los cambios de **créditos** no tienen ese riesgo: los ve la huella.
- **Un índice más en `grupos`:** `grupos(actualizado_en)`. Cada matrícula ya actualiza esa columna, pero ahora además
  actualiza el índice (y esa actualización de la fila deja de poder ser "HOT" de PostgreSQL). Es un costo pequeño y
  proporcional a las matrículas, medido junto con el resto (ver abajo).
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
  aplicacion/    el ciclo (Sincronizador), LectorIncremental (la lectura de solo lo que cambió) y sus puertos:
                 FuenteAcademica, OrigenIncremental, Motor, CanalDeCambios, EstadoLocal, Reloj, Metricas
  adaptadores/
    metricas/    MetricasPrometheus (los medidores) y ServidorMetricas (GET /metrics con el servidor HTTP del JDK)
    postgres/    FuentePostgres: JDBC con consultas configurables, una conexión reutilizada, lectura completa e incremental
    grpc/        MotorGrpc: LoadCatalog en bloques y un SyncChanges persistente (mTLS o sin TLS)
    archivo/     EstadoArchivo: el último seq en un JSON, escrito de forma atómica (archivo temporal + renombrar)
  Configuracion  variables de entorno      Main  composición y apagado ordenado
```

Pruebas (`./mvnw -pl sdk test`): las métricas (qué se mide en cada situación del ciclo, el formato de `/metrics`, que medir no
asigna por fila), `Diferencias` y la agrupación de filas (puras), el ciclo con puertos falsos
(arranque, secuencia, resincronización, rechazo, reconexión, ciclo interrumpido), el `LectorIncremental` con una base falsa
(fundir cambios, solape sin eventos repetidos, huellas, créditos, lectura completa periódica), el adaptador gRPC contra un
servidor falso en el mismo proceso (bloques, un solo stream) y el adaptador PostgreSQL contra una base real en un
contenedor (Testcontainers; se salta sin Docker, y crea las vistas con los SQL de `university/db/`): consulta de
cambios, huellas, permisos del rol de solo lectura, conexión reutilizada y reabierta tras `pg_terminate_backend`.
