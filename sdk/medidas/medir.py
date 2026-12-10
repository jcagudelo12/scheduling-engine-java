#!/usr/bin/env python3
"""Mide cuánto le cuesta el SDK a la base de la universidad, en modo `completa` o `incremental` (solo biblioteca estándar).

Reproduce las mediciones de sdk/medidas/README.md. Necesita Docker y las tres piezas en marcha (motor con
SIN_CATALOGO_DEMO=1, university/start.sh y sdk/start.sh) y la extensión pg_stat_statements
(`CREATE EXTENSION IF NOT EXISTS pg_stat_statements`, el script la crea).

  python3 sdk/medidas/medir.py --modo incremental --escenario trafico --duracion 180 --salida sdk/medidas/mi-corrida
  python3 sdk/medidas/medir.py --modo completa --escenario reposo --duracion 180 --salida ...
  python3 sdk/medidas/medir.py --estudiantes 30000 --modo incremental ...   # universidad grande (unos 4 400 grupos)
  python3 sdk/medidas/medir.py --modo ninguno --escenario reposo --duracion 60 --salida ...   # base sin SDK (referencia)

Por corrida: apaga el SDK, recarga los datos de la universidad (misma semilla: mismo punto de partida), lo arranca
en el modo pedido (sdk/start.sh con SDK_DETECCION), espera a que cargue, pone en cero
pg_stat_statements, y durante --duracion segundos toma muestras de CPU de los contenedores, mide el retraso con
university/tools/sonda_retraso.py y, si el escenario es `trafico`, genera inscripciones con university/tools/trafico.py.
Al final lee las consultas del usuario sdk_lector en pg_stat_statements y verifica con university/tools/verificar_motor.py.
Escribe en --salida: cpu.csv, consultas.csv, retraso.csv, trafico.txt, verificacion.txt, sdk.log y una fila en resumen.csv."""
import argparse
import csv
import json
import re
import statistics
import subprocess
import sys
import threading
import time
from pathlib import Path

RAIZ = Path(__file__).resolve().parents[2]
TOOLS = RAIZ / "university" / "tools"
DB, SDK = "universidad-db-1", "sdk-sdk-1"


def sh(*cmd, entrada=None, check=True, cwd=None, env=None):
    r = subprocess.run(cmd, capture_output=True, text=True, input=entrada, cwd=cwd, env=env)
    if check and r.returncode != 0:
        raise RuntimeError(f"{' '.join(cmd)} -> {r.returncode}: {r.stderr[-400:]}")
    return r.stdout


def psql(sql: str) -> str:
    return sh("docker", "exec", DB, "psql", "-U", "universidad", "-d", "universidad", "-At", "-F", "|", "-c", sql)


def reiniciar_sdk(modo: str, estudiantes: int, huella_cada: int = 0, intervalo: dict = None, huella_cada_ms: int = -1):
    import os
    entorno = dict(os.environ, SDK_DETECCION=modo)
    # Que nada heredado del entorno de quien llama cambie la configuración medida: solo lo que se pide aquí.
    for v in ("SDK_INTERVALO_MS", "SDK_INTERVALO_MIN_MS", "SDK_INTERVALO_MAX_MS", "SDK_HUELLA_CADA", "SDK_HUELLA_CADA_MS"):
        entorno.pop(v, None)
    if huella_cada:     # 0 = lo que traiga el entorno o el valor por defecto del SDK
        entorno["SDK_HUELLA_CADA"] = str(huella_cada)
    if huella_cada_ms >= 0:
        entorno["SDK_HUELLA_CADA_MS"] = str(huella_cada_ms)
    entorno.update(intervalo or {})     # vacío = intervalo adaptable con los valores por defecto del SDK
    sh(str(RAIZ / "sdk" / "start.sh"), "stop", env=entorno)
    if estudiantes:     # mismos datos de partida en cada corrida (misma semilla), con el SDK apagado
        sh(str(RAIZ / "university" / "start.sh"), "seed", "--reiniciar", "--estudiantes", str(estudiantes))
    if modo == "ninguno":
        return
    sh(str(RAIZ / "sdk" / "start.sh"), env=entorno)
    for _ in range(120):
        r = subprocess.run(["docker", "logs", SDK], capture_output=True, text=True)
        if "Carga completa (arranque)" in r.stdout + r.stderr:
            break
        time.sleep(1)
    else:
        raise RuntimeError("el SDK no cargó el catálogo a tiempo")


def muestrear_cpu(parar: threading.Event, filas: list, contenedores: list):
    while not parar.is_set():
        t = time.time()
        salida = sh("docker", "stats", "--no-stream", "--format", "{{.Name}} {{.CPUPerc}}", *contenedores, check=False)
        for linea in salida.splitlines():
            nombre, cpu = linea.split()
            filas.append((f"{t:.1f}", nombre, float(cpu.rstrip("%"))))
        parar.wait(0.5)


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--modo", choices=["completa", "incremental", "ninguno"], required=True)
    ap.add_argument("--escenario", choices=["reposo", "trafico"], required=True)
    ap.add_argument("--duracion", type=int, default=180)
    ap.add_argument("--tasa", type=float, default=5.0)
    ap.add_argument("--muestras", type=int, default=20, help="muestras de retraso (0 = no medir)")
    ap.add_argument("--estudiantes", type=int, default=2000,
                    help="antes de medir, recarga la universidad con este número de estudiantes (0 = no tocar los datos)")
    ap.add_argument("--tamano", default="", help="etiqueta del tamaño de la universidad, por ejemplo 1871-grupos")
    ap.add_argument("--huella-cada", type=int, default=0,
                    help="SDK_HUELLA_CADA: cada cuántos ciclos incrementales se calcula la huella (0 = el valor por defecto del SDK)")
    ap.add_argument("--huella-cada-ms", type=int, default=-1,
                    help="SDK_HUELLA_CADA_MS: cada cuántos ms, como mínimo, se calcula la huella (-1 = el valor por defecto del SDK, 10 000)")
    ap.add_argument("--intervalo-ms", type=int, default=0,
                    help="SDK_INTERVALO_MS: intervalo FIJO de lectura (0 = no fijar: adaptable)")
    ap.add_argument("--intervalo-min-ms", type=int, default=0, help="SDK_INTERVALO_MIN_MS (0 = el valor por defecto del SDK)")
    ap.add_argument("--intervalo-max-ms", type=int, default=0, help="SDK_INTERVALO_MAX_MS (0 = el valor por defecto del SDK)")
    ap.add_argument("--etiqueta", default="", help="texto libre que se anota en resumen.csv (por ejemplo 'fijo-2000' o 'adaptable')")
    ap.add_argument("--pausa-sonda", type=float, default=0,
                    help="segundos medios entre muestras de retraso (0 = se calcula para repartirlas en la duración). Con pausas largas "
                         "(20 s o más) el intervalo adaptable llega a su máximo entre muestras: mide el retraso en reposo de verdad")
    ap.add_argument("--salida", required=True)
    a = ap.parse_args()
    out = Path(a.salida).resolve()
    out.mkdir(parents=True, exist_ok=True)

    psql("CREATE EXTENSION IF NOT EXISTS pg_stat_statements")
    intervalo = {}
    if a.intervalo_ms:
        intervalo["SDK_INTERVALO_MS"] = str(a.intervalo_ms)
    if a.intervalo_min_ms:
        intervalo["SDK_INTERVALO_MIN_MS"] = str(a.intervalo_min_ms)
    if a.intervalo_max_ms:
        intervalo["SDK_INTERVALO_MAX_MS"] = str(a.intervalo_max_ms)
    reiniciar_sdk(a.modo, a.estudiantes, a.huella_cada, intervalo, a.huella_cada_ms)
    time.sleep(15)                       # que el SDK termine su arranque y se caliente la JVM
    psql("SELECT pg_stat_statements_reset()")
    marca_log = time.strftime("%Y-%m-%dT%H:%M:%S", time.gmtime())
    inicio = time.time()

    parar, cpu = threading.Event(), []
    hilo_cpu = threading.Thread(target=muestrear_cpu, args=(parar, cpu, [DB] if a.modo == "ninguno" else [DB, SDK]), daemon=True)
    hilo_cpu.start()

    procesos = []
    if a.escenario == "trafico":
        procesos.append(("trafico", subprocess.Popen(
            [sys.executable, str(TOOLS / "trafico.py"), "--tasa", str(a.tasa), "--duracion", str(a.duracion - 10),
             "--estudiantes", "300", "--salida", str(out / "trafico.csv")],
            stdout=open(out / "trafico.txt", "w"), stderr=subprocess.STDOUT, cwd=TOOLS)))
    if a.muestras and a.modo != "ninguno":
        pausa = a.pausa_sonda or max(2.0, (a.duracion - 25) / a.muestras - 1.2)
        procesos.append(("sonda", subprocess.Popen(
            [sys.executable, str(TOOLS / "sonda_retraso.py"), "--muestras", str(a.muestras), "--pausa", f"{pausa:.1f}",
             "--salida", str(out / "retraso.csv")],
            stdout=open(out / "retraso.txt", "w"), stderr=subprocess.STDOUT, cwd=TOOLS)))

    while time.time() - inicio < a.duracion:
        time.sleep(1)
    for nombre, p in procesos:
        try:
            p.wait(timeout=60)
        except subprocess.TimeoutExpired:
            p.terminate()
    parar.set()
    hilo_cpu.join(timeout=10)
    dur = time.time() - inicio

    # --- consultas del SDK según pg_stat_statements
    filas = psql("SELECT s.calls, round(s.total_exec_time::numeric, 2), s.rows, round(s.mean_exec_time::numeric, 3), "
                 "regexp_replace(left(s.query, 90), '\\s+', ' ', 'g'), "
                 "CASE WHEN s.query LIKE '%sdk_grupos_cambios%' THEN 'cambios' WHEN s.query LIKE '%FROM sdk_grupos%' THEN 'completa' "
                 "WHEN s.query LIKE '%sdk_huellas%' THEN 'huellas' ELSE 'otra' END FROM pg_stat_statements s JOIN pg_roles r ON r.oid = s.userid "
                 "WHERE r.rolname = 'sdk_lector' ORDER BY s.total_exec_time DESC").splitlines()
    consultas = [f.rsplit("|", 1)[0].split("|", 4) + [f.rsplit("|", 1)[1]] for f in filas]
    with open(out / "consultas.csv", "w", newline="") as f:
        w = csv.writer(f)
        w.writerow(["llamadas", "tiempo_total_ms", "filas", "media_ms", "consulta", "tipo"])
        w.writerows(consultas)
    sdk_ms = sum(float(c[1]) for c in consultas)
    sdk_filas = sum(int(c[2]) for c in consultas)
    sdk_llamadas = sum(int(c[0]) for c in consultas)
    # La consulta completa de grupos y la de cambios empiezan igual: el tipo se calcula en la base con el texto entero.
    lecturas_completas = sum(int(c[0]) for c in consultas if c[5] == "completa")
    lecturas_incr = sum(int(c[0]) for c in consultas if c[5] == "cambios")
    total_db_ms = float(psql("SELECT round(sum(total_exec_time)::numeric, 2) FROM pg_stat_statements WHERE dbid = (SELECT oid FROM pg_database WHERE datname='universidad')") or 0)

    with open(out / "cpu.csv", "w", newline="") as f:
        w = csv.writer(f)
        w.writerow(["epoch_s", "contenedor", "cpu_pct"])
        w.writerows(cpu)
    cpu_db = [c[2] for c in cpu if c[1] == DB]
    cpu_sdk = [c[2] for c in cpu if c[1] == SDK]

    # --- lo que hizo el SDK (INFO)
    # El registro del SDK sale por stderr.
    rl = subprocess.run(["docker", "logs", "--since", marca_log + "Z", SDK], capture_output=True, text=True) if a.modo != "ninguno" else None
    log = (rl.stdout + rl.stderr) if rl else ""
    (out / "sdk.log").write_text(log)
    enviados = sum(int(m) for m in re.findall(r"Ciclo: (\d+) cambios enviados", log))
    recargas = len(re.findall(r"Carga completa \(", log))
    log_ciclos = len(re.findall(r"Ciclo: ", log))

    # --- retraso
    retraso = {}
    if (out / "retraso.csv").exists():
        with open(out / "retraso.csv") as f:
            r = list(csv.DictReader(f))
        for col in ("primero_ms", "todas_ms"):
            v = sorted(int(x[col]) for x in r if x[col])
            if v:
                retraso[col] = (len(v), v[0], statistics.median(v), v[min(len(v) - 1, round(0.95 * (len(v) - 1)))],
                                v[min(len(v) - 1, round(0.99 * (len(v) - 1)))], v[-1])
            retraso["sin_ver_" + col] = len(r) - len(v)

    # --- verificación contra la base
    verif = ""
    if a.modo != "ninguno":
        v = subprocess.run([sys.executable, str(TOOLS / "verificar_motor.py"), "--muestra", "30", "--espera", "6"],
                           capture_output=True, text=True, cwd=TOOLS)
        verif = v.stdout + v.stderr
        (out / "verificacion.txt").write_text(verif)
    ops = 0
    if (out / "trafico.txt").exists():
        m = re.search(r"Listo: (\d+) operaciones", (out / "trafico.txt").read_text())
        ops = int(m.group(1)) if m else 0

    minutos = dur / 60
    resumen = {
        "tamano": a.tamano, "modo": a.modo, "etiqueta": a.etiqueta, "intervalo": intervalo or "adaptable-por-defecto",
        "huella_cada": a.huella_cada or "defecto", "huella_cada_ms": "defecto" if a.huella_cada_ms < 0 else a.huella_cada_ms, "escenario": a.escenario, "duracion_s": round(dur),
        "cpu_db_media_pct": round(statistics.mean(cpu_db), 2) if cpu_db else "",
        "cpu_db_max_pct": max(cpu_db) if cpu_db else "",
        "cpu_sdk_media_pct": round(statistics.mean(cpu_sdk), 2) if cpu_sdk else "",
        "sdk_consultas_ms_por_min": round(sdk_ms / minutos, 1),
        "sdk_cpu_db_equiv_pct": round(sdk_ms / (dur * 1000) * 100, 3),
        "sdk_filas_por_min": round(sdk_filas / minutos),
        "sdk_llamadas_por_min": round(sdk_llamadas / minutos),
        "lecturas_completas": lecturas_completas, "lecturas_incrementales": lecturas_incr,
        "db_total_ms_por_min": round(total_db_ms / minutos, 1),
        "operaciones_api": ops, "eventos_enviados": enviados, "cargas_completas_motor": recargas, "ciclos_con_actividad": log_ciclos,
        "retraso_primero_n_min_p50_p95_p99_max_ms": "/".join(f"{x:g}" for x in retraso.get("primero_ms", ())),
        "retraso_todas_n_min_p50_p95_p99_max_ms": "/".join(f"{x:g}" for x in retraso.get("todas_ms", ())),
        "retraso_sin_ver": retraso.get("sin_ver_primero_ms", ""),
        "verificacion": (re.search(r"RESULTADO: (.*)", verif).group(1) if re.search(r"RESULTADO: (.*)", verif) else ""),
    }
    nuevo = not (out / "resumen.csv").exists()
    with open(out / "resumen.csv", "a", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(resumen))
        if nuevo:
            w.writeheader()
        w.writerow(resumen)
    print(json.dumps(resumen, indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
