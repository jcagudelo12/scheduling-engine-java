"""Reglas de negocio: inscripción y administración del catálogo. Todo en UNA transacción por operación.

Este módulo no sabe de HTTP: los errores dicen el MOTIVO (`Motivo`) y la capa web (app/main.py) lo traduce a un estado HTTP."""
from collections import defaultdict
from datetime import date, time
from enum import Enum

from psycopg.errors import UniqueViolation


class Motivo(Enum):
    """Clase de error de negocio. La capa web decide qué estado HTTP corresponde a cada una."""
    NO_EXISTE = "no_existe"      # lo pedido no existe
    CONFLICTO = "conflicto"      # choca con el estado actual (sin cupo, ya inscrito, choque de horario...)
    PROHIBIDO = "prohibido"      # el estudiante no puede hacerlo (asignatura no habilitada)
    INVALIDO = "invalido"        # la petición es válida en forma pero no en fondo (tope de créditos, horario al revés...)


class ErrorNegocio(Exception):
    """Un error de las reglas. `codigo` es un motivo corto y estable para programas (por ejemplo, la página de /app/);
    `grupo` dice a qué grupo se refiere cuando la operación toca varios. Ambos salen en la respuesta además de `detail`."""

    def __init__(self, motivo: Motivo, detalle: str, codigo: str | None = None, grupo: str | None = None):
        super().__init__(detalle)
        self.motivo = motivo
        self.detalle = detalle
        self.codigo = codigo
        self.grupo = grupo


def periodo_activo(con) -> dict:
    fila = con.execute("SELECT codigo, max_creditos FROM periodos WHERE activo").fetchone()
    if not fila:
        raise ErrorNegocio(Motivo.CONFLICTO, "No hay un periodo académico activo.")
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


def tope_efectivo(propio: int | None, periodo: dict | None) -> int:
    """El tope de créditos que rige para un estudiante (0 = sin tope). Si tiene uno propio (estudiantes.max_creditos), REEMPLAZA
    al del periodo, sea mayor, menor o aunque el periodo no tenga tope (ADR 0024). Es la ÚNICA regla del tope: la usan la
    inscripción, el lote y «mis inscripciones»."""
    if propio is not None:
        return propio
    return periodo["max_creditos"] if periodo else 0


def total_creditos(filas: list[dict], periodo: str | None = None) -> int:
    """Suma los créditos de unas inscripciones (filas con `creditos`). Con `periodo`, solo las de ese periodo (filas con `periodo`).
    Es la ÚNICA suma de créditos: la usan la inscripción, el lote y «mis inscripciones»."""
    return sum(f["creditos"] for f in filas if periodo is None or f["periodo"] == periodo)


# Horario de un grupo como lista JSON [{dia, inicio, fin}] en una sola consulta (evita una consulta por grupo). `{g}` es la
# expresión del código del grupo en la consulta que lo incluye.
_HORARIO_JSON = """COALESCE((SELECT json_agg(json_build_object('dia', h.dia, 'inicio', to_char(h.hora_inicio, 'HH24:MI'),
                                                          'fin', to_char(h.hora_fin, 'HH24:MI')) ORDER BY h.dia, h.hora_inicio)
                             FROM horarios h WHERE h.grupo = {g}), '[]'::json) AS horario"""


def inscripciones_de(con, estudiante: str) -> dict:
    """«Mis inscripciones»: el periodo activo (o None), los créditos, el tope que rige para el estudiante y cada inscripción
    con su horario, en 2 consultas."""
    filas = con.execute(
        """SELECT i.grupo, g.asignatura, a.nombre AS asignatura_nombre, a.creditos, g.jornada, g.sede, g.sin_horario, g.fecha_inicio, g.fecha_fin, i.creada_en, """
        + _HORARIO_JSON.format(g="i.grupo") + """
           FROM inscripciones i JOIN grupos g ON g.codigo = i.grupo JOIN asignaturas a ON a.codigo = g.asignatura
           WHERE i.estudiante = %s ORDER BY g.asignatura""", (estudiante,)).fetchall()
    # Una fila siempre, haya o no periodo activo: el periodo y, de paso, el tope propio del estudiante.
    fila = con.execute("""SELECT p.codigo, p.max_creditos, (SELECT max_creditos FROM estudiantes WHERE codigo = %s) AS propio
                          FROM (SELECT) AS una LEFT JOIN periodos p ON p.activo""", (estudiante,)).fetchone()
    activo = {"codigo": fila["codigo"], "max_creditos": fila["max_creditos"]} if fila["codigo"] is not None else None
    return {"periodo": activo, "creditos": total_creditos(filas), "tope_creditos": tope_efectivo(fila["propio"], activo),
            "inscripciones": filas}


def grupos_de_asignatura(con, codigo: str) -> dict:
    """Una asignatura y sus grupos del periodo activo, cada uno con su horario, en 2 consultas."""
    a = con.execute("SELECT codigo, nombre, creditos FROM asignaturas WHERE codigo = %s", (codigo,)).fetchone()
    if not a:
        raise ErrorNegocio(Motivo.NO_EXISTE, f"La asignatura {codigo} no existe.")
    grupos = con.execute(
        """SELECT g.codigo, g.cupo_total, g.cupo_libre, g.jornada, g.sede, g.sin_horario, g.fecha_inicio, g.fecha_fin,
                  """ + _HORARIO_JSON.format(g="g.codigo") + """
           FROM grupos g JOIN periodos p ON p.codigo = g.periodo AND p.activo
           WHERE g.asignatura = %s ORDER BY g.codigo""", (codigo,)).fetchall()
    return {**a, "grupos": grupos}


def _hay_fecha_comun_en(dia: int, fechas_a: tuple[date, date] | None, fechas_b: tuple[date, date] | None) -> bool:
    """¿Los dos grupos comparten al menos una fecha que caiga en ese día de la semana (1 = lunes ... 7 = domingo)? Cada
    rango es (primer día, último día), ambos incluidos; None = el grupo dura todo el periodo (ADR 0025)."""
    rangos = [r for r in (fechas_a, fechas_b) if r]
    if not rangos:
        return True
    desde = max(inicio for inicio, _ in rangos)
    hasta = min(fin for _, fin in rangos)
    # Días que faltan desde `desde` hasta el primer `dia`: si ese día todavía está dentro del rango común, hay coincidencia.
    return (dia - desde.isoweekday()) % 7 <= (hasta - desde).days


def _chocan(a: list[tuple], b: list[tuple], fechas_a: tuple[date, date] | None = None,
            fechas_b: tuple[date, date] | None = None) -> bool:
    """¿Alguna franja (dia, inicio, fin) de `a` se cruza con alguna de `b` en un día en que los dos grupos tienen clase? Es la
    misma regla de cruce del motor."""
    return any(d1 == d2 and i1 < f2 and i2 < f1 and _hay_fecha_comun_en(d1, fechas_a, fechas_b)
               for d1, i1, f1 in a for d2, i2, f2 in b)


def _fechas(grupo: dict) -> tuple[date, date] | None:
    return (grupo["fecha_inicio"], grupo["fecha_fin"]) if grupo["fecha_inicio"] else None


def _inscribir_ordenados(con, estudiante: str, grupos: list[str], en_lote: bool) -> tuple[list[dict], int]:
    """Núcleo de la inscripción (un grupo o varios): devuelve (inscritas, créditos del periodo activo tras inscribir).

    Orden de los bloqueos: primero el estudiante y luego TODOS los grupos pedidos en UNA consulta, ordenados por código (con
    COLLATE "C", así no depende de la configuración de la base). Dos solicitudes a la vez toman los bloqueos en el mismo orden y no
    se bloquean entre sí aunque pidan los grupos en orden distinto.

    Las reglas se evalúan grupo por grupo en orden alfabético y gana el PRIMER grupo que falla; en cada grupo gana la primera regla
    que falla (existe, periodo activo, del periodo, habilitada, ya inscrito, choque, tope de créditos, cupo). Cada grupo ve los
    anteriores del lote como ya inscritos. Los datos se leen con unas pocas consultas por conjunto, no por grupo."""
    grupos = sorted(grupos)

    def falla(e: ErrorNegocio, grupo: str) -> ErrorNegocio:
        """En un lote, el error dice que no se inscribió nada y cuál grupo falló; con un solo grupo, es el error tal cual."""
        if not en_lote:
            return e
        return ErrorNegocio(e.motivo, f"No se inscribió ningún grupo. {e.detalle} (grupo {grupo})", e.codigo, grupo)

    # Se bloquea primero al estudiante (dos pedidos suyos a la vez se turnan) y luego los grupos (el cupo).
    est = con.execute("SELECT codigo, programa, semestre, max_creditos FROM estudiantes WHERE codigo = %s FOR UPDATE",
                      (estudiante,)).fetchone()
    if not est:
        raise falla(ErrorNegocio(Motivo.NO_EXISTE, "El estudiante no existe.", "estudiante_no_existe"), grupos[0])
    existentes = {f["codigo"]: f for f in con.execute(
        """SELECT g.codigo, g.asignatura, g.periodo, g.cupo_libre, g.fecha_inicio, g.fecha_fin, a.creditos
           FROM grupos g JOIN asignaturas a ON a.codigo = g.asignatura
           WHERE g.codigo = ANY(%s) ORDER BY g.codigo COLLATE "C" FOR UPDATE OF g""", (grupos,)).fetchall()}
    activo = con.execute("SELECT codigo, max_creditos FROM periodos WHERE activo").fetchone()
    previas = con.execute(
        """SELECT i.grupo, x.asignatura, x.periodo, x.fecha_inicio, x.fecha_fin, a.creditos
           FROM inscripciones i JOIN grupos x ON x.codigo = i.grupo JOIN asignaturas a ON a.codigo = x.asignatura
           WHERE i.estudiante = %s ORDER BY i.grupo COLLATE "C" """, (estudiante,)).fetchall()
    habilitadas = {f["asignatura"] for f in con.execute(
        "SELECT asignatura FROM plan_estudios WHERE programa = %s AND nivel = %s AND asignatura = ANY(%s)",
        (est["programa"], est["semestre"], [g["asignatura"] for g in existentes.values()])).fetchall()}
    franjas = defaultdict(list)   # grupo -> [(dia, inicio, fin)]
    for h in con.execute("SELECT grupo, dia, hora_inicio, hora_fin FROM horarios WHERE grupo = ANY(%s)",
                         ([*existentes, *(p["grupo"] for p in previas)],)).fetchall():
        franjas[h["grupo"]].append((h["dia"], h["hora_inicio"], h["hora_fin"]))

    # Lo que el estudiante ya tiene; cada grupo aceptado del lote se suma aquí para que el siguiente lo vea.
    inscrito_en = {p["asignatura"]: p["grupo"] for p in previas}   # asignatura -> grupo
    mias = [p["grupo"] for p in previas]
    fechas = {p["grupo"]: _fechas(p) for p in previas} | {codigo: _fechas(g) for codigo, g in existentes.items()}
    usados = total_creditos(previas, activo["codigo"]) if activo else 0
    tope = tope_efectivo(est["max_creditos"], activo)
    nombre_tope = "el tope de créditos del periodo" if est["max_creditos"] is None else "tu tope de créditos"
    hechas = []
    for grupo in grupos:
        g = existentes.get(grupo)
        try:
            if not g:
                raise ErrorNegocio(Motivo.NO_EXISTE, f"El grupo {grupo} no existe.", "grupo_no_existe")
            if not activo:
                raise ErrorNegocio(Motivo.CONFLICTO, "No hay un periodo académico activo.")
            if g["periodo"] != activo["codigo"]:
                raise ErrorNegocio(Motivo.CONFLICTO, f"El grupo {grupo} no es del periodo activo ({activo['codigo']}).", "otro_periodo")
            if g["asignatura"] not in habilitadas:
                raise ErrorNegocio(Motivo.PROHIBIDO, "Esa asignatura no está habilitada para ti: no es de tu programa y semestre.",
                                   "no_habilitada")
            previo = inscrito_en.get(g["asignatura"])
            if previo:
                if previo == grupo:
                    raise ErrorNegocio(Motivo.CONFLICTO, "Ya estás inscrito en este grupo.", "ya_inscrito")
                raise ErrorNegocio(Motivo.CONFLICTO, f"Ya estás inscrito en otro grupo de esta asignatura ({previo}). Cancélalo primero.",
                                   "otro_grupo_de_la_asignatura")
            choque = next((m for m in sorted(mias) if _chocan(franjas[grupo], franjas[m], fechas[grupo], fechas[m])), None)
            if choque:
                raise ErrorNegocio(Motivo.CONFLICTO, f"El horario choca con tu grupo {choque}.", "choque_de_horario")
            if tope > 0 and usados + g["creditos"] > tope:
                raise ErrorNegocio(Motivo.INVALIDO, f"Superarías {nombre_tope}: llevas {usados}, esta asignatura suma "
                                                    f"{g['creditos']} y el tope es {tope}.", "tope_de_creditos")
            if g["cupo_libre"] <= 0:
                raise ErrorNegocio(Motivo.CONFLICTO, "El grupo no tiene cupo.", "sin_cupo")
        except ErrorNegocio as e:
            if not en_lote:
                raise
            raise falla(e, grupo) from e
        inscrito_en[g["asignatura"]] = grupo
        mias.append(grupo)
        usados += g["creditos"]
        hechas.append({"grupo": grupo, "asignatura": g["asignatura"], "cupo_libre": g["cupo_libre"] - 1})
    codigos = [h["grupo"] for h in hechas]
    con.execute("INSERT INTO inscripciones (estudiante, grupo) SELECT %s, unnest(%s::text[])", (estudiante, codigos))
    con.execute("UPDATE grupos SET cupo_libre = cupo_libre - 1, actualizado_en = now() WHERE codigo = ANY(%s)", (codigos,))
    return hechas, usados


def inscribir(con, estudiante: str, grupo: str) -> dict:
    return _inscribir_ordenados(con, estudiante, [grupo], en_lote=False)[0][0]


MAX_LOTE = 12   # igual que el máximo de asignaturas del token y del motor


def inscribir_lote(con, estudiante: str, grupos: list[str]) -> dict:
    """Inscribe a varios grupos de una vez, TODO O NADA: si uno falla, la transacción entera se revierte (el error
    sube sin que nadie confirme nada) y el error dice cuál grupo falló y por qué. Los grupos se evalúan en orden alfabético
    (gana el primero que falla) y se bloquean todos juntos, en ese mismo orden: dos lotes a la vez no se bloquean entre sí."""
    if not grupos:
        raise ErrorNegocio(Motivo.INVALIDO, "Indica al menos un grupo.", "lote_vacio")
    if len(set(grupos)) != len(grupos):
        raise ErrorNegocio(Motivo.INVALIDO, "Hay grupos repetidos en la solicitud.", "grupos_repetidos")
    if len(grupos) > MAX_LOTE:
        raise ErrorNegocio(Motivo.INVALIDO, f"Un lote admite como máximo {MAX_LOTE} grupos.", "lote_demasiado_grande")
    hechas, creditos = _inscribir_ordenados(con, estudiante, grupos, en_lote=True)
    return {"inscritas": hechas, "creditos": creditos}


def cancelar(con, estudiante: str, grupo: str) -> dict:
    g = con.execute("SELECT codigo FROM grupos WHERE codigo = %s FOR UPDATE", (grupo,)).fetchone()
    if not g:
        raise ErrorNegocio(Motivo.NO_EXISTE, f"El grupo {grupo} no existe.")
    borradas = con.execute("DELETE FROM inscripciones WHERE estudiante = %s AND grupo = %s", (estudiante, grupo)).rowcount
    if not borradas:
        raise ErrorNegocio(Motivo.NO_EXISTE, "No estás inscrito en ese grupo.")
    fila = con.execute("UPDATE grupos SET cupo_libre = cupo_libre + 1, actualizado_en = now() WHERE codigo = %s "
                       "RETURNING cupo_libre", (grupo,)).fetchone()
    return {"grupo": grupo, "cupo_libre": fila["cupo_libre"]}


# ---------------------------------------------------------------------------------------------
# Administración del catálogo (lo que el SDK tendrá que propagar al motor)
# ---------------------------------------------------------------------------------------------

def _validar_horario(horario: list[tuple[int, time, time]]) -> None:
    """El día (1 a 7) lo valida Pydantic en la capa web (y la base con un CHECK); aquí solo el orden de las horas."""
    for _, ini, fin in horario:
        if fin <= ini:
            raise ErrorNegocio(Motivo.INVALIDO, "La hora de fin debe ser posterior a la de inicio.")


def _exigir_horario_coherente(sin_horario: bool, horario) -> None:
    """Un grupo sin horario (virtual) no tiene franjas y uno normal tiene al menos una."""
    if sin_horario and horario:
        raise ErrorNegocio(Motivo.INVALIDO, "Un grupo sin horario (sin_horario=true) no puede tener franjas en horario.")
    if not sin_horario and not horario:
        raise ErrorNegocio(Motivo.INVALIDO, "El grupo necesita al menos una franja en horario (o sin_horario=true si es virtual).")


def _exigir_fechas_coherentes(fecha_inicio: date | None, fecha_fin: date | None) -> None:
    """Las fechas de un grupo que dura solo parte del periodo van las dos o ninguna, y en orden."""
    if (fecha_inicio is None) != (fecha_fin is None):
        raise ErrorNegocio(Motivo.INVALIDO, "fecha_inicio y fecha_fin van las dos o ninguna.")
    if fecha_inicio is not None and fecha_inicio > fecha_fin:
        raise ErrorNegocio(Motivo.INVALIDO, "fecha_inicio no puede ser posterior a fecha_fin.")


def _poner_horario(con, grupo: str, horario) -> None:
    _validar_horario(horario)
    con.execute("DELETE FROM horarios WHERE grupo = %s", (grupo,))
    for dia, ini, fin in horario:
        con.execute("INSERT INTO horarios (grupo, dia, hora_inicio, hora_fin) VALUES (%s, %s, %s, %s)", (grupo, dia, ini, fin))


def crear_grupo(con, codigo, asignatura, cupo_total, cupo_libre, jornada, sede, horario, sin_horario=False,
                fecha_inicio=None, fecha_fin=None) -> None:
    activo = periodo_activo(con)
    if not con.execute("SELECT 1 FROM asignaturas WHERE codigo = %s", (asignatura,)).fetchone():
        raise ErrorNegocio(Motivo.NO_EXISTE, f"La asignatura {asignatura} no existe.")
    existe = ErrorNegocio(Motivo.CONFLICTO, f"Ya existe el grupo {codigo}.")
    if con.execute("SELECT 1 FROM grupos WHERE codigo = %s", (codigo,)).fetchone():
        raise existe
    libre = cupo_total if cupo_libre is None else cupo_libre
    if not 0 <= libre <= cupo_total:
        raise ErrorNegocio(Motivo.INVALIDO, "cupo_libre debe estar entre 0 y cupo_total.")
    _exigir_horario_coherente(sin_horario, horario)
    _exigir_fechas_coherentes(fecha_inicio, fecha_fin)
    try:
        con.execute("""INSERT INTO grupos (codigo, asignatura, periodo, cupo_total, cupo_libre, jornada, sede, sin_horario,
                                           fecha_inicio, fecha_fin)
                       VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s)""",
                    (codigo, asignatura, activo["codigo"], cupo_total, libre, jornada, sede, sin_horario, fecha_inicio, fecha_fin))
    except UniqueViolation as e:   # otra solicitud lo creó entre el SELECT de arriba y este INSERT
        raise existe from e
    _poner_horario(con, codigo, horario)


def actualizar_grupo(con, codigo: str, cambios: dict) -> None:
    """`cambios` solo trae lo que se quiere tocar: cupo_total, cupo_libre, jornada, sede, horario, sin_horario,
    fecha_inicio, fecha_fin."""
    g = con.execute("SELECT cupo_total, cupo_libre, sin_horario, fecha_inicio, fecha_fin FROM grupos WHERE codigo = %s FOR UPDATE",
                    (codigo,)).fetchone()
    if not g:
        raise ErrorNegocio(Motivo.NO_EXISTE, f"El grupo {codigo} no existe.")
    total, libre = g["cupo_total"], g["cupo_libre"]
    if "cupo_total" in cambios:
        # Los cupos ya ocupados se conservan: cupo_libre se mueve lo mismo que cupo_total.
        libre += cambios["cupo_total"] - total
        total = cambios["cupo_total"]
    if "cupo_libre" in cambios:
        libre = cambios["cupo_libre"]
    if not 0 <= libre <= total:
        raise ErrorNegocio(Motivo.CONFLICTO, f"Con ese cupo quedarían {libre} libres de {total}: debe estar entre 0 y el cupo total "
                                "(hay más estudiantes inscritos que el nuevo cupo).")
    # La marca que queda: la pedida y, si no se pide, mandar franjas la quita.
    sin_horario = cambios.get("sin_horario", g["sin_horario"] and not cambios.get("horario"))
    # Solo se comprueba cuando el cambio toca el horario o la marca.
    if "horario" in cambios or sin_horario != g["sin_horario"]:
        _exigir_horario_coherente(sin_horario, cambios.get("horario"))
    # Las fechas que quedan: lo que no se pide se conserva.
    fecha_inicio = cambios.get("fecha_inicio", g["fecha_inicio"])
    fecha_fin = cambios.get("fecha_fin", g["fecha_fin"])
    _exigir_fechas_coherentes(fecha_inicio, fecha_fin)
    jornada = cambios["jornada"] if "jornada" in cambios else None
    sede = cambios["sede"] if "sede" in cambios else None
    con.execute("""UPDATE grupos SET cupo_total = %s, cupo_libre = %s,
                   jornada = CASE WHEN %s THEN %s ELSE jornada END, sede = CASE WHEN %s THEN %s ELSE sede END,
                   sin_horario = %s, fecha_inicio = %s, fecha_fin = %s, actualizado_en = now() WHERE codigo = %s""",
                (total, libre, "jornada" in cambios, jornada, "sede" in cambios, sede, sin_horario, fecha_inicio, fecha_fin, codigo))
    if sin_horario:
        con.execute("DELETE FROM horarios WHERE grupo = %s", (codigo,))
    elif "horario" in cambios:
        _poner_horario(con, codigo, cambios["horario"])


def borrar_grupo(con, codigo: str, forzar: bool) -> int:
    """Devuelve cuántas inscripciones se borraron junto con el grupo."""
    if not con.execute("SELECT 1 FROM grupos WHERE codigo = %s FOR UPDATE", (codigo,)).fetchone():
        raise ErrorNegocio(Motivo.NO_EXISTE, f"El grupo {codigo} no existe.")
    n = con.execute("SELECT count(*) AS n FROM inscripciones WHERE grupo = %s", (codigo,)).fetchone()["n"]
    if n and not forzar:
        raise ErrorNegocio(Motivo.CONFLICTO, f"El grupo tiene {n} inscripciones. Use ?forzar=true para borrarlo junto con ellas.")
    con.execute("DELETE FROM grupos WHERE codigo = %s", (codigo,))
    return n


def poner_creditos(con, codigo: str, creditos: int) -> None:
    if not con.execute("UPDATE asignaturas SET creditos = %s WHERE codigo = %s", (creditos, codigo)).rowcount:
        raise ErrorNegocio(Motivo.NO_EXISTE, f"La asignatura {codigo} no existe.")


def poner_tope_de_estudiante(con, estudiante: str, max_creditos: int | None) -> None:
    """Fija (o quita, con None) el tope propio. No toca las inscripciones: si queda por debajo de lo ya inscrito, solo impide
    agregar más. El UPDATE bloquea la fila del estudiante, así que se turna con sus inscripciones en curso."""
    if not con.execute("UPDATE estudiantes SET max_creditos = %s WHERE codigo = %s", (max_creditos, estudiante)).rowcount:
        raise ErrorNegocio(Motivo.NO_EXISTE, f"El estudiante {estudiante} no existe.")


def poner_tope_creditos(con, max_creditos: int) -> str:
    activo = periodo_activo(con)
    con.execute("UPDATE periodos SET max_creditos = %s WHERE codigo = %s", (max_creditos, activo["codigo"]))
    return activo["codigo"]
