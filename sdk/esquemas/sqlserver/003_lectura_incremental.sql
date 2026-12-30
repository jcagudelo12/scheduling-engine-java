-- Lectura incremental para el SDK (equivale a university/db/004_lectura_incremental.sql). Solo agrega UNA VISTA y UN ÍNDICE.
-- NO hace falta la vista sdk_huellas: en SQL Server el SDK calcula la huella él mismo con sdk_grupos, sdk_asignaturas y
-- sdk_reglas (ver docs/adr/0016-sdk-para-cualquier-base-sql.md).

-- Los mismos grupos y columnas que sdk_grupos, más la marca de la última modificación (updated_at), en UTC.
-- Precisión: DATETIME2(6) son microsegundos; con DATETIME serían ~3 ms y con SMALLDATETIME, minutos (no recomendado: el solape de
-- lectura del SDK, 10 s por defecto, no cubriría un redondeo de 30 s).
CREATE VIEW dbo.sdk_grupos_cambios AS
SELECT g.codigo     AS section_id,
       g.asignatura AS course_id,
       g.cupo_total AS capacity,
       g.cupo_libre AS available_seats,
       g.jornada    AS shift,
       g.sede       AS campus,
       h.dia        AS day,
       DATEPART(HOUR, h.hora_inicio) * 60 + DATEPART(MINUTE, h.hora_inicio) AS start_minute,
       DATEPART(HOUR, h.hora_fin) * 60 + DATEPART(MINUTE, h.hora_fin)       AS end_minute,
       g.actualizado_en AS updated_at,
       CAST(g.sin_horario AS INT) AS no_schedule,
       g.fecha_inicio AS start_date,
       g.fecha_fin    AS end_date
FROM dbo.grupos g
JOIN dbo.periodos p ON p.codigo = g.periodo AND p.activo = 1
LEFT JOIN dbo.horarios h ON h.grupo = g.codigo
WHERE h.grupo IS NOT NULL OR g.sin_horario = 1;

-- Con este índice, "los grupos modificados después de X" lee solo esos grupos y no la tabla entera.
CREATE INDEX grupos_actualizado_en ON grupos (actualizado_en);
