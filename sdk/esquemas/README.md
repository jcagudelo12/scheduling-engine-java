# Esquemas de referencia por base de datos

Guía para el **área de TI de una universidad**: cómo crear, en cada base, lo que el SDK necesita leer. No son migraciones para instalar tal cual:
la universidad real ya tiene sus tablas. Lo único que importa son las **vistas** `sdk_grupos`, `sdk_asignaturas`, `sdk_reglas` y `sdk_grupos_cambios`
(mismos nombres de vista y de columna en todas las bases; contrato en [`sdk/README.md`](../README.md#qué-lee)) y el usuario de **solo lectura**.
Las tablas mínimas (`periodos`, `asignaturas`, `grupos`, `horarios`) existen para poder probar las vistas; use sus propias tablas en las vistas.

## Grupos sin horario (virtuales)

`sdk_grupos` y `sdk_grupos_cambios` tienen una columna **opcional**, `no_schedule` (entero 0 o 1,
[ADR 0022](../../docs/adr/0022-grupos-sin-horario.md)). En estos ejemplos sale de la columna `grupos.sin_horario`, y las
vistas usan `LEFT JOIN` con `horarios`: un grupo aparece si tiene franjas **o** si está marcado. El marcado llega en una sola
fila con `day`, `start_minute` y `end_minute` nulos. Un grupo sin franjas y sin marcar no aparece, como siempre.

Si ya creó las vistas sin esa columna, **siguen funcionando sin cambiar nada**. Para enviar grupos virtuales, agregue en sus
tablas la forma de marcarlos, vuelva a crear las dos vistas como en `002` y `003`, y vuelva a dar los permisos si su base los
pierde al recrear una vista. Primero actualice el SDK y después las vistas: un SDK anterior descarta las filas sin franja.

## Grupos que duran solo parte del periodo

`sdk_grupos` y `sdk_grupos_cambios` tienen además dos columnas **opcionales** de tipo `DATE`, `start_date` y `end_date`
([ADR 0025](../../docs/adr/0025-grupos-con-fechas.md)): primer y último día de clases, ambos incluidos. En estos ejemplos
salen de `grupos.fecha_inicio` y `grupos.fecha_fin`, con un `CHECK` que exige las dos o ninguna y en orden. Las dos `NULL`
significan todo el periodo.

Si ya creó las vistas sin esas columnas, **siguen funcionando sin cambiar nada**. Para usarlas, agregue las columnas a su tabla,
vuelva a crear las dos vistas como en `002` y `003`, y vuelva a dar los permisos si su base los pierde al recrear una vista.
Actualice primero el motor, después el SDK y por último las vistas.

| Base | Carpeta | Probado con |
|---|---|---|
| PostgreSQL | [`university/db/`](../../university/db) (la universidad simulada) | PostgreSQL 17 |
| MySQL y MariaDB | [`mysql/`](mysql) | MySQL 8.4 y MariaDB 11.4 |
| SQL Server | [`sqlserver/`](sqlserver) | SQL Server 2022 |
| Oracle | [`oracle/`](oracle) | Oracle 23ai Free |

Cada carpeta tiene cuatro archivos, que se ejecutan **en este orden** (una sentencia tras otra, terminadas en `;`; sin `GO` ni PL/SQL):

1. `001_esquema.sql`: las tablas mínimas de ejemplo.
2. `002_vistas_sdk.sql`: las tres vistas del contrato (`sdk_grupos`, `sdk_asignaturas`, `sdk_reglas`).
3. `003_lectura_incremental.sql`: `sdk_grupos_cambios` (lo mismo que `sdk_grupos` más `updated_at`, en **UTC**) y el índice sobre esa columna.
4. `004_permisos.sql`: el usuario `sdk_lector` de solo lectura (cambie `CAMBIAR_CLAVE`). En Oracle lo ejecuta un DBA (crea también sinónimos).

No hace falta la vista `sdk_huellas` de PostgreSQL: en estas bases el SDK calcula la huella él mismo.

Las pruebas del SDK (`FuenteJdbcMysqlTest`, `FuenteJdbcSqlServerTest`, `FuenteJdbcOracleTest`...) ejecutan **estos mismos archivos** en una base real, así que se mantienen al día
(correr con `./mvnw -pl sdk test -Psdk-multibase`).
