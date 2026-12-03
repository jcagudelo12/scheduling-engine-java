-- Contrato de lectura para el SDK (fase 2): tipos SQL simples (text, integer), solo el periodo activo.
-- Si cambia una columna de estas vistas, cambia el contrato: hay que avisar al SDK.

-- Una fila POR FRANJA HORARIA de cada grupo. Un grupo sin horario no aparece (no se puede ofrecer).
--   section_id, course_id        identificadores del motor
--   capacity, available_seats    cupo total y cupo libre
--   shift, campus                jornada y sede (pueden ser NULL)
--   day                          1 = lunes ... 7 = domingo
--   start_minute, end_minute     minutos desde la medianoche (0..1440)
CREATE VIEW sdk_grupos AS
SELECT g.codigo                  AS section_id,
       g.asignatura              AS course_id,
       g.cupo_total              AS capacity,
       g.cupo_libre              AS available_seats,
       g.jornada                 AS shift,
       g.sede                    AS campus,
       h.dia                     AS day,
       (EXTRACT(HOUR FROM h.hora_inicio) * 60 + EXTRACT(MINUTE FROM h.hora_inicio))::integer AS start_minute,
       (EXTRACT(HOUR FROM h.hora_fin) * 60 + EXTRACT(MINUTE FROM h.hora_fin))::integer       AS end_minute
FROM grupos g
JOIN periodos p ON p.codigo = g.periodo AND p.activo
JOIN horarios h ON h.grupo = g.codigo;

-- Asignaturas que tienen al menos un grupo en el periodo activo, con sus créditos.
CREATE VIEW sdk_asignaturas AS
SELECT a.codigo AS course_id, a.creditos AS credits
FROM asignaturas a
WHERE EXISTS (SELECT 1 FROM grupos g JOIN periodos p ON p.codigo = g.periodo AND p.activo
              WHERE g.asignatura = a.codigo);

-- Regla del periodo activo (0 = sin tope de créditos).
CREATE VIEW sdk_reglas AS
SELECT max_creditos AS max_credits FROM periodos WHERE activo;
