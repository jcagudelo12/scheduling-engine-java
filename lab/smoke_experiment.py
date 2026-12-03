#!/usr/bin/env python3
"""Prueba de humo REAL de la pestaña Experimento: usa el mismo código que la página, con el simulador de verdad.

    docker exec sched-lab python lab/smoke_experiment.py     # desde la raíz del repositorio, con el laboratorio arrancado

1. Experimento pequeño (30 perfiles, modo zero, con análisis), sin variante: resultados y análisis legibles.
2. Experimento con variante (todos en semestres 1 y 2): marcado como variante y results.csv acorde.
3. Experimento grande detenido a la mitad: no quedan procesos huérfanos.
Tarda un par de minutos la primera vez (puede compilar el simulador).
"""

import subprocess
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import experiments  # noqa: E402


def check(ok, message):
    print(("OK    " if ok else "FALLO ") + message, flush=True)
    if not ok:
        raise SystemExit(1)


def wait(condition, seconds, what):
    deadline = time.time() + seconds
    while time.time() < deadline:
        value = condition()
        if value:
            return value
        time.sleep(0.5)
    raise SystemExit(f"FALLO: tiempo agotado esperando {what}")


def finish(run):
    return wait(lambda: (r := experiments.refresh(run["id"]))["status"] != "running" and r, 600, "el fin de la corrida")


def java_experiments():
    out = subprocess.run(["pgrep", "-af", "sched-simulation.jar experiment"], capture_output=True, text=True).stdout
    return [line for line in out.splitlines() if "pgrep" not in line]


def main():
    check(experiments.blocking_reason() is None, "no hay experimento ni prueba de carga en marcha")

    run = experiments.start(experiments.ExperimentRunConfig(profiles=30, time_mode="zero", analyze=True))
    run = finish(run)
    out = experiments.out_folder(run["id"])
    check(run["status"] == "finished" and not run["variant"], f"experimento sin variante termina bien ({run['id']})")
    frame = experiments.load_results(out)
    summary = experiments.summarize(frame)
    check(len(frame) == 60 and summary["B"]["r_traslape"]["mean"] == 0, "results.csv tiene 30 perfiles x 2 condiciones y B no tiene traslapes")
    items = experiments.analysis_summary(experiments.load_analysis(out))
    check(len(items) == 5, "el análisis se lee: " + items[0]["texto"][:90] + "...")
    check(experiments.progress(run["id"])["fraction"] == 1.0, "el progreso llega al 100 %")
    check(experiments.metadata(out)["variant"] is None, "metadata.json: variant = null")

    run = finish(experiments.start(experiments.ExperimentRunConfig(
        profiles=30, time_mode="zero", analyze=False, semester_weights=[1, 1, 0, 0, 0, 0, 0, 0, 0, 0])))
    out = experiments.out_folder(run["id"])
    check(run["status"] == "finished" and run["variant"], f"experimento con variante termina bien y queda marcado ({run['id']})")
    semesters = sorted(set(experiments.load_results(out)["semester"]))
    check(semesters and set(semesters) <= {1, 2}, f"semestres de results.csv acordes a la variante: {semesters}")
    check(experiments.metadata(out)["variant"] is not None, "metadata.json registra la variante")
    check(any(r["variant"] for r in experiments.list_runs()), "la lista de corridas la marca como variante")

    big = experiments.start(experiments.ExperimentRunConfig(profiles=20000, time_mode="zero", analyze=True))
    wait(lambda: experiments.progress(big["id"])["total"] > 0, 300, "que el simulador empiece a avanzar")
    time.sleep(1)
    p = experiments.progress(big["id"])
    stopped, left = experiments.stop(big["id"])
    check(stopped["status"] == "stopped", f"se detiene a la mitad (avance {p['fraction'] * 100:.0f} %)")
    check(left == [] and experiments.group_processes(big["pgid"]) == [], "no quedan procesos del grupo")
    check(not java_experiments(), "no queda ningún Java del experimento")
    check(not experiments.out_folder(big["id"]).exists(), "se borra lo que quedó a medias")
    print("\nTODO BIEN")


if __name__ == "__main__":
    main()
