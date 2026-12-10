-- Usuario de SOLO LECTURA del SDK: lee las vistas y nada más (ninguna tabla). Cambie la clave (CAMBIAR_CLAVE) antes de usarlo;
-- SQL Server exige una clave compleja (mayúsculas, minúsculas, dígitos y símbolos).
-- Las vistas y las tablas son del mismo dueño (dbo), así que SQL Server no exige permisos sobre las tablas.
CREATE LOGIN sdk_lector WITH PASSWORD = 'CAMBIAR_CLAVE', CHECK_POLICY = OFF;
CREATE USER sdk_lector FOR LOGIN sdk_lector;
GRANT SELECT ON dbo.sdk_grupos TO sdk_lector;
GRANT SELECT ON dbo.sdk_asignaturas TO sdk_lector;
GRANT SELECT ON dbo.sdk_reglas TO sdk_lector;
GRANT SELECT ON dbo.sdk_grupos_cambios TO sdk_lector;
-- Lecturas coherentes sin bloquear a quien escribe: el SDK usa aislamiento SNAPSHOT si la base lo permite (si no, READ COMMITTED,
-- y una lectura puede esperar a una escritura en curso hasta SDK_DB_TIMEOUT_CONSULTA_MS).
ALTER DATABASE CURRENT SET ALLOW_SNAPSHOT_ISOLATION ON;
