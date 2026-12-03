"""Pestaña Historial: junta todas las corridas (pruebas de carga y experimentos), las compara, guarda una nota por
corrida y borra las que ya no sirven. Sin Streamlit: se prueba en lab/tests/test_history.py.

Solo LEE los resultados que dejaron las corridas (run.json, los JSON de k6, results.csv). Lo único que escribe es
`note.txt` (la nota de cada corrida, en su carpeta; nunca se reescribe run.json) y lo único que borra, y solo a petición
confirmada, es la carpeta de UNA corrida dentro de bench/lab-runs/.
"""

import re
import shutil

import pandas as pd

import experiments
import paths
import results
import runner

LOAD, EXPERIMENT = "load", "experiment"
KIND_TEXT = {LOAD: "Prueba de carga", EXPERIMENT: "Experimento"}
STATUS_TEXT = experiments.STATUS_TEXT   # los mismos textos que usan las pestañas 2 y 3
NOTE_FILE = "note.txt"
NOTE_MAX = 200
ID_RE = re.compile(r"\d{8}-\d{6}(-\d+)?")      # AAAAMMDD-HHMMSS, con -N si dos corridas cayeron en el mismo segundo
MIN_COMPARE, MAX_COMPARE = 2, 5
OFFICIAL_LABEL = "Oficial"

LOAD_COLUMNS = ["Réplicas", "Tasa pico (sol/s)", "Solicitudes", "Logradas (sol/s)", "p50 (ms)", "p95 (ms)", "p99 (ms)",
                "Errores (%)", "Descartadas", "CPU por motor (%)", "CPU Traefik (%)", "CPU k6 (%)", "Cumple E2"]
LOAD_FIELDS = {"scenario_id": "Escenario", "steps": "Pasos (réplicas × tasa)", "ramp": "Rampa (s)", "hold": "Meseta (s)",
               "down": "Descenso (s)", "alt_share": "Porcentaje de /alternatives", "storm": "Ráfaga de cupos",
               "observe": "Grafana y observadores", "k6_dashboard": "Panel y reporte de k6", "advanced": "Avanzado"}
EXPERIMENT_FIELDS = {"base": "Configuración base", "profiles": "Perfiles", "seed": "Semilla", "time_mode": "Modo de tiempo",
                     "analyze": "Análisis estadístico", "variant": "Variante de semestres"}


def status_text(status):
    return STATUS_TEXT.get(status, status)


# --------------------------------------------------------------------------------------------- carpetas, notas y borrado

def base_folder(kind):
    return paths.RUNS if kind == LOAD else paths.EXPERIMENT_RUNS


def run_dir(kind, run_id):
    """Carpeta de una corrida, validada: el id tiene la forma de siempre, la carpeta está directamente dentro de la de
    corridas y no es un enlace simbólico (que podría apuntar fuera). Lanza ValueError si algo no cuadra."""
    if kind not in KIND_TEXT:
        raise ValueError("Tipo de corrida desconocido.")
    if not isinstance(run_id, str) or not ID_RE.fullmatch(run_id):
        raise ValueError("Identificador de corrida no válido.")
    base = base_folder(kind)
    folder = base / run_id
    if folder.is_symlink():
        raise ValueError("La carpeta de la corrida es un enlace simbólico: no se toca.")
    if not folder.is_dir() or folder.resolve().parent != base.resolve():
        raise ValueError("La corrida no existe.")
    return folder


def clean_note(text):
    """Texto plano de una línea: sin saltos ni caracteres de control, espacios colapsados, máximo NOTE_MAX."""
    text = re.sub(r"[\x00-\x1f\x7f]+", " ", text or "")
    return re.sub(r" {2,}", " ", text).strip()


def load_note(kind, run_id):
    try:
        return clean_note((run_dir(kind, run_id) / NOTE_FILE).read_text(encoding="utf-8"))[:NOTE_MAX]
    except (OSError, ValueError):
        return ""


def save_note(kind, run_id, text):
    """Guarda la nota en note.txt (vacía = borra el archivo). Devuelve la nota guardada. ValueError si pasa de NOTE_MAX."""
    note = clean_note(text)
    if len(note) > NOTE_MAX:
        raise ValueError(f"La nota puede tener hasta {NOTE_MAX} caracteres (tiene {len(note)}).")
    path = run_dir(kind, run_id) / NOTE_FILE
    if path.is_symlink():
        raise ValueError("note.txt es un enlace simbólico: no se escribe.")
    if note:
        path.write_text(note, encoding="utf-8")
    elif path.exists():
        path.unlink()
    return note


def delete_run(kind, run_id):
    """Borra la carpeta de UNA corrida que ya no está en marcha. ValueError si está en marcha o el id/ruta no sirve."""
    folder = run_dir(kind, run_id)
    module = runner if kind == LOAD else experiments
    try:
        status = module.refresh(run_id)["status"]
    except (OSError, ValueError, KeyError):
        status = None          # sin run.json legible: no puede estar en marcha de verdad
    if status == "running":
        raise ValueError("Esta corrida sigue en marcha: deténgala antes de borrarla.")
    shutil.rmtree(folder)      # rmtree no sigue enlaces simbólicos de adentro: los borra como enlaces


# --------------------------------------------------------------------------------------------- descripción y resultado

def steps_text(steps):
    return ", ".join(f"{r}×{t}" for r, t in steps)


def describe_load(run):
    cfg = run["config"]
    return f"{steps_text(cfg['steps'])}; meseta {cfg['hold']} s"


def describe_experiment(run):
    cfg = run["config"]
    mode = {"zero": "tiempo zero", "measured": "tiempo measured"}.get(cfg["time_mode"], cfg["time_mode"])
    return f"{cfg['profiles']} perfiles, semilla {cfg['seed']}, {mode}"


def load_headline(run):
    """Texto con el peor p99 y si todos los pasos cumplen E2 (o «sin resultados»)."""
    rows = load_rows(run)
    if not rows:
        return "sin resultados"
    p99 = [r["p99 (ms)"] for r in rows if r["p99 (ms)"] is not None]
    worst = f"peor p99 {max(p99):,.1f} ms".replace(",", "X").replace(".", ",").replace("X", ".") if p99 else "sin p99"
    return f"{worst}; {'todos cumplen E2' if all(r['Cumple E2'] for r in rows) else 'no todos cumplen E2'}"


def experiment_headline(run):
    summary = experiment_summary(run)
    if not summary:
        return "sin resultados"
    a, b = summary["A"]["t_total_s"]["mean"], summary["B"]["t_total_s"]["mean"]
    cut = f" (−{100 * (a - b) / a:.1f} %)".replace(".", ",") if a else ""
    return f"T_total A {a:.0f} s, B {b:.0f} s, A−B {a - b:.0f} s{cut}"


def load_rows(run):
    """Resultados por paso de una corrida de carga (lista de dicts de results.step_results)."""
    try:
        return results.step_results(run["folder"], runner.PREFIX, run["config"]["hold"])
    except (OSError, ValueError, KeyError):
        return []


def experiment_summary(run):
    """Resumen {A:..., B:...} de results.csv de un experimento, o None."""
    try:
        frame = experiments.load_results(experiments.out_folder(run["id"]))
        return experiments.summarize(frame) if frame is not None and len(frame) else None
    except (OSError, ValueError, KeyError):
        return None


def all_runs():
    """Todas las corridas, la más nueva primero. Cada una: {kind, id, started_at, status, note, variant, run...}."""
    entries = []
    for run in runner.list_runs():
        entries.append({"kind": LOAD, "run": run})
    for run in experiments.list_runs():
        entries.append({"kind": EXPERIMENT, "run": run})
    for e in entries:
        run = e["run"]
        e.update(id=run["id"], started_at=run.get("started_at", ""), status=run["status"],
                 variant=bool(run.get("variant")), note=load_note(e["kind"], run["id"]))
    return sorted(entries, key=lambda e: (e["started_at"], e["id"]), reverse=True)


def history_table(entries, with_results=True):
    """DataFrame de la tabla del historial (una fila por corrida). `with_results=False` evita leer los resultados."""
    rows = []
    for e in entries:
        run = e["run"]
        if e["kind"] == LOAD:
            describe = describe_load(run)
            headline = (load_headline(run) if with_results else "") if run["status"] != "running" else "en marcha"
        else:
            describe = describe_experiment(run)
            headline = (experiment_headline(run) if with_results else "") if run["status"] != "running" else "en marcha"
        rows.append({"Tipo": KIND_TEXT[e["kind"]], "Id": e["id"], "Fecha": e["started_at"],
                     "Estado": status_text(e["status"]), "Configuración": describe, "Resultado": headline,
                     "Marca": "VARIANTE" if e["variant"] else "", "Nota": e["note"]})
    return pd.DataFrame(rows, columns=["Tipo", "Id", "Fecha", "Estado", "Configuración", "Resultado", "Marca", "Nota"])


def filter_entries(entries, kinds=None, statuses=None):
    return [e for e in entries if (not kinds or e["kind"] in kinds) and (not statuses or e["status"] in statuses)]


# --------------------------------------------------------------------------------------------- diferencias de configuración

def _flat(value):
    if isinstance(value, list) and value and all(isinstance(v, (list, tuple)) and len(v) == 2 for v in value):
        return steps_text(value)
    if isinstance(value, bool):
        return "sí" if value else "no"
    if value is None or value == "":
        return "—"
    if isinstance(value, list):
        return ", ".join(f"{v:g}" if isinstance(v, (int, float)) else str(v) for v in value)
    return str(value)


def load_config_flat(run):
    cfg = dict(run["config"])
    advanced = cfg.pop("advanced", None) or {}
    flat = {LOAD_FIELDS.get(k, k): _flat(cfg.get(k)) for k in LOAD_FIELDS if k != "advanced" and k in cfg}
    if "alt_share" in cfg:
        flat[LOAD_FIELDS["alt_share"]] = f"{100 * cfg['alt_share']:g} %"
    for key, value in advanced.items():
        flat[f"Avanzado: {key}"] = str(value)
    if not cfg.get("scenario_id"):
        flat[LOAD_FIELDS["scenario_id"]] = "ITM por defecto"
    return flat


def experiment_config_flat(run):
    cfg = run["config"]
    flat = {EXPERIMENT_FIELDS[k]: _flat(cfg.get(k)) for k in ("base", "profiles", "seed", "time_mode", "analyze")}
    flat[EXPERIMENT_FIELDS["variant"]] = "sí" if run.get("variant") else "no"
    if cfg.get("semester_weights") is not None:
        flat["Pesos de semestres"] = _flat(cfg["semester_weights"])
    return flat


def config_diff(flats):
    """`flats`: {etiqueta de corrida: {campo: valor}}. Devuelve un DataFrame con SOLO los campos que difieren
    (columna «Campo» y una por corrida). Un campo que una corrida no tiene se muestra como «—»."""
    fields = []
    for flat in flats.values():
        fields += [k for k in flat if k not in fields]
    rows = []
    for field in fields:
        values = {label: flat.get(field, "—") for label, flat in flats.items()}
        if len(set(values.values())) > 1:
            rows.append({"Campo": field, **values})
    return pd.DataFrame(rows, columns=["Campo", *flats.keys()])


# --------------------------------------------------------------------------------------------- comparar pruebas de carga

def official_load_baseline():
    """Pasos de la medición oficial de bench/results (prefijo «pico») o None si no se pueden leer con fiabilidad.

    Los archivos crudos de esa carpeta mezclan corridas distintas (repeticiones con otra muestra E1, otra meseta) y
    el informe oficial publica una sola por punto. Se leen con la meseta de pico_environment.md y solo se aceptan si
    CADA paso coincide con una fila de report-pico.md (réplicas, pico y logradas); si uno no coincide, no se usa nada."""
    folder = paths.BENCH / "results"
    try:
        env = (folder / "pico_environment.md").read_text(encoding="utf-8")
        report = (folder / "report-pico.md").read_text(encoding="utf-8")
        hold = int(re.search(r"meseta (\d+) s", env).group(1))
        rows = results.step_results(folder, "pico", hold)
    except (OSError, AttributeError, ValueError):
        return None
    if not rows:
        return None
    for row in rows:
        pattern = (rf"\|\s*{row['Réplicas']}\s*\|\s*{_dots(row['Tasa pico (sol/s)'])}\s*\|\s*"
                   rf"{_dots(row['Logradas (sol/s)'])}\s*\|")
        if not re.search(pattern, report):
            return None
    return rows


def _dots(n):
    return re.escape(f"{n:,}".replace(",", "."))


def step_label(row):
    return f"{row['Réplicas']}×{row['Tasa pico (sol/s)']}"


def aligned_load_table(rows_by_run):
    """`rows_by_run`: {etiqueta: filas de step_results}. Tabla larga alineada por (réplicas, tasa pico): una fila por
    paso y corrida, en el orden de los pasos. Un paso que una corrida no hizo sale con las cifras vacías."""
    steps = sorted({(r["Réplicas"], r["Tasa pico (sol/s)"]) for rows in rows_by_run.values() for r in rows})
    out = []
    for replicas, rate in steps:
        for label, rows in rows_by_run.items():
            row = next((r for r in rows if (r["Réplicas"], r["Tasa pico (sol/s)"]) == (replicas, rate)), None)
            entry = {"Paso": f"{replicas}×{rate}", "Corrida": label, "Réplicas": replicas, "Tasa pico (sol/s)": rate}
            for column in LOAD_COLUMNS[2:]:
                value = row[column] if row else None
                entry[column] = ("sí" if value else "no") if column == "Cumple E2" and row else value
            out.append(entry)
    return pd.DataFrame(out, columns=["Paso", "Corrida", *LOAD_COLUMNS])


def p99_chart_frame(rows_by_run):
    """p99 por paso (filas) y corrida (columnas), con los pasos en orden de réplicas y tasa (para sort=False)."""
    steps = sorted({(r["Réplicas"], r["Tasa pico (sol/s)"]) for rows in rows_by_run.values() for r in rows})
    data = {}
    for label, rows in rows_by_run.items():
        by_step = {(r["Réplicas"], r["Tasa pico (sol/s)"]): r["p99 (ms)"] for r in rows}
        data[label] = [by_step.get(s) for s in steps]
    return pd.DataFrame(data, index=pd.Index([f"{r}×{t}" for r, t in steps], name="Paso (réplicas × tasa)"))


def load_notes(runs):
    """Avisos de comparabilidad para una lista de corridas de carga (dicts de run.json)."""
    notes = []
    if len({r["config"].get("scenario_id") or "" for r in runs}) > 1:
        notes.append("Las corridas usaron escenarios distintos: sus cifras no son directamente comparables.")
    if len({r["config"].get("hold") for r in runs}) > 1:
        notes.append("Las corridas usaron mesetas de distinta duración.")
    observed = [r["id"] for r in runs if r["config"].get("observe") or r["config"].get("k6_dashboard")]
    if observed:
        notes.append("Con Grafana o el panel de k6 encendidos hay procesos que gastan CPU junto al motor: esas cifras no "
                     "son oficiales (" + ", ".join(observed) + ").")
    return notes


# --------------------------------------------------------------------------------------------- comparar experimentos

def experiment_row_set(label, summary, seed, profiles, time_mode, variant):
    """Filas (una por métrica) de un experimento para la tabla comparativa."""
    rows = []
    for column, name in experiments.METRICS:
        a, b = summary["A"][column], summary["B"][column]
        rows.append({"Corrida": label, "Perfiles": profiles, "Semilla": seed, "Modo de tiempo": time_mode or "—",
                     "Variante": "sí" if variant else "no", "Métrica": name,
                     "Media A": a["mean"], "Media B": b["mean"], "A − B (media)": a["mean"] - b["mean"],
                     "Mediana A": a["median"], "Mediana B": b["median"], "A − B (mediana)": a["median"] - b["median"]})
    return rows


def compare_experiments(runs, include_official=False):
    """(tabla larga, gráfica de T_total medio A y B, configuraciones planas, avisos) de varios experimentos.

    `runs`: dicts de run.json de experimentos terminados. Los que no tienen results.csv se omiten (aviso)."""
    rows, chart, flats, notes = [], {}, {}, []
    modes, variants = set(), False
    for run in runs:
        summary = experiment_summary(run)
        if not summary:
            notes.append(f"La corrida {run['id']} no tiene resultados legibles: se omite.")
            continue
        cfg = run["config"]
        rows += experiment_row_set(run["id"], summary, cfg["seed"], summary["A"]["n"], cfg["time_mode"], run.get("variant"))
        chart[run["id"]] = (summary["A"]["t_total_s"]["mean"], summary["B"]["t_total_s"]["mean"])
        flats[run["id"]] = experiment_config_flat(run)
        modes.add(cfg["time_mode"])
        variants = variants or bool(run.get("variant"))
    if include_official:
        official = experiments.official_summary()
        if official:
            official_mean = official["summary"]["A"]["t_total_s"]["mean"], official["summary"]["B"]["t_total_s"]["mean"]
            rows += experiment_row_set(OFFICIAL_LABEL, official["summary"], official["seed"], official["profiles"],
                                       official["timeMode"], False)
            chart[OFFICIAL_LABEL] = official_mean
            flats[OFFICIAL_LABEL] = {"Configuración base": official.get("configFile") or "—",
                                     "Perfiles": str(official["profiles"]), "Semilla": str(official["seed"]),
                                     "Modo de tiempo": official["timeMode"] or "—", "Variante de semestres": "no"}
            modes.add(official["timeMode"])
        else:
            notes.append("No se encontraron los resultados oficiales de la tesis.")
    if variants:
        notes.append("VARIANTE — no son resultados de la tesis: hay corridas con distribución de semestres propia.")
    if len(modes - {None}) > 1:
        notes.append("Se mezclan los modos de tiempo zero y measured: no son comparables entre sí (measured suma el "
                     "tiempo real del solver de su máquina; la tesis usa measured).")
    elif include_official and "zero" in modes:
        notes.append("El modo zero no cuenta el tiempo del solver: su T_total no es comparable con el de la tesis.")
    frame = pd.DataFrame({k: v for k, v in
                          {"T_total medio A (s)": [v[0] for v in chart.values()],
                           "T_total medio B (s)": [v[1] for v in chart.values()]}.items()},
                         index=pd.Index(list(chart), name="Corrida"))
    return pd.DataFrame(rows), frame, flats, notes


def to_csv(frame):
    return frame.to_csv(index=False).encode("utf-8")
