#!/usr/bin/env python3
"""Compara lo que el motor ofrece con lo que dice la base de la universidad (solo biblioteca estándar).

  python3 university/tools/verificar_motor.py --muestra 30       # 30 grupos al azar
  python3 university/tools/verificar_motor.py --todos            # todas las asignaturas que alcance a cubrir

Para cada estudiante de la muestra pide `POST /combinations` con su token y comprueba, contra el cupo libre que da la
API de la universidad (la base):
  1. Ningún grupo ofrecido en las combinaciones tiene cupo libre 0.
  2. Cada asignatura del estudiante está en `courses_without_options` si y solo si TODOS sus grupos tienen cupo 0.
     (Si el SDK hubiera perdido un cambio, una asignatura con cupo aparecería sin opciones, o una llena, con opciones.)
Hay que esperar a que el SDK termine su ciclo después de parar el tráfico (--espera, por defecto 6 s).
Sale con 0 si todo coincide y con 1 si hay discrepancias (las imprime)."""
import argparse
import random
import sys
import time

from cliente_http import Cliente, leer_env


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--api", default="http://127.0.0.1:8070")
    ap.add_argument("--motor", default="http://127.0.0.1:8080")
    ap.add_argument("--muestra", type=int, default=30, help="cuántos grupos al azar (30)")
    ap.add_argument("--todos", action="store_true", help="verifica todas las asignaturas que cubran los estudiantes explorados")
    ap.add_argument("--exploracion", type=int, default=300, help="cuántos estudiantes explorar para cubrir asignaturas (300)")
    ap.add_argument("--semilla", type=int, default=3)
    ap.add_argument("--espera", type=float, default=6.0)
    a = ap.parse_args()
    clave = leer_env("UNIVERSIDAD_CLAVE_DEMO")
    if not clave:
        print("error: falta UNIVERSIDAD_CLAVE_DEMO", file=sys.stderr)
        return 1
    api, motor = Cliente(a.api), Cliente(a.motor)
    time.sleep(a.espera)

    # Un estudiante por conjunto de asignaturas distinto: basta para cubrir todas las asignaturas exploradas.
    estudiantes, cubiertas = [], set()
    grupos: dict[str, list[dict]] = {}
    paso = max(1, 2000 // a.exploracion)
    for n in range(1, 2001, paso):
        codigo = f"E{n:06d}"
        e, c = api.pedir("POST", "/auth/login", {"codigo": codigo, "clave": clave})
        if e != 200:
            continue
        token = c["token"]
        _, cursos = api.pedir("GET", "/estudiantes/me/asignaturas", token=token)
        nuevos = {x["codigo"] for x in cursos} - cubiertas
        if not nuevos:
            continue
        cubiertas |= nuevos
        estudiantes.append((codigo, token, [x["codigo"] for x in cursos]))
        for curso in nuevos:
            _, g = api.pedir("GET", f"/asignaturas/{curso}/grupos", token=token)
            grupos[curso] = [{"codigo": x["codigo"], "libre": x["cupo_libre"]} for x in g["grupos"]]
    todos_los_grupos = sorted(g["codigo"] for gs in grupos.values() for g in gs)
    if a.todos:
        objetivo = set(grupos)
    else:
        muestra = set(random.Random(a.semilla).sample(todos_los_grupos, min(a.muestra, len(todos_los_grupos))))
        objetivo = {c for c, gs in grupos.items() if any(g["codigo"] in muestra for g in gs)}
    libre = {g["codigo"]: g["libre"] for gs in grupos.values() for g in gs}

    problemas, revisadas, ofrecidos, seq = [], set(), 0, set()
    for codigo, token, cursos in estudiantes:
        if not objetivo & set(cursos):
            continue
        e, r = motor.pedir("POST", "/combinations", {}, token)
        if e != 200:
            problemas.append(f"{codigo}: el motor respondió {e}")
            continue
        seq.add(r["catalog_seq"])
        sin = set(r["courses_without_options"])
        for combo in r["schedules"]:
            for s in combo["sections"]:
                ofrecidos += 1
                if libre.get(s["section_id"], 1) == 0:
                    problemas.append(f"{codigo}: el motor ofrece {s['section_id']} que está lleno en la base")
        for curso in cursos:
            if curso not in grupos or curso in revisadas:
                continue
            revisadas.add(curso)
            hay_cupo = any(g["libre"] > 0 for g in grupos[curso])
            if hay_cupo == (curso in sin):
                problemas.append(f"{codigo}: {curso} {'tiene cupo en la base y el motor dice que no tiene opciones' if hay_cupo else 'está llena en la base y el motor la ofrece'}")
    llenos = sum(1 for g in libre.values() if g == 0)
    print(f"Estudiantes consultados: {len(estudiantes)}; asignaturas verificadas: {len(revisadas)}; "
          f"grupos conocidos: {len(libre)} (llenos: {llenos}); grupos ofrecidos revisados: {ofrecidos}; catalog_seq vistos: {sorted(seq)}")
    for p in problemas[:30]:
        print("DISCREPANCIA:", p)
    print("RESULTADO:", "todo coincide" if not problemas else f"{len(problemas)} discrepancias")
    return 0 if not problemas else 1


if __name__ == "__main__":
    sys.exit(main())
