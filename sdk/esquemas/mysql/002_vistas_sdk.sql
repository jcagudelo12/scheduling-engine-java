-- Contrato de lectura para el SDK en MySQL / MariaDB (equivale a university/db/002_vistas_sdk.sql).
-- Mismos nombres de vista y de columna que en PostgreSQL: es lo único que el SDK necesita.
--   section_id, course_id        identificadores del motor
--   capacity, available_seats    cupo total y cupo libre
--   shift, campus                jornada y sede (pueden ser NULL)
--   day                          1 = lunes ... 7 = domingo
--   start_minute, end_minute     minutos desde la medianoche (0..1440)
--   no_schedule                  OPCIONAL, 0/1: 1 = sin horario a propósito (day, start_minute y end_minute nulos)
--   start_date, end_date         OPCIONALES, DATE: primer y último día de clases (NULL las dos = todo el periodo)

-- Una fila POR FRANJA HORARIA de cada grupo del periodo activo. Un grupo sin horario aparece (en una sola fila, con la
-- franja nula) solo si está marcado con sin_horario; sin la marca, no aparece.
CREATE VIEW sdk_grupos AS
SELECT g.codigo     AS section_id,
       g.asignatura AS course_id,
       g.cupo_total AS capacity,
       g.cupo_libre AS available_seats,
       g.jornada    AS shift,
       g.sede       AS campus,
       h.dia        AS day,
       CAST(HOUR(h.hora_inicio) * 60 + MINUTE(h.hora_inicio) AS SIGNED) AS start_minute,
       CAST(HOUR(h.hora_fin) * 60 + MINUTE(h.hora_fin) AS SIGNED)       AS end_minute,
       CAST(g.sin_horario AS SIGNED) AS no_schedule,
       g.fecha_inicio AS start_date,
       g.fecha_fin    AS end_date
FROM grupos g
JOIN periodos p ON p.codigo = g.periodo AND p.activo = 1
LEFT JOIN horarios h ON h.grupo = g.codigo
WHERE h.grupo IS NOT NULL OR g.sin_horario = 1;

-- Asignaturas con al menos un grupo en el periodo activo, con sus créditos.
CREATE VIEW sdk_asignaturas AS
SELECT a.codigo AS course_id, a.creditos AS credits
FROM asignaturas a
WHERE EXISTS (SELECT 1 FROM grupos g JOIN periodos p ON p.codigo = g.periodo AND p.activo = 1
              WHERE g.asignatura = a.codigo);

-- Regla del periodo activo (0 = sin tope de créditos).
CREATE VIEW sdk_reglas AS
SELECT max_creditos AS max_credits FROM periodos WHERE activo = 1;
