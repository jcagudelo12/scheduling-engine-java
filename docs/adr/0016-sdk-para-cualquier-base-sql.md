# 0016. Hacer que el SDK lea cualquier base SQL (PostgreSQL, MySQL/MariaDB, SQL Server y Oracle)

- **Estado:** Aceptado
- **Fecha:** 2026-12-10
- **Relacionado con:** [0007](0007-sdk-de-integracion-propio.md) (el SDK), [0010](0010-deteccion-de-cambios-en-el-sdk.md) (lectura incremental y huellas),
  [0014](0014-universidad-simulada-y-sdk.md) (la universidad simulada, en PostgreSQL)

## Contexto

- No sabemos qué base usa la universidad real (el ITM): puede ser PostgreSQL, Oracle, SQL Server o MySQL/MariaDB. Hasta ahora el SDK solo tenía el adaptador
  `FuentePostgres`, y la lectura incremental dependía de dos cosas propias de PostgreSQL: la vista `sdk_huellas` (que usa `bit_xor(hashtextextended(...))`) y la
  hora del servidor con `now()` (un `timestamptz`).
- El contrato con la universidad ya era portable en lo importante: **vistas** de solo lectura con nombres y columnas fijos (`sdk_grupos`, `sdk_asignaturas`,
  `sdk_reglas`, `sdk_grupos_cambios`) y un usuario que solo puede hacer `SELECT` sobre ellas. La capa `aplicacion` del SDK (el ciclo, el lector incremental,
  el intervalo adaptable) ya no sabe nada de la base.
- Lo que sí cambia entre bases es poco: la consulta de la hora del servidor, los tipos de fecha y su zona horaria, cómo se limita el tiempo de una consulta,
  el aislamiento de las transacciones, cómo se detecta que la conexión se cayó, y la huella.

## Decisión

Un **único adaptador JDBC genérico** y un **dialecto** por base que encapsula solo lo que cambia.

- **`FuenteJdbc`** (`adaptadores/jdbc/`, antes `FuentePostgres`) hace todo lo genérico: una conexión reutilizada, transacciones cortas de solo lectura, lectura completa e
  incremental, validación de datos y reconexión. Las consultas de grupos, asignaturas, reglas y cambios son SQL estándar, iguales en las cuatro bases, y siguen siendo
  configurables con las mismas variables (`SDK_SQL_*`): **la configuración de PostgreSQL no cambia**.
- **`Dialecto`** (PostgreSQL, MySQL —que cubre MariaDB—, SQL Server, Oracle) sabe: la consulta de la hora del servidor (`now()`, `UTC_TIMESTAMP(6)`, `SYSUTCDATETIME()`,
  `SYS_EXTRACT_UTC(SYSTIMESTAMP) ... FROM dual`); cómo enviar y leer una marca de tiempo; las propiedades de conexión (tiempos de conexión, nombre `sched-sdk`); los ajustes de
  la sesión (zona UTC en MySQL y Oracle, `LOCK_TIMEOUT` en SQL Server); el aislamiento (`REPEATABLE READ`, `SNAPSHOT` si SQL Server lo permite, transacción de solo lectura en
  Oracle); el tiempo máximo por consulta (en PostgreSQL lo aplica el servidor con `statement_timeout`; en las demás, `setQueryTimeout` de JDBC) y qué errores significan "la conexión se cayó".
- **Selección:** `SDK_DB_DIALECTO` (`postgresql`, `mysql`, `mariadb`, `sqlserver`, `oracle`) o, si falta, el prefijo de la URL JDBC. Si no se reconoce, el SDK no arranca y lo dice.
- **Reconexión portable:** además de los códigos de cada dialecto, un fallo cuenta como "de conexión" si `Connection.isValid` (estándar JDBC) dice que la conexión ya no responde.
  Así una base con códigos de error que no conocemos igual reconecta.
- **Huella calculada por el SDK en Java** para MySQL/MariaDB, SQL Server y Oracle (y opcionalmente PostgreSQL con `SDK_HUELLA_MODO=java`). Ninguna de las cuatro tiene la misma función de
  hash, y `string_agg`/`LISTAGG`/`STRING_AGG`/`GROUP_CONCAT` tienen límites de longitud distintos (`LISTAGG` falla a 4 000 bytes, `group_concat_max_len` de MySQL corta en 1 MB) y ordenan y
  arman una cadena enorme. En cambio todas saben dar una lista de identificadores. El SDK pide `SELECT DISTINCT section_id FROM (sdk_grupos)` y `SELECT course_id, credits FROM sdk_asignaturas`, y suma un hash de 64 bits
  de cada fila (FNV-1a más el mezclador de SplitMix64): la suma no depende del orden, no asigna objetos por fila y agregar o quitar una fila siempre la cambia. Detecta lo mismo que la
  vista de PostgreSQL: borrados (cambia el conteo y la suma de ids), créditos y tope. **PostgreSQL conserva su vista `sdk_huellas`** por defecto (ya está desplegada y medida; no hay motivo para
  cambiarla) y sus valores no cambian; con `SDK_SQL_HUELLAS` cualquier base puede usar una consulta propia.
- **Fechas:** PostgreSQL sigue con `timestamptz` (un instante exacto). MySQL, SQL Server y Oracle suelen guardar fechas "sin zona": el contrato dice que `updated_at` está **en UTC**, la hora del servidor se
  pregunta en UTC, y `SDK_DB_ZONA` (UTC por defecto) permite a quien guarda hora local decir en qué zona está. La precisión de `updated_at` puede ser menor (segundos en `DATETIME`/`DATE`):
  el solape de 10 s cubre el redondeo (ver abajo).
- **Esquemas de referencia** en `sdk/esquemas/<base>/` (MySQL/MariaDB, SQL Server, Oracle) como guía para el área de TI: tablas mínimas, las vistas `sdk_*` y el usuario de solo lectura.
  El esquema real de la universidad no tiene que parecerse: solo importan las vistas.
- **Los controladores JDBC van dentro del jar sombreado** (el usuario elige la base solo con la URL): el jar pasa de 22 MB a 35 MB. Ver Alternativas.
  > **Nota 2026-12-12:** por licencias, solo PostgreSQL y SQL Server siguen dentro del jar; MySQL, MariaDB y Oracle se distribuyen aparte (carpeta `drivers/`). Ver [ADR 0018](0018-controladores-jdbc-aparte.md). El resto de este ADR no cambia.
- **Pruebas con bases reales (Testcontainers):** las mismas pruebas de contrato (`FuenteJdbcContratoTest`) corren contra las cinco (PostgreSQL, MySQL 8.4, MariaDB 11.4, SQL Server 2022, Oracle 23ai Free). Por
  defecto solo corre PostgreSQL (la base de la demo, ~15 s); las otras cuatro (imágenes de 0,5 a 2,9 GB, 10 a 40 s cada una) con `-Psdk-multibase`, y en CI en un job aparte.

## Consecuencias

- Una universidad con cualquiera de las cuatro bases puede instalar el SDK sin cambiar código: crea las vistas (hay guía por base), un usuario de solo lectura, y apunta `SDK_DB_URL`.
- Se midió con ~2 000 grupos en las cinco bases ([`bench/results/sdk-multibase.md`](../../bench/results/sdk-multibase.md)): un ciclo incremental sin cambios cuesta ~1 ms y la huella entre 6 y 22 ms cada 10 s,
  y el catálogo leído es **idéntico** (mismo resumen SHA-256) en las cinco.
- **Se vuelve más difícil:** cuatro bases que mantener y probar (con Docker y ~7 GB de imágenes en disco); SQL Server y Oracle solo se prueban si alguien corre `-Psdk-multibase` (o el job de CI).
- **Matices por base** que la universidad debe saber (documentados en [`sdk/README.md`](../../sdk/README.md#usar-otra-base-de-datos)): la columna `updated_at` debe actualizarse en cada cambio y estar en UTC; en SQL Server conviene
  `ALLOW_SNAPSHOT_ISOLATION` (si no, lee con `READ COMMITTED` y puede esperar a una escritura en curso hasta `SDK_DB_TIMEOUT_CONSULTA_MS`); una consulta de grupos propia no debe llevar `ORDER BY` ni `;` (la huella en Java la envuelve en un `SELECT DISTINCT`).
- **Pendiente:** no se probó contra Oracle/SQL Server/MySQL de una universidad real (versiones antiguas, intercalaciones, otros tipos de fecha), ni con una base con `updated_at` en hora local; el SDK solo conoce
  las cuatro bases y no se probó con DB2, Informix u otras (otro dialecto es una clase corta).

## Alternativas consideradas

- **Calcular la huella en SQL con una función por base** (`MD5(STRING_AGG(...))` en SQL Server y MySQL, `STANDARD_HASH(LISTAGG(...))` en Oracle). Exige una vista `sdk_huellas` distinta por base y por universidad (más trabajo
  para TI), con límites de longitud de cadena y orden obligatorio; el cálculo en Java usa solo las vistas que ya existen y mide parecido (6 a 22 ms).
- **Calcular la huella también en PostgreSQL con Java.** Más simple (un solo camino), pero cambiaría lo que ya está desplegado y medido sin necesidad. Queda disponible con `SDK_HUELLA_MODO=java` y una prueba comprueba
  que cuenta lo mismo.
- **Un adaptador por base** (copiar `FuentePostgres` cuatro veces): 90 % del código es idéntico (reconexión, validación, transacciones); un error corregido en uno quedaría sin corregir en los otros.
- **Hibernate, jOOQ o Spring JDBC para abstraer la base.** Sobran para siete consultas fijas y el SDK es un agente pequeño sin Spring; el dialecto propio son ~250 líneas.
- **Controladores aparte, por classpath** (jar liviano más una carpeta `lib/`). Ahorra ~13 MB de 35, pero obliga al usuario a bajar un controlador, ponerlo en el classpath (cambia `java -jar` por `java -cp ... Main`) y la imagen Docker del SDK
  necesitaría un volumen o una variante por base. El tamaño (35 MB) es irrelevante frente a la comodidad; Oracle es la mitad del aumento (7,8 MB).
- **Cargar solo el controlador que se usa** (jar con los cuatro, pero un cargador de clases por dialecto): complejidad sin beneficio, el jar ya está en disco.

## Nota (2026-12-27): alcance de "cualquier base SQL"

El título se refiere a las **cinco bases con dialecto**: PostgreSQL, MySQL, MariaDB, SQL Server y Oracle. No es cualquier base
SQL: para otra (por ejemplo DB2 o Informix) hay que escribir un dialecto nuevo y probarlo. Lo demás que no se soporta está en las
[limitaciones conocidas para otras universidades](../contrato-institucion.md#limitaciones-conocidas-para-otras-universidades).
