#!/usr/bin/env python3
"""Junta los resumen.csv de las corridas de una carpeta en una sola tabla Markdown (y resumen.csv).

  python3 sdk/medidas/resumir.py sdk/medidas/2026-12-05-1871-grupos"""
import csv
import sys
from pathlib import Path

CAMPOS = [
    ("etiqueta", "Config."), ("modo", "Modo"), ("escenario", "Escenario"), ("cpu_db_media_pct", "CPU BD media (%)"),
    ("sdk_consultas_ms_por_min", "Consultas del SDK (ms/min)"), ("sdk_cpu_db_equiv_pct", "Consultas del SDK (% de 1 CPU)"),
    ("sdk_filas_por_min", "Filas leídas/min"), ("lecturas_completas", "Lect. completas"), ("lecturas_incrementales", "Lect. increm."),
    ("operaciones_api", "Operaciones API"), ("eventos_enviados", "Eventos enviados"), ("cargas_completas_motor", "Cargas completas"),
    ("retraso_primero_n_min_p50_p95_p99_max_ms", "Retraso 1.ª réplica n/min/p50/p95/p99/max (ms)"),
    ("retraso_todas_n_min_p50_p95_p99_max_ms", "Retraso 3 resp. seguidas n/min/p50/p95/p99/max (ms)"), ("verificacion", "Verificación"),
]


def main(carpeta: str) -> None:
    filas = []
    for archivo in sorted(Path(carpeta).glob("*/resumen.csv")):
        filas += list(csv.DictReader(archivo.open()))
    orden = {"ninguno": 0, "completa": 1, "incremental": 2}
    filas.sort(key=lambda f: (f["escenario"], orden.get(f["modo"], 9)))
    with open(Path(carpeta) / "resumen.csv", "w", newline="") as f:
        campos = list(dict.fromkeys(k for fila in filas for k in fila))   # unión en orden (corridas de distintas épocas)
        w = csv.DictWriter(f, fieldnames=campos, restval="")
        w.writeheader()
        w.writerows(filas)
    print("| " + " | ".join(t for _, t in CAMPOS) + " |")
    print("|" + "---|" * len(CAMPOS))
    for fila in filas:
        # Las corridas del 2026-12-05 y 12-09 usan los nombres viejos (sin p99): se muestran tal cual.
        antiguos = {"retraso_primero_n_min_p50_p95_p99_max_ms": "retraso_primero_n_min_med_p95_max_ms",
                    "retraso_todas_n_min_p50_p95_p99_max_ms": "retraso_todas_n_min_med_p95_max_ms"}
        print("| " + " | ".join(str(fila.get(c, fila.get(antiguos.get(c, ""), ""))) for c, _ in CAMPOS) + " |")


if __name__ == "__main__":
    main(sys.argv[1])
