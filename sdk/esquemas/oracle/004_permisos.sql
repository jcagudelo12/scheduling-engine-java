-- Usuario de SOLO LECTURA del SDK: lee las vistas y nada más (ninguna tabla). Lo ejecuta un DBA (SYSTEM) DESPUÉS de 002 y 003
-- (los GRANT necesitan que las vistas existan). Cambie la clave (CAMBIAR_CLAVE) antes de usarlo.
-- Los sinónimos permiten que el SDK escriba "FROM sdk_grupos" sin el nombre del esquema (UNIVERSIDAD).
CREATE USER sdk_lector IDENTIFIED BY "CAMBIAR_CLAVE";
GRANT CREATE SESSION TO sdk_lector;
GRANT SELECT ON universidad.sdk_grupos TO sdk_lector;
GRANT SELECT ON universidad.sdk_asignaturas TO sdk_lector;
GRANT SELECT ON universidad.sdk_reglas TO sdk_lector;
GRANT SELECT ON universidad.sdk_grupos_cambios TO sdk_lector;
CREATE SYNONYM sdk_lector.sdk_grupos FOR universidad.sdk_grupos;
CREATE SYNONYM sdk_lector.sdk_asignaturas FOR universidad.sdk_asignaturas;
CREATE SYNONYM sdk_lector.sdk_reglas FOR universidad.sdk_reglas;
CREATE SYNONYM sdk_lector.sdk_grupos_cambios FOR universidad.sdk_grupos_cambios;
