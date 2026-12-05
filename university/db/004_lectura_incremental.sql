-- Lectura incremental para el SDK (ADR 0010, opción B). Solo agrega DOS VISTAS y UN ÍNDICE; no cambia ninguna tabla
-- ni columna, y no instala disparadores: es lo que cualquier universidad podría aceptar.
-- Las vistas anteriores (sdk_grupos, sdk_asignaturas, sdk_reglas) NO cambian.

-- Los mismos grupos y columnas que sdk_grupos, más la marca de la última modificación (updated_at). La API de la
-- universidad la actualiza en cada inscripción, cancelación o cambio administrativo del grupo (cupos, jornada, sede
-- y horario). OJO: es la hora de INICIO de la transacción que cambió el grupo (now()), no la de su confirmación;
-- por eso el SDK relee con un solape (ver sdk/README.md).
CREATE VIEW sdk_grupos_cambios AS
SELECT g.codigo                  AS section_id,
       g.asignatura              AS course_id,
       g.cupo_total              AS capacity,
       g.cupo_libre              AS available_seats,
       g.jornada                 AS shift,
       g.sede                    AS campus,
       h.dia                     AS day,
       (EXTRACT(HOUR FROM h.hora_inicio) * 60 + EXTRACT(MINUTE FROM h.hora_inicio))::integer AS start_minute,
       (EXTRACT(HOUR FROM h.hora_fin) * 60 + EXTRACT(MINUTE FROM h.hora_fin))::integer       AS end_minute,
       g.actualizado_en          AS updated_at
FROM grupos g
JOIN periodos p ON p.codigo = g.periodo AND p.activo
JOIN horarios h ON h.grupo = g.codigo;

-- Con este índice, "los grupos modificados después de X" lee solo esos grupos y no la tabla entera.
CREATE INDEX grupos_actualizado_en ON grupos (actualizado_en);

-- Una "huella" barata de lo que NO se ve con la marca de modificación: borrados, créditos y reglas. Una sola fila:
--   group_count     cuántos grupos hay (con horario, del periodo activo)
--   group_id_hash   huella de sus identificadores
--   credits_hash    huella de (asignatura, créditos)
--   max_credits     el tope de créditos del periodo activo (0 = sin tope)
-- Las huellas son bit_xor(hashtextextended(texto, 0)): un solo recorrido, sin ordenar ni acumular texto, el resultado es
-- un bigint y no depende del orden de las filas. (md5(string_agg(... ORDER BY ...)) daría 128 bits pero ordena y arma una
-- cadena enorme: medido con 1 871 grupos, 4,7 ms contra 1,7 ms.) Un choque exige que dos cambios distintos den el mismo hash de 64 bits y, además,
-- el mismo conteo; y de todos modos el SDK hace una lectura completa periódica.
-- Solo mira identificadores (no cupos), así que no cambia con cada inscripción.
CREATE VIEW sdk_huellas AS
SELECT g.group_count,
       g.group_id_hash,
       (SELECT COALESCE(bit_xor(hashtextextended(a.codigo || ':' || a.creditos, 0)), 0)::bigint FROM asignaturas a) AS credits_hash,
       COALESCE((SELECT max_creditos FROM periodos WHERE activo LIMIT 1), 0) AS max_credits
FROM (SELECT count(*)::bigint AS group_count,
             COALESCE(bit_xor(hashtextextended(x.codigo, 0)), 0)::bigint AS group_id_hash
      FROM grupos x
      WHERE x.periodo = (SELECT p.codigo FROM periodos p WHERE p.activo)
        AND EXISTS (SELECT 1 FROM horarios h WHERE h.grupo = x.codigo)) g;
-- (credits_hash mira TODAS las asignaturas, no solo las que tienen grupos: es más barato, y un falso aviso por una
-- asignatura sin grupos solo cuesta una lectura completa. Una asignatura que gana su primer grupo ya cambia group_count.)

GRANT SELECT ON sdk_grupos_cambios, sdk_huellas TO sdk_lector;
