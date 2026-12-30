-- Grupos que duran solo parte del periodo (medio semestre, módulos), ADR 0025. Como 005, es aditiva: agrega dos columnas sin
-- valor (los grupos que ya existen siguen durando todo el periodo) y cambia dos vistas sin borrarlas, así que no se pierden
-- datos ni los permisos de sdk_lector.

-- Primer y último día de clases, ambos incluidos. Van las dos o ninguna; NULL = todo el periodo.
ALTER TABLE grupos
    ADD COLUMN fecha_inicio date,
    ADD COLUMN fecha_fin date,
    ADD CONSTRAINT grupos_fechas CHECK (
        (fecha_inicio IS NULL AND fecha_fin IS NULL)
        OR (fecha_inicio IS NOT NULL AND fecha_fin IS NOT NULL AND fecha_inicio <= fecha_fin));

-- Columnas opcionales del contrato: start_date y end_date (DATE), al final para que CREATE OR REPLACE VIEW sea válido.
CREATE OR REPLACE VIEW sdk_grupos AS
SELECT g.codigo                  AS section_id,
       g.asignatura              AS course_id,
       g.cupo_total              AS capacity,
       g.cupo_libre              AS available_seats,
       g.jornada                 AS shift,
       g.sede                    AS campus,
       h.dia                     AS day,
       (EXTRACT(HOUR FROM h.hora_inicio) * 60 + EXTRACT(MINUTE FROM h.hora_inicio))::integer AS start_minute,
       (EXTRACT(HOUR FROM h.hora_fin) * 60 + EXTRACT(MINUTE FROM h.hora_fin))::integer       AS end_minute,
       g.sin_horario::integer    AS no_schedule,
       g.fecha_inicio            AS start_date,
       g.fecha_fin               AS end_date
FROM grupos g
JOIN periodos p ON p.codigo = g.periodo AND p.activo
LEFT JOIN horarios h ON h.grupo = g.codigo
WHERE h.grupo IS NOT NULL OR g.sin_horario;

CREATE OR REPLACE VIEW sdk_grupos_cambios AS
SELECT g.codigo                  AS section_id,
       g.asignatura              AS course_id,
       g.cupo_total              AS capacity,
       g.cupo_libre              AS available_seats,
       g.jornada                 AS shift,
       g.sede                    AS campus,
       h.dia                     AS day,
       (EXTRACT(HOUR FROM h.hora_inicio) * 60 + EXTRACT(MINUTE FROM h.hora_inicio))::integer AS start_minute,
       (EXTRACT(HOUR FROM h.hora_fin) * 60 + EXTRACT(MINUTE FROM h.hora_fin))::integer       AS end_minute,
       g.actualizado_en          AS updated_at,
       g.sin_horario::integer    AS no_schedule,
       g.fecha_inicio            AS start_date,
       g.fecha_fin               AS end_date
FROM grupos g
JOIN periodos p ON p.codigo = g.periodo AND p.activo
LEFT JOIN horarios h ON h.grupo = g.codigo
WHERE h.grupo IS NOT NULL OR g.sin_horario;
