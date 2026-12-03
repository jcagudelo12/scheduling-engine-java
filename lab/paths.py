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

# Experimento de la tesis (pestaña 3): simulador Java y sus archivos
EXPERIMENT_RUNS = LAB_RUNS / "experiments"          # una corrida por carpeta: <id>/{config.json, run.json, log.txt, out/}
EXPERIMENT_CONFIGS = REPO / "simulation" / "experiments"           # configuraciones base (calibrated.json, base.json...)
EXPERIMENT_OFFICIAL = EXPERIMENT_CONFIGS / "resultados"            # resultados oficiales de la tesis (no se tocan)
SURVEY = REPO / "simulation" / "src" / "main" / "resources" / "calibration" / "consulta-2026-2.json"   # distribución de la consulta
SIMULATION_JAR = REPO / "simulation" / "target" / "sched-simulation.jar"
EXPERIMENT_SCRIPT = REPO / "lab" / "run-experiment.sh"

# Demo (pestaña 5): el cliente web /app/ con el despliegue seguro de deploy/
DEMO_RUNS = LAB_RUNS / "demo"                       # un arranque por carpeta: <id>/{run.json, log.txt}
DEMO_SCRIPT = REPO / "lab" / "run-demo.sh"
DEPLOY_COMPOSE = REPO / "deploy" / "docker-compose.yml"
DEMO_COMPOSE = REPO / "lab" / "docker-compose.demo.yml"   # deja los puertos publicados solo en 127.0.0.1
DEMO_CATALOG = REPO / "simulation" / "fixtures" / "demo.json"   # lo genera run-demo.sh (ignorado por git)
DEMO_PRIVATE_KEY = REPO / "deploy" / "keys" / "private" / "dev-1.key"
