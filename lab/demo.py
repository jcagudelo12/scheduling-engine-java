"""Pestaña Demo: enciende y apaga el cliente web `/app/` con el despliegue seguro de `deploy/` y firma un token de prueba.
Sin Streamlit: se prueba en lab/tests/test_demo.py (con Docker de mentira).

Cómo se enciende: `lab/run-demo.sh` corre como proceso aparte, en su propio grupo, y su estado queda en disco
(`bench/lab-runs/demo/<id>/run.json` y `log.txt`), igual que las pruebas de carga y los experimentos. Si la demo está
encendida o no lo dice **Docker** (proyecto `sched-engine`), no el proceso: el script termina al acabar de encender.

Exclusión: la demo usa CPU de esta máquina, así que no se enciende mientras corre una prueba de carga o un
experimento, y ellos no arrancan mientras la demo esté encendida (ver `blocking_for_tests`).
"""

import json
import os
import re
import signal
import subprocess
import threading
import time

import paths

PROJECT = "sched-engine"                  # nombre del proyecto en deploy/docker-compose.yml
URL = "http://127.0.0.1:8080/app/"
PORTS = {"cliente web (balanceador)": 8080, "ingesta gRPC": 50051}
CORE_SERVICES = ("nats", "ingest", "engine", "lb")   # los que tienen que estar corriendo para llamarla «encendida»
ISSUER, AUDIENCE, KID = "institucion-dev", "sched-engine", "dev-1"   # los mismos de deploy/docker-compose.yml y setup-dev.sh
TOKEN_TTL = 600                           # segundos: el motor rechaza (401) tokens de más de 10 minutos (JwtVerifier maxTtl)
MAX_COURSES = 12
CODE_RE = re.compile(r"[A-Z0-9-]{1,20}")
STUDENT_RE = re.compile(r"[A-Za-z0-9._-]{1,40}")
DEFAULT_STUDENT = "P0001"
BLOCK_MESSAGE = ("La demo está encendida (o arrancando) y comparte la CPU con las pruebas: falsearía las cifras. "
                 "Detén la demo en la pestaña 5. Demo.")
STATE_TEXT = {"off": "Apagada", "starting": "Arrancando", "up": "Encendida", "error": "Con error"}

_lock = threading.Lock()
_children = {}                            # id de arranque → Popen
_cache = {"at": 0.0, "value": None}   # value: lista de contenedores de la última consulta a Docker
CACHE_SECONDS = 5.0


# --------------------------------------------------------------------------------------------- comandos de Docker

def compose_cmd(*args):
    """`docker compose` con el despliegue y el ajuste de puertos locales. Lista de argumentos (sin shell)."""
    return ["docker", "compose", "-f", str(paths.DEPLOY_COMPOSE), "-f", str(paths.DEMO_COMPOSE), *args]


def ps_cmd():
    """Estado de los contenedores del proyecto. Solo usa el nombre del proyecto: no necesita deploy/.env."""
    return ["docker", "compose", "-p", PROJECT, "ps", "--format", "json"]


def start_command():
    return [str(paths.DEMO_SCRIPT)]


def down_command(delete_volumes=False):
    return compose_cmd("down", *(["-v"] if delete_volumes else []))


def parse_ps(text):
    """Salida de `docker compose ps --format json` → lista de contenedores. Acepta una línea JSON por contenedor
    (Compose reciente) o una sola lista (Compose antiguo). Lo que no se entiende se ignora."""
    text = (text or "").strip()
    if not text:
        return []
    try:
        data = json.loads(text)
        items = data if isinstance(data, list) else [data]
    except ValueError:
        items = []
        for line in text.splitlines():
            try:
                items.append(json.loads(line))
            except ValueError:
                continue
    return [{"service": i.get("Service", ""), "name": i.get("Name", ""), "state": i.get("State", ""),
             "health": i.get("Health", "")} for i in items if isinstance(i, dict)]


def classify(containers):
    """('off' | 'up' | 'error', servicios que faltan). Cuenta solo los contenedores en estado «running»."""
    running = {c["service"] for c in containers if c["state"] == "running"}
    if not running:
        return "off", list(CORE_SERVICES)
    missing = [s for s in CORE_SERVICES if s not in running]
    return ("error" if missing else "up"), missing


def containers():
    """Contenedores del proyecto (lista vacía si Docker no responde)."""
    try:
        out = subprocess.run(ps_cmd(), cwd=paths.REPO, capture_output=True, text=True, timeout=20)
    except (OSError, subprocess.TimeoutExpired):
        return []
    return parse_ps(out.stdout) if out.returncode == 0 else []


# --------------------------------------------------------------------------------------------- arranques en disco

def run_folder(run_id):
    return paths.DEMO_RUNS / run_id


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
    return stat.rsplit(")", 1)[1].split()[0] != "Z" and run.get("script_name", "run-demo.sh") in cmd


def refresh(run_id):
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
            run["status"] = "interrupted"
        else:
            run["status"] = "failed"
        _write(run)
    return run


def list_runs():
    if not paths.DEMO_RUNS.exists():
        return []
    runs = []
    for folder in sorted(paths.DEMO_RUNS.iterdir(), reverse=True):
        if (folder / "run.json").exists():
            try:
                runs.append(refresh(folder.name))
            except (ValueError, KeyError, OSError):
                continue
    return runs


def active_run():
    return next((r for r in list_runs() if r["status"] == "running"), None)


def last_run():
    runs = list_runs()
    return runs[0] if runs else None


def tail_log(run_id, lines=30):
    path = run_folder(run_id) / "log.txt"
    if not path.exists():
        return ""
    with open(path, "rb") as f:
        f.seek(0, os.SEEK_END)
        f.seek(max(0, f.tell() - 64 * 1024))
        text = f.read().decode("utf-8", "replace")
    return re.sub(r"\x1b\[[0-9;?]*[A-Za-z]", "", "\n".join(text.splitlines()[-lines:]))


# --------------------------------------------------------------------------------------------- estado

def invalidate_cache():
    _cache["at"] = 0.0
    _cache["value"] = None


def cached_containers(fresh=False):
    """Contenedores del proyecto; consulta a Docker como máximo cada CACHE_SECONDS salvo `fresh` (la pestaña se repinta
    seguido y las pruebas lo preguntan al arrancar)."""
    now = time.time()
    if fresh or _cache["value"] is None or now - _cache["at"] > CACHE_SECONDS:
        _cache["value"] = containers()
        _cache["at"] = now
    return _cache["value"]


def stack_up():
    """¿Hay contenedores de la demo corriendo?"""
    return any(c["state"] == "running" for c in cached_containers())


def status(fresh=False):
    """{state: off|starting|up|error, text, detail, containers, missing, run}. `run` es el último arranque."""
    run = active_run()
    found = cached_containers(fresh)
    kind, missing = classify(found)
    last = last_run()
    if run:
        state, detail = "starting", "El script está levantando el motor y cargando el catálogo."
    elif kind == "up":
        state, detail = "up", "Todos los servicios están corriendo."
    elif kind == "error":
        state = "error"
        detail = "Faltan servicios corriendo: " + ", ".join(missing) + ". Apague la demo y vuelva a encenderla."
    elif last and last["status"] in ("failed", "interrupted") and not last.get("acknowledged"):
        state, detail = "error", "El último arranque no terminó bien (mire el registro)."
    else:
        state, detail = "off", "No hay contenedores de la demo."
    return {"state": state, "text": STATE_TEXT[state], "detail": detail, "containers": found, "missing": missing,
            "run": last}


def blocking_for_tests():
    """Mensaje si la demo impide lanzar una prueba de carga o un experimento ahora; si no, None."""
    if active_run() or stack_up():
        return BLOCK_MESSAGE
    return None


def blocking_for_demo():
    """Mensaje si hay una prueba de carga o un experimento que impida encender la demo; si no, None."""
    import experiments
    import runner
    if runner.active_run():
        return "Hay una prueba de carga en marcha: comparte la CPU con la demo. Espera a que termine o detenla."
    if experiments.active_run():
        return "Hay un experimento en marcha: comparte la CPU con la demo. Espera a que termine o detenlo."
    return None


def busy_ports():
    import runner
    return runner.busy_ports(PORTS)


# --------------------------------------------------------------------------------------------- encender y apagar

def start(script=None):
    """Lanza `lab/run-demo.sh` y devuelve su dict. ValueError si no se puede ahora."""
    with _lock:
        if active_run():
            raise ValueError("La demo ya se está encendiendo.")
        if reason := blocking_for_demo():
            raise ValueError(reason)
        if stack_up():
            raise ValueError("La demo ya está encendida.")
        script = [str(script)] if script else start_command()
        stem = time.strftime("%Y%m%d-%H%M%S")
        run_id, n = stem, 1
        while run_folder(run_id).exists():
            n += 1
            run_id = f"{stem}-{n}"
        folder = run_folder(run_id)
        folder.mkdir(parents=True)
        log = open(folder / "log.txt", "wb")
        child = subprocess.Popen(script, cwd=paths.REPO, stdout=log, stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL,
                                 start_new_session=True)
        log.close()
        run = {"id": run_id, "pid": child.pid, "pgid": child.pid, "script_name": os.path.basename(script[0]),
               "status": "running", "started_at": time.strftime("%Y-%m-%d %H:%M:%S"), "folder": str(folder),
               "stop_requested": False, "exit_code": None}
        _children[run_id] = child
        _write(run)
        invalidate_cache()
        return run


def _signal_group(pgid, sig):
    try:
        os.killpg(pgid, sig)
    except ProcessLookupError:
        pass


def stop(delete_volumes=False):
    """Apaga la demo: si el script sigue encendiéndola lo corta, y luego `docker compose down` (con `-v` solo si
    `delete_volumes`). Devuelve (ok, salida de Docker)."""
    with _lock:
        run = active_run()
        if run:
            run["stop_requested"] = True
            _write(run)
            for sig in (signal.SIGINT, signal.SIGTERM, signal.SIGKILL):
                _signal_group(run["pgid"], sig)
                deadline = time.time() + 5
                while time.time() < deadline and _is_alive(run):
                    time.sleep(0.2)
                if not _is_alive(run):
                    break
        try:
            out = subprocess.run(down_command(delete_volumes), cwd=paths.REPO, capture_output=True, text=True,
                                 timeout=300)
            ok, text = out.returncode == 0, (out.stdout + out.stderr).strip()
        except (OSError, subprocess.TimeoutExpired) as error:
            ok, text = False, str(error)
        for r in list_runs():            # el error de un arranque anterior ya no importa: la demo se apagó a propósito
            if r["status"] != "running" and not r.get("acknowledged"):
                r["acknowledged"] = True
                _write(r)
        invalidate_cache()
        return ok, text


# --------------------------------------------------------------------------------------------- token de prueba

def catalog_info():
    """{students: {id: [asignaturas]}, courses: [códigos]} del catálogo de demostración, o None si aún no existe."""
    try:
        data = json.loads(paths.DEMO_CATALOG.read_text())
        return {"students": {s["id"]: list(s.get("courses", [])) for s in data.get("students", [])},
                "courses": sorted(c["id"] for c in data.get("courses", []))}
    except (OSError, ValueError, KeyError, TypeError):
        return None


def validate_token_request(student, courses):
    """Lista de problemas (vacía si sirve). `courses`: lista de códigos."""
    errors = []
    if not STUDENT_RE.fullmatch(student or ""):
        errors.append("Estudiante: use 1 a 40 letras, números, punto, guion o guion bajo.")
    if not courses:
        errors.append("Elija al menos una asignatura.")
    if len(courses) > MAX_COURSES:
        errors.append(f"Máximo {MAX_COURSES} asignaturas.")
    for code in courses:
        if not CODE_RE.fullmatch(code):
            errors.append(f"Asignatura «{code}»: use solo mayúsculas, números y guiones (hasta 20 caracteres).")
    return errors


def parse_courses(text):
    """«A, B  C» → ['A', 'B', 'C'] (separadores: coma, espacio, salto de línea; sin repetidos)."""
    seen = []
    for part in re.split(r"[\s,;]+", (text or "").strip().upper()):
        if part and part not in seen:
            seen.append(part)
    return seen


def token_command(student, courses):
    """Mismo comando que documentan setup-dev.sh e inicio-rapido.md (sin --ttl: el simulador usa 600 s, el máximo que
    acepta el motor). Lista de argumentos: nada pasa por un shell."""
    return ["java", "-jar", str(paths.SIMULATION_JAR), "token", "--key", str(paths.DEMO_PRIVATE_KEY), "--kid", KID,
            "--student", student, "--courses", ",".join(courses), "--iss", ISSUER, "--aud", AUDIENCE]


def ensure_jar():
    """Compila el simulador si falta el jar (igual que run-experiment.sh). Lanza RuntimeError si falla."""
    if paths.SIMULATION_JAR.exists():
        return
    out = subprocess.run(["./mvnw", "-B", "-q", "package", "-DskipTests", "-pl", "simulation", "-am"],
                         cwd=paths.REPO, capture_output=True, text=True, timeout=900)
    if out.returncode != 0 or not paths.SIMULATION_JAR.exists():
        raise RuntimeError("No se pudo compilar el simulador:\n" + (out.stderr or out.stdout)[-1500:])


def make_token(student, courses):
    """Firma un token de desarrollo con la llave de deploy/keys. Lanza ValueError (datos) o RuntimeError (no se pudo)."""
    if errors := validate_token_request(student, courses):
        raise ValueError(" ".join(errors))
    if not paths.DEMO_PRIVATE_KEY.exists():
        raise RuntimeError("Falta la llave de deploy/keys: enciende la demo una vez (crea las llaves de desarrollo).")
    ensure_jar()
    out = subprocess.run(token_command(student, courses), cwd=paths.REPO, capture_output=True, text=True, timeout=60)
    token = out.stdout.strip()
    if out.returncode != 0 or token.count(".") != 2:
        raise RuntimeError("El simulador no pudo firmar el token:\n" + (out.stderr or out.stdout)[-800:])
    return token
