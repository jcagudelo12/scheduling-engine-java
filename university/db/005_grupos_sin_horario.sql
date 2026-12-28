-- Grupos sin horario (virtuales asincrónicos), ADR 0022. Se puede aplicar sobre una base ya sembrada: agrega una columna
-- con valor por defecto y cambia tres vistas sin borrarlas, así que no se pierden datos ni los permisos de sdk_lector.

-- true = el grupo no tiene horario a propósito (y entonces no tiene filas en horarios).
ALTER TABLE grupos ADD COLUMN sin_horario boolean NOT NULL DEFAULT false;

-- Columna opcional del contrato: no_schedule (0/1), al final para que CREATE OR REPLACE VIEW sea válido. Un grupo aparece
-- si tiene franjas O está marcado; el marcado llega en una sola fila con day, start_minute y end_minute nulos.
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
       g.sin_horario::integer    AS no_schedule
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
       g.sin_horario::integer    AS no_schedule
FROM grupos g
JOIN periodos p ON p.codigo = g.periodo AND p.activo
LEFT JOIN horarios h ON h.grupo = g.codigo
WHERE h.grupo IS NOT NULL OR g.sin_horario;

-- La huella cuenta los mismos grupos que sdk_grupos: con horario o marcados. Lo demás queda como en 004.
CREATE OR REPLACE VIEW sdk_huellas AS
SELECT g.group_count,
       g.group_id_hash,
       (SELECT COALESCE(bit_xor(hashtextextended(a.codigo || ':' || a.creditos, 0)), 0)::bigint FROM asignaturas a) AS credits_hash,
       COALESCE((SELECT max_creditos FROM periodos WHERE activo LIMIT 1), 0) AS max_credits
FROM (SELECT count(*)::bigint AS group_count,
             COALESCE(bit_xor(hashtextextended(x.codigo, 0)), 0)::bigint AS group_id_hash
      FROM grupos x
      WHERE x.periodo = (SELECT p.codigo FROM periodos p WHERE p.activo)
        AND (x.sin_horario OR EXISTS (SELECT 1 FROM horarios h WHERE h.grupo = x.codigo))) g;
