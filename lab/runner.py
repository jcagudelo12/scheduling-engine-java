"""Pestaña Prueba de carga: lanza `bench/run-pico.sh`, lo vigila y lo detiene sin dejar contenedores.

El script corre como proceso aparte, en su propio grupo de procesos, y todo su estado queda en disco
(<corrida>/run.json y log.txt): la página puede recargarse o abrirse en dos pestañas sin perder la corrida.
Solo puede haber UNA corrida a la vez (los puertos y los núcleos fijados son únicos).
"""

import json
import os
import re
import signal
import socket
import subprocess
import threading
import time
from dataclasses import asdict, dataclass, field

import paths

REPLICAS_ALLOWED = (1, 3)           # lo que sabe levantar run-pico.sh (profile r3 = 3 réplicas)
MAX_RATE = 50_000
PORTS = {"balanceador": 18080, "ingesta": 15051}
GRAFANA_PORT, PROMETHEUS_PORT, K6_PORT = 3000, 9090, 5665
ENGINE_IMAGE = "sched-engine-java:dev"
PREFIX = "lab"                      # prefijo de los archivos de resultados de una corrida del laboratorio
# Variables de núcleos y tiempos que el formulario avanzado deja cambiar (ver bench/README.md, "Ajustar los núcleos").
ADVANCED_ENV = ("ENGINE1_CPUS", "ENGINE2_CPUS", "ENGINE3_CPUS", "LB_CPUS", "NATS_CPUS", "K6_CPUS_1R", "K6_CPUS_3R",
                "STORM_CPUS", "OBSERVE_CPUS", "SEARCH_TIMEOUT_MS", "MAX_COMBINATIONS", "BOOT")

_lock = threading.Lock()
_children = {}                      # id de corrida → Popen (para saber el código de salida y recoger el proceso)


@dataclass
class RunConfig:
    scenario_id: str = ""           # "" = el escenario por defecto (run-pico.sh lo regenera)
    steps: list = field(default_factory=lambda: [(1, 1000)])   # (réplicas, tasa pico en solicitudes/s)
    ramp: int = 20                  # segundos subiendo hasta la tasa pico
    hold: int = 60                  # segundos manteniéndola (aquí se mide)
    down: int = 10                  # segundos bajando
    alt_share: float = 0.2          # fracción de las solicitudes que son /alternatives
    storm: bool = True              # ráfaga de cupos: grupos que se llenan durante la meseta
    observe: bool = True            # Grafana + Prometheus + cAdvisor
    k6_dashboard: bool = True       # panel web de k6 y su reporte HTML
    advanced: dict = field(default_factory=dict)   # variables extra de ADVANCED_ENV


def parse_steps(text):
    """`"1:1000 3:4000"` (o con comas / saltos de línea) → [(1, 1000), (3, 4000)]. Lanza ValueError."""
    steps = []
    for part in re.split(r"[\s,;]+", text.strip()):
        if not part:
            continue
        m = re.fullmatch(r"(\d+):(\d+)", part)
        if not m:
            raise ValueError(f"Paso «{part}»: use réplicas:tasa, por ejemplo 1:1000")
        steps.append((int(m.group(1)), int(m.group(2))))
    return steps


def validate(config):
    errors = []
    if not config.steps:
        errors.append("Agregue al menos un paso (réplicas y tasa).")
    if len(config.steps) > 10:
        errors.append("Máximo 10 pasos por corrida.")
    for replicas, rate in config.steps:
        if replicas not in REPLICAS_ALLOWED:
            errors.append(f"Réplicas: solo {' o '.join(map(str, REPLICAS_ALLOWED))} (recibido {replicas}).")
        if not 1 <= rate <= MAX_RATE:
            errors.append(f"Tasa: entre 1 y {MAX_RATE} solicitudes por segundo (recibido {rate}).")
    if not 1 <= config.ramp <= 600:
        errors.append("Rampa: entre 1 y 600 segundos.")
    if not 5 <= config.hold <= 1800:
        errors.append("Meseta: entre 5 y 1800 segundos.")
    if not 0 <= config.down <= 600:
        errors.append("Descenso: entre 0 y 600 segundos.")
    if not 0 <= config.alt_share <= 1:
        errors.append("El porcentaje de /alternatives debe estar entre 0 y 100.")
    for key, value in config.advanced.items():
        if key not in ADVANCED_ENV:
            errors.append(f"Variable avanzada no permitida: {key}.")
        elif not re.fullmatch(r"[0-9,\-]+", str(value)):
            errors.append(f"{key}: valor no válido «{value}» (use números, comas y guiones).")
    if config.scenario_id and not (paths.SCENARIOS / config.scenario_id / "students.json").exists():
        errors.append(f"El escenario «{config.scenario_id}» no existe: genérelo en la pestaña Escenario.")
    return errors


def estimate_seconds(config):
    """Duración aproximada: por paso, ~60 s de arranque y calentamiento más 12 s de k6 y la forma de la carga."""
    return len(config.steps) * (60 + 12 + config.ramp + config.hold + config.down)


def _ports_needed(config):
    ports = dict(PORTS)
    if config.observe:
        ports.update({"Grafana": GRAFANA_PORT, "Prometheus": PROMETHEUS_PORT})
    if config.k6_dashboard:
        ports["panel de k6"] = K6_PORT
    return ports


def busy_ports(ports):
    """{nombre: puerto} de los que ya tienen algo escuchando en 127.0.0.1."""
    busy = {}
    for name, port in ports.items():
        with socket.socket() as s:
            s.settimeout(0.5)
            if s.connect_ex(("127.0.0.1", port)) == 0:
                busy[name] = port
    return busy


def _docker(*args, timeout=120):
    return subprocess.run(["docker", *args], cwd=paths.REPO, capture_output=True, text=True, timeout=timeout)


def preflight(config):
    """Comprobaciones antes de arrancar: lista de (ok, mensaje). Si alguna falla, no se debe arrancar."""
    checks = []
    try:
        ok = _docker("info", timeout=15).returncode == 0
    except (OSError, subprocess.TimeoutExpired):
        ok = False
    checks.append((ok, "Docker responde" if ok else "No hay conexión con Docker (¿el socket está montado?)"))
    if ok:
        have = _docker("image", "inspect", ENGINE_IMAGE).returncode == 0
        checks.append((have, f"Imagen del motor {ENGINE_IMAGE}" if have else
                       f"Falta la imagen {ENGINE_IMAGE}: construyala con «docker build -t {ENGINE_IMAGE} .» en la raíz del repositorio"))
    busy = busy_ports(_ports_needed(config))
    for name, port in busy.items():
        checks.append((False, f"El puerto {port} ({name}) ya está en uso: apague lo que lo usa (¿otro despliegue del motor?)"))
    if not busy:
        checks.append((True, "Puertos libres"))
    if not paths.RUN_SCRIPT.exists():
        checks.append((False, f"No encuentro {paths.RUN_SCRIPT}"))
    return checks


def cpu_warning():
    """Aviso si la máquina tiene menos hilos que los 16 para los que está pensada la distribución de núcleos."""
    n = os.cpu_count() or 0
    if n and n < 16:
        return (f"Esta máquina tiene {n} hilos y la distribución de núcleos por defecto está pensada para 16: "
                "si los contenedores no arrancan, ajuste los núcleos en «Avanzado» (ver bench/README.md, "
                "«Ajustar los núcleos a tu máquina»).")
    return None


# --------------------------------------------------------------------------------------------- estado en disco

def build_env(config, run_dir):
    """Variables de entorno de run-pico.sh. `run_dir` es la carpeta de la corrida RELATIVA a la raíz del repo."""
    env = {
        "STEPS": " ".join(f"{r}:{t}" for r, t in config.steps),
        "RAMP": str(config.ramp), "HOLD": str(config.hold), "DOWN": str(config.down),
        "ALT_SHARE": f"{config.alt_share:g}",
        "STORM_RATE": "10" if config.storm else "0",
        "OBSERVE": "1" if config.observe else "0",
        "K6_DASHBOARD": "1" if config.k6_dashboard else "0",
        "PREFIX": PREFIX, "OUT": str(run_dir),
    }
    if config.scenario_id:
        scenario = paths.SCENARIOS / config.scenario_id
        env["SCENARIO_DIR"] = str(scenario.relative_to(paths.REPO) if scenario.is_relative_to(paths.REPO) else scenario)
    env.update({k: str(v) for k, v in config.advanced.items() if k in ADVANCED_ENV})
    return env


def run_folder(run_id):
    return paths.RUNS / run_id


def _write(run):
    (run_folder(run["id"]) / "run.json").write_text(json.dumps(run, indent=2))


def _read(run_id):
    return json.loads((run_folder(run_id) / "run.json").read_text())


def _is_alive(run):
    """¿Sigue vivo el script? Primero el proceso hijo (si lo lanzó esta sesión); si no, /proc."""
    child = _children.get(run["id"])
    if child is not None:
        return child.poll() is None
    try:
        stat = open(f"/proc/{run['pid']}/stat").read()
        cmd = open(f"/proc/{run['pid']}/cmdline").read()
    except OSError:
        return False
    state = stat.rsplit(")", 1)[1].split()[0]
    return state != "Z" and run.get("script_name", "run-pico.sh") in cmd


def refresh(run_id):
    """Lee la corrida y, si su proceso ya terminó, deja anotado cómo terminó."""
    run = _read(run_id)
    if run["status"] == "running" and not _is_alive(run):
        child = _children.get(run_id)
        code = child.returncode if child is not None else None
        run["exit_code"] = code
        run["ended_at"] = time.strftime("%Y-%m-%d %H:%M:%S")
        if run.get("stop_requested"):
            run["status"] = "stopped"
        elif code == 0:
            run["status"] = "finished"
        elif code is None:
            run["status"] = "interrupted"   # el laboratorio se reinició y no sabemos cómo acabó
        else:
            run["status"] = "failed"
        _write(run)
        if run["status"] in ("failed", "interrupted"):
            cleanup_containers()   # run-pico.sh solo limpia al recibir Ctrl+C: si murió por un error, quedarían contenedores
    return run


def list_runs():
    if not paths.RUNS.exists():
        return []
    runs = []
    for folder in sorted(paths.RUNS.iterdir(), reverse=True):
        if (folder / "run.json").exists():
            try:
                runs.append(refresh(folder.name))
            except (ValueError, KeyError, OSError):
                continue
    return runs


def active_run():
    return next((r for r in list_runs() if r["status"] == "running"), None)


def start(config, script=None):
    """Lanza la corrida y devuelve su dict. Lanza ValueError si los datos no sirven o ya hay una corrida."""
    errors = validate(config)
    if errors:
        raise ValueError(" ".join(errors))
    script = script or paths.RUN_SCRIPT
    with _lock:
        if active_run():
            raise ValueError("Ya hay una prueba en marcha: espere a que termine o deténgala.")
        import experiments   # aquí y no arriba: experiments importa runner (evita el ciclo)
        if experiments.active_run():
            raise ValueError("Hay un experimento en marcha. Comparte la CPU con la prueba de carga y se falsearían "
                             "mutuamente: espere a que termine o deténgalo.")
        import demo   # mismo motivo: demo importa runner y experiments solo cuando los necesita
        if reason := demo.blocking_for_tests():
            raise ValueError(reason)
        stem = time.strftime("%Y%m%d-%H%M%S")
        run_id, n = stem, 1
        while run_folder(run_id).exists():   # dos corridas en el mismo segundo no deben pisarse
            n += 1
            run_id = f"{stem}-{n}"
        folder = run_folder(run_id)
        folder.mkdir(parents=True)
        rel = folder.relative_to(paths.REPO) if folder.is_relative_to(paths.REPO) else folder
        env = {**os.environ, **build_env(config, rel)}
        log = open(folder / "log.txt", "wb")
        # start_new_session: el script y todos sus hijos forman un grupo propio al que se puede mandar Ctrl+C entero.
        child = subprocess.Popen([str(script)], cwd=paths.REPO, env=env, stdout=log, stderr=subprocess.STDOUT,
                                 stdin=subprocess.DEVNULL, start_new_session=True)
        log.close()
        run = {"id": run_id, "pid": child.pid, "pgid": child.pid, "script_name": os.path.basename(str(script)),
               "status": "running", "started_at": time.strftime("%Y-%m-%d %H:%M:%S"), "config": asdict(config),
               "env": {k: v for k, v in build_env(config, rel).items()}, "folder": str(folder),
               "stop_requested": False, "exit_code": None}
        _children[run_id] = child
        _write(run)
        return run


# --------------------------------------------------------------------------------------------- detener y limpiar

def leftover_containers():
    """Contenedores de la prueba que siguen existiendo (de cualquier estado)."""
    out = _docker("ps", "-a", "--filter", "name=^bench-pico-", "--filter", "name=^obs-", "--format", "{{.Names}}")
    return [n for n in out.stdout.split() if n]


def cleanup_containers():
    """Red de seguridad: lo mismo que hace el trap de run-pico.sh, por si el script no pudo hacerlo."""
    _docker("rm", "-f", "bench-pico-k6")
    _docker("compose", "-f", "bench/docker-compose.pico.yml", "-f", "bench/docker-compose.observe.yml",
            "--profile", "r3", "down", "-v", "--remove-orphans", timeout=180)


def _wait_gone(run, seconds):
    deadline = time.time() + seconds
    while time.time() < deadline:
        if not _is_alive(run):
            return True
        time.sleep(0.5)
    return not _is_alive(run)


def _signal_group(pgid, sig):
    try:
        os.killpg(pgid, sig)
    except ProcessLookupError:
        pass


def stop(run_id, grace=120):
    """Detiene la corrida: Ctrl+C (SIGINT) al grupo, para que el trap de run-pico.sh apague los contenedores.

    Si el script no sale a tiempo, SIGTERM y, como último recurso, SIGKILL. Al final barre los procesos que queden
    en el grupo, apaga los contenedores por si acaso y devuelve (corrida, contenedores que quedaron)."""
    run = _read(run_id)
    if run["status"] != "running":
        return run, leftover_containers()
    run["stop_requested"] = True
    _write(run)
    pgid = run["pgid"]
    _signal_group(pgid, signal.SIGINT)
    if not _wait_gone(run, grace):
        _signal_group(pgid, signal.SIGTERM)
        if not _wait_gone(run, 30):
            _signal_group(pgid, signal.SIGKILL)
            _wait_gone(run, 10)
    # El muestreo de docker stats corre en segundo plano y ignora Ctrl+C: se barre lo que quede del grupo.
    _signal_group(pgid, signal.SIGTERM)
    cleanup_containers()
    left = leftover_containers()
    child = _children.get(run_id)
    if child is not None:
        try:
            child.wait(timeout=5)
        except subprocess.TimeoutExpired:
            pass
    return refresh(run_id), left


# --------------------------------------------------------------------------------------------- lo que muestra la página

_ANSI = re.compile(r"\x1b\[[0-9;?]*[A-Za-z]")


def tail_log(run_id, lines=40):
    path = run_folder(run_id) / "log.txt"
    if not path.exists():
        return ""
    with open(path, "rb") as f:
        f.seek(0, os.SEEK_END)
        size = f.tell()
        f.seek(max(0, size - 64 * 1024))
        text = f.read().decode("utf-8", "replace")
    return _ANSI.sub("", "\n".join(text.splitlines()[-lines:]))


def current_step(run_id):
    """Último paso anunciado en el registro ('==> 1 réplica(s), pico de 1000 solicitudes/s'), o None."""
    text = (run_folder(run_id) / "log.txt").read_text(errors="replace") if (run_folder(run_id) / "log.txt").exists() else ""
    found = re.findall(r"==> (\d+) réplica\(s\), pico de (\d+)", text)
    return (int(found[-1][0]), int(found[-1][1]), len(found)) if found else None


def grafana_password():
    """Contraseña de Grafana de deploy/.env, o None si no existe (entonces run-pico.sh la imprime en el registro)."""
    try:
        for line in paths.DEPLOY_ENV.read_text().splitlines():
            if line.startswith("GRAFANA_ADMIN_PASSWORD="):
                return line.split("=", 1)[1].strip() or None
    except OSError:
        return None
    return None


def grafana_dashboard_uid():
    try:
        return json.loads(paths.GRAFANA_DASHBOARD_JSON.read_text()).get("uid", "motor-de-horarios")
    except (OSError, ValueError):
        return "motor-de-horarios"


def grafana_url(kiosk=True):
    url = f"http://127.0.0.1:{GRAFANA_PORT}/d/{grafana_dashboard_uid()}?orgId=1&refresh=5s&from=now-10m&to=now"
    return url + "&kiosk" if kiosk else url


def k6_panel_url():
    return f"http://127.0.0.1:{K6_PORT}"
