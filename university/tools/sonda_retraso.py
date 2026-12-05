#!/usr/bin/env python3
"""Mide cuánto tarda un cambio de la base de la universidad en verse en el motor (solo biblioteca estándar).

  python3 university/tools/sonda_retraso.py --muestras 20            # el motor en http://127.0.0.1:8080

Cada muestra cambia el cupo libre de UN grupo por la API de administración de la universidad (a 0, y en la muestra
siguiente lo devuelve a su valor) y, desde que la API responde, consulta `POST /combinations` cada --sondeo
segundos con el token de un estudiante al que le corresponde esa asignatura, hasta que el motor refleja el cambio:
  - con el cupo en 0 la asignatura aparece en `courses_without_options`; al devolverlo, desaparece.
Elige una asignatura con DOS grupos y deja el segundo en cupo 0 durante toda la corrida (y lo restaura al final), así
la señal depende solo del primero y es inequívoca. Registra dos tiempos: `primero` (la primera vez que
alguna réplica del motor lo refleja) y `todas` (cuando 3 respuestas seguidas lo reflejan: con el balanceador
repartiendo en rotación entre 3 réplicas, ya lo ven todas). Deja el grupo como lo encontró.

Si hay tráfico en marcha (trafico.py), pase el grupo de la sonda con --excluir a trafico.py (se imprime al empezar).
Necesita UNIVERSIDAD_CLAVE_DEMO y UNIVERSIDAD_CLAVE_ADMIN (entorno o university/.env; no se imprimen)."""
import argparse
import csv
import random
import statistics
import sys
import time

from cliente_http import Cliente, leer_env


def buscar_sonda(api: Cliente, clave: str, desde: int, maximo: int):
    """(estudiante, asignatura, grupo, cupo_libre, otro_grupo, cupo_libre_del_otro): una asignatura de dos grupos con cupo."""
    for n in range(desde, desde + maximo):
        codigo = f"E{n:06d}"
        e, cuerpo = api.pedir("POST", "/auth/login", {"codigo": codigo, "clave": clave})
        if e != 200:
            continue
        token = cuerpo["token"]
        _, cursos = api.pedir("GET", "/estudiantes/me/asignaturas", token=token)
        for c in cursos:
            _, g = api.pedir("GET", f"/asignaturas/{c['codigo']}/grupos", token=token)
            gs = g["grupos"]
            if len(gs) == 2 and gs[0]["cupo_libre"] > 0 and gs[1]["cupo_libre"] > 0:
                return codigo, c["codigo"], gs[0]["codigo"], gs[0]["cupo_libre"], gs[1]["codigo"], gs[1]["cupo_libre"]
    return None


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--api", default="http://127.0.0.1:8070", help="API de la universidad")
    ap.add_argument("--motor", default="http://127.0.0.1:8080", help="motor de horarios (balanceador)")
    ap.add_argument("--muestras", type=int, default=20)
    ap.add_argument("--sondeo", type=float, default=0.15, help="segundos entre consultas al motor (0.15)")
    ap.add_argument("--pausa", type=float, default=6.0, help="segundos medios entre muestras (6); lleva un poco de azar para no sincronizarse con el ciclo del SDK")
    ap.add_argument("--semilla", type=int, default=7)
    ap.add_argument("--desde", type=int, default=1700, help="primer estudiante donde buscar la sonda (1700: lejos del tráfico)")
    ap.add_argument("--limite", type=float, default=20.0, help="segundos máximos de espera por muestra")
    ap.add_argument("--salida", help="CSV con una fila por muestra")
    a = ap.parse_args()

    clave, admin = leer_env("UNIVERSIDAD_CLAVE_DEMO"), leer_env("UNIVERSIDAD_CLAVE_ADMIN")
    if not clave or not admin:
        print("error: faltan UNIVERSIDAD_CLAVE_DEMO y UNIVERSIDAD_CLAVE_ADMIN", file=sys.stderr)
        return 1
    api, motor = Cliente(a.api), Cliente(a.motor)
    sonda = buscar_sonda(api, clave, a.desde, 300)
    if not sonda:
        print("error: no encontré una asignatura de dos grupos con cupo", file=sys.stderr)
        return 1
    estudiante, curso, grupo, libre_original, otro, libre_otro = sonda
    print(f"Sonda: estudiante {estudiante}, asignatura {curso}, grupo {grupo} (cupo libre {libre_original}), "
          f"el otro grupo {otro} queda en 0 (era {libre_otro})", file=sys.stderr)
    cab = {"X-Admin-Clave": admin}
    api.pedir("PUT", f"/admin/grupos/{otro}", {"cupo_libre": 0}, cabeceras=cab)
    azar = random.Random(a.semilla)
    token = {"valor": None, "hasta": 0.0}

    def tok():
        if time.time() > token["hasta"]:
            _, c = api.pedir("POST", "/auth/login", {"codigo": estudiante, "clave": clave})
            token["valor"], token["hasta"] = c["token"], time.time() + 480
        return token["valor"]

    def sin_opciones() -> bool | None:
        e, c = motor.pedir("POST", "/combinations", {}, tok())
        if e != 200:
            return None
        return curso in c["courses_without_options"]

    time.sleep(6)                        # que el motor se entere de que el otro grupo se llenó antes de la primera muestra
    if sin_opciones() is not False:
        print("error: el motor no ofrece la asignatura de la sonda antes de empezar (¿catálogo sin cargar?)", file=sys.stderr)
        return 1

    filas = []
    try:
        for i in range(a.muestras):
            agotar = i % 2 == 0                       # par: cupo a 0 (desaparece); impar: se devuelve (aparece)
            esperado = agotar
            e, _ = api.pedir("PUT", f"/admin/grupos/{grupo}", {"cupo_libre": 0 if agotar else libre_original}, cabeceras=cab)
            t0 = time.time()
            if e != 200:
                print(f"error: PUT devolvió {e}", file=sys.stderr)
                break
            primero, todas, seguidas = None, None, 0
            while time.time() - t0 < a.limite:
                estado = sin_opciones()
                ahora = time.time() - t0
                if estado == esperado:
                    primero = primero if primero is not None else ahora
                    seguidas += 1
                    if seguidas >= 3:
                        todas = ahora
                        break
                else:
                    seguidas = 0
                time.sleep(a.sondeo)
            filas.append(("agotar" if agotar else "devolver", f"{t0:.3f}",
                          "" if primero is None else f"{primero * 1000:.0f}", "" if todas is None else f"{todas * 1000:.0f}"))
            print(f"  muestra {i + 1:2d} {filas[-1][0]:9s} primero={filas[-1][2] or 'NO'} ms  todas={filas[-1][3] or 'NO'} ms", file=sys.stderr)
            time.sleep(max(1.0, azar.uniform(0.5, 1.5) * a.pausa))
    finally:
        if filas and len(filas) % 2 == 1:      # quedó en 0: se devuelve
            api.pedir("PUT", f"/admin/grupos/{grupo}", {"cupo_libre": libre_original}, cabeceras=cab)
        api.pedir("PUT", f"/admin/grupos/{otro}", {"cupo_libre": libre_otro}, cabeceras=cab)

    if a.salida:
        with open(a.salida, "w", newline="") as f:
            w = csv.writer(f)
            w.writerow(["direccion", "epoch_s", "primero_ms", "todas_ms"])
            w.writerows(filas)
    for nombre, col in (("primero", 2), ("todas", 3)):
        v = sorted(int(f[col]) for f in filas if f[col])
        perdidas = len(filas) - len(v)
        if v:
            p = lambda q: v[min(len(v) - 1, round(q * (len(v) - 1)))]
            print(f"{nombre:8s} n={len(v)} sin_ver={perdidas} min={v[0]} mediana={statistics.median(v):.0f} p95={p(0.95)} max={v[-1]} (ms)")
        else:
            print(f"{nombre:8s} ninguna muestra llegó")
    return 0


if __name__ == "__main__":
    sys.exit(main())
