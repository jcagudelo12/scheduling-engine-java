# SDK de integración

El **SDK** es un programa pequeño (un "agente") que **la universidad instala** en su propia infraestructura. Cada pocos
segundos mira su base de datos académica, detecta qué cambió (un grupo nuevo, un grupo borrado, un cupo que bajó...) y
se lo **cuenta al motor de horarios** por el [contrato gRPC](../docs/contrato-institucion.md). El motor nunca
consulta la base de la universidad: la universidad le **empuja** los datos ([ADR 0002](../docs/adr/0002-roles-de-la-institucion.md)),
y el SDK es quien lo hace por ella ([ADR 0007](../docs/adr/0007-sdk-de-integracion-propio.md)).

```text
  Base de datos académica            SDK (este módulo)                  Motor de horarios
  (PostgreSQL, MySQL, MariaDB,       agente en Java                     (puerto de ingesta :50051)
   SQL Server u Oracle)
 +-----------------------+   SQL    +-----------------------+   gRPC   +-----------------------+
 | vistas sdk_grupos,    | <------- | cada 0,5-2 s lee lo   | -------> | LoadCatalog (carga    |
 | sdk_asignaturas,      |  (solo   | que cambió, compara   |  con     |   completa)           |
 | sdk_reglas,           |  lectura)| con la foto anterior, |  mTLS    | SyncChanges (cambios, |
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
- **Una base de datos SQL** (**PostgreSQL, MySQL/MariaDB, SQL Server u Oracle**: [Usar otra base de datos](#usar-otra-base-de-datos))
  con las vistas de abajo (o consultas propias con esas mismas columnas) y un usuario de **solo lectura**.
- **Certificados mTLS** del motor (certificado y llave del cliente, y la CA): `deploy/certs/client/` en desarrollo.

## Qué lee

El SDK no lee las tablas internas: lee **vistas** que son el contrato entre la universidad y el SDK
([002](../university/db/002_vistas_sdk.sql) y [004](../university/db/004_lectura_incremental.sql)), con un rol que solo
puede hacer `SELECT` sobre ellas. Las lecturas de un ciclo ocurren en **una sola transacción** de solo lectura para que la
"foto" sea consistente.

| Vista | Columnas | Una fila por |
|---|---|---|
| `sdk_grupos` | `section_id`, `course_id`, `capacity`, `available_seats`, `shift`, `campus`, `day` (1 lunes a 7 domingo), `start_minute`, `end_minute` y, **opcionales**, `no_schedule` (0 o 1), `start_date` y `end_date` (`DATE`) | franja horaria de cada grupo (un grupo sin horario marcado: una sola fila) |
| `sdk_asignaturas` | `course_id`, `credits` | asignatura con grupos |
| `sdk_reglas` | `max_credits` (0 = sin tope) | periodo activo |
| `sdk_grupos_cambios` | las de `sdk_grupos` más `updated_at` (la última modificación del grupo) | franja horaria de cada grupo (solo para el modo incremental) |
| `sdk_huellas` | `group_count`, `group_id_hash`, `credits_hash`, `max_credits` | una sola fila (solo para el modo incremental, **solo PostgreSQL**: en las demás bases el SDK calcula la huella él mismo, ver [Usar otra base de datos](#usar-otra-base-de-datos)) |

### Grupos sin horario (virtuales)

El motor acepta grupos sin franjas (`slots` vacío), por ejemplo los virtuales asincrónicos. Como una fila sin horario suele ser
un dato incompleto, hay que **marcarlos a propósito** con la columna opcional `no_schedule` (entero) en `sdk_grupos` **y** en
`sdk_grupos_cambios` ([ADR 0022](../docs/adr/0022-grupos-sin-horario.md)):

| `no_schedule` | Filas del grupo | Qué hace el SDK |
|---|---|---|
| no existe la columna, `NULL` o `0` | con franjas | lo envía, como siempre |
| no existe la columna, `NULL` o `0` | una fila con `day`, `start_minute` o `end_minute` en `NULL` | lo descarta y avisa; si es virtual, el aviso dice que lo marque |
| no existe la columna, `NULL` o `0` | ninguna | no se entera del grupo |
| `1` | una fila con los tres en `NULL` | lo envía sin franjas (`slots` vacío) |
| `1` | con alguna franja | lo descarta y avisa (contradictorio) |
| distinta entre filas del mismo grupo, u otro valor | cualquiera | lo descarta y avisa |

Para que la fila exista, la vista debe unir grupos con horarios con `LEFT JOIN` y dejar los que tienen franjas **o** están
marcados (ejemplos en [`esquemas/`](esquemas/README.md) y [`university/db/`](../university/db/005_grupos_sin_horario.sql)).
Las vistas creadas sin la columna **siguen funcionando sin configurar nada**. Si usa consultas propias, agregue `no_schedule`
a `SDK_SQL_GRUPOS` y a `SDK_SQL_CAMBIOS`. Actualice primero el SDK y después las vistas.
Si cambia una vista con el SDK encendido, en PostgreSQL puede fallar **un ciclo** (aviso `cached plan must not change result type`): el SDK abre
otra conexión y sigue solo.

### Grupos con fechas (parte del periodo)

Un grupo que dura medio semestre o un módulo lleva las columnas **opcionales** `start_date` y `end_date` en `sdk_grupos` **y**
en `sdk_grupos_cambios`: el primer y el último día de clases, ambos incluidos, de tipo `DATE`
([ADR 0025](../docs/adr/0025-grupos-con-fechas.md); la regla de cruce está en
[el contrato](../docs/contrato-institucion.md#grupos-que-duran-solo-parte-del-periodo)).

| `start_date` y `end_date` | Qué hace el SDK |
|---|---|
| no existen las columnas, o las dos `NULL` | el grupo dura todo el periodo, como siempre |
| las dos, con inicio anterior o igual al fin | las envía al motor como `AAAA-MM-DD` |
| solo una, inicio posterior al fin, o un año fuera de 1 a 9999 | descarta el grupo y avisa |
| distintas entre filas del mismo grupo | descarta el grupo y avisa |

- **Sin corrimientos de zona horaria:** se leen como fechas de calendario (`LocalDate`), no como instantes. `SDK_DB_ZONA` solo
  afecta a `updated_at`. En Oracle, cuyo `DATE` también guarda la hora, la hora se ignora.
- **Cambiar las fechas** de un grupo debe actualizar su `updated_at`, como cualquier otro cambio: la huella solo mira qué grupos
  hay (no mira franjas, sede ni fechas). Si no se actualiza, se ve en la lectura completa periódica.
- Las vistas sin las columnas **siguen funcionando sin configurar nada**. Si usa consultas propias, agregue las dos a
  `SDK_SQL_GRUPOS` y a `SDK_SQL_CAMBIOS`. Actualice primero el motor, después el SDK y por último las vistas.

Una universidad real puede apuntar a **sus propias tablas** sin tocar el código: basta darle al SDK sus tres consultas
(`SDK_SQL_GRUPOS`, `SDK_SQL_ASIGNATURAS`, `SDK_SQL_REGLAS`) con **las mismas columnas** (se leen por nombre; `shift` y
`campus` pueden ser `NULL`, y `no_schedule`, `start_date` y `end_date` son opcionales). Para el modo incremental, además `SDK_SQL_CAMBIOS` (igual que grupos, más `updated_at`, con
`WHERE updated_at > ?`; el SDK lee `updated_at` para medir el retraso de publicación y, si una consulta propia no la trae, solo se deja de medir) y `SDK_SQL_HUELLAS` (`group_count, group_id_hash, credits_hash, max_credits` y `db_now`, la hora
de la base: `now()`). Si cambia las tres primeras y no estas dos, el SDK lee todo cada vez (modo `completa`) y lo avisa; **salvo** en
MySQL/MariaDB, SQL Server y Oracle (y en PostgreSQL con `SDK_HUELLA_MODO=java`), donde la huella la calcula el SDK con tus consultas de grupos,
asignaturas y reglas y basta con dar `SDK_SQL_CAMBIOS`.

Antes de enviar, el SDK **valida** cada grupo con las mismas reglas del motor (identificadores `[A-Za-z0-9._-]{1,64}`,
día de 1 a 7, `0 <= inicio < fin <= 1440`, jornada y sede de hasta 64 caracteres sin caracteres de control, cupos no
negativos). Un grupo inválido se **deja fuera y se avisa en el registro** (una vez, no en cada ciclo): si no, el motor
rechazaría la carga completa entera por un solo dato malo.

## Configuración

Todo por variables de entorno (en Docker, en `sdk/docker-compose.yml`).

| Variable | Obligatoria | Por defecto | Qué es |
|---|---|---|---|
| `SDK_DB_URL` | sí | - | URL JDBC, por ejemplo `jdbc:postgresql://db:5432/universidad` (ejemplos de las otras bases en [Usar otra base de datos](#usar-otra-base-de-datos)) |
| `SDK_DB_DIALECTO` | no | el de la URL | `postgresql`, `mysql`, `mariadb`, `sqlserver` u `oracle`. Normalmente no hace falta: se deduce del prefijo de la URL (`jdbc:postgresql:`, `jdbc:mysql:`, `jdbc:mariadb:`, `jdbc:sqlserver:`, `jdbc:oracle:`) |
| `SDK_DB_ZONA` | no | `UTC` | Solo MySQL/MariaDB, SQL Server y Oracle: la zona horaria en que la base guarda las fechas "sin zona" (`updated_at`). Lo recomendado es guardarlas en UTC y no tocar esto; si la universidad las guarda en hora local, ponga por ejemplo `America/Bogota` **y** `SDK_SQL_AHORA` con la hora local del servidor |
| `SDK_DB_USUARIO` | sí | - | Usuario de solo lectura (en la universidad simulada, `sdk_lector`) |
| `SDK_DB_CLAVE_ARCHIVO` | **recomendada** (una de las dos) | - | Ruta de un archivo con la contraseña, por ejemplo un secreto de Docker (`/run/secrets/...`). Es lo que usa `sdk/docker-compose.yml`: la clave no aparece en `docker inspect` |
| `SDK_DB_CLAVE` | una de las dos | - | Contraseña de ese usuario escrita directo en una variable de entorno. Más simple, pero **menos segura** (cualquiera que pueda inspeccionar el contenedor la ve); prefiera el archivo. Si están las dos, manda esta |
| `SDK_MOTOR` | sí | - | `host:puerto` de la ingesta del motor, por ejemplo `ingest:50051` |
| `SDK_TLS` | no | `required` | `required` = mTLS (lo exige el motor); `disabled` = sin cifrar, **solo** para un motor de pruebas con `SCHED_GRPC_TLS=disabled` |
| `SDK_TLS_CERT`, `SDK_TLS_KEY`, `SDK_TLS_CA` | con `required` | - | Certificado del cliente, su llave (formato PKCS#8) y la CA que firmó el certificado del motor |
| `SDK_INTERVALO_MIN_MS`, `SDK_INTERVALO_MAX_MS` | no | `200` y `2000` | **Intervalo adaptable** (ver [Intervalo de lectura adaptable](#intervalo-de-lectura-adaptable)): el SDK lee cada `MIN` ms mientras haya cambios y espera más (hasta `MAX`) cuando no pasa nada. Con `MIN = MAX` el intervalo es fijo. Si indica solo uno, el otro toma su valor por defecto (ajustado para que `MIN <= MAX`) |
| `SDK_INTERVALO_MS` | no | - | **Intervalo fijo** (la forma de siempre, con el mismo significado: cada cuántos milisegundos se lee la base). Si está definida y no hay `MIN`/`MAX`, el intervalo es fijo y no se adapta; usarla junto con `MIN` o `MAX` es un error. Si no define nada, el intervalo es adaptable |
| `SDK_INTERVALO_CICLOS_VACIOS` | no | `3` | Ajuste fino del adaptable: cuántos ciclos seguidos sin cambios hacen falta para subir el intervalo un escalón |
| `SDK_INTERVALO_FACTOR_SUBIDA` | no | `1.5` | Ajuste fino: por cuánto se multiplica el intervalo en cada escalón (debe ser mayor que 1) |
| `SDK_INTERVALO_FACTOR_LECTURA` | no | `5` | Protección de la base: el intervalo nunca baja de este número de veces lo que tardó la última lectura (`0` la desactiva). Ver [Si la base está lenta](#si-la-base-está-lenta-la-protección) |
| `SDK_GRUPOS_POR_BLOQUE` | no | `200` | Grupos (y asignaturas) por bloque de la carga completa |
| `SDK_ESTADO` | no | `sdk-estado.json` | Archivo donde se guarda el último `seq` confirmado (en Docker, `/var/lib/sched-sdk/estado.json`, en un volumen) |
| `SDK_TIMEOUT_RESPUESTA_MS` | no | `10000` | Cuánto espera la respuesta del motor a cada cambio antes de dar el stream por caído |
| `SDK_ENVIOS_EN_VUELO` | no | `32` | **Envío en ventana** (ver [Envío en ventana](#envío-en-ventana-varios-cambios-sin-esperar-cada-confirmación)): cuántos cambios puede tener enviados al motor **sin confirmar** a la vez, por el mismo stream y en orden de `seq`. `1` = de uno en uno, esperando cada confirmación (como antes del 2026-12-13). Entre 1 y 1024 |
| `SDK_TIMEOUT_CARGA_MS` | no | `60000` | Cuánto espera a que termine una carga completa |
| `SDK_DETECCION` | no | `incremental` | `incremental` = lee solo los grupos modificados (con solape, huellas y lectura completa periódica, ver abajo); `completa` = lee **todo** en cada ciclo, como la v1 |
| `SDK_SOLAPE_MS` | no | `10000` | Solo `incremental`: cuánto hacia atrás de la última marca se vuelve a pedir. Debe ser mayor que la transacción de escritura más larga de la universidad |
| `SDK_LECTURA_COMPLETA_CADA_MS` | no | `60000` | Solo `incremental`: cada cuánto se hace una lectura completa de respaldo (solo compara). `0` = nunca |
| `SDK_HUELLA_CADA_MS` | no | `10000` | Solo `incremental`: cada cuánto **tiempo**, como mínimo, se calcula la huella del catálogo (ver abajo); `0` = en todos los ciclos. Es por tiempo y no por número de ciclos porque con el intervalo adaptable los ciclos duran entre 0,5 y 2 s. Cuanto mayor, menos trabajo para la base y más tarda en verse un **borrado** o un cambio de **créditos**: peor caso `SDK_HUELLA_CADA_MS` más un intervalo, y nunca más que `SDK_LECTURA_COMPLETA_CADA_MS` (ver [Retraso de lo que solo ve la huella](#retraso-de-lo-que-solo-ve-la-huella)) |
| `SDK_HUELLA_CADA` | no | - | La forma anterior, **en ciclos** (se sigue aceptando): `N` equivale a `N` ciclos del intervalo más largo (con intervalo fijo, exactamente N ciclos); `1` = en todos los ciclos. No se puede usar junto con `SDK_HUELLA_CADA_MS` |
| `SDK_DB_TIMEOUT_CONSULTA_MS` | no | `5000` | Tiempo máximo de cada consulta; pasado ese tiempo la base la cancela y el SDK lo reintenta en el siguiente ciclo |
| `SDK_METRICAS_PUERTO` | no | `9464` | Puerto del endpoint `GET /metrics` para Prometheus (ver [Métricas](#métricas-para-prometheus)). `0` lo desactiva |
| `SDK_METRICAS_DIRECCION` | no | `0.0.0.0` | Interfaz en la que escucha `/metrics` (en Docker no se publica al equipo; fuera de Docker conviene `127.0.0.1`) |
| `SDK_SQL_GRUPOS`, `SDK_SQL_ASIGNATURAS`, `SDK_SQL_REGLAS` | no | las tres vistas | Consultas propias (mismas columnas) |
| `SDK_SQL_CAMBIOS`, `SDK_SQL_HUELLAS` | no | `sdk_grupos_cambios`; y `sdk_huellas` (solo PostgreSQL) | Consultas propias para el modo incremental (ver "Qué lee"). Sin `SDK_SQL_HUELLAS`, las bases que no son PostgreSQL calculan la huella en Java |
| `SDK_SQL_AHORA` | no | la hora actual del servidor **en UTC**, según la base (`SELECT now() AS db_now`, `SELECT UTC_TIMESTAMP(6) AS db_now`...) | Consulta de la hora del servidor, con la columna `db_now`. De ahí sale la marca del próximo ciclo: debe estar en la misma hora que `updated_at` |
| `SDK_HUELLA_MODO` | no | `auto` | `auto`: la vista `sdk_huellas` en PostgreSQL y el cálculo en Java en las demás (o `SDK_SQL_HUELLAS` si se da); `java`: siempre en Java (también en PostgreSQL); `sql`: exige una consulta de huellas |

La contraseña **nunca se imprime** en el registro ni se guarda en la imagen de Docker.

## Usar otra base de datos

El SDK sabe leer **PostgreSQL, MySQL, MariaDB, SQL Server y Oracle** (los controladores de PostgreSQL y SQL Server vienen dentro de su jar; los de MySQL,
MariaDB y Oracle van aparte: ver [El jar y los controladores](#el-jar-y-los-controladores)) y elige el dialecto por el prefijo
de la URL: para cambiar de base solo se cambian `SDK_DB_URL`, el usuario y la clave. Lo único que la universidad debe tener, en cualquiera de las cuatro bases, son
**las mismas vistas** (`sdk_grupos`, `sdk_asignaturas`, `sdk_reglas` y `sdk_grupos_cambios`) y un usuario que solo pueda hacer `SELECT` sobre ellas. Por cada base
hay un **esquema de referencia** para que el área de TI se guíe ([`esquemas/`](esquemas/README.md)); el esquema real de la universidad no tiene que parecerse: solo importan las vistas.

| Base | `SDK_DB_URL` de ejemplo | Esquema de referencia |
|---|---|---|
| PostgreSQL | `jdbc:postgresql://db:5432/universidad` | [`university/db/`](../university/db) |
| MySQL | `jdbc:mysql://db:3306/universidad?allowPublicKeyRetrieval=true&useSSL=false` | [`esquemas/mysql/`](esquemas/mysql) |
| MariaDB | `jdbc:mariadb://db:3306/universidad` | [`esquemas/mysql/`](esquemas/mysql) (el mismo) |
| SQL Server | `jdbc:sqlserver://db:1433;databaseName=universidad;encrypt=true;trustServerCertificate=true` | [`esquemas/sqlserver/`](esquemas/sqlserver) |
| Oracle | `jdbc:oracle:thin:@//db:1521/FREEPDB1` (el último es el nombre del servicio) | [`esquemas/oracle/`](esquemas/oracle) |

(`useSSL=false`, `allowPublicKeyRetrieval` y `trustServerCertificate=true` son para pruebas locales; en producción use TLS con certificados de verdad.)

Un ejemplo completo por base (cambia solo la conexión; el resto de la configuración es la de siempre):

```bash
# PostgreSQL (como siempre)
SDK_DB_URL=jdbc:postgresql://db:5432/universidad SDK_DB_USUARIO=sdk_lector SDK_DB_CLAVE_ARCHIVO=/run/secrets/clave_db

# MySQL o MariaDB (usuario creado por esquemas/mysql/004_permisos.sql)
SDK_DB_URL=jdbc:mysql://db:3306/universidad SDK_DB_USUARIO=sdk_lector SDK_DB_CLAVE_ARCHIVO=/run/secrets/clave_db

# SQL Server (usuario creado por esquemas/sqlserver/004_permisos.sql)
SDK_DB_URL='jdbc:sqlserver://db:1433;databaseName=universidad;encrypt=true' SDK_DB_USUARIO=sdk_lector SDK_DB_CLAVE_ARCHIVO=/run/secrets/clave_db

# Oracle (usuario creado por esquemas/oracle/004_permisos.sql, con sinónimos para no escribir el esquema)
SDK_DB_URL=jdbc:oracle:thin:@//db:1521/FREEPDB1 SDK_DB_USUARIO=sdk_lector SDK_DB_CLAVE_ARCHIVO=/run/secrets/clave_db
```

Si la universidad ya tiene sus tablas y no quiere crear vistas, también puede dar sus propias consultas (`SDK_SQL_GRUPOS`, `SDK_SQL_ASIGNATURAS`, `SDK_SQL_REGLAS`, `SDK_SQL_CAMBIOS`),
siempre con **los mismos nombres de columna** (en Oracle, el nombre de la columna no distingue mayúsculas: `SECTION_ID` sirve). Una consulta de grupos propia no debe llevar `ORDER BY` ni
terminar en `;` (la huella la envuelve en un `SELECT DISTINCT`).

### Lo que cambia de una base a otra

| | PostgreSQL | MySQL / MariaDB | SQL Server | Oracle |
|---|---|---|---|---|
| Hora del servidor (`SDK_SQL_AHORA`) | `now()` | `UTC_TIMESTAMP(6)` | `SYSUTCDATETIME()` | `SYS_EXTRACT_UTC(SYSTIMESTAMP)` |
| Tipo de `updated_at` | `timestamptz` (instante exacto) | `TIMESTAMP(6)` o `DATETIME(6)`, en UTC | `DATETIME2(6)`, en UTC | `TIMESTAMP(6)`, en UTC |
| Huella | vista `sdk_huellas` | la calcula el SDK | la calcula el SDK | la calcula el SDK |
| Aislamiento de la lectura | `REPEATABLE READ` | `REPEATABLE READ` | `SNAPSHOT` (si la base lo permite; si no, `READ COMMITTED`) | transacción de solo lectura |
| Tiempo máximo por consulta | lo aplica el servidor (`statement_timeout`) | `setQueryTimeout` (segundos, redondeando hacia arriba) | `setQueryTimeout` y `LOCK_TIMEOUT` | `setQueryTimeout` |
| Quién actualiza `updated_at` | la API de la universidad | la propia base (`ON UPDATE CURRENT_TIMESTAMP(6)`, ver el esquema) | la API de la universidad (o un disparador propio) | la API de la universidad (o un disparador propio) |

**La huella.** Es el resumen barato que detecta lo que la marca `updated_at` no ve: un grupo **borrado** y un cambio de **créditos** o del tope. En PostgreSQL es la vista `sdk_huellas`. Las otras tres bases no
tienen la misma función de resumen (y `LISTAGG`, `STRING_AGG` y `GROUP_CONCAT` tienen límites de longitud distintos), así que **la calcula el SDK**: pide los identificadores de los grupos
(`SELECT DISTINCT section_id`) y los pares asignatura-créditos, y suma un hash de 64 bits de cada fila. La suma no depende del orden, no crea objetos por fila, y agregar o quitar una fila siempre la cambia.
Con 2 000 grupos baja unos 2 000 identificadores cada `SDK_HUELLA_CADA_MS` (10 s) y cuesta de 7 a 22 ms según la base ([medidas](../bench/results/sdk-multibase.md)). Detecta lo mismo que la vista de PostgreSQL;
con `SDK_HUELLA_MODO=java` PostgreSQL puede usar el mismo cálculo.

**Zonas horarias.** Lo más simple y seguro es que `updated_at` esté **en UTC**: es lo que hacen los esquemas de referencia y lo que el SDK espera por defecto. En PostgreSQL con
`timestamptz` no hay nada que hacer. En las otras tres, el SDK interpreta las fechas "sin zona" en la zona de `SDK_DB_ZONA` (UTC por defecto) y fija la zona de la sesión en UTC (MySQL y Oracle). Si la universidad
guarda **hora local**, hay dos caminos: que la vista convierta a UTC (recomendado), o poner `SDK_DB_ZONA=America/Bogota` y `SDK_SQL_AHORA` con la hora **local** del servidor (por ejemplo `SELECT SYSDATETIME() AS db_now` en SQL Server).
Si la zona está mal, el SDK ve los cambios con horas de retraso o los relee todo el tiempo: se nota enseguida en `sdk_retraso_publicacion_seconds` y en el tamaño de cada lectura.

**Precisión de `updated_at`.** PostgreSQL, MySQL (`TIMESTAMP(6)`), SQL Server (`DATETIME2(6)`) y Oracle (`TIMESTAMP(6)`) guardan microsegundos. Si la columna de la universidad es menos precisa
(`DATETIME`/`TIMESTAMP` de MySQL a secas y `DATE` de Oracle: **1 segundo**; `DATETIME` de SQL Server: ~3 ms; `SMALLDATETIME`: 1 minuto) el efecto es que la marca de un cambio puede quedar hasta esa precisión
**por debajo** de la hora real del cambio (por redondeo hacia abajo), y el SDK podría no verlo si solo leyera "lo posterior a la última marca". Por eso el SDK siempre relee con el **solape**
(`SDK_SOLAPE_MS`, 10 s): con precisión de segundos sobra de lejos; con `SMALLDATETIME` (1 minuto) **no alcanza** y habría que subir el solape a más de 60 000 ms (o, mejor, usar otra columna). El solape ya cubría que
la marca de PostgreSQL es la hora de *inicio* de la transacción que cambió el grupo; la precisión menor es otra razón más de lo mismo.

**SQL Server y los bloqueos.** Con aislamiento `SNAPSHOT` el SDK nunca espera a quien escribe. Para que pueda usarlo, la base debe tener `ALTER DATABASE ... SET ALLOW_SNAPSHOT_ISOLATION ON`
(lo hace [`esquemas/sqlserver/004_permisos.sql`](esquemas/sqlserver/004_permisos.sql)). Si no, el SDK lee con `READ COMMITTED` y una lectura puede quedarse esperando a una escritura en curso hasta
`SDK_DB_TIMEOUT_CONSULTA_MS`; después falla y reintenta en el siguiente ciclo (no cuelga).

### El jar y los controladores

Para hablar con una base, Java necesita su **controlador JDBC** (un programa pequeño que conoce el protocolo de esa base). El SDK los reparte así
([ADR 0018](../docs/adr/0018-controladores-jdbc-aparte.md)):

| Base | Controlador | Licencia | Dónde está |
|---|---|---|---|
| PostgreSQL | PostgreSQL JDBC | BSD-2 | **dentro** de `sched-sdk.jar` |
| SQL Server | `mssql-jdbc` | MIT | **dentro** de `sched-sdk.jar` |
| MySQL | MySQL Connector/J | GPL-2.0 con excepción FOSS | **aparte**: `drivers/mysql-connector-j-*.jar` |
| MariaDB | MariaDB Connector/J | LGPL-2.1 | **aparte**: `drivers/mariadb-java-client-*.jar` |
| Oracle | `ojdbc11` | Oracle FUTC | **aparte**: `drivers/ojdbc11-*.jar` |

**Por qué aparte.** Las licencias de los tres últimos no son permisivas (copyleft o licencia propia), y no queremos mezclarlas con nuestro código en un solo archivo:
así `sched-sdk.jar` queda solo con licencias permisivas (Apache-2.0, BSD, MIT) y se puede usar en producción sin condiciones. Los tres jar de `drivers/` son los
**originales de Maven Central, sin modificar**, cada uno con el texto de su licencia al lado (`LICENSE-*.txt`). La lista completa de lo que lleva el jar, con su
licencia, está dentro de él: `THIRD-PARTY.txt` y `THIRD-PARTY-EMBEBIDOS.txt`.

**Qué no cambia.** El SDK se comporta igual: las mismas variables `SDK_*`, las mismas consultas, el dialecto se sigue deduciendo del prefijo de la URL. Con PostgreSQL o SQL Server
no hay que hacer nada nuevo: `java -jar sched-sdk.jar` funciona como siempre.

**De dónde salen los jar de `drivers/`.** `./mvnw package` los deja en `sdk/target/drivers/` junto a `sdk/target/sched-sdk.jar`; la imagen Docker del SDK los trae en `/app/drivers`.

#### Agregar un controlador (MySQL, MariaDB u Oracle)

1. Ponga el jar de su base (y su `LICENSE-*.txt`) en una carpeta `drivers/` al lado de `sched-sdk.jar`.
2. Arranque con `-cp` en lugar de `-jar`; el comodín `drivers/*` carga todos los jar de la carpeta:

```sh
# Linux / macOS
java --enable-native-access=ALL-UNNAMED -cp "sched-sdk.jar:drivers/*" sched.sdk.Main
# Windows (el separador es ;)
java --enable-native-access=ALL-UNNAMED -cp "sched-sdk.jar;drivers/*" sched.sdk.Main
```

Para usar **otra versión** del controlador, cambie el jar de la carpeta por el nuevo. Si falta el controlador de la base de `SDK_DB_URL`, el SDK no arranca y lo dice
con ese mismo comando (código de salida 2).

#### Quitar un controlador

Borre su jar y su `LICENSE-*.txt` de `drivers/`. Con la imagen Docker, que trae los tres, haga una imagen derivada:

```dockerfile
FROM sched-sdk-java:dev
USER root
RUN rm /app/drivers/ojdbc11-*.jar /app/drivers/LICENSE-ojdbc11.txt /app/drivers/mariadb-java-client-*.jar /app/drivers/LICENSE-mariadb-java-client.txt
USER sched
```

(Usar la imagen tal cual, con los tres, también es válido: son jar originales con su licencia.)

### Probar cada base

Las mismas pruebas de contrato (`FuenteJdbcContratoTest`: lectura completa y por cambios, cambio de cupo y de horario, borrado detectado por la huella, créditos y tope, reconexión tras matar la conexión, tiempo máximo por consulta, marcas de tiempo y zona, y que el catálogo leído sea
**exactamente el mismo** con los mismos datos) corren contra una base real en un contenedor (Testcontainers; se saltan sin Docker):

| Qué correr | Comando | Duración aprox. |
|---|---|---|
| Lo de siempre (solo PostgreSQL; es lo que hace `./mvnw verify`) | `./mvnw -B verify` | PostgreSQL ~15 s |
| Las cinco bases (MySQL 8.4, MariaDB 11.4, SQL Server 2022, Oracle 23ai Free) | `./mvnw -B -pl sdk test -Psdk-multibase` | ~3 min, imágenes de ~7 GB en disco en total (la primera vez, la descarga) |
| Medir el costo por ciclo de cada base (2 000 grupos; deja `sdk/target/medida-multibase/*.txt`) | `./mvnw -B -pl sdk test -Psdk-medida` | ~3 min |

En CI las cuatro bases extra corren en un job aparte (`SDK en cada base`), ver [`.github/workflows/sdk-multibase.yml`](../.github/workflows/sdk-multibase.yml).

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
`universidad_default` para llegar a `db:5432`), monta `deploy/certs/client` de solo lectura y no publica puertos. La contraseña de la base le llega como **secreto de Compose**: `sdk/docker-compose.yml` toma el valor de `UNIVERSIDAD_SDK_CLAVE` (la define `university/start.sh`) y lo monta como el archivo `/run/secrets/sdk_db_clave`, que el SDK lee con `SDK_DB_CLAVE_ARCHIVO`.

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
# Con MySQL, MariaDB u Oracle, agregue su controlador (sdk/target/drivers/) al classpath:
#   java --enable-native-access=ALL-UNNAMED -cp "sdk/target/sched-sdk.jar:sdk/target/drivers/*" sched.sdk.Main
```

(El puerto de la base, `5433`, y el del motor, `50051`, son los que publican la universidad simulada y la demo en
`127.0.0.1`.)
El certificado del motor es válido para `localhost`, `127.0.0.1` e `ingest`, así que cualquiera de esos nombres sirve en `SDK_MOTOR`.

## Qué hace, paso a paso

1. **Arranque:** lee la base y hace una **carga completa** (`LoadCatalog`) con `seq = último guardado + 1` (o `1`).
   Siempre se hace carga completa al arrancar: es simple y segura, porque el motor acepta cualquier `seq` en una carga.
   Si la base o el motor aún no responden, reintenta con espera creciente (1, 2, 4... hasta 30 s).
2. Abre **un solo stream** `SyncChanges` y **lo mantiene** durante toda la vida del agente.
3. **Cada intervalo** (adaptable: 0,5 a 2 s; ver [Intervalo de lectura adaptable](#intervalo-de-lectura-adaptable)) lee la base (ver "Detección de cambios") y compara con lo último que el motor confirmó. Cada diferencia es un evento:

   | Qué pasó con el grupo | Evento |
   |---|---|
   | Es nuevo | `section_upserted` |
   | Ya no está | `section_removed` |
   | Solo cambió el cupo libre | `seats_changed` |
   | Cambió el horario, la asignatura, el cupo total, la jornada o la sede | `section_upserted` |

   Los eventos salen en orden fijo (primero los borrados, luego los nuevos o modificados, al final los cupos, cada grupo
   por su identificador), con `seq` consecutivos y por el mismo stream. Hasta `SDK_ENVIOS_EN_VUELO` (32) eventos
   pueden ir **en vuelo** (enviados y aún sin confirmar); el motor responde una vez por evento y en orden. Con
   `SDK_ENVIOS_EN_VUELO=1` espera la respuesta antes de enviar el siguiente, como antes del 2026-12-13.
4. **Si cambian los créditos de una asignatura o el tope de créditos**, no hay evento que lo exprese: hace una
   **carga completa**.
5. **Un registro por ciclo con actividad** (`INFO`): cuántos cambios envió (cupos, actualizados, borrados), cuántas cargas
   completas, el `seq` y cómo fue la lectura: el modo (`incremental` o `completa` y por qué), cuántas filas leyó y cuántos
   milisegundos tardó la base. Los ciclos sin cambios solo aparecen en nivel `DEBUG` (con los mismos datos de la lectura) y
   cada minuto como un latido.

### Envío en ventana: varios cambios sin esperar cada confirmación

Hasta el 2026-12-13 el SDK enviaba un cambio, **esperaba su confirmación** (`Ack`) y recién entonces enviaba el siguiente. Con una
matrícula son cientos de cambios por ciclo y cada ida y vuelta (~1,5 a 2,5 ms) se suma: era entre el 58 y el 73 % del retraso que
quedaba con el intervalo ya bajo (ver [bench/results/dia-de-matricula.md](../bench/results/dia-de-matricula.md)).

Ahora el SDK mantiene una **ventana** de hasta `SDK_ENVIOS_EN_VUELO` cambios (32 por defecto) enviados y aún sin confirmar, por el **mismo
stream**, y con los `seq` en el mismo orden de siempre. Lo que se conserva y por qué:

| Regla | Cómo se cumple |
|---|---|
| Orden | Los eventos se escriben en orden de `seq` por un solo stream; el motor responde **una vez por evento y en el mismo orden**, así que la primera respuesta que llega es siempre la del evento más antiguo sin confirmar |
| El último `seq` guardado solo avanza sobre lo confirmado | `anterior` y el estado en disco se actualizan con cada `Ack`, en orden; lo que sigue en vuelo no cuenta. Un `Ack` que no corresponde al más antiguo se trata como stream roto |
| Si se cae el stream | Se reconecta con la espera creciente de siempre y se **reenvía todo lo que quedó sin confirmar, en el mismo orden y con los mismos `seq`**. La ingesta es **idempotente por `seq`** (un `seq` ya aplicado se confirma sin efecto; uno mayor al esperado pide resincronizar), así que lo que el motor ya había aplicado y cuyo `Ack` se perdió no se aplica dos veces |
| `resync_required` o `rejected` | Como antes: carga completa. Antes, se leen y descartan las respuestas de lo que aún iba en vuelo (el motor responde todas: tras un hueco, cada evento pide resincronizar) para dejar el stream limpio; el resto de los cambios del ciclo se descarta porque la carga lee la base de nuevo |
| Apagar | No se escribe nada nuevo, pero se espera (con `SDK_TIMEOUT_RESPUESTA_MS`) la confirmación de lo que ya iba en vuelo; si el stream falla mientras se apaga, no se reconecta |

**Medido** (día de matrícula, 8.000 estudiantes, una corrida por valor; [detalle](../bench/results/dia-de-matricula.md#qué-ventana-por-defecto-1-8-32-y-64)): el envío tarda 1,62 ms por cambio de uno en uno y ~0,85 ms con 8, 32 o 64 en vuelo; el retraso del SDK p50 baja de 0,46 a ~0,28 s y la CPU del SDK de 27 a 15 %. La ganancia está en pasar de 1 a 8; de 8 a 64 no se distingue del ruido (por eso 32). Ojo: el trabajo por confirmación del lado del SDK (copiar la foto, escribir el estado) pesaba más que la ida y vuelta, así que con ventana se hace por lotes: `anterior` y el archivo de estado se actualizan cada `SDK_ENVIOS_EN_VUELO` confirmaciones, al vaciarse la ventana, al caer el stream y al terminar el ciclo.

`SDK_ENVIOS_EN_VUELO=1` desactiva la ventana y deja el envío de uno en uno exacto de antes. La ventana solo la usa un canal que sepa
escribir sin esperar (el de gRPC); cualquier otro sigue de uno en uno. La métrica `sdk_envio_duracion_seconds` mide cuánto tarda el envío de
cada ciclo.

**Reinicios.** Si el SDK se reinicia con cambios en vuelo no importa lo que el motor alcanzó a aplicar: el arranque siempre hace una **carga
completa** (`seq = último guardado + 1`) que reemplaza todo el catálogo del motor. Dentro de un mismo proceso, el reenvío tras una caída usa el
mismo cambio con el mismo `seq`. Por eso el archivo de estado se escribe por lotes (cada `SDK_ENVIOS_EN_VUELO` confirmaciones y al terminar
cada ciclo): solo sirve para que la numeración siga creciendo entre reinicios.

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

### Intervalo de lectura adaptable

Antes el SDK leía la base cada intervalo **fijo** (2 s): lo bastante barato en reposo, pero lento durante una matrícula, cuando los
cupos cambian cada segundo y las sugerencias que el motor da a los estudiantes quedan viejas. Leer cada 500 ms todo el tiempo lo arregla,
pero cuesta cuatro veces más lecturas también cuando nadie matricula. El intervalo adaptable pide a la base **lo que hace falta en cada
momento**:

| Situación | Qué hace el SDK |
|---|---|
| Un ciclo trae algún cambio (envía cupos, un grupo nuevo, una carga completa...) | El intervalo baja **de golpe** al mínimo (`SDK_INTERVALO_MIN_MS`, 200 ms) |
| `SDK_INTERVALO_CICLOS_VACIOS` ciclos seguidos sin cambios (3) | El intervalo se multiplica por `SDK_INTERVALO_FACTOR_SUBIDA` (1,5), sin pasar de `SDK_INTERVALO_MAX_MS` (2 s) |
| La lectura de la base tardó mucho | El intervalo no baja de `SDK_INTERVALO_FACTOR_LECTURA` (5) veces esa duración ([protección](#si-la-base-está-lenta-la-protección)) |

Con los valores por defecto, tras el último cambio el intervalo recorre 0,2 s, 0,3 s, 0,45 s, 0,68 s, 1,01 s, 1,52 s y 2 s: tarda unos 12 s de
silencio en volver al máximo (en reposo sigue siendo 2 s: no cuesta más lecturas). Por eso una ráfaga con pausas cortas (una matrícula) se mantiene en 0,2 s y un catálogo quieto
se lee cada 2 s.

**Por qué esta política.** Bajar de golpe y subir despacio es asimétrico a propósito: los cambios llegan en ráfagas, así que cuando
acaba de haber uno es probable que llegue otro, y esperar poco es lo que evita las sugerencias viejas; en cambio, un solo ciclo vacío
no dice que la ráfaga terminó, y subir de a poco evita que una pausa de un segundo nos deje otra vez leyendo cada 2 s en pleno día de
matrícula. El único costo de la política es que el **primer** cambio después de un rato en silencio espera hasta el máximo (2 s, como
antes); los siguientes de la ráfaga ya se ven en 0,2 s. Los números que justifican los valores por defecto están en
[`bench/results/sdk-intervalo-adaptable.md`](../bench/results/sdk-intervalo-adaptable.md). En resumen (1 871 grupos, una sola máquina):

| | Fijo 2 s | Fijo 500 ms | Adaptable (0,5 a 2 s) |
|---|---:|---:|---:|
| Reposo: consultas a la base por minuto | 91 | 356 | 147 (con 14 cambios en 5 min; ~91 si no hay ninguno) |
| Con 5 matrículas/s: consultas por minuto / ms de base por minuto | 90 / 87 | 350 / 173 | 342 / 170 |
| Con 5 matrículas/s: retraso mediano / p99 de un cambio de cupo | 1,15 s / 2,15 s | 0,31 s / 0,62 s | 0,31 s / 0,62 s |
| Día de matrícula, 2 500 estudiantes: sugerencias viejas | 43 % | 16 % | 17 % |
| Día de matrícula, 2 500 estudiantes: retraso mediano del SDK | 1,50 s | 0,53 s | 0,53 s |

Es decir: durante una matrícula se comporta como el fijo de 500 ms, y en reposo cuesta casi lo mismo que el fijo de 2 s.

**Con las cinco bases soportadas.** Toda la lógica está en la capa de aplicación (`IntervaloAdaptable` y `Sincronizador`): solo necesita saber si
el ciclo trajo cambios y cuánto tardó la lectura; no usa nada de PostgreSQL (ni `LISTEN/NOTIFY` ni otra cosa propia de un motor).

**Intervalo fijo.** `SDK_INTERVALO_MS=2000` (la configuración de siempre) o `SDK_INTERVALO_MIN_MS=SDK_INTERVALO_MAX_MS` dejan el intervalo
fijo. Una configuración anterior que solo definía `SDK_INTERVALO_MS` sigue funcionando igual; si **no** define ninguna de las variables
de intervalo, desde 2026-12-10 el intervalo es adaptable (antes era fijo de 2 s).

#### Si la base está lenta: la protección

El intervalo se cuenta **entre** ciclos (el SDK lee, espera y vuelve a leer), así que una lectura lenta ya alarga el ciclo, pero no
lo bastante. Si una lectura tarda 400 ms y el intervalo es 500 ms, la base pasaría casi la mitad del tiempo atendiendo al SDK. Para
evitarlo, tras cada ciclo el SDK mide cuánto tardó la lectura y no deja que el intervalo baje de `SDK_INTERVALO_FACTOR_LECTURA`
(5) veces esa duración: el SDK ocupa a la base como máximo 1/6 del tiempo. En ese caso el intervalo puede pasar del máximo
(por ejemplo, 400 ms de lectura dan 2 s; 1 s de lectura da 5 s). Se ve en `sdk_intervalo_protegido_total` (cuántos ciclos
pasaron por esta protección). Se aplica también con intervalo fijo, pero solo si la lectura es muy lenta (más de 1/5 del intervalo).
Una lectura que falla (la base no responde) cuenta con lo que tardó en fallar y como un ciclo sin cambios.

### Retraso de lo que solo ve la huella

La huella es lo más caro de un ciclo incremental (recorre las tablas de grupos, horarios y asignaturas), así que solo se calcula si pasaron
al menos `SDK_HUELLA_CADA_MS` (10 s por defecto) desde la última vez; los otros ciclos hacen una consulta trivial (la hora del servidor, p. ej. `SELECT now()`) para tener la
marca y leen los grupos modificados, igual que siempre. Qué cambia y qué no:

**Por qué por tiempo y no "cada N ciclos".** Con el intervalo adaptable los ciclos duran entre 0,5 y 2 s. Contar ciclos habría hecho que el
costo de la huella y, sobre todo, el retraso de un borrado dependieran de lo ocupado que esté el catálogo: "cada 5 ciclos" son 2,5 s en plena
matrícula (cuatro veces más huellas justo cuando la base está más cargada) y 10 s en reposo. Por tiempo, el costo es **constante** (unas 6
huellas por minuto) y el retraso es predecible. `SDK_HUELLA_CADA` (en ciclos) se sigue aceptando por compatibilidad y se convierte a tiempo
(`N` ciclos del intervalo más largo; con intervalo fijo es exactamente lo de antes).

| Qué ocurre en la base | Quién lo ve | Retraso máximo hasta que el motor lo sabe |
|---|---|---|
| Cambio de **cupo**, horario, sede... de un grupo (la aplicación actualiza `updated_at`) | la lectura de cambios, en **cada** ciclo | un intervalo (0,5 a 2 s según haya actividad) más lo que tarda el motor; **no depende de la huella** |
| Un grupo **nuevo** (alta) | la lectura de cambios, en cada ciclo (tiene marca) | igual que el cupo; la huella lo "confirma" después con una lectura completa redundante que no envía nada |
| Un grupo **borrado** o que deja de tener horario | solo la huella (no deja fila que leer) | `SDK_HUELLA_CADA_MS` más un intervalo más lo que tarda la lectura: **~12 s** en reposo (10 s + 2 s) y ~10,2 s en plena actividad (piso del intervalo de 200 ms) |
| Cambio de **créditos** de una asignatura o del tope de créditos | solo la huella (no tienen marca) | igual |
| Cualquier cambio sin tocar `updated_at` | la lectura completa de respaldo | hasta `SDK_LECTURA_COMPLETA_CADA_MS` (60 s), no cambia |

Como la lectura completa de respaldo también compara todo (y sigue siendo **por tiempo**, así que no le afecta el intervalo variable),
**el retraso de un borrado o de un cambio de créditos nunca pasa de lo que valga `SDK_LECTURA_COMPLETA_CADA_MS`** (60 s por defecto),
aunque `SDK_HUELLA_CADA_MS` sea enorme. El peor caso con el valor por defecto se da cuando el borrado ocurre justo después de calcular una
huella: el primer ciclo que ya pasó de los 10 s la calcula y la ve; si el ciclo anterior empezó un instante antes de cumplirse los 10 s,
hay que esperar además un intervalo completo (2 s en reposo). En promedio, la mitad. Antes (5 ciclos de 2 s) el peor caso era ~10 s: el
cambio es de ~2 s más en reposo y ninguno bajo actividad. Para verlo en el siguiente ciclo basta `SDK_HUELLA_CADA_MS=0`. Las métricas
`sdk_huellas_total{estado="calculada"|"omitida"}` (ver [Métricas](#métricas-para-prometheus)) dicen cuántas se calcularon y cuántas se
omitieron.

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
`SDK_HUELLA_CADA_MS` (10 s por defecto; el 2026-12-09 era "cada 5 ciclos", ver [Retraso de lo que solo ve la huella](#retraso-de-lo-que-solo-ve-la-huella)): en una corrida del 2026-12-09 (1 871 grupos, en reposo) el tiempo de consultas del SDK bajó de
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
| `sdk_huellas_total{estado}` | contador | Huellas del catálogo, `calculada` u `omitida` (ver `SDK_HUELLA_CADA_MS`). Cuentan las de las lecturas completas y las de los ciclos incrementales: con un catálogo quieto (ciclos de 2 s, huella cada 10 s), `omitida` crece cuatro veces más rápido que `calculada` |
| `sdk_intervalo_actual_seconds` | gauge | Cuánto espera el SDK hasta la próxima lectura (el intervalo vigente; plano si el intervalo es fijo) |
| `sdk_intervalo_cambios_total{sentido}` | contador | Veces que cambió el intervalo: `baja` (llegaron cambios) o `sube` (ciclos sin cambios) |
| `sdk_intervalo_protegido_total` | contador | Ciclos en que la lectura de la base tardó tanto que el intervalo no pudo bajar a lo que pedía la política (base lenta o cargada) |
| `sdk_cargas_completas_total` | contador | Cargas completas del catálogo al motor (arranque, resincronización, créditos...) |
| `sdk_envio_duracion_seconds` | histograma | **Cuánto tarda el envío de los cambios de un ciclo**: desde que se escribe el primero hasta que el motor confirma el último (incluye reconexiones y reenvíos). Solo ciclos que confirmaron cambios. Es la parte del retraso que antes había que deducir restando (el envío en serie) |
| `sdk_envio_cambios_por_ciclo` | histograma | Cuántos cambios confirmó cada ciclo con cambios (para leer la duración anterior por cambio) |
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

- **Retraso por consulta periódica:** un cambio en la base llega al motor en hasta **~2 s** (el intervalo máximo; 0,2 s si ya hay actividad) más el tiempo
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
- Bases soportadas: PostgreSQL, MySQL/MariaDB, SQL Server y Oracle ([Usar otra base de datos](#usar-otra-base-de-datos)). No se ha probado contra la base de una universidad real,
  ni con versiones muy antiguas (probadas: PostgreSQL 17, MySQL 8.4, MariaDB 11.4, SQL Server 2022, Oracle 23ai); otra base con JDBC necesita un dialecto nuevo (una clase corta).

## Cómo está hecho

Arquitectura hexagonal propia (un solo módulo Maven, `sched-sdk`):

```
sdk/src/main/java/sched/sdk/
  dominio/       lógica pura: Grupo, Franja, FotoCatalogo, Cambio, Diferencias (de dos fotos a eventos), ConstructorDeFoto
  aplicacion/    el ciclo (Sincronizador), GestorDeCanal (abre, reabre y descarta el único stream de cambios, con espera creciente), Retroceso (esa espera),
                 LectorIncremental (la lectura de solo lo que cambió) y sus puertos:
                 FuenteAcademica, OrigenIncremental, Motor, CanalDeCambios, EstadoLocal, Reloj, Metricas
  adaptadores/
    metricas/    MetricasPrometheus (los medidores) y ServidorMetricas (GET /metrics con el servidor HTTP del JDK)
    jdbc/        FuenteJdbc: JDBC con consultas configurables, una conexión reutilizada, lectura completa e incremental (igual para todas las bases);
                 Dialecto: lo que cambia por base (hora del servidor, fechas, aislamiento, errores de conexión); Huella: la huella calculada en Java
    grpc/        MotorGrpc: LoadCatalog en bloques y un SyncChanges persistente (mTLS o sin TLS)
    archivo/     EstadoArchivo: el último seq en un JSON, escrito de forma atómica (archivo temporal + renombrar)
  Configuracion  variables de entorno      Main  composición y apagado ordenado
```

Pruebas (`./mvnw -pl sdk test`): las métricas (qué se mide en cada situación del ciclo, el formato de `/metrics`, que medir no
asigna por fila), `Diferencias` y la agrupación de filas (puras), el ciclo con puertos falsos
(arranque, secuencia, resincronización, rechazo, reconexión, ciclo interrumpido), el `LectorIncremental` con una base falsa
(fundir cambios, solape sin eventos repetidos, huellas, créditos, lectura completa periódica), el adaptador gRPC contra un
servidor falso en el mismo proceso (bloques, un solo stream) y el adaptador JDBC contra una base real en un
contenedor (Testcontainers; se salta sin Docker): consulta de cambios, huellas, permisos del rol de solo lectura,
conexión reutilizada y reabierta tras matar la conexión. PostgreSQL corre siempre (crea las vistas con los SQL de `university/db/`); MySQL, MariaDB, SQL Server y
Oracle con `-Psdk-multibase` (con los SQL de `sdk/esquemas/`; ver [Probar cada base](#probar-cada-base)).
