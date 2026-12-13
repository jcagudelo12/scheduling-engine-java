#!/usr/bin/env python3
"""Resumen y verificación de consistencia de la prueba del día de matrícula (la usa bench/dia-de-matricula.sh).

Solo usa la biblioteca estándar y `cryptography` (ya está en bench/requirements.txt; firma los tokens de verificación).

Subcomandos
  esperar-catalogo   espera a que el catálogo del motor coincida, grupo por grupo, con el cupo de la base
  pg-instantanea     guarda los contadores de PostgreSQL (para medir el nivel por diferencia)
  nivel              calcula TODO lo de un nivel: latencias por paso, resultados, sin_cupo y "sugerencia vieja", CPU y memoria
                     por contenedor, métricas del SDK y del motor (Prometheus) y la consistencia final contra PostgreSQL
  riesgo             vuelve a calcular `sin_cupo` y el análisis de riesgo de cupo desde los crudos de un nivel (sin la base)
  rafaga             cambia el cupo de muchos grupos a la vez y mide cuánto cuesta cada confirmación del SDK al publicar
  sonda              mide, con la base y el motor quietos, cuánto tarda UN cambio de cupo en verse en el motor y lo descompone
  tabla              junta los JSON de los niveles en tablas Markdown

La base se consulta con `docker exec <contenedor> psql` (sin publicar PostgreSQL) y el motor, por su puerto local: ver --help de cada uno.
"""
import argparse
import json
import math
import os
import re
import statistics
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

REPO = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(REPO / "university"))   # app/tokens.py (solo necesita `cryptography`)

PASOS = ("login", "combinaciones", "inscripcion", "alternativas", "sombra")


# ------------------------------------------------------------------ utilidades
def pct(valores, p):
    """Percentil p (0-100) por interpolación; None si no hay datos."""
    if not valores:
        return None
    v = sorted(valores)
    k = (len(v) - 1) * p / 100
    a, b = math.floor(k), math.ceil(k)
    return v[a] + (v[b] - v[a]) * (k - a)


def redondea(x, n=1):
    return None if x is None else round(x, n)


def psql(db, sql):
    """Filas (listas de texto) de una consulta; `db` es el nombre o id del contenedor de PostgreSQL."""
    r = subprocess.run(["docker", "exec", "-i", db, "psql", "-U", "universidad", "-d", "universidad", "-v", "ON_ERROR_STOP=1",
                        "-At", "-F", "\t", "-c", sql], capture_output=True, text=True)
    if r.returncode != 0:
        raise RuntimeError(f"psql falló: {r.stderr.strip()[:300]}")
    return [linea.split("\t") for linea in r.stdout.splitlines() if linea != ""]


def http(metodo, url, cuerpo=None, token=None, timeout=20):
    datos = None if cuerpo is None else json.dumps(cuerpo).encode()
    h = {"Accept": "application/json"}
    if datos is not None:
        h["Content-Type"] = "application/json"
    if token:
        h["Authorization"] = f"Bearer {token}"
    pedido = urllib.request.Request(url, data=datos, headers=h, method=metodo)
    try:
        with urllib.request.urlopen(pedido, timeout=timeout) as r:
            estado, bruto = r.status, r.read()
    except urllib.error.HTTPError as e:
        estado, bruto = e.code, e.read()
    try:
        return estado, json.loads(bruto.decode("utf-8", "replace"))
    except ValueError:
        return estado, None


# ------------------------------------------------------------------ catálogo del motor frente a la base
class Verificador:
    """Compara, grupo por grupo, el cupo que la base tiene con el que ve el motor. El motor no publica su catálogo, pero
    `POST /alternatives` con un token de UNA asignatura, la selección de UN grupo y `criteria: ["seats"]` devuelve en
    `scores.seats` el cupo exacto de ese grupo (o lo lista en `conflicts.without_seats` si es 0). Los tokens se firman con la
    llave de desarrollo, la misma que usa la universidad."""

    def __init__(self, motor, db, llave, iss, aud, kid):
        from app import tokens
        self.motor, self.db = motor.rstrip("/"), db
        self._tokens = tokens
        self.llave = tokens.cargar_llave(llave)
        self.cfg = dict(kid=kid, iss=iss, aud=aud)
        self._cache = {}

    def token(self, curso):
        t = self._cache.get(curso)
        if t is None or t[1] < time.time() + 60:
            self._cache[curso] = t = self._tokens.firmar(self.llave, sub="verificador", courses=[curso], ttl=600, **self.cfg)
        return t[0]

    def cupos_base(self):
        filas = psql(self.db, "SELECT codigo, asignatura, cupo_libre FROM grupos ORDER BY codigo")
        return {g: (c, int(libre)) for g, c, libre in filas}

    def cupo_motor(self, grupo, curso):
        estado, r = http("POST", f"{self.motor}/alternatives", {"selection": {curso: grupo}, "criteria": ["seats"]}, self.token(curso))
        if estado != 200 or r is None:
            return f"http {estado}"
        if grupo in {c["section"] for c in r["conflicts"]["without_seats"]}:
            return 0
        alt = r["alternatives"]
        if not alt or "scores" not in alt[0]:
            return "sin_alternativas"
        return alt[0]["scores"]["seats"]

    def pasada(self, grupos=None, hilos=16):
        """Lista de discrepancias (grupo, cupo en la base, cupo en el motor) sobre todos los grupos (o la muestra dada)."""
        base = self.cupos_base()
        objetivo = sorted(base) if grupos is None else [g for g in grupos if g in base]
        with ThreadPoolExecutor(hilos) as pool:
            vistos = list(pool.map(lambda g: self.cupo_motor(g, base[g][0]), objetivo))
        malos = [(g, base[g][1], m) for g, m in zip(objetivo, vistos) if m != base[g][1]]
        return len(objetivo), malos

    def meta(self):
        estado, r = http("POST", f"{self.motor}/combinations", {}, self.token(next(iter(self.cupos_base().values()))[0]))
        return {} if estado != 200 or r is None else {"catalog_seq": r.get("catalog_seq"), "stale": r.get("stale")}


def verificador_de(a):
    return Verificador(a.motor, a.db, a.llave, a.iss, a.aud, a.kid)


def esperar_quietud(db, estable=5, limite=300):
    """Espera a que la base deje de cambiar: la API puede seguir procesando solicitudes que k6 ya abandonó (su tiempo de espera
    venció), y comparar el motor con una base que todavía se mueve daría discrepancias falsas. Devuelve los segundos que tardó."""
    inicio, ultimo, desde = time.monotonic(), None, time.monotonic()
    while time.monotonic() - inicio < limite:
        actual = tuple(psql(db, "SELECT (SELECT count(*) FROM inscripciones), (SELECT sum(cupo_libre) FROM grupos), "
                                "(SELECT count(*) FROM pg_stat_activity WHERE datname = 'universidad' AND state <> 'idle' "
                                "AND usename = 'universidad' AND pid <> pg_backend_pid())")[0])
        if actual != ultimo or actual[2] != "0":
            ultimo, desde = actual, time.monotonic()
        elif time.monotonic() - desde >= estable:
            break
        time.sleep(1.0)
    return round(time.monotonic() - inicio - estable, 1)


def cmd_esperar_catalogo(a):
    v = verificador_de(a)
    inicio = time.monotonic()
    cola = esperar_quietud(a.db) if a.quietud else 0.0
    while True:
        total, malos = v.pasada()
        if not malos:
            print(json.dumps({"coincide": True, "grupos": total, "segundos_cola_de_la_api": cola,
                              "segundos": round(time.monotonic() - inicio, 1)}))
            return 0
        if time.monotonic() - inicio > a.espera:
            print(json.dumps({"coincide": False, "grupos": total, "discrepancias": len(malos), "ejemplos": malos[:10],
                              "segundos": round(time.monotonic() - inicio, 1)}))
            return 1
        time.sleep(1.0)


# ------------------------------------------------------------------ tokens de sesiones ya abiertas
def cmd_tokens(a):
    """Firma (con la llave de desarrollo, la misma que usa la universidad) un token de 15 minutos por estudiante, en orden E000001...
    Su campo `courses` es el mismo que daría POST /auth/login: las asignaturas del nivel que tienen grupos (hasta 12)."""
    from app import tokens
    llave = tokens.cargar_llave(a.llave)
    filas = psql(a.db, f"""SELECT e.codigo, array_to_string(ARRAY(
                             SELECT pe.asignatura FROM plan_estudios pe WHERE pe.programa = e.programa AND pe.nivel = e.semestre
                               AND EXISTS (SELECT 1 FROM grupos g JOIN periodos p ON p.codigo = g.periodo AND p.activo WHERE g.asignatura = pe.asignatura)
                             ORDER BY pe.asignatura LIMIT {tokens.MAX_ASIGNATURAS}), ',')
                           FROM estudiantes e ORDER BY e.codigo LIMIT {int(a.cuantos)}""")
    salida = [tokens.firmar(llave, kid=a.kid, iss=a.iss, aud=a.aud, sub=cod, courses=[c for c in cursos.split(",") if c], ttl=900)[0]
              for cod, cursos in filas]
    Path(a.salida).write_text(json.dumps(salida))
    return 0


# ------------------------------------------------------------------ sonda de propagación (un cambio, con todo quieto)
def cmd_sonda(a):
    """Cambia a mano el cupo de unos grupos en la base (uno cada pocos segundos, con la universidad y el motor en reposo) y mide cuánto
    tarda cada cambio en verse en el motor: `total_primera` hasta la primera respuesta del motor con el cupo nuevo y `total_todas` hasta que
    ocho respuestas seguidas lo traen (las dos réplicas, que Traefik alterna). El retraso que el SDK mide por su cuenta (de la hora en que
    empezó la transacción a la confirmación del motor) sale de Prometheus, así que la diferencia es lo que tarda el motor en aplicarlo y
    contestar (ingesta, NATS y réplica), sin el SDK. Los cupos se devuelven al terminar."""
    import random
    v = verificador_de(a)
    filas = psql(a.db, f"SELECT codigo, asignatura, cupo_libre FROM grupos WHERE cupo_libre >= 3 ORDER BY random() LIMIT {int(a.veces)}")
    if len(filas) < a.veces:
        print("no hay grupos con cupo suficiente para la sonda", file=sys.stderr)
        return 1
    proc = subprocess.Popen(["docker", "exec", "-i", a.db, "psql", "-U", "universidad", "-d", "universidad", "-At", "-q"],
                            stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, bufsize=1)

    def ejecutar(sql):
        proc.stdin.write(sql + "\nSELECT 'LISTO';\n")
        proc.stdin.flush()
        for linea in proc.stdout:
            if linea.strip() == "LISTO":
                return time.time()
        raise RuntimeError("psql se cerró")

    primera, todas, perdidas = [], [], 0
    t_ini = time.time()
    for g, curso, libre in filas:
        esperado = int(libre) - 1
        if v.cupo_motor(g, curso) != int(libre):
            perdidas += 1   # el motor no estaba al día antes de empezar: no sirve esta muestra
            continue
        t_commit = ejecutar(f"UPDATE grupos SET cupo_libre = cupo_libre - 1, actualizado_en = now() WHERE codigo = '{g}';")
        t_primera = t_racha = None
        seguidas = 0
        while time.time() - t_commit < 20:
            ok = v.cupo_motor(g, curso) == esperado
            ahora = time.time()
            if ok:
                t_primera = t_primera or ahora
                t_racha = t_racha or ahora
                seguidas += 1
                if seguidas >= 8:
                    break
            else:
                seguidas, t_racha = 0, None
        if seguidas >= 8:
            primera.append(t_primera - t_commit)
            todas.append(t_racha - t_commit)
        else:
            perdidas += 1
        time.sleep(a.pausa + random.random() * a.pausa_extra)   # al azar respecto de las lecturas del SDK
    t_fin = time.time()
    time.sleep(12)   # que Prometheus raspe el final (cada 5 s)
    ventana = int(time.time() - t_ini) + 5
    ahora = time.time()
    retraso = un_valor(prom(a.prometheus, f"sum(increase(sdk_retraso_publicacion_seconds_sum[{ventana}s])) / "
                                          f"sum(increase(sdk_retraso_publicacion_seconds_count[{ventana}s]))", ahora))
    eventos = un_valor(prom(a.prometheus, f"sum(increase(sdk_retraso_publicacion_seconds_count[{ventana}s]))", ahora))
    for g, curso, libre in filas:   # devolver los cupos
        ejecutar(f"UPDATE grupos SET cupo_libre = {int(libre)}, actualizado_en = now() WHERE codigo = '{g}';")
    proc.stdin.close()
    proc.wait(timeout=10)

    def resumen(xs):
        return {"p50": redondea(1000 * pct(xs, 50), 0), "p95": redondea(1000 * pct(xs, 95), 0), "medio": redondea(1000 * statistics.fmean(xs), 0),
                "max": redondea(1000 * max(xs), 0)} if xs else None

    medio_primera = statistics.fmean(primera) if primera else None
    out = {"mediciones": len(primera), "perdidas": perdidas, "duracion_s": round(t_fin - t_ini),
           "total_primera_respuesta_ms": resumen(primera), "total_todas_las_replicas_ms": resumen(todas),
           "sdk_retraso_medio_s": retraso, "sdk_eventos_en_la_ventana": eventos,
           "motor_medio_ms": redondea(1000 * (medio_primera - retraso), 0) if medio_primera is not None and retraso is not None else None}
    Path(a.salida).write_text(json.dumps(out, indent=1, ensure_ascii=False))
    print(json.dumps(out, ensure_ascii=False))
    return 0


def cmd_rafaga(a):
    """Cambia a la vez el cupo de `--n` grupos (una sola transacción) con todo en reposo y mide, con el histograma de retraso del SDK, cuánto
    tarda en publicar la ráfaga: el SDK envía los cambios de UNO en uno esperando la confirmación de cada uno, así que el retraso medio
    crece con el tamaño de la ráfaga. De ahí sale cuánto cuesta cada confirmación. Cada ráfaga se deshace con otra (que no se mide)."""
    filas = [f[0] for f in psql(a.db, f"SELECT codigo FROM grupos WHERE cupo_libre >= 3 ORDER BY random() LIMIT {int(a.n)}")]
    lista = ", ".join("'" + g.replace("'", "''") + "'" for g in filas)
    resultados = []

    def total():
        ahora = time.time()
        sumas = un_valor(prom(a.prometheus, "sum(sdk_retraso_publicacion_seconds_sum)", ahora))
        cuenta = un_valor(prom(a.prometheus, "sum(sdk_retraso_publicacion_seconds_count)", ahora))
        return sumas, cuenta

    for _ in range(a.veces):
        time.sleep(a.espera)   # que el intervalo adaptable del SDK vuelva a su máximo y Prometheus raspe
        s0, c0 = total()
        psql(a.db, f"UPDATE grupos SET cupo_libre = cupo_libre - 1, actualizado_en = now() WHERE codigo IN ({lista})")
        time.sleep(a.espera)
        s1, c1 = total()
        if None not in (s0, c0, s1, c1) and c1 > c0:
            resultados.append({"eventos": round(c1 - c0), "retraso_medio_s": round((s1 - s0) / (c1 - c0), 3)})
        psql(a.db, f"UPDATE grupos SET cupo_libre = cupo_libre + 1, actualizado_en = now() WHERE codigo IN ({lista})")
    medios = [r["retraso_medio_s"] for r in resultados]
    out = {"n": len(filas), "rafagas": resultados, "retraso_medio_s": redondea(statistics.fmean(medios), 3) if medios else None}
    Path(a.salida).write_text(json.dumps(out, indent=1, ensure_ascii=False))
    print(json.dumps(out, ensure_ascii=False))
    return 0


# ------------------------------------------------------------------ instantánea de PostgreSQL
def pg_contadores(db):
    f = psql(db, "SELECT deadlocks, xact_commit, xact_rollback, temp_files FROM pg_stat_database WHERE datname = 'universidad'")[0]
    return dict(zip(("deadlocks", "xact_commit", "xact_rollback", "temp_files"), map(int, f)))


def cmd_pg_instantanea(a):
    Path(a.salida).write_text(json.dumps(pg_contadores(a.db)))
    return 0


# ------------------------------------------------------------------ lectura de los registros de k6
def leer_estudiantes(ruta):
    est = []
    for linea in Path(ruta).read_text(errors="replace").splitlines():
        if linea.startswith("MATR|"):
            try:
                est.append(json.loads(linea[5:]))
            except ValueError:
                pass
    return est


def latencias(est, t0):
    """Por paso: n, percentiles exactos, estados HTTP y rendimiento (solicitudes por segundo en la mejor ventana de 5 s)."""
    porpaso = defaultdict(list)
    for e in est:
        for paso, estado, ms, ini in e["pasos"]:
            porpaso[paso].append((estado, ms, ini))
    salida = {}
    for paso in PASOS:
        filas = porpaso.get(paso, [])
        ms = [f[1] for f in filas]
        estados = Counter(f[0] for f in filas)
        segs = Counter(int((f[2] - t0) // 1000) for f in filas)
        mejor = max((sum(segs.get(s + k, 0) for k in range(5)) / 5 for s in segs), default=0)
        salida[paso] = {"n": len(filas), "p50": redondea(pct(ms, 50)), "p95": redondea(pct(ms, 95)), "p99": redondea(pct(ms, 99)),
                        "max": max(ms, default=None), "estados": dict(sorted(estados.items())), "rps_pico_5s": redondea(mejor)}
    return salida


def serie_p95(est, t0, paso, ventana=10):
    """p95 del paso por tramos de `ventana` segundos desde el inicio (para ver cuándo empieza a degradarse)."""
    tramos = defaultdict(list)
    for e in est:
        for p, estado, ms, ini in e["pasos"]:
            if p == paso:
                tramos[int((ini - t0) // (ventana * 1000))].append(ms)
    return {k * ventana: [len(v), redondea(pct(v, 95))] for k, v in sorted(tramos.items())}


# ------------------------------------------------------------------ CPU y memoria (docker stats)
def a_mib(texto):
    m = re.match(r"([\d.]+)\s*([KMG]i?B)", texto)
    if not m:
        return None
    return float(m.group(1)) * {"KB": 1 / 1024, "KiB": 1 / 1024, "MB": 1, "MiB": 1, "GB": 1024, "GiB": 1024}[m.group(2)]


def recursos(ruta, t0, t1):
    """Por contenedor (sin el prefijo del proyecto): CPU media y p95 (100 % = un hilo) durante la ventana y memoria máxima (MiB)."""
    cpu, mem = defaultdict(list), defaultdict(list)
    if ruta and Path(ruta).exists():
        for linea in Path(ruta).read_text().splitlines():
            partes = linea.split()
            if len(partes) < 4:
                continue
            ts, nombre, c = int(partes[0]), partes[1], partes[2].rstrip("%")
            if not (t0 <= ts <= t1):
                continue
            nombre = re.sub(r"^dm-(?:(?:motor|universidad|sdk)-)?", "", nombre)
            nombre = re.sub(r"-\d+$", "", nombre) if not nombre.startswith("engine") else nombre
            try:
                cpu[nombre].append(float(c))
            except ValueError:
                continue
            m = a_mib(partes[3])
            if m is not None:
                mem[nombre].append(m)
    return {n: {"cpu_media": redondea(statistics.fmean(v)), "cpu_p95": redondea(pct(v, 95)), "cpu_max": redondea(max(v)),
                "mem_max_mib": redondea(max(mem[n]), 0) if mem[n] else None} for n, v in sorted(cpu.items())}


# ------------------------------------------------------------------ Prometheus
def prom(url, consulta, instante):
    try:
        q = urllib.parse.urlencode({"query": consulta, "time": f"{instante:.3f}"})
        with urllib.request.urlopen(f"{url}/api/v1/query?{q}", timeout=15) as r:
            datos = json.load(r)
        return datos["data"]["result"]
    except Exception as e:   # noqa: BLE001 - una métrica que falta no debe tumbar el resumen
        return [{"error": str(e)}]


def un_valor(res, defecto=None):
    try:
        v = float(res[0]["value"][1])
        return defecto if math.isnan(v) else v
    except (KeyError, IndexError, ValueError, TypeError):
        return defecto


def metricas_prometheus(url, t0, t1):
    ventana = int(t1 - t0) + 10
    out = {}
    for q in (0.5, 0.95, 0.99):
        out[f"sdk_retraso_p{int(q * 100)}_s"] = un_valor(prom(
            url, f"histogram_quantile({q}, sum(increase(sdk_retraso_publicacion_seconds_bucket[{ventana}s])) by (le))", t1))
    out["sdk_retraso_medio_s"] = un_valor(prom(
        url, f"sum(increase(sdk_retraso_publicacion_seconds_sum[{ventana}s])) / sum(increase(sdk_retraso_publicacion_seconds_count[{ventana}s]))", t1))
    out["sdk_cambios_publicados"] = un_valor(prom(url, f"sum(increase(sdk_cambios_publicados_total[{ventana}s]))", t1))
    out["sdk_filas_leidas"] = un_valor(prom(url, f"sum(increase(sdk_filas_leidas_total[{ventana}s]))", t1))
    out["sdk_ciclos"] = un_valor(prom(url, f"sum(increase(sdk_ciclos_total[{ventana}s]))", t1))
    out["sdk_intervalo_medio_s"] = un_valor(prom(url, f"avg_over_time(sdk_intervalo_actual_seconds[{ventana}s])", t1))
    out["sdk_lectura_total_s"] = un_valor(prom(url, f"sum(increase(sdk_lectura_duracion_seconds_sum[{ventana}s]))", t1))
    out["motor_seguidor_pendientes_max"] = un_valor(prom(url, f"max(max_over_time(sched_follower_lag{{role=\"query\"}}[{ventana}s]))", t1))
    out["sdk_errores"] = un_valor(prom(url, f"sum(increase(sdk_errores_total[{ventana}s]))", t1), 0)
    out["sdk_cargas_completas"] = un_valor(prom(url, f"sum(increase(sdk_cargas_completas_total[{ventana}s]))", t1), 0)
    out["sdk_reconexiones_jdbc"] = un_valor(prom(url, f"sum(increase(sdk_reconexiones_jdbc_total[{ventana}s]))", t1), 0)
    out["sdk_lectura_p95_s"] = un_valor(prom(
        url, f"histogram_quantile(0.95, sum(increase(sdk_lectura_duracion_seconds_bucket[{ventana}s])) by (le))", t1))
    # Envío de los cambios de cada ciclo (métrica sdk_envio_duracion_seconds, desde el 2026-12-13): del primero escrito a la confirmación del último.
    out["sdk_envio_ciclos"] = un_valor(prom(url, f"sum(increase(sdk_envio_duracion_seconds_count[{ventana}s]))", t1))
    out["sdk_envio_medio_s"] = un_valor(prom(
        url, f"sum(increase(sdk_envio_duracion_seconds_sum[{ventana}s])) / sum(increase(sdk_envio_duracion_seconds_count[{ventana}s]))", t1))
    out["sdk_envio_total_s"] = un_valor(prom(url, f"sum(increase(sdk_envio_duracion_seconds_sum[{ventana}s]))", t1))
    for q in (0.5, 0.95, 0.99):
        out[f"sdk_envio_p{int(q * 100)}_s"] = un_valor(prom(
            url, f"histogram_quantile({q}, sum(increase(sdk_envio_duracion_seconds_bucket[{ventana}s])) by (le))", t1))
    out["sdk_envio_cambios_por_ciclo_medio"] = un_valor(prom(
        url, f"sum(increase(sdk_envio_cambios_por_ciclo_sum[{ventana}s])) / sum(increase(sdk_envio_cambios_por_ciclo_count[{ventana}s]))", t1))
    for uri in ("/combinations", "/alternatives"):
        sel = f'job="sched-engine",uri="{uri}"'
        out[f"motor_{uri.strip('/')}_servidor_p95_s"] = un_valor(prom(
            url, f"histogram_quantile(0.95, sum(increase(http_server_requests_seconds_bucket{{{sel}}}[{ventana}s])) by (le))", t1))
        out[f"motor_{uri.strip('/')}_servidor_medio_s"] = un_valor(prom(
            url, f"sum(increase(http_server_requests_seconds_sum{{{sel}}}[{ventana}s])) / sum(increase(http_server_requests_seconds_count{{{sel}}}[{ventana}s]))", t1))
        out[f"motor_{uri.strip('/')}_5xx"] = un_valor(prom(
            url, f'sum(increase(http_server_requests_seconds_count{{{sel},status=~"5.."}}[{ventana}s]))', t1), 0)
    return out


def series_prometheus(url, t0, t1, paso=5):
    """Series (cada `paso` s) de lo que explica el retraso: pendientes del seguidor del motor (mensajes de NATS que la réplica de consulta
    aún no aplicó), intervalo vigente del SDK y retraso medio de publicación del SDK por tramo. Devuelve {nombre: [[epoch_s, valor], ...]}."""
    def rango(consulta):
        try:
            q = urllib.parse.urlencode({"query": consulta, "start": f"{t0:.0f}", "end": f"{t1:.0f}", "step": paso})
            with urllib.request.urlopen(f"{url}/api/v1/query_range?{q}", timeout=20) as r:
                res = json.load(r)["data"]["result"]
            return [[float(t), float(x)] for t, x in res[0]["values"]] if res else []
        except Exception:   # noqa: BLE001
            return []
    return {"motor_seguidor_pendientes_max": rango('max(sched_follower_lag{role="query"})'),
            "sdk_intervalo_actual_s": rango("max(sdk_intervalo_actual_seconds)"),
            "sdk_retraso_medio_s": rango("sum(rate(sdk_retraso_publicacion_seconds_sum[10s])) / sum(rate(sdk_retraso_publicacion_seconds_count[10s]))"),
            "sdk_cambios_por_s": rango("sum(rate(sdk_cambios_publicados_total[10s]))")}


# ------------------------------------------------------------------ consistencia contra PostgreSQL
def consistencia(db, est, v):
    r = {}
    r["grupos_sobreinscritos"] = psql(db, """SELECT g.codigo, g.cupo_total, count(i.*) FROM grupos g LEFT JOIN inscripciones i ON i.grupo = g.codigo
                                             GROUP BY g.codigo HAVING count(i.*) > g.cupo_total""")
    r["cupo_fuera_de_rango"] = psql(db, "SELECT codigo, cupo_libre, cupo_total FROM grupos WHERE cupo_libre < 0 OR cupo_libre > cupo_total")
    r["cupo_libre_no_cuadra_con_inscritos"] = psql(
        db, """SELECT g.codigo, g.cupo_total, g.cupo_libre, count(i.*) FROM grupos g LEFT JOIN inscripciones i ON i.grupo = g.codigo
               GROUP BY g.codigo HAVING g.cupo_total - g.cupo_libre <> count(i.*)""")
    r["estudiantes_con_choque_de_horario"] = psql(
        db, """SELECT DISTINCT i1.estudiante FROM inscripciones i1 JOIN inscripciones i2 ON i2.estudiante = i1.estudiante AND i1.grupo < i2.grupo
               JOIN horarios h1 ON h1.grupo = i1.grupo JOIN horarios h2 ON h2.grupo = i2.grupo AND h2.dia = h1.dia
                    AND h1.hora_inicio < h2.hora_fin AND h2.hora_inicio < h1.hora_fin""")
    r["estudiantes_sobre_el_tope_de_creditos"] = psql(
        db, """SELECT i.estudiante, sum(a.creditos) FROM inscripciones i JOIN grupos g ON g.codigo = i.grupo
               JOIN asignaturas a ON a.codigo = g.asignatura GROUP BY i.estudiante
               HAVING sum(a.creditos) > (SELECT max_creditos FROM periodos WHERE activo) AND (SELECT max_creditos FROM periodos WHERE activo) > 0""")
    r["asignatura_repetida_en_un_estudiante"] = psql(
        db, """SELECT i.estudiante, g.asignatura FROM inscripciones i JOIN grupos g ON g.codigo = i.grupo GROUP BY 1, 2 HAVING count(*) > 1""")
    r["inscripcion_de_asignatura_no_habilitada"] = psql(
        db, """SELECT i.estudiante, i.grupo FROM inscripciones i JOIN estudiantes e ON e.codigo = i.estudiante JOIN grupos g ON g.codigo = i.grupo
               WHERE NOT EXISTS (SELECT 1 FROM plan_estudios p WHERE p.programa = e.programa AND p.nivel = e.semestre AND p.asignatura = g.asignatura)""")
    # Todo o nada: lo que hay en la base para cada estudiante debe ser exactamente lo que la universidad le confirmó (201), o
    # nada. Solo si una inscripción terminó con error de red o 5xx (no sabemos qué pasó) se admite también "todo ese lote".
    en_base = defaultdict(set)
    for e, g in psql(db, "SELECT estudiante, grupo FROM inscripciones"):
        en_base[e].add(g)
    a_medias, inciertos_ok = [], 0
    for e in est:
        ok = next((frozenset(i["grupos"]) for i in e["intentos"] if i["estado"] == 201), None)
        dudosos = [frozenset(i["grupos"]) for i in e["intentos"] if i["estado"] not in (201, 409, 422)]
        base = frozenset(en_base.pop(e["e"], set()))
        if ok is not None:
            bien = base == ok
        else:
            bien = not base or base in dudosos
            if base and base in dudosos:
                inciertos_ok += 1
        if not bien:
            a_medias.append([e["e"], sorted(base), sorted(ok) if ok else []])
    r["inscripciones_a_medias_o_inesperadas"] = a_medias
    r["inscripciones_de_estudiantes_que_no_corrieron"] = [[e, sorted(g)] for e, g in en_base.items()]
    r["lotes_dudosos_que_si_quedaron_completos"] = inciertos_ok
    tot = psql(db, "SELECT (SELECT count(*) FROM inscripciones), (SELECT count(DISTINCT estudiante) FROM inscripciones), "
                   "(SELECT count(*) FROM grupos), (SELECT count(*) FROM grupos WHERE cupo_libre = 0), "
                   "(SELECT sum(cupo_total) FROM grupos), (SELECT sum(cupo_total - cupo_libre) FROM grupos)")[0]
    r["resumen_base"] = dict(zip(("inscripciones", "estudiantes_con_inscripcion", "grupos", "grupos_llenos", "cupos_totales", "cupos_ocupados"),
                                 map(int, tot)))
    # Catálogo del motor frente a la base (cupo por grupo). Tres pasadas para cubrir las réplicas del motor.
    malos, vistas = [], 0
    for _ in range(3):
        n, m = v.pasada()
        vistas = n
        malos += m
    r["catalogo_motor_vs_base"] = {"grupos_comparados": vistas, "pasadas": 3, "discrepancias": len(set(x[0] for x in malos)),
                                   "ejemplos": [list(x) for x in malos[:8]], **v.meta()}
    return r


def veredicto(c):
    """Lista de comprobaciones que fallaron (vacía = todo bien)."""
    malas = []
    for k in ("grupos_sobreinscritos", "cupo_fuera_de_rango", "cupo_libre_no_cuadra_con_inscritos", "estudiantes_con_choque_de_horario",
              "estudiantes_sobre_el_tope_de_creditos", "asignatura_repetida_en_un_estudiante", "inscripcion_de_asignatura_no_habilitada",
              "inscripciones_a_medias_o_inesperadas", "inscripciones_de_estudiantes_que_no_corrieron"):
        if c[k]:
            malas.append(f"{k}: {len(c[k])}")
    if c["catalogo_motor_vs_base"]["discrepancias"]:
        malas.append(f"catalogo_motor_vs_base: {c['catalogo_motor_vs_base']['discrepancias']}")
    return malas


# ------------------------------------------------------------------ sin_cupo y sugerencias viejas
def sin_cupo(db, est, volcado=None, volcado_capacidad=None):
    """Clasifica cada `sin_cupo`. `agotado[g]` es la hora en que se CONFIRMÓ la transacción que tomó el último cupo del grupo g.
      vieja     el grupo ya estaba agotado cuando el estudiante PIDIÓ la sugerencia: el motor ofreció algo que la universidad ya
                no tenía (retraso del SDK + del camino de consulta)
      carrera   se agotó DESPUÉS de recibir la sugerencia y antes de inscribir (el tiempo de pensar): no es culpa del motor
      en_vuelo  se agotó mientras se calculaba la sugerencia (entre que se pidió y se recibió)"""
    filas = psql(db, """SELECT grupo, floor(extract(epoch FROM ts) * 1000)::bigint FROM (
                          SELECT i.grupo, pg_xact_commit_timestamp(i.xmin) AS ts, g.cupo_total,
                                 row_number() OVER (PARTITION BY i.grupo ORDER BY pg_xact_commit_timestamp(i.xmin)) AS rn
                          FROM inscripciones i JOIN grupos g ON g.codigo = i.grupo) x WHERE rn = cupo_total""")
    agotado = {g: int(t) for g, t in filas}
    if volcado:   # hora (epoch ms) en que se confirmó la inscripción que agotó cada grupo: para analizar a mano los crudos
        Path(volcado).write_text(json.dumps(agotado))
    capacidad = {g: int(c) for g, c in psql(db, "SELECT codigo, cupo_total FROM grupos")}
    if volcado_capacidad:
        Path(volcado_capacidad).write_text(json.dumps(capacidad))
    return sin_cupo_de(agotado, capacidad, est)


def sin_cupo_de(agotado, capacidad, est):
    """La clasificación de `sin_cupo` a partir de `agotado` (grupo -> hora en ms) y `capacidad` (grupo -> cupo total); sirve también sin
    base, con los crudos (subcomando `riesgo`)."""
    clases, edades, fallos, otros = Counter(), [], 0, Counter()
    clase_de = {}   # id(intento) -> "vieja" | "en_vuelo" | "carrera" | "sin_dato" (para el análisis de riesgo de cupo)
    alt_aun_viejas = alt_total = repiten = 0
    for e in est:
        for i in e["intentos"]:
            if i["estado"] not in (409, 422):
                continue
            if i.get("codigo") != "sin_cupo":
                otros[i.get("codigo") or f"http_{i['estado']}"] += 1
                continue
            fallos += 1
            t = agotado.get(i.get("fallido"))
            if t is None:
                clases["sin_dato"] += 1
                clase_de[id(i)] = "sin_dato"
            elif t <= i["t_sug_ini"]:
                clases["vieja"] += 1
                edades.append(i["t_sug_ini"] - t)
                clase_de[id(i)] = "vieja"
            elif t <= i["t_sug_fin"]:
                clases["en_vuelo"] += 1
                clase_de[id(i)] = "en_vuelo"
            else:
                clases["carrera"] += 1
                clase_de[id(i)] = "carrera"
            if i.get("vieja_al_pedir_alt") is not None:
                alt_total += 1
                alt_aun_viejas += 1 if i["vieja_al_pedir_alt"] else 0
            if i.get("repite_mismos_grupos"):
                repiten += 1
    riesgo = riesgo_cupo(capacidad, est, clase_de)
    return {"sin_cupo": fallos, **{k: clases.get(k, 0) for k in ("vieja", "en_vuelo", "carrera", "sin_dato")},
            **({"riesgo_cupo": riesgo} if riesgo else {}),
            "edad_sugerencia_vieja_ms": {"p50": redondea(pct(edades, 50), 0), "p95": redondea(pct(edades, 95), 0),
                                         "max": max(edades, default=None)},
            "motor_seguia_ofreciendolo_al_pedir_alternativas": alt_aun_viejas, "alternativas_evaluadas": alt_total,
            "reintentos_con_los_mismos_grupos": repiten, "otros_conflictos": dict(otros)}


CUBOS_CUPO = ((0, 0, "0 (el motor ya lo daba sin cupo)"), (1, 1, "1"), (2, 2, "2"), (3, 5, "3-5"), (6, 10, "6-10"), (11, 20, "11-20"), (21, 10**9, "más de 20"))


def riesgo_cupo(capacidad, est, clase_de):
    """Con la medición "sombra" de k6 (SOMBRA=1 o 2): qué cupo tenía, SEGÚN EL MOTOR, la combinación sugerida en el momento de sugerirla
    (el menor entre sus grupos, el que mide el criterio `seats`), y cómo terminó cada intento de inscripción. Responde dos preguntas:
    ¿qué parte de las sugerencias viejas eran de combinaciones casi llenas? (lo que ganaría un criterio de riesgo de cupo) y ¿qué parte
    de las inscripciones que sí salieron usaban combinaciones casi llenas? (lo que costaría evitarlas). `None` si no hay medición."""
    # Si cuando se hizo la llamada sombra (unos milisegundos después de recibir la sugerencia) el motor ya daba por agotado algún grupo, el
    # "menor cupo" es 0: el motor se enteró justo después de sugerirlo, es decir, ya estaba por agotarse (le quedaba muy poco).
    intentos = []
    for e in est:
        for i in e["intentos"]:
            s = i.get("sombra")
            if isinstance(s, dict) and "err" not in s:
                if not s.get("valida") and s.get("min") is None:
                    s["min"] = 0
                if s.get("min") is not None:
                    intentos.append(i)
    if not intentos:
        return None

    def resultado(i):
        if i["estado"] == 201:
            return "inscrito"
        return clase_de.get(id(i), "otro")

    def cubo(m):
        return next(nombre for lo, hi, nombre in CUBOS_CUPO if lo <= m <= hi)

    por_cubo = {nombre: Counter() for _, _, nombre in CUBOS_CUPO}
    for i in intentos:
        por_cubo[cubo(i["sombra"]["min"])][resultado(i)] += 1
    tabla = {nombre: {"intentos": sum(c.values()), **dict(c)} for nombre, c in por_cubo.items()}

    def acum(lista, campo=lambda i: i["sombra"]["min"]):
        return {f"<= {k}": sum(1 for i in lista if campo(i) <= k) for k in (0, 1, 2, 3, 5, 10)}

    viejas = [i for i in intentos if resultado(i) == "vieja"]
    carreras = [i for i in intentos if resultado(i) in ("carrera", "en_vuelo")]
    ok = [i for i in intentos if resultado(i) == "inscrito"]
    # Cupo del grupo que falló, según el motor (solo se sabe con SOMBRA=2 y combinaciones con menor cupo <= umbral; si no, es mayor que el umbral)
    umbral = 5   # SOMBRA_UMBRAL de k6 (por defecto 5)
    grupo_falla = []
    for i in viejas:
        g, sombra = i.get("fallido"), i["sombra"]
        if sombra["min"] == 0:
            v = 0   # el motor se enteró de que se agotó justo después de sugerirlo (ya le quedaba muy poco)
        elif sombra["min"] > umbral:
            v = umbral + 1   # sin dato fino: todos sus grupos tenían más que el umbral (cota inferior)
        else:
            v = (sombra.get("grupos") or {}).get(g)   # None si no se preguntó grupo por grupo (SOMBRA=1)
        if v is not None:
            grupo_falla.append((v, capacidad.get(g)))
    out = {"intentos_con_medicion": len(intentos), "por_cupo_del_motor": tabla,
           "viejas": {"n": len(viejas), "menor_cupo_de_la_combinacion_acumulado": acum(viejas)},
           "carreras": {"n": len(carreras), "menor_cupo_de_la_combinacion_acumulado": acum(carreras)},
           "inscritos": {"n": len(ok), "menor_cupo_de_la_combinacion_acumulado": acum(ok)},
           "cupo_del_grupo_que_fallo_en_viejas": {
               "n": len(grupo_falla),
               **{f"<= {k}": sum(1 for v, _ in grupo_falla if v <= k) for k in (1, 2, 5)},
               "<= 5 % de su capacidad": sum(1 for v, c in grupo_falla if c and v <= 0.05 * c)}}
    # Estudiantes que terminaron inscritos usando alguna combinación (el intento exitoso) con menor cupo <= k
    out["estudiantes_inscritos_con_combinacion_casi_llena"] = {f"<= {k}": sum(1 for i in ok if i["sombra"]["min"] <= k) for k in (1, 2, 5)}
    out["capacidad_max_de_un_grupo"] = max(capacidad.values(), default=None)
    listas = listas_por_cupo(est)
    if listas:
        out["listas_de_combinaciones"] = listas
    return out


def listas_por_cupo(est):
    """Con SOMBRA=3: de las listas de combinaciones que /combinations devolvió (`lista_min` = menor cupo de cada una según el motor), ¿había
    dentro de la propia lista opciones con más cupo que la primera? Y, si el estudiante hubiera tomado la de mayor menor-cupo (en vez de la
    primera), ¿cuánto subiría la probabilidad de inscribirse al primer intento? (estimada con la tasa de éxito observada por cupo en los
    primeros intentos de ESTA corrida; no considera que el reordenamiento movería la demanda a otros grupos)."""
    listas = [e["lista_min"] for e in est if e.get("lista_min") and all(m is not None for m in e["lista_min"])]
    if not listas:
        return None
    # tasa de éxito en el primer intento según el menor cupo de lo que se intentó
    por_cubo = defaultdict(lambda: [0, 0])
    for e in est:
        if e["intentos"] and isinstance(e["intentos"][0].get("sombra"), dict) and e["intentos"][0]["sombra"].get("min") is not None:
            m = e["intentos"][0]["sombra"]["min"]
            c = por_cubo[next(n for lo, hi, n in CUBOS_CUPO if lo <= m <= hi)]
            c[0] += 1
            c[1] += 1 if e["intentos"][0]["estado"] == 201 else 0

    def tasa(m):
        c = por_cubo[next(n for lo, hi, n in CUBOS_CUPO if lo <= m <= hi)]
        return c[1] / c[0] if c[0] else 0.0

    n = len(listas)
    primera_baja = [l for l in listas if l[0] <= 2]
    return {
        "listas": n, "combinaciones_por_lista_media": redondea(statistics.fmean(len(l) for l in listas), 2),
        "la_primera_tiene_menor_cupo_<=_2": len(primera_baja), "la_primera_tiene_menor_cupo_<=_5": sum(1 for l in listas if l[0] <= 5),
        "de_esas_(<=_2)_alguna_otra_de_la_lista_tiene_>=_3": sum(1 for l in primera_baja if max(l) >= 3),
        "de_esas_(<=_2)_alguna_otra_de_la_lista_tiene_>=_6": sum(1 for l in primera_baja if max(l) >= 6),
        "alguna_de_la_lista_tiene_>=_6": sum(1 for l in listas if max(l) >= 6),
        "menor_cupo_de_la_primera_p50_p25": [pct([l[0] for l in listas], 50), pct([l[0] for l in listas], 25)],
        "menor_cupo_de_la_mejor_p50_p25": [pct([max(l) for l in listas], 50), pct([max(l) for l in listas], 25)],
        "exito_1er_intento_esperado_con_la_primera": redondea(100 * statistics.fmean(tasa(l[0]) for l in listas), 1),
        "exito_1er_intento_esperado_con_la_de_mas_cupo": redondea(100 * statistics.fmean(tasa(max(l)) for l in listas), 1),
    }


def conteo_registros(contenedor, desde):
    """Cuántas líneas con error hay en el registro de un contenedor desde `desde` (epoch s)."""
    r = subprocess.run(["docker", "logs", "--since", str(int(desde)), contenedor], capture_output=True, text=True)
    texto = (r.stdout + r.stderr)
    return {"lineas": texto.count("\n"), "traceback": texto.count("Traceback"), "pool_timeout": texto.count("PoolTimeout"),
            "deadlock": texto.lower().count("deadlock"), "error": len(re.findall(r"\bERROR\b", texto)),
            "muestra": [l[:200] for l in texto.splitlines() if re.search(r"Traceback|PoolTimeout|deadlock|ERROR", l)][:3]}


def cmd_riesgo(a):
    """Vuelve a calcular `sin_cupo` (con el análisis de riesgo de cupo) desde los crudos de un nivel, sin la base: el registro de k6 y los
    volcados `.agotado.json` y `.capacidad.json` que escribe `nivel`."""
    est = leer_estudiantes(a.k6_log)
    agotado = json.loads(Path(a.agotado).read_text())
    capacidad = json.loads(Path(a.capacidad).read_text())
    out = sin_cupo_de(agotado, capacidad, est)
    if a.salida:
        Path(a.salida).write_text(json.dumps(out, indent=1, ensure_ascii=False))
    print(json.dumps(out, ensure_ascii=False))
    return 0


# ------------------------------------------------------------------ nivel
def cmd_nivel(a):
    est = leer_estudiantes(a.k6_log)
    k6 = json.loads(Path(a.k6_resumen).read_text()) if a.k6_resumen and Path(a.k6_resumen).exists() else {}
    t0, t1, tfin = a.t0, a.t1, a.tfin   # inicio de k6, fin de k6 y fin del asentamiento (epoch s)
    out = {"nivel": a.nombre, "estudiantes_pedidos": a.estudiantes, "estudiantes_con_registro": len(est), "k6": k6}
    out["pico_estudiantes_s"] = redondea(k6.get("tasa_pico_estudiantes_s"))
    out["segundos_hasta_catalogo_consistente"] = a.convergencia
    out["segundos_de_cola_en_la_api"] = a.cola
    res = Counter(e["resultado"] for e in est)
    n = max(1, len(est))
    out["resultados"] = dict(sorted(res.items()))
    out["tasa_exito_pct"] = redondea(100 * res.get("inscrito", 0) / n)
    llegaron = [e for e in est if e["intentos"]]
    out["exito_entre_quienes_llegaron_a_inscribir_pct"] = redondea(100 * res.get("inscrito", 0) / max(1, len(llegaron)))
    n_int = [len(e["intentos"]) for e in llegaron]
    out["intentos_por_estudiante"] = {"media": redondea(statistics.fmean(n_int), 2) if n_int else None, "p95": pct(n_int, 95),
                                      "max": max(n_int, default=None), "distribucion": dict(sorted(Counter(n_int).items()))}
    out["intentos_totales"] = sum(n_int)
    exitosos = [e for e in est if e["resultado"] == "inscrito"]
    out["duracion_jornada_s"] = {"p50": redondea(pct([(e["t1"] - e["t0"]) / 1000 for e in est if "t1" in e], 50)),
                                 "p95": redondea(pct([(e["t1"] - e["t0"]) / 1000 for e in est if "t1" in e], 95))}
    ref = min((e["t0"] for e in est), default=t0 * 1000)   # la primera llegada: el "segundo 0" de las series
    out["pasos"] = latencias(est, ref)
    out["p95_login_por_10s"] = serie_p95(est, ref, "login")
    out["p95_inscripcion_por_10s"] = serie_p95(est, ref, "inscripcion")
    codigos = Counter()
    for p in out["pasos"].values():
        for s, c in p["estados"].items():
            codigos[int(s) // 100 if int(s) else 0] += c
    out["errores_http"] = {"5xx": codigos.get(5, 0), "red_o_timeout": codigos.get(0, 0),
                           "429": sum(p["estados"].get("429", 0) for p in out["pasos"].values()),
                           "401": sum(p["estados"].get("401", 0) for p in out["pasos"].values())}
    out["recursos"] = recursos(a.stats, t0, t1 + 5)
    out["prometheus"] = metricas_prometheus(a.prometheus, t0, tfin)
    Path(a.k6_log).with_name(Path(a.k6_log).name.replace(".k6.log", ".series.json")).write_text(json.dumps(series_prometheus(a.prometheus, t0, tfin)))
    v = verificador_de(a)
    crudo = lambda sufijo: str(Path(a.k6_log).with_name(Path(a.k6_log).name.replace(".k6.log", sufijo)))   # noqa: E731
    out["sin_cupo"] = sin_cupo(a.db, est, crudo(".agotado.json"), crudo(".capacidad.json"))
    c = consistencia(a.db, est, v)
    out["consistencia"] = c
    out["consistencia_fallos"] = veredicto(c)
    top = psql(a.db, """SELECT left(regexp_replace(query, '\\s+', ' ', 'g'), 90), calls, round(total_exec_time::numeric, 0),
                               round(mean_exec_time::numeric, 2), rows FROM pg_stat_statements
                        WHERE dbid = (SELECT oid FROM pg_database WHERE datname = 'universidad') AND query NOT ILIKE '%pg_stat%'
                        ORDER BY total_exec_time DESC LIMIT 6""")
    out["pg_consultas_top"] = [{"consulta": q, "llamadas": int(n_), "total_ms": float(t), "medio_ms": float(m)} for q, n_, t, m, _ in top]
    ahora, ini = pg_contadores(a.db), json.loads(Path(a.pg_ini).read_text()) if a.pg_ini else {}
    out["pg_contadores"] = {k: ahora[k] - ini.get(k, 0) for k in ahora}
    out["registros"] = {nombre: conteo_registros(cont, t0) for nombre, cont in (a.registros or [])}
    Path(a.salida).write_text(json.dumps(out, indent=1, ensure_ascii=False))
    print(f"nivel {a.nombre}: éxito {out['tasa_exito_pct']} %, consistencia: {'OK' if not out['consistencia_fallos'] else out['consistencia_fallos']}")
    return 0


# ------------------------------------------------------------------ tabla Markdown
def f(x, nd=0, suf=""):
    if x is None:
        return "-"
    return (f"{x:,.{nd}f}" if nd else f"{x:,.0f}").replace(",", " ") + suf


def cmd_tabla(a):
    niveles = [json.loads(p.read_text()) for p in sorted(Path(a.dir).glob(a.patron), key=lambda p: p.name)]
    L = []
    L.append("| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |")
    L.append("|---|---:|---:|---:|---:|---|---|---|---|---:|---:|")
    for n in niveles:
        p = n["pasos"]
        trio = lambda s: " / ".join(f(p[s][k]) for k in ("p50", "p95", "p99"))   # noqa: E731
        L.append(f"| {n['nivel']} | {f(n['estudiantes_pedidos'])} | {f(n['pico_estudiantes_s'], 1)} | {f(n['tasa_exito_pct'], 1)} | "
                 f"{f(n['intentos_por_estudiante']['media'], 2)} | {trio('login')} | {trio('combinaciones')} | {trio('inscripcion')} | "
                 f"{trio('alternativas')} | {n['errores_http']['5xx'] + n['errores_http']['red_o_timeout']} | {f(n['k6'].get('descartadas_sin_vus'))} |")
    L.append("")
    L.append("**Qué terminó pasando con cada estudiante**")
    L.append("")
    claves = sorted({k for n in niveles for k in n["resultados"]})
    L.append("| Nivel | " + " | ".join(claves) + " |")
    L.append("|---|" + "---:|" * len(claves))
    for n in niveles:
        L.append(f"| {n['nivel']} | " + " | ".join(str(n["resultados"].get(k, 0)) for k in claves) + " |")
    L.append("")
    L.append("**`sin_cupo` y sugerencias viejas**")
    L.append("")
    L.append("| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |")
    L.append("|---|---:|---:|---:|---:|---|---:|---:|")
    for n in niveles:
        s = n["sin_cupo"]
        e = s["edad_sugerencia_vieja_ms"]
        L.append(f"| {n['nivel']} | {s['sin_cupo']} | {s['vieja']} | {s['en_vuelo']} | {s['carrera']} | {f(e['p50'])} / {f(e['p95'])} | "
                 f"{s['motor_seguia_ofreciendolo_al_pedir_alternativas']} de {s['alternativas_evaluadas']} | {s['reintentos_con_los_mismos_grupos']} |")
    L.append("")
    L.append("**Retraso del SDK (base → motor) y servidor del motor**")
    L.append("")
    L.append("| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Cola de la API tras k6 (s) | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |")
    L.append("|---|---|---:|---:|---:|---:|---:|---:|---:|")
    for n in niveles:
        m = n["prometheus"]
        ms = lambda k: f(None if m.get(k) is None else m[k] * 1000, 1)   # noqa: E731
        L.append(f"| {n['nivel']} | {f(m.get('sdk_retraso_p50_s'), 2)} / {f(m.get('sdk_retraso_p95_s'), 2)} / {f(m.get('sdk_retraso_p99_s'), 2)} | "
                 f"{f(m.get('sdk_cambios_publicados'))} | {f(m.get('sdk_lectura_p95_s'), 3)} | {f(m.get('sdk_errores'))} | {f(n.get('segundos_de_cola_en_la_api'), 1)} | "
                 f"{ms('motor_combinations_servidor_medio_s')} | {ms('motor_alternatives_servidor_medio_s')} | {f(n.get('segundos_hasta_catalogo_consistente'), 1)} |")
    L.append("")
    L.append("**Envío de los cambios del SDK al motor** (por ciclo con cambios; `sdk_envio_duracion_seconds`, solo desde el 2026-12-13)")
    L.append("")
    L.append("| Nivel | Ciclos con cambios | Cambios por ciclo (media) | Duración del envío p50 / p95 / p99 (s) | Media (s) | Total (s) |")
    L.append("|---|---:|---:|---|---:|---:|")
    for n in niveles:
        m = n["prometheus"]
        L.append(f"| {n['nivel']} | {f(m.get('sdk_envio_ciclos'))} | {f(m.get('sdk_envio_cambios_por_ciclo_medio'), 1)} | "
                 f"{f(m.get('sdk_envio_p50_s'), 3)} / {f(m.get('sdk_envio_p95_s'), 3)} / {f(m.get('sdk_envio_p99_s'), 3)} | "
                 f"{f(m.get('sdk_envio_medio_s'), 3)} | {f(m.get('sdk_envio_total_s'), 1)} |")
    L.append("")
    L.append("**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima")
    L.append("")
    nombres = sorted({k for n in niveles for k in n["recursos"]})
    L.append("| Nivel | " + " | ".join(nombres) + " |")
    L.append("|---|" + "---|" * len(nombres))
    for n in niveles:
        celdas = []
        for k in nombres:
            r = n["recursos"].get(k)
            celdas.append("-" if not r else f"{f(r['cpu_media'])} / {f(r['cpu_p95'])} ({f(r['mem_max_mib'])} MiB)")
        L.append(f"| {n['nivel']} | " + " | ".join(celdas) + " |")
    L.append("")
    L.append("**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)")
    L.append("")
    L.append("| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |")
    L.append("|---|---:|---|---:|---:|---:|---:|---:|---:|---:|")
    for n in niveles:
        c = n["consistencia"]
        rb = c["resumen_base"]
        L.append(f"| {n['nivel']} | {f(rb['inscripciones'])} | {rb['grupos_llenos']} / {rb['grupos']} | {len(c['grupos_sobreinscritos'])} | "
                 f"{len(c['cupo_fuera_de_rango']) + len(c['cupo_libre_no_cuadra_con_inscritos'])} | {len(c['inscripciones_a_medias_o_inesperadas'])} | "
                 f"{len(c['estudiantes_con_choque_de_horario'])} | {len(c['estudiantes_sobre_el_tope_de_creditos'])} | "
                 f"{c['catalogo_motor_vs_base']['discrepancias']} de {c['catalogo_motor_vs_base']['grupos_comparados']} | {n['pg_contadores']['deadlocks']} |")
    print("\n".join(L))
    return 0


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)

    def conexion(p):
        p.add_argument("--motor", default="http://127.0.0.1:18180", help="URL del Traefik del motor")
        p.add_argument("--db", required=True, help="nombre del contenedor de PostgreSQL")
        p.add_argument("--llave", default=str(REPO / "deploy/keys/private/dev-1.key"), help="llave de desarrollo que firma los tokens")
        p.add_argument("--iss", default=os.environ.get("SCHED_JWT_ISSUER", "institucion-dev"))
        p.add_argument("--aud", default=os.environ.get("SCHED_JWT_AUDIENCE", "sched-engine"))
        p.add_argument("--kid", default="dev-1")

    p = sub.add_parser("esperar-catalogo", help=cmd_esperar_catalogo.__doc__)
    conexion(p)
    p.add_argument("--espera", type=float, default=150, help="segundos máximos (la lectura completa de respaldo del SDK es a los 60 s)")
    p.add_argument("--quietud", action="store_true", help="antes, espera a que la base deje de cambiar (cola de la API tras terminar k6)")
    p.set_defaults(fn=cmd_esperar_catalogo)

    p = sub.add_parser("tokens", help=cmd_tokens.__doc__)
    conexion(p)
    p.add_argument("--cuantos", type=int, required=True)
    p.add_argument("--salida", required=True)
    p.set_defaults(fn=cmd_tokens)

    p = sub.add_parser("pg-instantanea")
    p.add_argument("--db", required=True)
    p.add_argument("--salida", required=True)
    p.set_defaults(fn=cmd_pg_instantanea)

    p = sub.add_parser("nivel")
    conexion(p)
    p.add_argument("--nombre", required=True)
    p.add_argument("--estudiantes", type=int, required=True)
    p.add_argument("--k6-log", required=True)
    p.add_argument("--k6-resumen")
    p.add_argument("--stats", help="archivo del muestreo de docker stats")
    p.add_argument("--prometheus", default="http://127.0.0.1:19090")
    p.add_argument("--t0", type=float, required=True, help="inicio de k6 (epoch s)")
    p.add_argument("--t1", type=float, required=True, help="fin de k6")
    p.add_argument("--tfin", type=float, required=True, help="fin del asentamiento (catálogo ya consistente)")
    p.add_argument("--convergencia", type=float, help="segundos que tardó el motor en coincidir con la base tras terminar k6")
    p.add_argument("--cola", type=float, help="segundos que la API siguió procesando solicitudes después de que terminó k6")
    p.add_argument("--pg-ini")
    p.add_argument("--registros", nargs="*", type=lambda s: tuple(s.split("=", 1)), help="nombre=contenedor cuyos registros se revisan")
    p.add_argument("--salida", required=True)
    p.set_defaults(fn=cmd_nivel)

    p = sub.add_parser("sonda")
    conexion(p)
    p.add_argument("--veces", type=int, default=20, help="cuántos cambios de cupo medir")
    p.add_argument("--pausa", type=float, default=4.0, help="segundos mínimos entre un cambio y el siguiente")
    p.add_argument("--pausa-extra", type=float, default=2.5, help="segundos al azar que se suman a la pausa")
    p.add_argument("--prometheus", default="http://127.0.0.1:19090")
    p.add_argument("--salida", required=True)
    p.set_defaults(fn=cmd_sonda)

    p = sub.add_parser("riesgo", help=cmd_riesgo.__doc__)
    p.add_argument("--k6-log", required=True)
    p.add_argument("--agotado", required=True)
    p.add_argument("--capacidad", required=True)
    p.add_argument("--salida")
    p.set_defaults(fn=cmd_riesgo)

    p = sub.add_parser("rafaga", help=cmd_rafaga.__doc__)
    p.add_argument("--db", required=True)
    p.add_argument("--n", type=int, default=1000, help="cuántos grupos cambian a la vez")
    p.add_argument("--veces", type=int, default=4)
    p.add_argument("--espera", type=float, default=14, help="segundos de reposo antes y después de cada ráfaga")
    p.add_argument("--prometheus", default="http://127.0.0.1:19090")
    p.add_argument("--salida", required=True)
    p.set_defaults(fn=cmd_rafaga)

    p = sub.add_parser("tabla")
    p.add_argument("--dir", required=True)
    p.add_argument("--patron", default="nivel-*.json")
    p.set_defaults(fn=cmd_tabla)

    a = ap.parse_args()
    return a.fn(a)


if __name__ == "__main__":
    sys.exit(main())
