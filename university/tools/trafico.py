#!/usr/bin/env python3
"""Genera tráfico de inscripciones contra la API de la universidad simulada (solo biblioteca estándar).

Sirve para medir cuánto le cuesta el SDK a la base de datos mientras "hay matrícula" (sdk/medidas/, ADR 0010):
cada operación es una inscripción o una cancelación de un estudiante real de la simulada, así que cambia el cupo del
grupo igual que lo haría un estudiante de verdad.

  python3 university/tools/trafico.py --tasa 5 --duracion 180            # 5 operaciones por segundo, 3 minutos
  python3 university/tools/trafico.py --tasa 30 --duracion 60 --estudiantes 400 --salida /tmp/trafico.csv

Es determinista en lo que decide el cliente: con la misma --semilla y el mismo estado de la base, elige los mismos
estudiantes, asignaturas y grupos en el mismo orden (lo que responda la base puede variar, por ejemplo un grupo que se
llena). Antes de empezar inicia sesión con los primeros N estudiantes y lee sus asignaturas y grupos (eso no cuenta en
la duración). Cada operación: con probabilidad --p-cancelar cancela una inscripción suya (si tiene); si no, se inscribe
en un grupo al azar de una asignatura que aún no tenga. Los rechazos normales (choque de horario, sin cupo, tope de
créditos) se cuentan: son parte del tráfico real.

Necesita la clave de los estudiantes: UNIVERSIDAD_CLAVE_DEMO (variable de entorno o university/.env; no se imprime).
Para no mezclarlo con otras mediciones, --excluir deja fuera grupos (por ejemplo los de la sonda de retraso) y
--sin-estudiantes deja fuera estudiantes. Se detiene con Ctrl+C (escribe igual el resumen)."""
import argparse
import csv
import random
import sys
import threading
import time
from concurrent.futures import ThreadPoolExecutor

from cliente_http import Cliente, leer_env


class Estudiante:
    def __init__(self, codigo: str):
        self.codigo = codigo
        self.token = None
        self.cursos: list[str] = []
        self.inscrito: dict[str, str] = {}      # asignatura -> grupo
        self.candado = threading.Lock()         # un estudiante hace una operación a la vez (como una persona)


def iniciar_sesion(api: Cliente, est: Estudiante, clave: str) -> bool:
    estado, cuerpo = api.pedir("POST", "/auth/login", {"codigo": est.codigo, "clave": clave})
    if estado != 200:
        return False
    est.token = cuerpo["token"]
    return True


def preparar(api: Cliente, est: Estudiante, clave: str, grupos_por_curso: dict, excluir: set[str]) -> bool:
    if not iniciar_sesion(api, est, clave):
        return False
    estado, cursos = api.pedir("GET", "/estudiantes/me/asignaturas", token=est.token)
    if estado != 200:
        return False
    est.cursos = [c["codigo"] for c in cursos]
    for c in est.cursos:
        if c not in grupos_por_curso:
            e, g = api.pedir("GET", f"/asignaturas/{c}/grupos", token=est.token)
            grupos_por_curso[c] = [x["codigo"] for x in g["grupos"] if x["codigo"] not in excluir] if e == 200 else []
    estado, mis = api.pedir("GET", "/estudiantes/me/inscripciones", token=est.token)
    if estado == 200:
        est.inscrito = {i["asignatura"]: i["grupo"] for i in mis["inscripciones"]}
    return True


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--api", default="http://127.0.0.1:8070", help="URL de la API de la universidad")
    ap.add_argument("--tasa", type=float, default=5.0, help="operaciones por segundo (por defecto 5)")
    ap.add_argument("--duracion", type=float, default=180.0, help="segundos de tráfico (por defecto 180)")
    ap.add_argument("--estudiantes", type=int, default=200, help="cuántos estudiantes participan: E000001 en adelante (200)")
    ap.add_argument("--desde", type=int, default=1, help="número del primer estudiante (1 = E000001)")
    ap.add_argument("--p-cancelar", type=float, default=0.3, help="probabilidad de que una operación sea una cancelación (0.3)")
    ap.add_argument("--semilla", type=int, default=1, help="semilla de las decisiones del cliente (1)")
    ap.add_argument("--excluir", default="", help="grupos que no se tocan, separados por comas")
    ap.add_argument("--sin-estudiantes", default="", help="estudiantes que no participan, separados por comas")
    ap.add_argument("--hilos", type=int, default=16, help="peticiones simultáneas como máximo (16)")
    ap.add_argument("--salida", help="CSV con una fila por operación (por defecto, no se escribe)")
    a = ap.parse_args()

    clave = leer_env("UNIVERSIDAD_CLAVE_DEMO")
    if not clave:
        print("error: falta UNIVERSIDAD_CLAVE_DEMO (variable de entorno o university/.env)", file=sys.stderr)
        return 1
    api = Cliente(a.api)
    excluir = {g for g in a.excluir.split(",") if g}
    fuera = {e for e in a.sin_estudiantes.split(",") if e}
    codigos = [f"E{n:06d}" for n in range(a.desde, a.desde + a.estudiantes) if f"E{n:06d}" not in fuera]

    print(f"Preparando {len(codigos)} estudiantes (inicio de sesión y catálogo)...", file=sys.stderr)
    grupos_por_curso: dict[str, list[str]] = {}
    estudiantes = [Estudiante(c) for c in codigos]
    with ThreadPoolExecutor(a.hilos) as pool:
        listos = list(pool.map(lambda e: preparar(api, e, clave, grupos_por_curso, excluir), estudiantes))
    estudiantes = [e for e, ok in zip(estudiantes, listos) if ok and e.cursos]
    if not estudiantes:
        print("error: ningún estudiante pudo iniciar sesión", file=sys.stderr)
        return 1

    filas, cuenta, bloqueo = [], {}, threading.Lock()
    azar = random.Random(a.semilla)

    def operar(est: Estudiante, op: str, curso: str, grupo: str):
        t0 = time.time()
        with est.candado:
            ruta = "/inscripciones" if op == "inscribir" else f"/inscripciones/{grupo}"
            metodo = "POST" if op == "inscribir" else "DELETE"
            estado, cuerpo = api.pedir(metodo, ruta, {"grupo": grupo} if op == "inscribir" else None, est.token)
            if estado == 401 and iniciar_sesion(api, est, clave):      # el token dura 10 minutos
                estado, cuerpo = api.pedir(metodo, ruta, {"grupo": grupo} if op == "inscribir" else None, est.token)
            if estado in (200, 201):
                if op == "inscribir":
                    est.inscrito[curso] = grupo
                else:
                    est.inscrito.pop(curso, None)
        t1 = time.time()
        with bloqueo:
            cuenta[(op, estado)] = cuenta.get((op, estado), 0) + 1
            filas.append((f"{t1:.3f}", est.codigo, op, grupo, estado, (cuerpo or {}).get("cupo_libre", ""), f"{(t1 - t0) * 1000:.0f}"))

    inicio = time.time()
    n = 0
    print(f"Tráfico: {a.tasa:g} operaciones/s durante {a.duracion:g} s con {len(estudiantes)} estudiantes", file=sys.stderr)
    try:
        with ThreadPoolExecutor(a.hilos) as pool:
            while True:
                programado = inicio + n / a.tasa
                if programado - inicio >= a.duracion:
                    break
                espera = programado - time.time()
                if espera > 0:
                    time.sleep(espera)
                est = azar.choice(estudiantes)
                with est.candado:
                    if est.inscrito and azar.random() < a.p_cancelar:
                        curso = azar.choice(sorted(est.inscrito))
                        decision = ("cancelar", curso, est.inscrito[curso])
                    else:
                        libres = [c for c in est.cursos if c not in est.inscrito and grupos_por_curso.get(c)]
                        if not libres:
                            n += 1
                            continue
                        curso = azar.choice(libres)
                        decision = ("inscribir", curso, azar.choice(grupos_por_curso[curso]))
                pool.submit(operar, est, *decision)
                n += 1
    except KeyboardInterrupt:
        print("Interrumpido.", file=sys.stderr)
    duracion = time.time() - inicio

    if a.salida:
        with open(a.salida, "w", newline="") as f:
            w = csv.writer(f)
            w.writerow(["epoch_s", "estudiante", "operacion", "grupo", "http", "cupo_libre", "ms"])
            w.writerows(sorted(filas))
    total = sum(cuenta.values())
    print(f"Listo: {total} operaciones en {duracion:.1f} s ({total / duracion:.2f}/s)")
    for (op, estado), k in sorted(cuenta.items()):
        print(f"  {op:9s} HTTP {estado}: {k}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
