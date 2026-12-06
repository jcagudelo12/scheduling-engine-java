-- El rol de solo lectura `sdk_lector` lo crea app/migrar.py (necesita su contraseña, que viene del .env).
-- Solo puede leer las vistas del SDK: ninguna tabla, ni siquiera estudiantes ni claves.
REVOKE ALL ON ALL TABLES IN SCHEMA public FROM PUBLIC;
REVOKE ALL ON ALL TABLES IN SCHEMA public FROM sdk_lector;
GRANT USAGE ON SCHEMA public TO sdk_lector;
GRANT SELECT ON sdk_grupos, sdk_asignaturas, sdk_reglas TO sdk_lector;
