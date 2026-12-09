#!/usr/bin/env python3
"""Carga los datos de la universidad simulada (ver university/README.md).

  python seed.py                          # 2000 estudiantes, semilla 42; se niega si la base ya tiene datos
  python seed.py --estudiantes 30000      # tamaño de la prueba de carga
  python seed.py --reiniciar              # borra todo y vuelve a cargar
  python seed.py --apertura --factor-cupo 0.5   # día de matrícula (bench/dia-de-matricula.sh): cupos completos y más escasos

Normalmente lo ejecuta university/start.sh dentro del contenedor «api»."""
import argparse
import sys

import bcrypt
import psycopg

from app import config as cfg_mod
from app import semilla
from app.migrar import migrar


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--estudiantes", type=int, default=2000, help="cantidad de estudiantes sintéticos (por defecto 2000)")
    ap.add_argument("--semilla", type=int, default=42, help="semilla del generador: misma semilla, mismos datos")
    ap.add_argument("--reiniciar", action="store_true", help="borra los datos actuales antes de cargar")
    ap.add_argument("--apertura", action="store_true",
                    help="día de matrícula: todos los grupos con el cupo completo libre (sin inscripciones previas)")
    ap.add_argument("--factor-cupo", type=float, default=1.0, help="multiplica los cupos de los grupos (0.5 = la mitad: más competencia)")
    ap.add_argument("--planes", help="ruta de planes.json (por defecto bench/itm/planes.json)")
    a = ap.parse_args()
    cfg = cfg_mod.desde_entorno()
    if not cfg.clave_demo:
        print("error: falta UNIVERSIDAD_CLAVE_DEMO (la deja university/start.sh en university/.env)", file=sys.stderr)
        return 1
    migrar(cfg.conninfo, cfg.sdk_usuario, cfg.sdk_clave)
    with psycopg.connect(cfg.conninfo) as con:
        if not semilla.esta_vacia(con):
            if not a.reiniciar:
                print("La base ya tiene datos. Use --reiniciar para borrarlos y cargar de nuevo.", file=sys.stderr)
                return 2
            semilla.vaciar(con)
        datos = semilla.generar(a.semilla, a.estudiantes, a.planes, apertura=a.apertura, factor_cupo=a.factor_cupo)
        # Una sola clave de demostración para todos (un solo hash: generarlo 30 000 veces tardaría mucho). SOLO desarrollo.
        resumen = semilla.cargar(con, datos, bcrypt.hashpw(cfg.clave_demo.encode(), bcrypt.gensalt()).decode())
    print("Datos cargados:", ", ".join(f"{v} {k}" for k, v in resumen.items()), f"(periodo {datos['periodo']}, huella {semilla.huella(datos)[:12]})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
