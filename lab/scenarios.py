"""Pestaña Escenario: genera los datos de una prueba con `bench/generate_scenario.py` y los guarda con su configuración.

La lógica vive aquí (y no en app.py) para poder probarla sin la página.
"""

import contextlib
import io
import json
import re
import sys
import time
from dataclasses import asdict, dataclass, field

import paths

sys.path.insert(0, str(paths.BENCH))
import generate_scenario as gen  # noqa: E402  (bench/ no es un paquete)

DEFAULT_STUDENTS = 29_755       # los del escenario ITM
MAX_STUDENTS = 200_000          # tope para que la generación no tarde minutos ni llene el disco
MAX_PROGRAMS, MAX_SEMESTERS = 60, 14


@dataclass
class ScenarioConfig:
    name: str = ""
    programs: int = gen.PROGRAMS
    semesters: int = gen.SEMESTERS
    students_per_semester: dict = field(default_factory=dict)   # {1: 5000, 2: 4500, ...}
    avoid_share: float = 0.35      # fracción de solicitudes con preferencias "evitar" (avoid)
    regular_share: float = 0.74    # fracción de estudiantes que cursan lo de su semestre
    max_credits: int = 28
    seed: int = 2026
    capacities: str = "30,35,40,45"
    full_share: float = 0.10       # fracción de grupos llenos al inicio
    real_plans: bool = False       # usar las materias y créditos reales de bench/itm/planes.json
    jornada_sede: bool = False     # con real_plans: grupos con jornada y sede y estudiantes que filtran (más realista)


@dataclass
class ScenarioInfo:
    id: str
    path: object
    config: dict
    summary: dict
    created: str

    @property
    def label(self):
        s = self.summary
        return f"{self.id} — {s['students']:,} estudiantes, {s['sections']:,} grupos".replace(",", ".")


PLANS = paths.BENCH / "itm" / "planes.json"


def plans_info():
    """Datos de bench/itm/planes.json para el formulario (None si falta o no se puede leer)."""
    try:
        return gen.plans_info(PLANS)
    except (OSError, ValueError, KeyError):
        return None


def default_semester_counts(semesters, total=DEFAULT_STUDENTS):
    """Reparto inicial: como el escenario ITM, con menos estudiantes en los semestres altos (-7 % por semestre)."""
    weights = {s: 1.0 - 0.07 * (s - 1) for s in range(1, semesters + 1)}
    return gen.semester_plan(total, semesters, weights=weights)


def validate(config):
    """Mensajes de error en español para el formulario (lista vacía = todo bien)."""
    errors = []
    if not 1 <= config.programs <= MAX_PROGRAMS:
        errors.append(f"Programas: entre 1 y {MAX_PROGRAMS}.")
    if not 1 <= config.semesters <= MAX_SEMESTERS:
        errors.append(f"Semestres: entre 1 y {MAX_SEMESTERS}.")
    counts = config.students_per_semester
    if any(not 1 <= s <= config.semesters for s in counts):
        errors.append("Hay estudiantes en un semestre que no existe.")
    if any(v < 0 or v != int(v) for v in counts.values()):
        errors.append("Estudiantes por semestre: números enteros, sin negativos.")
    total = sum(counts.values())
    if total < 1:
        errors.append("Debe haber al menos 1 estudiante.")
    if total > MAX_STUDENTS:
        errors.append(f"Demasiados estudiantes ({total:,.0f}); el tope del laboratorio es {MAX_STUDENTS:,}.".replace(",", "."))
    for label, value in (("preferencias avoid", config.avoid_share), ("estudiantes regulares", config.regular_share),
                         ("grupos llenos", config.full_share)):
        if not 0 <= value <= 1:
            errors.append(f"El porcentaje de {label} debe estar entre 0 y 100.")
    if config.max_credits < 1:
        errors.append("El tope de créditos debe ser al menos 1.")
    if config.jornada_sede and not config.real_plans:
        errors.append("«Con jornada y sede» solo se usa con las materias reales del ITM.")
    if config.real_plans:
        info = plans_info()
        if info is None:
            errors.append("No se pudo leer bench/itm/planes.json (materias reales del ITM).")
        else:
            if config.programs > info["programs_available"]:
                errors.append(f"Con materias reales hay {info['programs_available']} programas distintos; "
                              f"Programas no puede pasar de ese número.")
            if config.semesters > info["max_levels"]:
                errors.append(f"Con materias reales los programas tienen como máximo {info['max_levels']} semestres.")
    try:
        gen.parse_capacities(config.capacities)
    except ValueError as error:
        errors.append(str(error))
    return errors


def slug(text):
    return re.sub(r"[^a-z0-9]+", "-", text.lower()).strip("-")[:30]


def new_id(name, base=None):
    base = base or paths.SCENARIOS
    stem = time.strftime("%Y%m%d-%H%M%S") + (f"-{slug(name)}" if slug(name) else "")
    candidate, n = stem, 1
    while (base / candidate).exists():
        n += 1
        candidate = f"{stem}-{n}"
    return candidate


def generate(config, base=None):
    """Genera el escenario en <base>/<id>/ y devuelve su ScenarioInfo. Lanza ValueError si los datos no sirven."""
    errors = validate(config)
    if errors:
        raise ValueError(" ".join(errors))
    base = base or paths.SCENARIOS
    scenario_id = new_id(config.name, base)
    folder = base / scenario_id
    buffer = io.StringIO()
    with contextlib.redirect_stdout(buffer):
        summary = gen.itm(
            0, config.max_credits, config.seed, 0.005, config.avoid_share, config.regular_share,
            programs=config.programs, semesters=config.semesters,
            semester_counts={int(s): int(n) for s, n in config.students_per_semester.items()},
            capacities=gen.parse_capacities(config.capacities), full_share=config.full_share, out=folder,
            plans=PLANS if config.real_plans else None, jornada_sede=config.jornada_sede and config.real_plans)
    (folder / "scenario.txt").write_text(buffer.getvalue())   # lo copia run-pico.sh a los resultados
    created = time.strftime("%Y-%m-%d %H:%M:%S")
    info = ScenarioInfo(scenario_id, folder, asdict(config), summary, created)
    (folder / "lab.json").write_text(json.dumps(
        {"id": scenario_id, "created": created, "config": info.config, "summary": summary}, indent=2))
    return info


def load(scenario_id, base=None):
    folder = (base or paths.SCENARIOS) / scenario_id
    data = json.loads((folder / "lab.json").read_text())
    # JSON convierte las claves numéricas en texto: se devuelven como enteros.
    for key in ("students_per_semester", "courses_per_student", "groups_per_course"):
        data["summary"][key] = {int(k): v for k, v in data["summary"][key].items()}
    data["config"]["students_per_semester"] = {int(k): v for k, v in data["config"]["students_per_semester"].items()}
    return ScenarioInfo(data["id"], folder, data["config"], data["summary"], data["created"])


def list_scenarios(base=None):
    base = base or paths.SCENARIOS
    if not base.exists():
        return []
    result = []
    for folder in sorted(base.iterdir(), reverse=True):
        if (folder / "lab.json").exists():
            try:
                result.append(load(folder.name, base))
            except (ValueError, KeyError, OSError):
                continue
    return result
