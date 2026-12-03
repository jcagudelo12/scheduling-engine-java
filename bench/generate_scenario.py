#!/usr/bin/env python3
"""Genera los datos de la prueba de carga con semillas fijas, para que todas las corridas
reciban exactamente el mismo catálogo y los mismos estudiantes en el mismo orden.

Perfiles (`--profile`):

- `uniform` (por defecto, el de bench/run.sh): catálogo uniforme y estudiantes con 6 cursos al azar.
  - bench/scenario.json: catálogo del tamaño de una universidad (formato de `fake-institution`).
  - bench/students.json: estudiantes con 6 cursos cada uno, que k6 recorre en orden.
- `itm`: un pico de matrícula parecido al del ITM (docs/calidad/02-supuestos.md, S5 y S7): oferta
  por programa y semestre (las asignaturas de un semestre comparten estudiantes), 2 a 6 grupos por
  asignatura (8 en las más demandadas), franjas de 2 h entre 06:00 y 22:00 de lunes a sábado, y
  estudiantes con 4 o 5 asignaturas en el 70 % de los casos. Además de los dos archivos anteriores
  escribe:
  - bench/alternatives.json: solicitudes de `/alternatives` (selección con un grupo lleno, o que
    se llena en la ráfaga de cupos, y `enrolled`).
  - bench/worst-hot.json: perfiles 7x8 con las asignaturas más demandadas y un `avoid` muy amplio.
  - bench/worst.json: peor caso sintético difícil: 7 asignaturas "W" de 8 grupos que casi no caben
    en el horario (el solver recorre gran parte del árbol); se agregan al catálogo, sin cambiar el resto.
  - bench/drain.txt: grupos populares, en el orden en que `seat-storm` los vacía.

Uso: python3 bench/generate_scenario.py [cursos] [estudiantes] [--profile itm] [--seed n]
(en `itm`, `cursos` se ignora: la cantidad sale de la estructura de programas).

Opciones del perfil `itm` que se manejan desde el formulario del laboratorio (lab/). Sin ninguna de ellas la salida es
byte a byte la de siempre (las cifras publicadas dependen de ella; lo comprueba bench/tests/):

- `--programs N` y `--semesters N`: tamaño de la estructura académica (por defecto 24 y 9).
- `--semester-students "1:5000,2:4500,..."`: estudiantes exactos por semestre (el total sale de la suma).
- `--semester-weights "1:10,2:9,..."`: pesos relativos por semestre; el total sale de `estudiantes`.
- `--capacities "30,35,40,45"` (cupo posible de cada grupo) y `--full-share 0.10` (fracción de grupos llenos al inicio).
- `--out-dir DIR`: dónde escribir los archivos (por defecto, la carpeta bench/).

Materias reales (opcional, solo con `--profile itm`): `--plans bench/itm/planes.json` reemplaza las asignaturas
inventadas por las **materias y créditos reales** de los planes de estudio del ITM (los produce bench/itm/import_planes.py).
Los grupos, horarios, cupos y estudiantes siguen siendo sintéticos. Con `--plans`, `--programs` elige los primeros N
programas validados (por defecto, todos) y `--semesters` limita los niveles (por defecto, el mayor que haya). Ver
bench/README.md. Sin `--plans` la salida es byte a byte la de siempre.
"""

import argparse
import hashlib
import json
import random
import re
import unicodedata
from collections import Counter
from pathlib import Path

OUT = Path(__file__).parent
DAYS = ["monday", "tuesday", "wednesday", "thursday", "friday", "saturday"]
STARTS = [6 * 60 + 120 * i for i in range(8)]  # bloques de 2 h entre 06:00 y 22:00


def hhmm(minutes):
    return f"{minutes // 60:02d}:{minutes % 60:02d}"


def write(out, name, data):
    (out / name).write_text(json.dumps(data))


# ---------------------------------------------------------------------------------------------
# Perfil uniforme (el original de bench/run.sh; no cambiar el orden de uso de los generadores)
# ---------------------------------------------------------------------------------------------

def uniform(courses_n, students_n, max_credits, out=OUT):
    out = Path(out)
    out.mkdir(parents=True, exist_ok=True)
    sections_per_course = 5
    courses_per_student = 6
    credits_options = [2, 3, 4]
    catalog_rng = random.Random(42)
    # Generador aparte para no alterar los grupos generados antes de que existieran los créditos.
    credits_rng = random.Random(99)
    courses = [{"id": f"C{c:04d}", "credits": credits_rng.choice(credits_options)} for c in range(courses_n)]
    sections = []
    for c in range(courses_n):
        for s in range(sections_per_course):
            days = catalog_rng.sample(DAYS, 2)  # dos sesiones semanales
            start = catalog_rng.choice(STARTS)
            capacity = catalog_rng.choice([25, 30, 35, 40])
            sections.append({
                "id": f"C{c:04d}-{s:02d}",
                "course": f"C{c:04d}",
                "capacity": capacity,
                # Alrededor del 10 % de los grupos ya están llenos.
                "available": 0 if catalog_rng.random() < 0.1 else catalog_rng.randint(1, capacity),
                "slots": [{"day": d, "start": hhmm(start), "end": hhmm(start + 120)} for d in days],
            })

    students_rng = random.Random(7)
    students = [
        {
            "student_id": f"est-{i:05d}",
            "eligible_courses": [f"C{c:04d}" for c in students_rng.sample(range(courses_n), courses_per_student)],
        }
        for i in range(students_n)
    ]
    write(out, "scenario.json", {"catalog_seq": 1, "max_credits": max_credits, "courses": courses, "students": [],
                                 "sections": sections})
    write(out, "students.json", students)
    print(f"{len(sections)} grupos de {courses_n} cursos; {len(students)} estudiantes")


# ---------------------------------------------------------------------------------------------
# Perfil ITM
# ---------------------------------------------------------------------------------------------

PROGRAMS = 24
SEMESTERS = 9
SERVICE_PER_SEMESTER = 14           # asignaturas de servicio (cálculo, física...) compartidas entre programas
SERVICE_SEMESTERS = 4               # solo en los primeros semestres
# Distribución de asignaturas por estudiante: 1–3 → 7 %, 4–5 → 70 %, 6–7 → 18,5 %, 8 → 4,5 %.
COURSE_COUNT = [(1, 0.023), (2, 0.023), (3, 0.024), (4, 0.28), (5, 0.42), (6, 0.12), (7, 0.065), (8, 0.045)]
START_WEIGHTS = [0.10, 0.14, 0.14, 0.10, 0.12, 0.14, 0.14, 0.12]   # 06:00 … 20:00
CAPACITY = [30, 35, 40, 45]
# Preferencias de jornada: ventanas (día, inicio, fin) en minutos, por patrón.
AVOID_PATTERNS = {
    "madrugada": [(d, 360, 480) for d in DAYS],
    "noche": [(d, 1080, 1320) for d in DAYS[:5]],
    "sabado": [("saturday", 360, 1320)],
    "manana": [(d, 360, 720) for d in DAYS[:5]],
    "tarde": [(d, 840, 1080) for d in DAYS[:5]],
}
ADVERSARIAL_CELLS = 14   # celdas del tablero del peor caso difícil
HOT_COURSES = 35        # las más demandadas llevan 8 grupos (peor caso 7 × 8, S7)
DRAIN_SECTIONS = 1500


def weighted(rng, options):
    r, acc = rng.random(), 0.0
    for value, weight in options:
        acc += weight
        if r < acc:
            return value
    return options[-1][0]


def parse_pairs(text, what):
    """`"1:5000,2:4500"` → {1: 5000.0, 2: 4500.0} (semestre → número)."""
    result = {}
    for part in str(text).split(","):
        if not part.strip():
            continue
        try:
            key, value = part.split(":")
            key, value = int(key), float(value)
        except ValueError:
            raise ValueError(f"{what}: «{part.strip()}» no tiene el formato semestre:número (por ejemplo 1:5000)") from None
        if key in result:
            raise ValueError(f"{what}: el semestre {key} aparece dos veces")
        result[key] = value
    if not result:
        raise ValueError(f"{what}: está vacío")
    return result


def parse_capacities(text):
    try:
        values = [int(x) for x in str(text).split(",") if x.strip()]
    except ValueError:
        raise ValueError("cupos: use números enteros separados por comas, por ejemplo 30,35,40,45") from None
    if not values or any(v < 1 for v in values):
        raise ValueError("cupos: indique al menos un cupo mayor que 0")
    return values


def semester_plan(students_n, semesters, counts=None, weights=None):
    """Estudiantes por semestre {1: n1, ..., semesters: nk} (con ceros), o None si no se pidió una distribución.

    `counts` son cifras exactas (el total es su suma); `weights` son pesos relativos que se reparten entre
    `students_n` por el método del mayor resto (siempre suman exactamente `students_n`)."""
    if counts is not None and weights is not None:
        raise ValueError("use la distribución por semestre como cifras exactas o como pesos, no las dos")
    spec = counts if counts is not None else weights
    if spec is None:
        return None
    for key, value in spec.items():
        if not 1 <= key <= semesters:
            raise ValueError(f"el semestre {key} no existe: hay {semesters} semestres")
        if value < 0:
            raise ValueError(f"el semestre {key} tiene un valor negativo")
    if counts is not None:
        if any(float(value) != int(value) for value in counts.values()):
            raise ValueError("estudiantes por semestre: use números enteros")
        return {s: int(counts.get(s, 0)) for s in range(1, semesters + 1)}
    total_weight = sum(weights.values())
    if total_weight <= 0:
        raise ValueError("los pesos por semestre suman 0")
    raw = {s: students_n * weights.get(s, 0) / total_weight for s in range(1, semesters + 1)}
    plan = {s: int(raw[s]) for s in raw}
    leftover = students_n - sum(plan.values())
    for s in sorted(raw, key=lambda k: (-(raw[k] - plan[k]), k))[:leftover]:
        plan[s] += 1
    return plan


# ---------------------------------------------------------------------------------------------
# Materias reales del ITM (opcional: `--plans`). Nada de esto se usa sin esa opción.
# ---------------------------------------------------------------------------------------------

DEFAULT_PLANS = Path(__file__).parent / "itm" / "planes.json"
# Casillas genéricas que cada programa tiene por su cuenta (no se comparten entre programas ni entre niveles).
PLACEHOLDER = re.compile(r"electiv|optativ|trabajo de grado|practica|seminario de investigacion")
KEEP_LETTERS = {"i", "v"}           # números romanos; las demás letras sueltas al final son marcas del PDF
MAX_REAL_GROUPS = 100               # tope de grupos por asignatura compartida (en el perfil sintético es 6, o 8 las más pedidas)


def canonical_name(normalized):
    """Quita las marcas que el PDF pega al nombre (`matematicas basicas p`, `ingles i enx12`, `electiva i codigo creditos`)
    para que la misma materia de dos programas coincida."""
    tokens = normalized.split()
    while tokens and tokens[0].isdigit():
        tokens.pop(0)
    while len(tokens) > 1 and (any(ch.isdigit() for ch in tokens[-1]) or tokens[-1] in {"codigo", "creditos", "prerrequisito"}
                               or (len(tokens[-1]) == 1 and tokens[-1] not in KEEP_LETTERS)):
        tokens.pop()
    return " ".join(tokens)


def ascii_slug(text, limit):
    text = unicodedata.normalize("NFKD", text).encode("ascii", "ignore").decode()
    return re.sub(r"[^a-z0-9]+", "-", text.lower()).strip("-")[:limit].strip("-") or "x"


def read_plans(path):
    data = json.loads(Path(path).read_text(encoding="utf-8"))
    if "programas" not in data:
        raise ValueError(f"{path}: no parece un planes.json (falta «programas»)")
    return data


def plan_programs(data):
    """Programas validados, sin repetir los que comparten malla (se queda la ingeniería; el resto de la familia se omite),
    en orden alfabético de slug."""
    valid = {p["slug"]: p for p in data["programas"] if p.get("validado")}
    skipped, kept = set(), []
    for slug in sorted(valid):
        if slug in skipped:
            continue
        family = sorted({slug, *[o for o in valid[slug].get("comparte_malla_con", []) if o in valid]},
                        key=lambda x: (not x.startswith("ingenieria"), x))
        keeper = family[0]
        skipped.update(family)
        kept.append(keeper)
    return [valid[slug] for slug in sorted(kept)]


def plans_info(path=DEFAULT_PLANS):
    """Datos para validar y mostrar: programas disponibles, mayor número de niveles, fecha y conteo de validados."""
    data = read_plans(path)
    programs = plan_programs(data)
    return {"programs_available": len(programs), "max_levels": max(len(p["niveles"]) for p in programs),
            "generated": data.get("generado"), "validated": sum(1 for p in data["programas"] if p.get("validado")),
            "total": len(data["programas"]), "duplicates_skipped": sum(1 for p in data["programas"] if p.get("validado"))
            - len(programs)}


def real_catalog(path, programs, semesters):
    """Asignaturas reales: `courses` {id: créditos}, `plan` {(programa, nivel): [ids]} y estadísticas.

    Una asignatura es una por nombre normalizado y créditos, compartida entre programas; las casillas genéricas
    (electivas, optativas, trabajo de grado, práctica, seminario de investigación) son de un solo programa y nivel.
    Se omiten las casillas sin créditos y las materias propedéuticas."""
    data = read_plans(path)
    selected = plan_programs(data)
    if programs is not None:
        if programs > len(selected):
            raise ValueError(f"--programs {programs}: con --plans solo hay {len(selected)} programas validados distintos")
        selected = selected[:programs]
    levels = max(len(p["niveles"]) for p in selected)
    if semesters is None:
        semesters = levels
    elif semesters > levels:
        raise ValueError(f"--semesters {semesters}: los programas elegidos tienen como máximo {levels} niveles")
    # nombres con créditos distintos entre programas: se separan en asignaturas distintas
    seen = {}
    for p in selected:
        for n in p["niveles"][:semesters]:
            for m in n["materias"]:
                name = canonical_name(m["nombre_normalizado"])
                if m["creditos"] and not PLACEHOLDER.search(name):
                    seen.setdefault(name, set()).add(m["creditos"])
    conflicts = {name for name, credits in seen.items() if len(credits) > 1}
    courses, plan, owners, by_key = {}, {}, {}, {}
    taken = {}

    def course_id(key, label, credits, program_slug):
        if key in by_key:
            return by_key[key]
        stem = ascii_slug(label, 28) + (f"-{credits}cr" if label in conflicts else "")
        if program_slug:
            stem = ascii_slug(program_slug, 14) + "-" + stem
        digest = hashlib.sha1(key.encode()).hexdigest()
        for size in range(8, 41, 2):
            cid = f"{stem}-{digest[:size]}"
            if cid not in taken:
                break
        taken[cid] = key
        by_key[key] = cid
        courses[cid] = credits
        owners[cid] = set()
        return cid

    for pi, p in enumerate(selected):
        for n in p["niveles"][:semesters]:
            ids = []
            for m in n["materias"]:
                if not m["creditos"]:
                    continue
                name = canonical_name(m["nombre_normalizado"])
                if PLACEHOLDER.search(name):
                    cid = course_id(f"{p['slug']}|{n['nivel']}|{name}", name, m["creditos"], p["slug"])
                else:
                    cid = course_id(f"{name}|{m['creditos'] if name in conflicts else ''}", name, m["creditos"], None)
                if cid not in ids:
                    ids.append(cid)
                    owners[cid].add(pi)
            plan[(pi, n["nivel"])] = ids
    shared = sum(1 for o in owners.values() if len(o) > 1)
    return {"courses": courses, "plan": plan, "semesters": semesters, "programs": len(selected),
            "program_slugs": [p["slug"] for p in selected],
            "levels": {pi: len([k for k in plan if k[0] == pi]) for pi in range(len(selected))},
            "shared": shared, "specific": len(courses) - shared, "credit_conflicts": len(conflicts),
            "max_level_credits": max((sum(courses[c] for c in ids) for ids in plan.values()), default=0),
            "info": {"generated": data.get("generado"), "validated": sum(1 for q in data["programas"] if q.get("validado")),
                     "total": len(data["programas"])}}


def fit_credits(chosen, courses, limit):
    """Quita (en orden) las asignaturas que harían pasar el tope de créditos; así ningún pedido recibe 422."""
    kept, total = [], 0
    for c in chosen:
        if total + courses[c] <= limit:
            kept.append(c)
            total += courses[c]
    return kept


def itm(students_n, max_credits, seed, worst_share, avoid_share, regular_share, *, programs=PROGRAMS,
        semesters=SEMESTERS, semester_counts=None, semester_weights=None, capacities=None, full_share=0.10,
        out=OUT, plans=None):
    """Escribe los archivos del perfil itm en `out` y devuelve un resumen (dict). Con los valores por defecto,
    los archivos y lo que imprime son exactamente los de siempre.

    `plans` (ruta de bench/itm/planes.json): usa las materias y créditos reales del ITM; entonces `programs` y
    `semesters` pueden ser None (todos los programas validados; el mayor número de niveles)."""
    out = Path(out)
    capacities = list(capacities) if capacities else CAPACITY
    real = None
    if plans is not None:
        real = real_catalog(plans, programs, semesters)
        programs, semesters = real["programs"], real["semesters"]
        # El tope sube al mayor nivel real y a los 21 créditos del peor caso sintético (7 asignaturas «W» de 3 créditos).
        max_credits = max(max_credits, real["max_level_credits"], 21)
    if programs < 1 or semesters < 1:
        raise ValueError("debe haber al menos 1 programa y 1 semestre")
    for name, share in (("worst_share", worst_share), ("avoid_share", avoid_share),
                        ("regular_share", regular_share), ("full_share", full_share)):
        if not 0 <= share <= 1:
            raise ValueError(f"{name} debe estar entre 0 y 1")
    if max_credits < 1:
        raise ValueError("el tope de créditos debe ser al menos 1")
    plan_by_semester = semester_plan(students_n, semesters, semester_counts, semester_weights)
    if plan_by_semester is not None:
        students_n = sum(plan_by_semester.values())
    if students_n < 1:
        raise ValueError("debe haber al menos 1 estudiante")
    out.mkdir(parents=True, exist_ok=True)
    rng = random.Random(seed)
    courses = {}                    # id → créditos
    plan = {}                       # (programa, semestre) → asignaturas del plan
    next_id = 0

    def new_course():
        nonlocal next_id
        cid = f"C{next_id:04d}"
        next_id += 1
        courses[cid] = rng.choices([2, 3, 4], [0.30, 0.45, 0.25])[0]
        return cid

    if real is None:
        service = {s: [new_course() for _ in range(SERVICE_PER_SEMESTER)]
                   for s in range(1, min(SERVICE_SEMESTERS, semesters) + 1)}
        for p in range(programs):
            for s in range(1, semesters + 1):
                size = rng.choice([5, 5, 6])
                shared = rng.sample(service[s], 2) if s in service else []
                plan[(p, s)] = shared + [new_course() for _ in range(size - len(shared))]
    else:
        courses.update(real["courses"])
        plan = {k: v for k, v in real["plan"].items() if v}   # niveles sin asignaturas con créditos no tienen estudiantes

    # Estudiantes: programa y semestre (más estudiantes en los primeros semestres).
    cohorts = [(p, s) for p in range(programs) for s in range(1, semesters + 1) if (p, s) in plan]
    program_weight = [rng.uniform(0.5, 1.5) for _ in range(programs)]
    cohort_weight = [program_weight[p] * (1.0 - 0.07 * (s - 1)) for p, s in cohorts]
    # Con una distribución por semestre pedida, el semestre de cada estudiante sale de ella y solo el programa se sortea.
    semester_of = ([s for s in range(1, semesters + 1) for _ in range(plan_by_semester[s])]
                   if plan_by_semester is not None else None)
    demand = Counter()
    students = []
    shares_4plus = 0
    per_semester = Counter()
    for i in range(students_n):
        if semester_of is None:
            p, s = rng.choices(cohorts, cohort_weight)[0]
        else:
            s = semester_of[i]
            if real is None:
                p = rng.choices(range(programs), program_weight)[0]
            else:  # solo los programas que tienen ese nivel
                with_level = [q for q in range(programs) if (q, s) in plan]
                p = rng.choices(with_level, [program_weight[q] for q in with_level])[0]
        per_semester[s] += 1
        n = weighted(rng, COURSE_COUNT)
        own = plan[(p, s)]
        if rng.random() < regular_share:
            chosen = rng.sample(own, min(n, len(own)))
            extra = n - len(chosen)
            if extra > 0:  # materias repetidas de semestres anteriores
                pool = [c for t in range(max(1, s - 2), s) for c in plan.get((p, t), [])] or \
                       [c for t in range(s + 1, min(semesters, s + 2) + 1) for c in plan.get((p, t), [])]
                chosen += rng.sample(pool, min(extra, len(pool)))
        else:  # irregular: mezcla semestres cercanos de su programa
            pool = [c for t in range(max(1, s - 2), min(semesters, s + 2) + 1) for c in plan.get((p, t), [])]
            chosen = rng.sample(pool, min(n, len(pool)))
        if real is not None:
            chosen = fit_credits(list(dict.fromkeys(chosen)), courses, max_credits)
        if len(set(chosen) & set(own)) >= 4:
            shares_4plus += 1
        demand.update(chosen)
        students.append({"student_id": f"est-{i:05d}", "eligible_courses": sorted(chosen)})
    rng.shuffle(students)  # llegada: no por cohorte

    # Grupos: 2–6 según la demanda; los HOT_COURSES más demandados, 8.
    ranked = [c for c, _ in demand.most_common()]
    hot = set(ranked[:HOT_COURSES])
    sections, by_course = [], {}
    for c in courses:
        if c in hot:
            groups = 8
        else:
            groups = max(2, min(6, round(demand[c] / 38)))
        if real is not None:   # las asignaturas compartidas suman la demanda de varios programas: más grupos
            groups = max(2, min(MAX_REAL_GROUPS, round(demand[c] / 38)))
            groups = max(8, groups) if c in hot else groups
        credits = courses[c]
        by_course[c] = []
        for g in range(groups):
            sessions = 1 if credits <= 2 else 2
            start = rng.choices(STARTS, START_WEIGHTS)[0]
            capacity = rng.choice(capacities)
            by_course[c].append({
                "id": f"{c}-{g:02d}",
                "course": c,
                "capacity": capacity,
                "available": 0 if rng.random() < full_share else rng.randint(1, capacity),
                "slots": [{"day": d, "start": hhmm(start), "end": hhmm(start + 120)}
                          for d in rng.sample(DAYS, sessions)],
            })
        sections.extend(by_course[c])
    full = {s["id"] for s in sections if s["available"] == 0}

    def avoid_for(student_index):
        windows = []
        for name in rng.sample(sorted(AVOID_PATTERNS), rng.choice([1, 1, 2])):
            windows += [{"day": d, "start_minute": a, "end_minute": b} for d, a, b in AVOID_PATTERNS[name]]
        return windows

    # Mezcla de /combinations: ~35 % con avoid y una fracción de perfiles peor caso 7 × 8.
    hot_list = sorted(hot)
    worst_n = int(students_n * worst_share)

    def worst(i):
        if real is None:
            picked = rng.sample(hot_list, min(7, len(hot_list)))
        else:  # 7 de las más demandadas que quepan en el tope de créditos
            picked = fit_credits(rng.sample(hot_list, len(hot_list)), courses, max_credits)[:7]
        return {"student_id": f"wc-{i:05d}", "eligible_courses": sorted(picked), "avoid": avoid_for(i)}

    mix = []
    for i, st in enumerate(students):
        body = dict(st)
        if rng.random() < avoid_share:
            body["avoid"] = avoid_for(i)
        mix.append(body)
    for j in range(worst_n):  # reemplaza a estudiantes repartidos de forma pareja
        mix[(j * students_n) // max(1, worst_n)] = worst(j)
    # worst.json: los mismos perfiles 7x8, pero con un `avoid` tan amplio (mañanas, noches y sábado) que casi
    # ninguna combinación llega a penalización 0 y la poda por costo casi no corta el árbol.
    broad = []
    for name in ("manana", "noche", "sabado"):
        broad += [{"day": d, "start_minute": a, "end_minute": b} for d, a, b in AVOID_PATTERNS[name]]
    worst_cases = [dict(worst(i), avoid=broad) for i in range(2000)]

    # Ráfaga de cupos: grupos con cupo de las asignaturas más demandadas, intercaladas.
    drain, per_course = [], {}
    for c in ranked:
        open_sections = [s["id"] for s in by_course[c] if s["id"] not in full]
        rng.shuffle(open_sections)
        per_course[c] = open_sections
    for round_ in range(8):
        for c in ranked:
            if round_ < len(per_course[c]):
                drain.append(per_course[c][round_])
    drain = drain[:DRAIN_SECTIONS]
    drain_set = set(drain)

    # /alternatives: selección con un grupo lleno (o que se llenará) y alguno ya inscrito.
    alternatives = []
    for st in students:
        if len(alternatives) >= 5000:
            break
        selection = {c: rng.choice(by_course[c])["id"] for c in st["eligible_courses"]}
        flagged = [c for c, g in selection.items() if g in full or g in drain_set]
        if not flagged:
            candidates = [c for c in st["eligible_courses"] if any(s["id"] in full or s["id"] in drain_set
                                                                   for s in by_course[c])]
            if not candidates:
                continue
            c = rng.choice(candidates)
            selection[c] = rng.choice([s["id"] for s in by_course[c] if s["id"] in full or s["id"] in drain_set])
            flagged = [c]
        others = [g for c, g in selection.items() if c not in flagged and g not in full]
        enrolled = rng.sample(others, min(len(others), rng.choice([1, 1, 2]))) if others else []
        body = {"student_id": st["student_id"], "eligible_courses": st["eligible_courses"],
                "selection": selection, "enrolled": enrolled}
        if rng.random() < avoid_share:
            body["avoid"] = avoid_for(0)
        alternatives.append(body)

    # Peor caso difícil de verdad: 7 asignaturas "W" de 8 grupos con dos sesiones cada una, todas en un
    # tablero de pocas celdas (día, bloque). Hay 14 sesiones por combinación y solo `cells` celdas libres,
    # así que casi ninguna combinación cabe: el solver recorre gran parte del árbol (generador aparte,
    # para no alterar el resto de los datos).
    write(out, "worst-hot.json", worst_cases)
    wrng = random.Random(seed + 1)
    board = [(d, STARTS[b]) for b in range(4) for d in DAYS[:4]]   # 16 celdas: lunes a jueves, 06:00 a 14:00
    board = board[:ADVERSARIAL_CELLS]
    w_courses = []
    for w in range(7):
        cid = f"W{w:03d}"
        courses[cid] = 3
        w_courses.append(cid)
        for g in range(8):
            cells = wrng.sample(board, 2)
            sections.append({
                "id": f"{cid}-{g:02d}", "course": cid, "capacity": 40, "available": 20,
                "slots": [{"day": d, "start": hhmm(st), "end": hhmm(st + 120)} for d, st in cells],
            })
    worst_cases = [{"student_id": f"wc-{i:05d}", "eligible_courses": w_courses, "avoid": broad}
                   for i in range(2000)]

    catalog = {"catalog_seq": 1, "max_credits": max_credits,
               "courses": [{"id": c, "credits": cr} for c, cr in courses.items()],
               "students": [], "sections": sections}
    write(out, "scenario.json", catalog)
    write(out, "students.json", mix)
    write(out, "alternatives.json", alternatives)
    write(out, "worst.json", worst_cases)
    (out / "drain.txt").write_text("\n".join(drain) + "\n")

    counts = Counter(len(s["eligible_courses"]) for s in students)
    groups = Counter(len(v) for v in by_course.values())
    total_credits_over = sum(1 for s in students if sum(courses[c] for c in s["eligible_courses"]) > max_credits)
    full_pct = sum(1 for s in sections if s["id"] in full) / len(sections)
    print(f"{len(courses)} asignaturas en {programs} programas x {semesters} semestres; {len(sections)} grupos "
          f"({full_pct:.1%} llenos al inicio)")
    print("grupos por asignatura: " + ", ".join(f"{k}: {v}" for k, v in sorted(groups.items())))
    print(f"{students_n} estudiantes; asignaturas por estudiante: "
          + ", ".join(f"{k}: {counts[k] / students_n:.1%}" for k in sorted(counts)))
    print(f"S5: {shares_4plus / students_n:.1%} de los estudiantes comparten 4+ materias con su cohorte "
          f"(programa y semestre)")
    print(f"/combinations: {len(mix)} solicitudes, {sum(1 for m in mix if 'avoid' in m) / len(mix):.1%} con avoid, "
          f"{worst_n} de peor caso 7x8; /alternatives: {len(alternatives)}; peor caso: {len(worst_cases)}; "
          f"grupos a vaciar: {len(drain)}")
    print(f"estudiantes sobre el tope de {max_credits} créditos (422): {total_credits_over / students_n:.2%}")
    if plan_by_semester is not None:
        print("estudiantes por semestre: " + ", ".join(f"{s}: {per_semester[s]}" for s in range(1, semesters + 1)))
    if real is not None:
        print(f"materias reales del ITM ({Path(plans).name}, generado {real['info']['generated']}; "
              f"{real['info']['validated']} de {real['info']['total']} programas validados): {programs} programas "
              f"(los que comparten malla cuentan una vez), {real['shared']} asignaturas compartidas entre programas y "
              f"{real['specific']} propias de un programa, {real['credit_conflicts']} nombres con créditos distintos "
              f"entre programas (separados)")
        print(f"tope de créditos: {max_credits} (mayor suma de créditos de un nivel real: {real['max_level_credits']}; el peor caso sintético pide 21); "
              f"los grupos, horarios, cupos y estudiantes son sintéticos")
    summary = {
        "programs": programs, "semesters": semesters, "courses": len(courses), "sections": len(sections),
        "students": students_n, "full_sections": sum(1 for s in sections if s["id"] in full),
        "full_share": full_pct, "students_per_semester": {s: per_semester[s] for s in range(1, semesters + 1)},
        "courses_per_student": {k: counts[k] for k in sorted(counts)},
        "groups_per_course": {k: v for k, v in sorted(groups.items())},
        "alternatives": len(alternatives), "drain_sections": len(drain),
        "share_4plus": shares_4plus / students_n, "over_credit_cap": total_credits_over / students_n,
    }
    if real is not None:
        summary["real_plans"] = {
            "source": Path(plans).name, "generated": real["info"]["generated"], "validated": real["info"]["validated"],
            "total": real["info"]["total"], "shared_courses": real["shared"], "specific_courses": real["specific"],
            "credit_conflicts": real["credit_conflicts"], "max_level_credits": real["max_level_credits"],
            "max_credits": max_credits}
    return summary


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("courses", nargs="?", type=int, default=None)
    parser.add_argument("students", nargs="?", type=int, default=None)
    parser.add_argument("--profile", choices=["uniform", "itm"], default="uniform")
    parser.add_argument("--seed", type=int, default=None, help="semilla del perfil itm (por defecto 2026)")
    parser.add_argument("--max-credits", type=int, default=None)
    parser.add_argument("--worst-share", type=float, default=0.005, help="itm: fracción de peor caso en students.json")
    parser.add_argument("--avoid-share", type=float, default=0.35, help="itm: fracción de solicitudes con avoid")
    parser.add_argument("--regular-share", type=float, default=0.74,
                        help="itm: fracción de estudiantes que cursan lo de su semestre (S5)")
    parser.add_argument("--programs", type=int, default=None,
                        help=f"itm: número de programas ({PROGRAMS}; con --plans, los primeros N validados, por defecto todos)")
    parser.add_argument("--semesters", type=int, default=None,
                        help=f"itm: número de semestres ({SEMESTERS}; con --plans, el mayor nivel de los programas)")
    parser.add_argument("--plans", type=Path, default=None, metavar="bench/itm/planes.json",
                        help="itm: usar las materias y créditos reales del ITM de este planes.json")
    parser.add_argument("--semester-students", default=None, metavar="1:N,2:N,...",
                        help="itm: estudiantes exactos por semestre; el total sale de la suma")
    parser.add_argument("--semester-weights", default=None, metavar="1:P,2:P,...",
                        help="itm: pesos relativos por semestre; el total sale de `estudiantes`")
    parser.add_argument("--capacities", default=None, metavar="30,35,40,45", help="itm: cupos posibles de un grupo")
    parser.add_argument("--full-share", type=float, default=0.10, help="itm: fracción de grupos llenos al inicio (0,10)")
    parser.add_argument("--out-dir", type=Path, default=OUT, help="carpeta de salida (por defecto, bench/)")
    args = parser.parse_args()
    if args.profile == "itm":
        try:
            counts = parse_pairs(args.semester_students, "--semester-students") if args.semester_students else None
            weights = parse_pairs(args.semester_weights, "--semester-weights") if args.semester_weights else None
            capacities = parse_capacities(args.capacities) if args.capacities else None
            if counts is not None and args.students and args.students != sum(counts.values()):
                raise ValueError(f"estudiantes ({args.students}) no coincide con la suma de --semester-students "
                                 f"({sum(counts.values()):.0f}); omita uno de los dos")
            # Tope alto a propósito: la prueba mide la búsqueda; solo ~1 % de los perfiles lo supera (422).
            programs, semesters = args.programs, args.semesters
            if args.plans is None:   # sin --plans, los valores de siempre
                programs = PROGRAMS if programs is None else programs
                semesters = SEMESTERS if semesters is None else semesters
            itm(args.students or 29_755, args.max_credits or 28, args.seed if args.seed is not None else 2026,
                args.worst_share, args.avoid_share, args.regular_share, programs=programs,
                semesters=semesters, semester_counts=counts, semester_weights=weights,
                capacities=capacities, full_share=args.full_share, out=args.out_dir, plans=args.plans)
        except ValueError as error:
            parser.error(str(error))
    else:
        if args.plans is not None:
            parser.error("--plans solo se usa con --profile itm")
        # Tope del periodo: 6 cursos de 4 créditos suman 24, así que ningún estudiante generado lo
        # supera y la prueba de carga mide la búsqueda, no el rechazo por créditos.
        uniform(args.courses if args.courses is not None else 1000,
                args.students if args.students is not None else 50_000, args.max_credits or 24, args.out_dir)
