"""Rutas del laboratorio. Todo lo que genera va a bench/lab-runs/ (ignorado por git).

k6 solo ve la carpeta bench/ (run-pico.sh la monta en su contenedor), por eso los escenarios y los
resultados del laboratorio viven dentro de ella.
"""

import os
from pathlib import Path

# En el contenedor, el repositorio está montado en la misma ruta que en el equipo (LAB_REPO_DIR); fuera de él
# (pruebas, uso sin contenedor) se deduce de la posición de este archivo.
REPO = Path(os.environ.get("LAB_REPO_DIR") or Path(__file__).resolve().parents[1]).resolve()
BENCH = REPO / "bench"
LAB_RUNS = Path(os.environ.get("LAB_RUNS_DIR") or BENCH / "lab-runs")
SCENARIOS = LAB_RUNS / "scenarios"   # un escenario por carpeta: <id>/{scenario.json, students.json, ..., lab.json}
RUNS = LAB_RUNS / "runs"             # una corrida por carpeta: <id>/{run.json, log.txt, lab_r1_t1000.json, ...}
RUN_SCRIPT = BENCH / "run-pico.sh"
REPORT_SCRIPT = BENCH / "report_pico.py"
GRAFANA_DASHBOARD_JSON = REPO / "deploy" / "grafana" / "dashboards" / "motor-de-horarios.json"
DEPLOY_ENV = REPO / "deploy" / ".env"
