"""Reglas de negocio: inscripción y administración del catálogo. Todo en UNA transacción por operación."""
from datetime import time


class ErrorNegocio(Exception):
    """Un error de las reglas. `codigo` es un motivo corto y estable para programas (por ejemplo, la página de /app/);
    `grupo` dice a qué grupo se refiere cuando la operación toca varios. Ambos salen en la respuesta además de `detail`."""

    def __init__(self, estado: int, detalle: str, codigo: str | None = None, grupo: str | None = None):
        super().__init__(detalle)
        self.estado = estado
        self.detalle = detalle
        self.codigo = codigo
        self.grupo = grupo


def periodo_activo(con) -> dict:
    fila = con.execute("SELECT codigo, max_creditos FROM periodos WHERE activo").fetchone()
    if not fila:
        raise ErrorNegocio(409, "No hay un periodo académico activo.")
    return fila


def asignaturas_habilitadas(con, estudiante: str) -> list[dict]:
    """Asignaturas del nivel del estudiante en su programa que tienen grupos en el periodo activo."""
    return con.execute(
        """SELECT a.codigo, a.nombre, a.creditos
           FROM estudiantes e
           JOIN plan_estudios pe ON pe.programa = e.programa AND pe.nivel = e.semestre
           JOIN asignaturas a ON a.codigo = pe.asignatura
           WHERE e.codigo = %s
             AND EXISTS (SELECT 1 FROM grupos g JOIN periodos p ON p.codigo = g.periodo AND p.activo
                         WHERE g.asignatura = a.codigo)
           ORDER BY a.codigo""", (estudiante,)).fetchall()


def inscribir(con, estudiante: str, grupo: str) -> dict:
    # Se bloquea primero al estudiante (dos pedidos suyos a la vez se turnan) y luego al grupo (el cupo).
    est = con.execute("SELECT codigo, programa, semestre FROM estudiantes WHERE codigo = %s FOR UPDATE", (estudiante,)).fetchone()
    if not est:
        raise ErrorNegocio(404, "El estudiante no existe.", "estudiante_no_existe")
    g = con.execute("""SELECT g.codigo, g.asignatura, g.periodo, g.cupo_libre, a.creditos
                       FROM grupos g JOIN asignaturas a ON a.codigo = g.asignatura
                       WHERE g.codigo = %s FOR UPDATE OF g""", (grupo,)).fetchone()
    if not g:
        raise ErrorNegocio(404, f"El grupo {grupo} no existe.", "grupo_no_existe")
    activo = periodo_activo(con)
    if g["periodo"] != activo["codigo"]:
        raise ErrorNegocio(409, f"El grupo {grupo} no es del periodo activo ({activo['codigo']}).", "otro_periodo")
    if not con.execute("SELECT 1 FROM plan_estudios WHERE programa = %s AND nivel = %s AND asignatura = %s",
                       (est["programa"], est["semestre"], g["asignatura"])).fetchone():
        raise ErrorNegocio(403, "Esa asignatura no está habilitada para ti: no es de tu programa y semestre.", "no_habilitada")
    previo = con.execute("""SELECT i.grupo FROM inscripciones i JOIN grupos x ON x.codigo = i.grupo
                            WHERE i.estudiante = %s AND x.asignatura = %s""", (estudiante, g["asignatura"])).fetchone()
    if previo:
        if previo["grupo"] == grupo:
            raise ErrorNegocio(409, "Ya estás inscrito en este grupo.", "ya_inscrito")
        raise ErrorNegocio(409, f"Ya estás inscrito en otro grupo de esta asignatura ({previo['grupo']}). Cancélalo primero.",
                           "otro_grupo_de_la_asignatura")
    choque = con.execute(
        """SELECT DISTINCT h.grupo FROM horarios n
           JOIN horarios h ON h.dia = n.dia AND n.hora_inicio < h.hora_fin AND h.hora_inicio < n.hora_fin
           JOIN inscripciones i ON i.grupo = h.grupo AND i.estudiante = %s
           WHERE n.grupo = %s LIMIT 1""", (estudiante, grupo)).fetchone()
    if choque:
        raise ErrorNegocio(409, f"El horario choca con tu grupo {choque['grupo']}.", "choque_de_horario")
    if activo["max_creditos"] > 0:
        usados = con.execute(
            """SELECT COALESCE(SUM(a.creditos), 0) AS total FROM inscripciones i
               JOIN grupos x ON x.codigo = i.grupo AND x.periodo = %s
               JOIN asignaturas a ON a.codigo = x.asignatura WHERE i.estudiante = %s""",
            (activo["codigo"], estudiante)).fetchone()["total"]
        if usados + g["creditos"] > activo["max_creditos"]:
            raise ErrorNegocio(422, f"Superarías el tope de créditos del periodo: llevas {usados}, esta asignatura suma "
                                    f"{g['creditos']} y el tope es {activo['max_creditos']}.", "tope_de_creditos")
    if g["cupo_libre"] <= 0:
        raise ErrorNegocio(409, "El grupo no tiene cupo.", "sin_cupo")
    con.execute("INSERT INTO inscripciones (estudiante, grupo) VALUES (%s, %s)", (estudiante, grupo))
    con.execute("UPDATE grupos SET cupo_libre = cupo_libre - 1, actualizado_en = now() WHERE codigo = %s", (grupo,))
    return {"grupo": grupo, "asignatura": g["asignatura"], "cupo_libre": g["cupo_libre"] - 1}


MAX_LOTE = 12   # igual que el máximo de asignaturas del token y del motor


def inscribir_lote(con, estudiante: str, grupos: list[str]) -> dict:
    """Inscribe a varios grupos de una vez, TODO O NADA: si uno falla, la transacción entera se revierte (el error
    sube sin que nadie confirme nada) y el error dice cuál grupo falló y por qué. Los grupos se procesan en orden alfabético: dos
    lotes a la vez toman los bloqueos de los grupos en el mismo orden y no se bloquean entre sí."""
    if not grupos:
        raise ErrorNegocio(422, "Indica al menos un grupo.", "lote_vacio")
    if len(set(grupos)) != len(grupos):
        raise ErrorNegocio(422, "Hay grupos repetidos en la solicitud.", "grupos_repetidos")
    if len(grupos) > MAX_LOTE:
        raise ErrorNegocio(422, f"Un lote admite como máximo {MAX_LOTE} grupos.", "lote_demasiado_grande")
    hechas = []
    for grupo in sorted(grupos):
        try:
            hechas.append(inscribir(con, estudiante, grupo))
        except ErrorNegocio as e:
            raise ErrorNegocio(e.estado, f"No se inscribió ningún grupo. {e.detalle} (grupo {grupo})", e.codigo, grupo) from e
    creditos = con.execute(
        """SELECT COALESCE(SUM(a.creditos), 0) AS total FROM inscripciones i
           JOIN grupos x ON x.codigo = i.grupo JOIN periodos p ON p.codigo = x.periodo AND p.activo
           JOIN asignaturas a ON a.codigo = x.asignatura WHERE i.estudiante = %s""", (estudiante,)).fetchone()["total"]
    return {"inscritas": hechas, "creditos": creditos}


def cancelar(con, estudiante: str, grupo: str) -> dict:
    g = con.execute("SELECT codigo FROM grupos WHERE codigo = %s FOR UPDATE", (grupo,)).fetchone()
    if not g:
        raise ErrorNegocio(404, f"El grupo {grupo} no existe.")
    borradas = con.execute("DELETE FROM inscripciones WHERE estudiante = %s AND grupo = %s", (estudiante, grupo)).rowcount
    if not borradas:
        raise ErrorNegocio(404, "No estás inscrito en ese grupo.")
    fila = con.execute("UPDATE grupos SET cupo_libre = cupo_libre + 1, actualizado_en = now() WHERE codigo = %s "
                       "RETURNING cupo_libre", (grupo,)).fetchone()
    return {"grupo": grupo, "cupo_libre": fila["cupo_libre"]}


# ---------------------------------------------------------------------------------------------
# Administración del catálogo (lo que el SDK tendrá que propagar al motor)
# ---------------------------------------------------------------------------------------------

def _validar_horario(horario: list[tuple[int, time, time]]) -> None:
    for dia, ini, fin in horario:
        if not 1 <= dia <= 7:
            raise ErrorNegocio(422, "El día va de 1 (lunes) a 7 (domingo).")
        if fin <= ini:
            raise ErrorNegocio(422, "La hora de fin debe ser posterior a la de inicio.")


def _poner_horario(con, grupo: str, horario) -> None:
    _validar_horario(horario)
    con.execute("DELETE FROM horarios WHERE grupo = %s", (grupo,))
    for dia, ini, fin in horario:
        con.execute("INSERT INTO horarios (grupo, dia, hora_inicio, hora_fin) VALUES (%s, %s, %s, %s)", (grupo, dia, ini, fin))


def crear_grupo(con, codigo, asignatura, cupo_total, cupo_libre, jornada, sede, horario) -> None:
    activo = periodo_activo(con)
    if not con.execute("SELECT 1 FROM asignaturas WHERE codigo = %s", (asignatura,)).fetchone():
        raise ErrorNegocio(404, f"La asignatura {asignatura} no existe.")
    if con.execute("SELECT 1 FROM grupos WHERE codigo = %s", (codigo,)).fetchone():
        raise ErrorNegocio(409, f"Ya existe el grupo {codigo}.")
    libre = cupo_total if cupo_libre is None else cupo_libre
    if not 0 <= libre <= cupo_total:
        raise ErrorNegocio(422, "cupo_libre debe estar entre 0 y cupo_total.")
    con.execute("""INSERT INTO grupos (codigo, asignatura, periodo, cupo_total, cupo_libre, jornada, sede)
                   VALUES (%s, %s, %s, %s, %s, %s, %s)""", (codigo, asignatura, activo["codigo"], cupo_total, libre, jornada, sede))
    _poner_horario(con, codigo, horario)


def actualizar_grupo(con, codigo: str, cambios: dict) -> None:
    """`cambios` solo trae lo que se quiere tocar: cupo_total, cupo_libre, jornada, sede, horario."""
    g = con.execute("SELECT cupo_total, cupo_libre FROM grupos WHERE codigo = %s FOR UPDATE", (codigo,)).fetchone()
    if not g:
        raise ErrorNegocio(404, f"El grupo {codigo} no existe.")
    total, libre = g["cupo_total"], g["cupo_libre"]
    if "cupo_total" in cambios:
        # Los cupos ya ocupados se conservan: cupo_libre se mueve lo mismo que cupo_total.
        libre += cambios["cupo_total"] - total
        total = cambios["cupo_total"]
    if "cupo_libre" in cambios:
        libre = cambios["cupo_libre"]
    if not 0 <= libre <= total:
        raise ErrorNegocio(409, f"Con ese cupo quedarían {libre} libres de {total}: debe estar entre 0 y el cupo total "
                                "(hay más estudiantes inscritos que el nuevo cupo).")
    jornada = cambios["jornada"] if "jornada" in cambios else None
    sede = cambios["sede"] if "sede" in cambios else None
    con.execute("""UPDATE grupos SET cupo_total = %s, cupo_libre = %s,
                   jornada = CASE WHEN %s THEN %s ELSE jornada END, sede = CASE WHEN %s THEN %s ELSE sede END,
                   actualizado_en = now() WHERE codigo = %s""",
                (total, libre, "jornada" in cambios, jornada, "sede" in cambios, sede, codigo))
    if "horario" in cambios:
        _poner_horario(con, codigo, cambios["horario"])


def borrar_grupo(con, codigo: str, forzar: bool) -> int:
    """Devuelve cuántas inscripciones se borraron junto con el grupo."""
    if not con.execute("SELECT 1 FROM grupos WHERE codigo = %s FOR UPDATE", (codigo,)).fetchone():
        raise ErrorNegocio(404, f"El grupo {codigo} no existe.")
    n = con.execute("SELECT count(*) AS n FROM inscripciones WHERE grupo = %s", (codigo,)).fetchone()["n"]
    if n and not forzar:
        raise ErrorNegocio(409, f"El grupo tiene {n} inscripciones. Use ?forzar=true para borrarlo junto con ellas.")
    con.execute("DELETE FROM grupos WHERE codigo = %s", (codigo,))
    return n


def poner_creditos(con, codigo: str, creditos: int) -> None:
    if not con.execute("UPDATE asignaturas SET creditos = %s WHERE codigo = %s", (creditos, codigo)).rowcount:
        raise ErrorNegocio(404, f"La asignatura {codigo} no existe.")


def poner_tope_creditos(con, max_creditos: int) -> str:
    activo = periodo_activo(con)
    con.execute("UPDATE periodos SET max_creditos = %s WHERE codigo = %s", (max_creditos, activo["codigo"]))
    return activo["codigo"]
