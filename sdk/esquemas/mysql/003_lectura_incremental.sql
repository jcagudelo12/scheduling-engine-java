-- Lectura incremental para el SDK (equivale a university/db/004_lectura_incremental.sql). Solo agrega UNA VISTA y UN ÍNDICE.
-- A diferencia de PostgreSQL NO hace falta la vista sdk_huellas: en MySQL/MariaDB el SDK calcula la huella él mismo
-- con sdk_grupos, sdk_asignaturas y sdk_reglas (ver docs/adr/0016-sdk-para-cualquier-base-sql.md).

-- Los mismos grupos y columnas que sdk_grupos, más la marca de la última modificación (updated_at), en UTC.
-- Precisión: con TIMESTAMP(6) son microsegundos; con TIMESTAMP o DATETIME a secas son segundos (el solape de lectura del SDK, 10 s
-- por defecto, lo cubre: ver sdk/README.md).
CREATE VIEW sdk_grupos_cambios AS
SELECT g.codigo     AS section_id,
       g.asignatura AS course_id,
       g.cupo_total AS capacity,
       g.cupo_libre AS available_seats,
       g.jornada    AS shift,
       g.sede       AS campus,
       h.dia        AS day,
       CAST(HOUR(h.hora_inicio) * 60 + MINUTE(h.hora_inicio) AS SIGNED) AS start_minute,
       CAST(HOUR(h.hora_fin) * 60 + MINUTE(h.hora_fin) AS SIGNED)       AS end_minute,
       g.actualizado_en AS updated_at,
       CAST(g.sin_horario AS SIGNED) AS no_schedule,
       g.fecha_inicio AS start_date,
       g.fecha_fin    AS end_date
FROM grupos g
JOIN periodos p ON p.codigo = g.periodo AND p.activo = 1
LEFT JOIN horarios h ON h.grupo = g.codigo
WHERE h.grupo IS NOT NULL OR g.sin_horario = 1;

-- Con este índice, "los grupos modificados después de X" lee solo esos grupos y no la tabla entera.
CREATE INDEX grupos_actualizado_en ON grupos (actualizado_en);
