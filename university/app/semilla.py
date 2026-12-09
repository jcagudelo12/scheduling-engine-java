"""Datos de la universidad simulada.

REALES: programas, asignaturas, créditos y planes de estudio (bench/itm/planes.json, información pública del ITM).
INVENTADOS: grupos, horarios, jornada, sede, cupos, estudiantes y sus nombres. Misma semilla, mismos datos.

`generar` no toca la base de datos (devuelve datos puros, fáciles de comparar); `cargar` los escribe."""
import hashlib
import json
import random
import re
import sys
from collections import Counter
from pathlib import Path

PERIODO = "2027-1"
SEDES = ["Fraternidad", "Robledo", "Castilla", "Prado"]   # nombres de sedes del ITM; la asignación de grupos es inventada
NOMBRES = ["Camila", "Juan", "Valentina", "Santiago", "Sofía", "Mateo", "Isabela", "Samuel", "Mariana", "Daniel", "Luisa", "Andrés",
           "Laura", "David", "Paula", "Sebastián", "Daniela", "Felipe", "Manuela", "Nicolás", "Natalia", "Esteban", "Juliana",
           "Alejandro", "Catalina", "Tomás", "Susana", "Julián", "Verónica", "Simón"]
APELLIDOS = ["Gómez", "Rodríguez", "Martínez", "López", "Hernández", "García", "Ramírez", "Torres", "Vargas", "Castaño", "Zapata",
             "Restrepo", "Ospina", "Cardona", "Giraldo", "Montoya", "Arango", "Úsuga", "Henao", "Londoño", "Álvarez", "Mejía",
             "Jaramillo", "Osorio", "Builes", "Correa", "Salazar", "Quintero", "Ríos", "Duque"]


def _bench() -> Path:
    for candidato in (Path(__file__).resolve().parents[2] / "bench", Path("/bench")):
        if (candidato / "generate_scenario.py").exists():
            return candidato
    raise RuntimeError("No encuentro bench/generate_scenario.py (en Docker se monta en /bench).")


def _generador():
    sys.path.insert(0, str(_bench()))
    try:
        import generate_scenario as g
    finally:
        sys.path.pop(0)
    return g


def planes_por_defecto() -> Path:
    return _bench() / "itm" / "planes.json"


def jornada(inicio_min: int) -> str:
    return "mañana" if inicio_min < 12 * 60 else "tarde" if inicio_min < 18 * 60 else "noche"


def _hhmm(minutos: int) -> str:
    return f"{minutos // 60:02d}:{minutos % 60:02d}"


def _nombres_asignaturas(g, data, catalogo) -> dict[str, str]:
    """Nombre legible de cada asignatura: se busca la materia cuyo identificador coincide con el que generó real_catalog."""
    nombres = {}
    programas = g.plan_programs(data)
    for pi, programa in enumerate(programas):
        for nivel in programa["niveles"]:
            ids = catalogo["plan"].get((pi, nivel["nivel"]), [])
            for m in nivel["materias"]:
                if not m["creditos"]:
                    continue
                nombre = g.canonical_name(m["nombre_normalizado"])
                cuerpo = re.escape(g.ascii_slug(nombre, 28))
                patron = re.compile(rf"^(?:{re.escape(g.ascii_slug(programa['slug'], 14))}-)?{cuerpo}(?:-\d+cr)?-[0-9a-f]{{8,}}$")
                for cid in ids:
                    if cid not in nombres and patron.match(cid):
                        nombres[cid] = m["nombre"].strip()
                        break
    for cid in catalogo["courses"]:
        nombres.setdefault(cid, cid.rsplit("-", 1)[0].replace("-", " "))
    return nombres


def generar(semilla: int = 42, estudiantes: int = 2000, planes=None, apertura: bool = False, factor_cupo: float = 1.0) -> dict:
    """`apertura=True` simula el primer minuto de matrícula: todos los grupos con TODO el cupo libre (sin inscripciones
    previas, así `cupo_libre = cupo_total - inscritos` se cumple desde el inicio). `factor_cupo` escala los cupos (0,5 = la mitad:
    más competencia). Con los valores por defecto los datos son idénticos a los de siempre (misma huella)."""
    if estudiantes < 1:
        raise ValueError("debe haber al menos 1 estudiante")
    if factor_cupo <= 0:
        raise ValueError("factor_cupo debe ser mayor que 0")
    g = _generador()
    planes = planes or planes_por_defecto()
    data = g.read_plans(planes)
    programas = g.plan_programs(data)
    cat = g.real_catalog(planes, None, None)
    cursos, plan = cat["courses"], {k: v for k, v in cat["plan"].items() if v}
    nombres = _nombres_asignaturas(g, data, cat)
    rng = random.Random(semilla)

    # Estudiantes: programa y semestre (más en los primeros semestres, como en el escenario de la prueba de carga).
    cohortes = sorted(plan)
    peso_programa = [rng.uniform(0.5, 1.5) for _ in range(len(programas))]
    pesos = [peso_programa[p] * (1.0 - 0.07 * (s - 1)) for p, s in cohortes]
    est, demanda = [], Counter()
    for i in range(estudiantes):
        p, s = rng.choices(cohortes, pesos)[0]
        est.append([f"E{i + 1:06d}", f"{rng.choice(NOMBRES)} {rng.choice(APELLIDOS)} {rng.choice(APELLIDOS)}",
                    programas[p]["slug"], s])
        demanda.update(plan[(p, s)])

    # Grupos: entre 2 y 100 por asignatura según la demanda (como --plans de la prueba de carga).
    grupos = []
    for c in sorted(cursos):
        for n in range(max(2, min(g.MAX_REAL_GROUPS, round(demanda[c] / 38)))):
            cupo = rng.choice(g.CAPACITY)
            libre = 0 if rng.random() < 0.10 else rng.randint(1, cupo)
            if apertura or factor_cupo != 1.0:
                # Después de TODOS los sorteos del generador: así el resto de los datos no cambia con estas opciones.
                cupo = max(1, round(cupo * factor_cupo))
                libre = cupo if apertura else min(libre, cupo)
            inicio = rng.choices(g.STARTS, g.START_WEIGHTS)[0]
            sesiones = 1 if cursos[c] <= 2 else 2
            grupos.append({"codigo": f"{c}-{n:02d}", "asignatura": c, "cupo_total": cupo, "cupo_libre": libre,
                           "jornada": jornada(inicio), "sede": rng.choice(SEDES),
                           "horario": [[d, _hhmm(inicio), _hhmm(inicio + 120)]
                                       for d in sorted(rng.sample(range(1, 7), sesiones))]})
    return {
        "periodo": PERIODO,
        "max_creditos": max(cat["max_level_credits"], 21),
        "programas": [[p["slug"], p["nombre"], p.get("pensum"), p.get("pagina_url")] for p in programas],
        "asignaturas": [[c, nombres[c], cursos[c]] for c in sorted(cursos)],
        "plan": sorted([programas[p]["slug"], s, c] for (p, s), ids in plan.items() for c in ids),
        "grupos": grupos,
        "estudiantes": est,
    }


def huella(datos: dict) -> str:
    """Resumen SHA-256 de los datos: misma semilla y tamaño, misma huella."""
    return hashlib.sha256(json.dumps(datos, sort_keys=True, ensure_ascii=False).encode()).hexdigest()


TABLAS = ["inscripciones", "estudiantes", "horarios", "grupos", "plan_estudios", "asignaturas", "programas", "periodos"]


def esta_vacia(con) -> bool:
    return not any(con.execute(f"SELECT 1 FROM {t} LIMIT 1").fetchone() for t in ("periodos", "asignaturas", "grupos", "estudiantes"))


def vaciar(con) -> None:
    con.execute("TRUNCATE " + ", ".join(TABLAS) + " RESTART IDENTITY CASCADE")


def cargar(con, datos: dict, clave_hash: str) -> dict:
    """Escribe los datos en la base (el llamador confirma la transacción)."""
    cur = con.cursor()
    cur.execute("INSERT INTO periodos (codigo, activo, max_creditos) VALUES (%s, true, %s)", (datos["periodo"], datos["max_creditos"]))
    cur.executemany("INSERT INTO programas (slug, nombre, pensum, fuente_url) VALUES (%s, %s, %s, %s)", datos["programas"])
    cur.executemany("INSERT INTO asignaturas (codigo, nombre, creditos) VALUES (%s, %s, %s)", datos["asignaturas"])
    cur.executemany("INSERT INTO plan_estudios (programa, nivel, asignatura) VALUES (%s, %s, %s)", datos["plan"])
    cur.executemany("INSERT INTO grupos (codigo, asignatura, periodo, cupo_total, cupo_libre, jornada, sede) "
                    "VALUES (%s, %s, %s, %s, %s, %s, %s)",
                    [(x["codigo"], x["asignatura"], datos["periodo"], x["cupo_total"], x["cupo_libre"], x["jornada"], x["sede"])
                     for x in datos["grupos"]])
    cur.executemany("INSERT INTO horarios (grupo, dia, hora_inicio, hora_fin) VALUES (%s, %s, %s, %s)",
                    [(x["codigo"], d, i, f) for x in datos["grupos"] for d, i, f in x["horario"]])
    cur.executemany("INSERT INTO estudiantes (codigo, nombre, programa, semestre, clave_hash) VALUES (%s, %s, %s, %s, %s)",
                    [(*e, clave_hash) for e in datos["estudiantes"]])
    return {k: len(datos[k]) for k in ("programas", "asignaturas", "grupos", "estudiantes")}
