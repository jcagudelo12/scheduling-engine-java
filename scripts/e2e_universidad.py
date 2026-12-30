#!/usr/bin/env python3
"""Comprobaciones de la prueba de punta a punta universidad -> SDK -> motor (las dispara scripts/e2e-universidad.sh).

Habla con dos direcciones:
  --motor         el Traefik del motor: /app/, /combinations, /alternatives y /universidad/... (el mismo origen del navegador)
  --universidad   la API de la universidad DIRECTA, solo para lo que Traefik no publica a propósito (/admin y la consulta de grupos)

Las claves llegan por variables de entorno (E2E_CLAVE_DEMO, E2E_CLAVE_ADMIN) y nunca se imprimen. Solo usa la biblioteca
estándar. Termina con código 1 en la primera comprobación que falle.
"""
import argparse
import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor

DIAS = {1: "monday", 2: "tuesday", 3: "wednesday", 4: "thursday", 5: "friday", 6: "saturday", 7: "sunday"}


class Falla(Exception):
    pass


def http(metodo, url, cuerpo=None, token=None, cabeceras=None, timeout=15):
    """(estado, cuerpo) de una solicitud. El cuerpo es JSON si se puede leer como tal y, si no, texto."""
    datos = None if cuerpo is None else json.dumps(cuerpo).encode()
    h = {"Accept": "application/json", **(cabeceras or {})}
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
    except (urllib.error.URLError, TimeoutError, ConnectionError) as e:
        raise Falla(f"{metodo} {url}: no responde ({e})") from e
    texto = bruto.decode("utf-8", "replace")
    try:
        return estado, json.loads(texto)
    except ValueError:
        return estado, texto


def exigir(condicion, mensaje):
    if not condicion:
        raise Falla(mensaje)


def ok(mensaje):
    print(f"  [ok] {mensaje}", flush=True)


def esperar(descripcion, comprobar, limite=30.0, estable=6, intervalo=0.25):
    """Repite `comprobar` hasta que dé verdadero `estable` veces seguidas (con varias réplicas del motor, las respuestas
    se reparten entre ellas: así se sabe que ya lo ven todas). Devuelve los segundos que tardó en verse por primera vez."""
    inicio = time.monotonic()
    primera, seguidas, ultimo = None, 0, None
    while time.monotonic() - inicio < limite:
        ultimo = comprobar()
        if ultimo:
            primera = primera if primera is not None else time.monotonic() - inicio
            seguidas += 1
            if seguidas >= estable:
                ok(f"{descripcion} (visto en {primera:.1f} s)")
                return primera
        else:
            primera, seguidas = None, 0
        time.sleep(intervalo)
    raise Falla(f"{descripcion}: no ocurrió en {limite:.0f} s (última respuesta: {ultimo!r})")


class Prueba:
    def __init__(self, motor, universidad, clave_demo, clave_admin):
        self.motor = motor.rstrip("/")
        self.uni = universidad.rstrip("/")
        self.clave_demo = clave_demo
        self.admin = {"X-Admin-Clave": clave_admin}

    # ---- llamadas ----
    def login(self, codigo, clave=None, *, directo=False):
        base = self.uni if directo else f"{self.motor}/universidad"
        return http("POST", f"{base}/auth/login", {"codigo": codigo, "clave": clave or self.clave_demo})

    def combinaciones(self, token, cuerpo=None):
        return http("POST", f"{self.motor}/combinations", cuerpo or {}, token)

    def alternativas(self, token, seleccion):
        estado, r = http("POST", f"{self.motor}/alternatives", {"selection": seleccion}, token)
        exigir(estado == 200, f"/alternatives respondió {estado}: {r}")
        return r

    def grupos_de(self, token, asignatura):
        estado, r = http("GET", f"{self.uni}/asignaturas/{asignatura}/grupos", token=token)
        exigir(estado == 200, f"grupos de {asignatura}: {estado} {r}")
        return {g["codigo"]: g for g in r["grupos"]}

    def admin_crear(self, grupo):
        estado, r = http("POST", f"{self.uni}/admin/grupos", grupo, cabeceras=self.admin)
        exigir(estado == 201, f"crear {grupo['codigo']}: {estado} {r}")

    def admin_borrar(self, grupo):
        estado, r = http("DELETE", f"{self.uni}/admin/grupos/{grupo}", cabeceras=self.admin)
        exigir(estado == 200, f"borrar {grupo}: {estado} {r}")

    def admin_grupo(self, grupo, cambios):
        estado, r = http("PUT", f"{self.uni}/admin/grupos/{grupo}", cambios, cabeceras=self.admin)
        exigir(estado == 200, f"cambiar {grupo}: {estado} {r}")

    def admin_tope(self, estudiante, max_creditos):
        """Fija el tope de créditos propio de un estudiante; None lo quita."""
        estado, r = http("PUT", f"{self.uni}/admin/estudiantes/{estudiante}/max-creditos", {"max_creditos": max_creditos},
                         cabeceras=self.admin)
        exigir(estado == 200, f"tope de {estudiante}: {estado} {r}")

    # ---- elegir estudiantes ----
    def elegir_estudiantes(self):
        """Dos estudiantes del mismo programa y semestre (A y B) y para A una combinación completa. Busca entre los primeros."""
        por_nivel = {}
        codigos = [f"E{i:06d}" for i in range(1, 61)]
        with ThreadPoolExecutor(8) as pool:   # cada login verifica una clave con bcrypt (~0,25 s)
            respuestas = list(pool.map(lambda c: self.login(c, directo=True), codigos))
        for codigo, (estado, r) in zip(codigos, respuestas):
            if estado == 200:
                e = r["estudiante"]
                por_nivel.setdefault((e["programa"], e["semestre"]), []).append(codigo)
        for _, mismos in sorted(por_nivel.items(), key=lambda kv: -len(kv[1])):
            if len(mismos) < 2:
                continue
            estado, r = self.login(mismos[0])
            token = r["token"]
            estado, c = self.combinaciones(token)
            if estado == 200 and c["schedules"] and len(c["schedules"][0]["sections"]) >= 2:
                return mismos[0], mismos[1], c
        raise Falla("no encontré dos estudiantes del mismo nivel con una combinación completa (¿se cargó el catálogo?)")


def seleccion_de(combinacion):
    return {s["course_id"]: s["section_id"] for s in combinacion["sections"]}


def sin_cupo(r):
    return {c["section"] for c in r["conflicts"]["without_seats"]}


def cruces(r):
    return {frozenset((p["first"]["section"], p["second"]["section"])) for p in r["conflicts"]["clashes"]}


def horario_motor(seccion):
    return sorted((s["day"], s["start_minute"], s["end_minute"]) for s in seccion["slots"])


def horario_uni(grupo):
    def minutos(t):
        h, m = t.split(":")[:2]
        return int(h) * 60 + int(m)
    return sorted((DIAS[f["dia"]], minutos(f["inicio"]), minutos(f["fin"])) for f in grupo["horario"])


def grupo_sin_horario(t, token, combinacion):
    """Crea un grupo virtual en una asignatura de la combinación, comprueba que el motor lo ofrece y deja todo como estaba.
    Mientras dura, los demás grupos de esa asignatura quedan sin cupo: así toda combinación tiene que usar el virtual."""
    asignatura, codigo = combinacion["sections"][0]["course_id"], "E2E-VIRTUAL"
    originales = t.grupos_de(token, asignatura)
    sedes = sorted({g["sede"] for s in combinacion["sections"] for g in t.grupos_de(token, s["course_id"]).values() if g["sede"]})
    exigir(sedes, "las asignaturas de la combinación no tienen sedes para probar el filtro")

    def virtual_en(cuerpo):
        """La sección virtual de la primera combinación, o None si el motor todavía no la ofrece."""
        estado, c = t.combinaciones(token, cuerpo)
        if estado != 200 or not c["schedules"]:
            return None
        return next((s for s in c["schedules"][0]["sections"] if s["section_id"] == codigo), None)

    t.admin_crear({"codigo": codigo, "asignatura": asignatura, "cupo_total": 5, "sin_horario": True})
    exigir(t.grupos_de(token, asignatura)[codigo]["horario"] == [], "la universidad le puso horario al grupo virtual")
    for grupo in originales:
        t.admin_grupo(grupo, {"cupo_libre": 0})
    esperar(f"/combinations ofrece el grupo virtual {codigo} sin franjas",
            lambda: (s := virtual_en({})) is not None and s["slots"] == [] and s["campus"] is None)
    esperar(f"un filtro por sede no pierde a {codigo}, que no tiene sede", lambda: virtual_en({"campuses": sedes}) is not None)

    t.admin_borrar(codigo)
    for grupo, antes in originales.items():
        t.admin_grupo(grupo, {"cupo_libre": antes["cupo_libre"]})
    sel = seleccion_de(combinacion)
    # El borrado no deja marca: el SDK lo ve por la huella (hasta ~12 s).
    esperar("al borrarlo y devolver los cupos, el catálogo queda como estaba",
            lambda: virtual_en({}) is None and not sin_cupo(t.alternativas(token, sel))
            and t.alternativas(token, {**sel, asignatura: codigo})["selection_valid"] is False)


def tope_propio(t, estudiante):
    """Le pone al estudiante un tope propio un crédito menor que lo que suman sus asignaturas y lo quita al final. El tope
    viaja en el token, así que tras cada cambio hay que volver a entrar."""
    def entrar():
        estado, r = t.login(estudiante)
        exigir(estado == 200, f"login de {estudiante}: {estado} {r}")
        return r["token"]

    token = entrar()
    estado, asignaturas = http("GET", f"{t.motor}/universidad/estudiantes/me/asignaturas", token=token)
    exigir(estado == 200, f"asignaturas de {estudiante}: {estado} {asignaturas}")
    total = sum(a["creditos"] for a in asignaturas)
    tope = total - 1

    t.admin_tope(estudiante, tope)
    token = entrar()
    estado, r = t.combinaciones(token)
    exigir(estado == 422 and r.get("error") == "credit_limit_exceeded" and r.get("max_credits") == tope,
           f"con un tope propio de {tope} créditos (suman {total}) esperaba 422 credit_limit_exceeded: {estado} {r}")
    ok(f"con un tope propio de {tope} créditos y asignaturas que suman {total}, el motor responde 422 credit_limit_exceeded")

    t.admin_tope(estudiante, None)
    estado, c = t.combinaciones(entrar())
    exigir(estado == 200 and c["schedules"], f"sin tope propio no volvieron las combinaciones: {estado} {c}")
    ok("al quitar el tope propio vuelve a haber combinaciones")


def mitades_distintas(t, token, combinacion):
    """Deja dos grupos de la combinación a la misma hora, uno en cada mitad del periodo (ADR 0025): el motor los ofrece juntos y
    la universidad los deja inscribir. Sin las fechas, los dos los tratan como un cruce. Al final todo queda como estaba. Mientras
    dura, los demás grupos de esas dos asignaturas quedan sin cupo: así toda combinación tiene que usar estos dos."""
    s1, s2 = combinacion["sections"][0], combinacion["sections"][1]
    id1, id2 = s1["section_id"], s2["section_id"]
    pareja = sorted((id1, id2))
    sel = seleccion_de(combinacion)
    grupos = {**t.grupos_de(token, s1["course_id"]), **t.grupos_de(token, s2["course_id"])}
    franjas1, franjas2 = ([{k: f[k] for k in ("dia", "inicio", "fin")} for f in grupos[g]["horario"]] for g in (id1, id2))
    sin_fechas = {"fecha_inicio": None, "fecha_fin": None}
    for grupo in grupos:
        if grupo not in pareja:
            t.admin_grupo(grupo, {"cupo_libre": 0})

    def juntos_a_la_misma_hora():
        estado, c = t.combinaciones(token)
        if estado != 200 or not c["schedules"]:
            return False
        secciones = {s["section_id"]: s for s in c["schedules"][0]["sections"]}
        return (id1 in secciones and id2 in secciones and horario_motor(secciones[id2]) == horario_motor(secciones[id1])
                and horario_motor(secciones[id1]) == horario_uni(grupos[id1]))

    def cruzados():
        return frozenset((id1, id2)) in cruces(t.alternativas(token, sel))

    def inscribir_los_dos():
        return http("POST", f"{t.motor}/universidad/inscripciones/lote", {"grupos": pareja}, token)

    t.admin_grupo(id1, {"fecha_inicio": "2027-01-18", "fecha_fin": "2027-03-14"})
    t.admin_grupo(id2, {"horario": franjas1, "fecha_inicio": "2027-03-15", "fecha_fin": "2027-05-23"})
    esperar(f"/combinations ofrece juntos a {id1} y {id2}, a la misma hora en mitades distintas", juntos_a_la_misma_hora)
    estado, r = inscribir_los_dos()
    exigir(estado == 201, f"la universidad no dejó inscribir dos mitades a la misma hora: {estado} {r}")
    for grupo in pareja:   # devuelve el cupo
        estado, r = http("DELETE", f"{t.motor}/universidad/inscripciones/{grupo}", token=token)
        exigir(estado == 200, f"cancelar {grupo}: {estado} {r}")
    ok("la universidad acepta inscribir las dos mitades y cancelarlas")

    for grupo in pareja:
        t.admin_grupo(grupo, sin_fechas)
    esperar(f"sin las fechas, el motor ve el cruce entre {id1} y {id2}", cruzados)
    estado, r = inscribir_los_dos()
    exigir(estado == 409 and r.get("codigo") == "choque_de_horario", f"sin fechas esperaba choque_de_horario: {estado} {r}")
    ok("sin las fechas, la universidad también rechaza la pareja por choque de horario")

    t.admin_grupo(id2, {"horario": franjas2})
    for grupo, antes in grupos.items():
        t.admin_grupo(grupo, {"cupo_libre": antes["cupo_libre"],
                              "fecha_inicio": antes.get("fecha_inicio"), "fecha_fin": antes.get("fecha_fin")})
    esperar("al restaurar horario y cupos desaparecen el cruce y los grupos sin cupo",
            lambda: not cruzados() and not sin_cupo(t.alternativas(token, sel)))


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--motor", required=True, help="URL del Traefik del motor, por ejemplo http://127.0.0.1:18080")
    ap.add_argument("--universidad", required=True, help="URL directa de la API de la universidad (para /admin)")
    ap.add_argument("--metricas", nargs=argparse.REMAINDER, metavar="COMANDO",
                    help="comando y argumentos, separados, que imprimen lo que sirve /metrics del SDK (se comprueba al final); "
                         "va el último: recoge todo lo que sigue")
    a = ap.parse_args()
    clave_demo, clave_admin = os.environ.get("E2E_CLAVE_DEMO", ""), os.environ.get("E2E_CLAVE_ADMIN", "")
    exigir(clave_demo and clave_admin, "faltan E2E_CLAVE_DEMO y E2E_CLAVE_ADMIN en el entorno")
    t = Prueba(a.motor, a.universidad, clave_demo, clave_admin)
    tiempos = {}

    print("1. El motor y la universidad se ven por el mismo origen", flush=True)
    estado, pagina = http("GET", f"{t.motor}/app/")
    exigir(estado == 200 and "form-login" in pagina, f"/app/ no trae el formulario de ingreso con la universidad ({estado})")
    ok("/app/ responde con el formulario de ingreso")
    estado, r = http("GET", f"{t.motor}/universidad/salud")
    exigir(estado == 200 and r == {"estado": "ok"}, f"/universidad/salud: {estado} {r}")
    ok("/universidad/salud llega a la universidad a través de Traefik")
    for ruta in ("/universidad/admin/grupos/x", "/universidad/docs", "/universidad/asignaturas/x/grupos"):
        estado, r = http("PUT" if "admin" in ruta else "GET", f"{t.motor}{ruta}", {} if "admin" in ruta else None)
        # Esas rutas no las atiende la universidad sino el propio motor (que pide token: 401) o Traefik (404). Si llegaran a la
        # universidad, la respuesta sería de FastAPI, con un campo "detail".
        exigir(estado in (401, 404) and "detail" not in str(r), f"{ruta} no debería llegar a la universidad: {estado} {r!r}")
    ok("la administración, /docs y el catálogo de la universidad NO se publican por el motor")
    estado, _ = t.login("E000001", "clave-incorrecta")
    exigir(estado == 401, f"un login con clave incorrecta debía dar 401 y dio {estado}")
    estado, _ = http("POST", f"{t.motor}/combinations", {})
    exigir(estado == 401, f"/combinations sin token debía dar 401 y dio {estado}")
    estado, _ = http("POST", f"{t.motor}/universidad/inscripciones/lote", {"grupos": ["x"]})
    exigir(estado == 401, f"/inscripciones/lote sin token debía dar 401 y dio {estado}")
    ok("sin credenciales o con clave mala: 401 en el motor y en la universidad")

    print("2. El catálogo de la universidad llega al motor", flush=True)
    est_a, est_b, comb = t.elegir_estudiantes()
    _, r = t.login(est_a)
    token_a = r["token"]
    ok(f"el estudiante {est_a} entra con su código y su clave y el motor acepta su token")
    exigir(comb["catalog_seq"] >= 1 and comb["stale"] is False, f"catálogo del motor: seq={comb['catalog_seq']} stale={comb['stale']}")
    primera = comb["schedules"][0]
    for seccion in primera["sections"]:
        grupos = t.grupos_de(token_a, seccion["course_id"])
        exigir(seccion["section_id"] in grupos, f"el motor ofrece {seccion['section_id']} y la universidad no lo tiene")
        g = grupos[seccion["section_id"]]
        exigir(horario_motor(seccion) == horario_uni(g), f"horario de {seccion['section_id']} distinto: motor {horario_motor(seccion)} "
                                                       f"universidad {horario_uni(g)}")
        exigir(g["cupo_libre"] > 0, f"el motor ofrece {seccion['section_id']} pero la universidad dice cupo {g['cupo_libre']}")
    ok(f"/combinations devuelve {len(comb['schedules'])} combinaciones con {len(primera['sections'])} grupos que existen "
       "en la universidad, con el mismo horario y con cupo")

    sel = seleccion_de(primera)
    s1, s2 = primera["sections"][0], primera["sections"][1]
    id1, id2 = s1["section_id"], s2["section_id"]
    orig1 = t.grupos_de(token_a, s1["course_id"])[id1]
    orig2 = t.grupos_de(token_a, s2["course_id"])[id2]
    exigir(t.alternativas(token_a, sel)["selection_valid"] is True, "la combinación recién ofrecida debería ser válida")

    print("3. Un cambio de cupo en la base se refleja en el motor", flush=True)
    t.admin_grupo(id1, {"cupo_libre": 0})
    tiempos["cupo a 0"] = esperar(f"el motor ve sin cupo a {id1}", lambda: id1 in sin_cupo(t.alternativas(token_a, sel)))
    t.admin_grupo(id1, {"cupo_libre": orig1["cupo_libre"]})
    tiempos["cupo restaurado"] = esperar(f"el motor vuelve a ver cupo en {id1}",
                                         lambda: id1 not in sin_cupo(t.alternativas(token_a, sel)))

    print("4. Un cambio de horario en la base se refleja en el motor", flush=True)
    franja1 = [{"dia": f["dia"], "inicio": f["inicio"], "fin": f["fin"]} for f in orig1["horario"]]
    t.admin_grupo(id2, {"horario": franja1})
    tiempos["horario"] = esperar(f"el motor ve el cruce entre {id1} y {id2}",
                                 lambda: frozenset((id1, id2)) in cruces(t.alternativas(token_a, sel)))
    t.admin_grupo(id2, {"horario": [{"dia": f["dia"], "inicio": f["inicio"], "fin": f["fin"]} for f in orig2["horario"]]})
    esperar("el cruce desaparece al restaurar el horario", lambda: not cruces(t.alternativas(token_a, sel)))

    print("5. Un grupo sin horario (virtual) llega al motor", flush=True)
    grupo_sin_horario(t, token_a, primera)

    print("6. Un tope de créditos propio del estudiante llega al motor en su token", flush=True)
    tope_propio(t, est_a)

    print("7. Dos grupos a la misma hora en mitades distintas del periodo", flush=True)
    mitades_distintas(t, token_a, primera)

    print("8. Flujo del estudiante: combinaciones -> inscripción en la universidad -> el motor ve el cupo", flush=True)
    ids = sorted(sel.values())
    for g in ids:   # cada grupo con un solo cupo: la inscripción lo deja en cero
        t.admin_grupo(g, {"cupo_libre": 1})
    estado, r = http("POST", f"{t.motor}/universidad/inscripciones/lote", {"grupos": ids}, token_a)
    exigir(estado == 201, f"la inscripción de la combinación respondió {estado}: {r}")
    exigir(sorted(i["grupo"] for i in r["inscritas"]) == ids, f"se inscribió otra cosa: {r}")
    ok(f"{est_a} se inscribe en la combinación elegida ({len(ids)} grupos, {r['creditos']} créditos) con un solo pedido")
    estado, mias = http("GET", f"{t.motor}/universidad/estudiantes/me/inscripciones", token=token_a)
    exigir(estado == 200 and sorted(i["grupo"] for i in mias["inscripciones"]) == ids, f"mis inscripciones: {estado} {mias}")
    for seccion in primera["sections"]:
        exigir(t.grupos_de(token_a, seccion["course_id"])[seccion["section_id"]]["cupo_libre"] == 0, "el cupo no bajó en la universidad")
    ok("la universidad dejó el cupo de esos grupos en 0")
    tiempos["inscripción"] = esperar("el motor ve sin cupo todos los grupos inscritos",
                                     lambda: sin_cupo(t.alternativas(token_a, sel)) == set(ids))
    _, rb = t.login(est_b)
    token_b = rb["token"]

    def b_ya_no_los_ve():
        estado, c = t.combinaciones(token_b)
        return estado == 200 and not any(s["section_id"] in ids for sch in c["schedules"] for s in sch["sections"])
    esperar(f"el motor ya no le ofrece a {est_b} esos grupos agotados", b_ya_no_los_ve)
    estado, r = http("POST", f"{t.motor}/universidad/inscripciones/lote", {"grupos": ids}, token_b)
    exigir(estado == 409 and r.get("codigo") == "sin_cupo" and r.get("grupo") in ids, f"cupo agotado: {estado} {r}")
    _, mias_b = http("GET", f"{t.motor}/universidad/estudiantes/me/inscripciones", token=token_b)
    exigir(mias_b["inscripciones"] == [], f"el lote fallido dejó inscripciones a medias: {mias_b}")
    ok(f"{est_b} recibe 'sin_cupo' en {r['grupo']} y no queda inscrito en nada (todo o nada)")

    if a.metricas:
        print("9. El SDK publica sus métricas", flush=True)
        salida = subprocess.run(a.metricas, capture_output=True, text=True, timeout=60)
        exigir(salida.returncode == 0, f"no pude leer /metrics del SDK: {salida.stderr.strip()[:300]}")
        lineas = salida.stdout.splitlines()

        def valor(prefijo):
            return sum(float(x.rsplit(" ", 1)[1]) for x in lineas if x.startswith(prefijo))
        exigir(valor('sdk_cambios_publicados_total{tipo="cupos"}') >= 1, "el SDK no contó cambios de cupo publicados")
        exigir(valor('sdk_cambios_publicados_total{tipo="actualizado"}') >= 1, "el SDK no contó el cambio de horario")
        exigir(valor("sdk_retraso_publicacion_seconds_count") >= 1, "el SDK no midió el retraso de publicación")
        exigir(valor('sdk_ciclos_total{tipo="incremental"}') >= 1, "el SDK no hizo lecturas incrementales")
        exigir(valor('sdk_huellas_total{estado="calculada"}') >= 1, "el SDK no contó ninguna huella calculada")
        exigir(valor("sdk_ultima_sincronizacion_ok") == 1.0 and valor("sdk_stream_abierto") == 1.0, "el SDK no figura sincronizado")
        ok("sdk_cambios_publicados_total, sdk_retraso_publicacion_seconds, sdk_ciclos_total, sdk_huellas_total y el estado de sincronización")

    resumen = ", ".join(f"{k}: {v:.1f} s" for k, v in tiempos.items())
    print(f"\nTODO BIEN. Tiempo hasta que el motor lo vio -> {resumen}", flush=True)


if __name__ == "__main__":
    try:
        main()
    except Falla as e:
        print(f"\nFALLÓ: {e}", file=sys.stderr, flush=True)
        sys.exit(1)
