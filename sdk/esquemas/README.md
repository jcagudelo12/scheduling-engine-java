# Esquemas de referencia por base de datos

Guía para el **área de TI de una universidad**: cómo crear, en cada base, lo que el SDK necesita leer. No son migraciones para instalar tal cual:
la universidad real ya tiene sus tablas. Lo único que importa son las **vistas** `sdk_grupos`, `sdk_asignaturas`, `sdk_reglas` y `sdk_grupos_cambios`
(mismos nombres de vista y de columna en todas las bases; contrato en [`sdk/README.md`](../README.md#qué-lee)) y el usuario de **solo lectura**.
Las tablas mínimas (`periodos`, `asignaturas`, `grupos`, `horarios`) existen para poder probar las vistas; use sus propias tablas en las vistas.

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
