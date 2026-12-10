-- Usuario de SOLO LECTURA del SDK: lee las vistas y nada más (ninguna tabla). Cambie la clave (CAMBIAR_CLAVE) antes de usarlo.
-- Las vistas se ejecutan con los permisos de quien las creó (SQL SECURITY DEFINER, el valor por defecto), así que el
-- usuario no necesita ningún permiso sobre las tablas.
CREATE USER 'sdk_lector'@'%' IDENTIFIED BY 'CAMBIAR_CLAVE';
GRANT SELECT ON universidad.sdk_grupos TO 'sdk_lector'@'%';
GRANT SELECT ON universidad.sdk_asignaturas TO 'sdk_lector'@'%';
GRANT SELECT ON universidad.sdk_reglas TO 'sdk_lector'@'%';
GRANT SELECT ON universidad.sdk_grupos_cambios TO 'sdk_lector'@'%';
