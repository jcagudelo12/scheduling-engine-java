"""Pestaña Experimento: lanza el experimento de la tesis (flujo reactivo A frente a asistido B), lo vigila y lee sus
resultados. Sin Streamlit: se prueba en lab/tests/test_experiments.py.

El experimento es el comando `java -jar simulation/target/sched-simulation.jar experiment ...` (ver docs/simulador.md).
Corre como proceso aparte, en su propio grupo de procesos (a través de lab/run-experiment.sh), y todo su estado queda
en disco (<corrida>/run.json y log.txt): la página puede recargarse sin perder la corrida. Una corrida a la vez, y
tampoco a la vez que una prueba de carga (ver `blocking_reason`).

VARIANTE: por defecto los semestres de los estudiantes salen de la distribución de la consulta (la de la tesis). El
laboratorio permite reemplazarla (`population.semesterWeights`); esas corridas se marcan como VARIANTE y no son
resultados de la tesis.
"""

import csv
import json
import os
import re
import signal
import subprocess
import threading
import time
from dataclasses import asdict, dataclass

import pandas as pd

import paths
import runner

SEMESTERS = 10                      # el simulador genera planes de estudio de 10 semestres
MAX_PROFILES = 20_000
MAX_SEED = 2**31 - 1
TIME_MODES = ("zero", "measured")
EXPERIMENT_KEYS = {"seed", "profiles", "calibrationFile", "offer", "population", "arrivals", "platform", "engine",
                   "times", "behavior"}
FINISHED_CODES = (0, 3)             # 3 = terminó, pero falló la condición de diseño (Rtraslape en B distinto de 0)
STATUS_TEXT = {"running": "En marcha", "finished": "Terminada", "stopped": "Detenida por ti",
               "failed": "Falló", "interrupted": "Interrumpida (el laboratorio se reinició)"}

_lock = threading.Lock()
_children = {}                      # id de corrida → Popen


@dataclass
class ExperimentRunConfig:
    base: str = "calibrated.json"           # configuración base, dentro de simulation/experiments/
    profiles: int = 500
    seed: int = 42
    time_mode: str = "zero"                 # zero = reproducible; measured = tiempo real del solver (como la tesis)
    analyze: bool = True
    semester_weights: list | None = None    # None = distribución calibrada (la de la tesis); lista de 10 = VARIANTE


# --------------------------------------------------------------------------------------------- configuraciones base

def list_base_configs():
    """Nombres de los JSON de simulation/experiments/ que son configuraciones del experimento.

    `calibration.json` (el informe de la calibración) y similares tienen otras claves y el simulador los rechazaría."""
    names = []
    for f in sorted(paths.EXPERIMENT_CONFIGS.glob("*.json")):
        try:
            data = json.loads(f.read_text())
        except (ValueError, OSError):
            continue
        if isinstance(data, dict) and data and set(data) <= EXPERIMENT_KEYS:
            names.append(f.name)
    return names


def read_base(name):
    return json.loads((paths.EXPERIMENT_CONFIGS / name).read_text())


def calibrated_semester_weights(base_name="calibrated.json"):
    """Distribución de semestres de la consulta (A4) como porcentaje por semestre 1..10 (suman 100).

    La consulta da rangos ("1-2": 21,5 %, "7 o más" = 7-10: 50,4 %...) y el simulador reparte cada rango de forma
    uniforme entre sus semestres; aquí se hace la misma cuenta. Usa el archivo de calibración de la configuración
    base si lo trae (`calibrationFile`); si no, el de la consulta que viene en el jar."""
    calibration_file = ""
    try:
        calibration_file = read_base(base_name).get("calibrationFile") or ""
    except (OSError, ValueError):
        pass
    source = paths.REPO / calibration_file if calibration_file else paths.SURVEY
    categories = json.loads(source.read_text())["semestre"]["categorias"]
    weights = [0.0] * SEMESTERS
    for c in categories:
        span = range(c["min"], c["max"] + 1)
        for s in span:
            weights[s - 1] += c["porcentaje"] / len(span)
    total = sum(weights)
    return [100.0 * w / total for w in weights]


# --------------------------------------------------------------------------------------------- validar y generar la config

def is_variant(config):
    return config.semester_weights is not None


def validate(config):
    errors = []
    if config.base not in list_base_configs():
        errors.append(f"La configuración base «{config.base}» no existe en simulation/experiments/.")
    if not 1 <= config.profiles <= MAX_PROFILES:
        errors.append(f"Perfiles: entre 1 y {MAX_PROFILES}.")
    if not 0 <= config.seed <= MAX_SEED:
        errors.append(f"Semilla: entre 0 y {MAX_SEED}.")
    if config.time_mode not in TIME_MODES:
        errors.append("Modo de tiempo: zero o measured.")
    w = config.semester_weights
    if w is not None:
        if len(w) != SEMESTERS:
            errors.append(f"La variante necesita {SEMESTERS} pesos (uno por semestre), no {len(w)}.")
        elif any(v is None or v != v or v < 0 for v in w):
            errors.append("Variante: los pesos de los semestres no pueden ser negativos ni estar vacíos.")
        elif sum(w) <= 0:
            errors.append("Variante: al menos un semestre debe tener un peso mayor que 0.")
    return errors


def build_config(config):
    """El JSON que se le pasa al simulador: la configuración base con lo que el formulario cambia.

    Solo se tocan las claves del formulario; el resto (oferta, comportamiento, tiempos calibrados) queda como en la base."""
    data = read_base(config.base)
    data["seed"] = config.seed
    data["profiles"] = config.profiles
    data.setdefault("engine", {})["timeMode"] = config.time_mode
    if config.semester_weights is not None:
        data.setdefault("population", {})["semesterWeights"] = [float(v) for v in config.semester_weights]
    else:
        data.get("population", {}).pop("semesterWeights", None)
    return data


# --------------------------------------------------------------------------------------------- corridas: estado en disco

def run_folder(run_id):
    return paths.EXPERIMENT_RUNS / run_id


def out_folder(run_id):
    return run_folder(run_id) / "out"


def _write(run):
    (run_folder(run["id"]) / "run.json").write_text(json.dumps(run, indent=2))


def _read(run_id):
    return json.loads((run_folder(run_id) / "run.json").read_text())


def _is_alive(run):
    child = _children.get(run["id"])
    if child is not None:
        return child.poll() is None
    try:
        stat = open(f"/proc/{run['pid']}/stat").read()
        cmd = open(f"/proc/{run['pid']}/cmdline").read()
    except OSError:
        return False
    return stat.rsplit(")", 1)[1].split()[0] != "Z" and run.get("script_name", "run-experiment.sh") in cmd


def group_processes(pgid):
    """PIDs que siguen vivos (sin contar zombis) en el grupo de procesos `pgid`: para comprobar que no quedan huérfanos."""
    found = []
    try:
        entries = os.listdir("/proc")
    except OSError:
        return found
    for entry in entries:
        if not entry.isdigit():
            continue
        try:
            fields = open(f"/proc/{entry}/stat").read().rsplit(")", 1)[1].split()
        except OSError:
            continue
        if fields[0] != "Z" and int(fields[2]) == pgid:    # fields: estado, ppid, pgrp, ...
            found.append(int(entry))
    return found


def refresh(run_id):
    """Lee la corrida y, si su proceso ya terminó, deja anotado cómo terminó."""
    run = _read(run_id)
    if run["status"] == "running" and not _is_alive(run):
        child = _children.get(run_id)
        code = child.returncode if child is not None else None
        has_results = (out_folder(run_id) / "results.csv").exists()
        run["exit_code"] = code
        run["ended_at"] = time.strftime("%Y-%m-%d %H:%M:%S")
        if run.get("stop_requested"):
            run["status"] = "stopped"
        elif code in FINISHED_CODES and has_results:
            run["status"] = "finished"
            run["design_holds"] = code == 0 or not run["config"]["analyze"]
        elif code is None:
            run["status"] = "finished" if has_results else "interrupted"   # el laboratorio se reinició durante la corrida
        else:
            run["status"] = "failed"
        _write(run)
    return run


def list_runs():
    if not paths.EXPERIMENT_RUNS.exists():
        return []
    runs = []
    for folder in sorted(paths.EXPERIMENT_RUNS.iterdir(), reverse=True):
        if (folder / "run.json").exists():
            try:
                runs.append(refresh(folder.name))
            except (ValueError, KeyError, OSError):
                continue
    return runs


def active_run():
    return next((r for r in list_runs() if r["status"] == "running"), None)


def blocking_reason():
    """Por qué NO se puede lanzar un experimento ahora (o None).

    Una sola corrida a la vez, y tampoco mientras corre una prueba de carga: las dos usan la CPU de esta máquina. El
    experimento en modo «measured» suma el tiempo REAL del solver, así que una prueba de carga lo falsearía; y el
    experimento (un hilo al 100 %) también falsearía las cifras de la prueba de carga."""
    if active_run():
        return "Ya hay un experimento en marcha: espere a que termine o deténgalo."
    if runner.active_run():
        return ("Hay una prueba de carga en marcha. Las dos pruebas comparten la CPU de esta máquina y se falsearían "
                "mutuamente: espere a que termine o deténgala.")
    import demo   # aquí y no arriba: demo importa runner y experiments solo cuando los necesita
    if reason := demo.blocking_for_tests():
        return reason
    return None


def start(config, script=None):
    """Lanza la corrida y devuelve su dict. Lanza ValueError si los datos no sirven o no se puede ahora."""
    errors = validate(config)
    if errors:
        raise ValueError(" ".join(errors))
    script = script or paths.EXPERIMENT_SCRIPT
    with _lock:
        if reason := blocking_reason():
            raise ValueError(reason)
        stem = time.strftime("%Y%m%d-%H%M%S")
        run_id, n = stem, 1
        while run_folder(run_id).exists():
            n += 1
            run_id = f"{stem}-{n}"
        folder = run_folder(run_id)
        folder.mkdir(parents=True)
        (folder / "config.json").write_text(json.dumps(build_config(config), indent=2, ensure_ascii=False))
        log = open(folder / "log.txt", "wb")
        rel = folder.relative_to(paths.REPO) if folder.is_relative_to(paths.REPO) else folder
        cmd = [str(script), str(rel)] + (["--analyze"] if config.analyze else [])
        child = subprocess.Popen(cmd, cwd=paths.REPO, stdout=log, stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL,
                                 start_new_session=True)
        log.close()
        run = {"id": run_id, "pid": child.pid, "pgid": child.pid, "script_name": os.path.basename(str(script)),
               "status": "running", "started_at": time.strftime("%Y-%m-%d %H:%M:%S"), "config": asdict(config),
               "variant": is_variant(config), "folder": str(folder), "stop_requested": False, "exit_code": None}
        _children[run_id] = child
        _write(run)
        return run


def _wait_gone(run, seconds):
    deadline = time.time() + seconds
    while time.time() < deadline:
        if not _is_alive(run) and not group_processes(run["pgid"]):
            return True
        time.sleep(0.2)
    return not _is_alive(run) and not group_processes(run["pgid"])


def stop(run_id, grace=10):
    """Detiene la corrida: SIGINT al grupo (script, Maven si estaba compilando y Java); si no sale, SIGTERM y SIGKILL.

    Borra lo que haya quedado a medias en out/ y devuelve (corrida, PIDs que quedaron vivos en el grupo)."""
    run = _read(run_id)
    if run["status"] != "running":
        return run, group_processes(run["pgid"])
    run["stop_requested"] = True
    _write(run)
    pgid = run["pgid"]
    for sig, wait in ((signal.SIGINT, grace), (signal.SIGTERM, 5), (signal.SIGKILL, 5)):
        runner._signal_group(pgid, sig)
        if _wait_gone(run, wait):
            break
    child = _children.get(run_id)
    if child is not None:
        try:
            child.wait(timeout=5)
        except subprocess.TimeoutExpired:
            pass
    out = out_folder(run_id)
    if out.exists():
        for f in out.iterdir():
            if f.is_file():
                f.unlink()
        out.rmdir()
    return refresh(run_id), group_processes(pgid)


# --------------------------------------------------------------------------------------------- progreso

_PROGRESS = re.compile(r"PROGRESS ([AB]) (\d+)/(\d+)")
_JAVA_START = re.compile(r"LAB_JAVA_START (\d+)")


def read_log(run_id):
    path = run_folder(run_id) / "log.txt"
    return path.read_text(errors="replace") if path.exists() else ""


def tail_log(run_id, lines=25):
    return "\n".join(read_log(run_id).splitlines()[-lines:])


def progress(run_id, now=None):
    """Avance de una corrida: {fraction, done, total, condition, eta_seconds, phase}.

    El simulador escribe `PROGRESS A 120/500` (perfiles que ya empezaron en cada condición: primero A y luego B), así
    que el avance total es (A + B) / (2 × perfiles). `phase`: compilando | preparando | simulando | analizando."""
    text = read_log(run_id)
    now = now or time.time()
    found = _PROGRESS.findall(text)
    started = _JAVA_START.search(text)
    if not found:
        return {"fraction": 0.0, "done": 0, "total": 0, "condition": None, "eta_seconds": None,
                "phase": "preparando" if started else "compilando"}
    condition, n, total = found[-1][0], int(found[-1][1]), int(found[-1][2])
    done = n + (total if condition == "B" else 0)
    fraction = min(1.0, done / (2 * total))
    eta = None
    if started and fraction >= 0.02:
        elapsed = now - int(started.group(1))
        eta = max(0.0, elapsed / fraction - elapsed)
    phase = "analizando" if "resultados:" in text else "simulando"
    return {"fraction": fraction, "done": done, "total": 2 * total, "condition": condition, "eta_seconds": eta,
            "phase": phase}


# --------------------------------------------------------------------------------------------- resultados

METRICS = [("t_total_s", "T_total (s)"), ("r_traslape", "R_traslape"), ("r_cupo", "R_cupo"), ("r_total", "R_total"),
           ("courses_enrolled", "Asignaturas matriculadas")]


def load_results(folder):
    """results.csv como DataFrame (o None si no existe)."""
    path = os.path.join(folder, "results.csv")
    return pd.read_csv(path) if os.path.exists(path) else None


def summarize(frame):
    """Resumen por condición: {A: {métrica: {mean, median, sd}}, ..., pct_r_total_positive}."""
    summary = {}
    for condition, rows in frame.groupby("condition"):
        entry = {"n": int(len(rows)), "pct_r_total_positive": 100.0 * float((rows["r_total"] > 0).mean())}
        for column, _ in METRICS:
            entry[column] = {"mean": float(rows[column].mean()), "median": float(rows[column].median()),
                             "sd": float(rows[column].std(ddof=1)) if len(rows) > 1 else 0.0}
        summary[condition] = entry
    return summary


def summary_table(summary):
    """Filas para mostrar: una por métrica con media y mediana de A, de B y la diferencia A − B."""
    rows = []
    for column, label in METRICS:
        a, b = summary["A"][column], summary["B"][column]
        rows.append({"Métrica": label, "Media A": a["mean"], "Media B": b["mean"], "A − B (media)": a["mean"] - b["mean"],
                     "Mediana A": a["median"], "Mediana B": b["median"], "A − B (mediana)": a["median"] - b["median"]})
    pa, pb = summary["A"]["pct_r_total_positive"], summary["B"]["pct_r_total_positive"]
    rows.append({"Métrica": "% con R_total > 0", "Media A": pa, "Media B": pb, "A − B (media)": pa - pb,
                 "Mediana A": None, "Mediana B": None, "A − B (mediana)": None})
    return rows


def histogram(frame, column, bins=20):
    """Distribución de `column` por condición con los mismos intervalos: DataFrame (índice = intervalo, columnas A y B)."""
    low, high = float(frame[column].min()), float(frame[column].max())
    if high <= low:
        high = low + 1.0
    edges = [low + (high - low) * i / bins for i in range(bins + 1)]
    labels = [f"{edges[i]:.0f}-{edges[i + 1]:.0f}" for i in range(bins)]
    data = {}
    for condition in ("A", "B"):
        cut = pd.cut(frame.loc[frame["condition"] == condition, column], bins=edges, include_lowest=True, labels=labels)
        data[condition] = cut.value_counts(sort=False).reindex(labels).fillna(0).astype(int).values
    return pd.DataFrame(data, index=pd.Index(labels, name=column))


def count_distribution(frame, column, cap=6):
    """Cuántos estudiantes tienen 0, 1, 2... `cap`+ (último intervalo abierto) por condición."""
    labels = [str(i) for i in range(cap)] + [f"{cap}+"]
    data = {}
    for condition in ("A", "B"):
        values = frame.loc[frame["condition"] == condition, column].clip(upper=cap)
        counts = values.value_counts()
        data[condition] = [int(counts.get(i, 0)) for i in range(cap + 1)]
    return pd.DataFrame(data, index=pd.Index(labels, name=column))


def by_semester(frame, column):
    """Media de `column` por semestre y condición (solo los semestres que aparecen)."""
    table = frame.pivot_table(index="semester", columns="condition", values=column, aggfunc="mean")
    table.index = table.index.astype(str)
    return table


def semester_counts(frame):
    """Porcentaje de estudiantes por semestre 1..10 en results.csv (cuenta cada estudiante una vez)."""
    one = frame[frame["condition"] == "A"]
    counts = one["semester"].value_counts()
    total = max(len(one), 1)
    return [100.0 * int(counts.get(s, 0)) / total for s in range(1, SEMESTERS + 1)]


# --------------------------------------------------------------------------------------------- análisis estadístico

def load_analysis(folder):
    path = os.path.join(folder, "analysis.json")
    return json.loads(open(path).read()) if os.path.exists(path) else None


def analysis_markdown(folder):
    path = os.path.join(folder, "analysis.md")
    return open(path, encoding="utf-8").read() if os.path.exists(path) else None


def _p(value):
    return "< 0,0001" if value is not None and value < 0.0001 else f"{value:.4f}".replace(".", ",")


def analysis_summary(analysis):
    """Lo principal del análisis en lenguaje sencillo: lista de dicts {titulo, texto, ok} (ok: True/False/None)."""
    items = []
    main = analysis["main"]
    red = main["reduction"]
    test = main["test"]
    params = analysis["params"]
    verdict = "se rechaza H0" if main["reject"] else "no se rechaza H0"
    items.append({
        "titulo": f"Reducción del tiempo total (H1: A→B reduce T_total más de {params['mu0'] * 100:.0f} %)",
        "texto": (f"Reducción media {red['mean'] * 100:.1f} %, mediana {red['median'] * 100:.1f} % "
                  f"(IC 95 % de la media: {main['meanCiLow'] * 100:.1f} % a {main['meanCiHigh'] * 100:.1f} %). "
                  f"Prueba: {test['test']}, p = {_p(test['pValue'])} → {verdict}."),
        "ok": bool(main["reject"])})
    rt = analysis["rTotal"]
    d = rt["difference"]
    items.append({
        "titulo": "R_total: ¿B tiene menos rechazos que A? (diferencia B − A por estudiante)",
        "texto": (f"Diferencia media {d['mean']:.2f}, mediana {d['median']:.2f} "
                  f"(IC 95 %: {rt['meanCiLow']:.2f} a {rt['meanCiHigh']:.2f}). Prueba: {rt['twoSided']['test']}, "
                  f"p bilateral = {_p(rt['twoSided']['pValue'])}, p unilateral (B < A) = {_p(rt['oneSidedBLessThanA']['pValue'])} → "
                  + ("hay evidencia de que B rechaza menos." if rt["rejectOneSided"] else "sin evidencia suficiente.")),
        "ok": bool(rt["rejectOneSided"])})
    clash = analysis["clash"]
    items.append({
        "titulo": "R_traslape en B (condición de diseño: debe ser 0)",
        "texto": ("Cero en todos los estudiantes: cumple." if clash["ok"]
                  else f"FALLA: {clash['profilesWithClashInB']} estudiantes con traslape en B."),
        "ok": bool(clash["ok"])})
    v = analysis["validity"]
    items.append({
        "titulo": "Amenaza a la validez: asignaturas matriculadas A frente a B",
        "texto": (f"Media A = {v['meanA']:.2f}, media B = {v['meanB']:.2f} (B − A = {v['difference']:+.2f}). "
                  + ("Diferencia mayor que el umbral de " + f"{v['threshold']:.1f}" + ": B termina con más materias, "
                     "tenga presente al leer T_total." if v["warning"] else "Dentro del umbral.")),
        "ok": not v["warning"]})
    pw = analysis["power"]
    items.append({
        "titulo": "Potencia (¿alcanzan los estudiantes simulados?)",
        "texto": (f"Con {pw['nUsed']} estudiantes la potencia es {pw['powerAtN'] * 100:.0f} %; para 80 % harían falta "
                  f"{pw['requiredFor80']} y para 90 %, {pw['requiredFor90']}."),
        "ok": None})
    return items


# --------------------------------------------------------------------------------------------- comparar con lo oficial

def official_summary():
    """Resumen de los resultados oficiales (carpeta resultados/) o None si no están.

    Con results.csv (que git ignora: solo está si se generó aquí) se calcula igual que para una corrida; si no, se usan
    las medias y medianas de analysis.json (sin el % con R_total > 0)."""
    meta_path = paths.EXPERIMENT_OFFICIAL / "metadata.json"
    meta = json.loads(meta_path.read_text()) if meta_path.exists() else {}
    csv_path = paths.EXPERIMENT_OFFICIAL / "results.csv"
    summary = None
    if csv_path.exists():
        summary = summarize(pd.read_csv(csv_path))
    elif (paths.EXPERIMENT_OFFICIAL / "analysis.json").exists():
        desc = json.loads((paths.EXPERIMENT_OFFICIAL / "analysis.json").read_text())["descriptives"]
        summary = {}
        for condition, metrics in desc.items():
            entry = {"n": int(metrics["t_total_s"]["n"]), "pct_r_total_positive": None}
            for column, _ in METRICS:
                m = metrics[column]
                entry[column] = {"mean": m["mean"], "median": m["median"], "sd": m["sd"]}
            summary[condition] = entry
    if summary is None:
        return None
    return {"summary": summary, "seed": meta.get("seed"), "profiles": meta.get("profiles"),
            "configFile": meta.get("configFile"),
            "timeMode": meta.get("config", {}).get("engine", {}).get("timeMode")}


def comparison_table(summary, official):
    """Filas métrica × (A y B de esta corrida, A y B oficiales)."""
    rows = []
    for column, label in METRICS:
        rows.append({"Métrica": label,
                     "A (esta corrida)": summary["A"][column]["mean"], "A (oficial)": official["A"][column]["mean"],
                     "B (esta corrida)": summary["B"][column]["mean"], "B (oficial)": official["B"][column]["mean"]})
    rows.append({"Métrica": "% con R_total > 0",
                 "A (esta corrida)": summary["A"]["pct_r_total_positive"], "A (oficial)": official["A"]["pct_r_total_positive"],
                 "B (esta corrida)": summary["B"]["pct_r_total_positive"], "B (oficial)": official["B"]["pct_r_total_positive"]})
    return rows


def same_setup_as_official(run, official):
    """¿Misma semilla, perfiles y modo de tiempo que los oficiales y sin variante? Entonces debe parecerse mucho."""
    cfg = run["config"]
    return (not run["variant"] and official.get("seed") == cfg["seed"] and official.get("profiles") == cfg["profiles"]
            and official.get("timeMode") == cfg["time_mode"])


def metadata(folder):
    path = os.path.join(folder, "metadata.json")
    return json.loads(open(path).read()) if os.path.exists(path) else None


def csv_row_count(folder):
    path = os.path.join(folder, "results.csv")
    if not os.path.exists(path):
        return 0
    with open(path, newline="") as f:
        return max(sum(1 for _ in csv.reader(f)) - 1, 0)
