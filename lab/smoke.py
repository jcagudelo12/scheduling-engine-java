#!/usr/bin/env python3
"""Prueba de humo REAL del laboratorio: usa el mismo código que la página, contra Docker de verdad.

    docker exec sched-lab python lab/smoke.py          # desde la raíz del repositorio, con el laboratorio arrancado

1. Genera un escenario pequeño con estudiantes por semestre propios.
2. Lanza una prueba corta (1 paso, 1 réplica, rampa y meseta de pocos segundos, Grafana y panel de k6 encendidos),
   comprueba que Grafana (y que se puede incrustar) y el panel de k6 responden y que termina con tabla de resultados.
3. Lanza otra, la detiene a la mitad y comprueba que no quedan contenedores.

Tarda varios minutos (compila el simulador la primera vez y el motor calienta antes de cada paso).
"""

import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import results  # noqa: E402
import runner  # noqa: E402
import scenarios  # noqa: E402


def http(url, timeout=3):
    """(código, cabeceras) o None si no responde."""
    try:
        with urllib.request.urlopen(url, timeout=timeout) as r:
            return r.status, r.headers
    except urllib.error.HTTPError as e:
        return e.code, e.headers
    except OSError:
        return None


def wait(condition, seconds, what):
    deadline = time.time() + seconds
    while time.time() < deadline:
        value = condition()
        if value:
            return value
        time.sleep(1)
    raise SystemExit(f"FALLO: tiempo agotado esperando {what}")


def check(ok, message):
    print(("OK    " if ok else "FALLO ") + message, flush=True)
    if not ok:
        raise SystemExit(1)


def main():
    assert runner.active_run() is None, "hay una prueba en marcha"
    config = scenarios.ScenarioConfig(name="smoke", programs=2, semesters=3,
                                      students_per_semester={1: 600, 2: 300, 3: 100}, capacities="20,25", full_share=0.15)
    info = scenarios.generate(config)
    check(info.summary["students_per_semester"] == {1: 600, 2: 300, 3: 100}, f"escenario {info.id}: {info.summary['students']} estudiantes, {info.summary['sections']} grupos")

    run_config = runner.RunConfig(scenario_id=info.id, steps=[(1, 50)], ramp=5, hold=10, down=3, storm=True)
    check(not [m for ok, m in runner.preflight(run_config) if not ok], "preflight: Docker, imagen del motor y puertos libres")
    run = runner.start(run_config)
    print(f"corrida {run['id']} en marcha", flush=True)

    grafana = wait(lambda: http(runner.grafana_url(kiosk=False).split("/d/")[0] + "/api/health"), 600, "Grafana")
    check(grafana[0] == 200, "Grafana responde (api/health 200)")
    login = http(runner.grafana_url(kiosk=False).split("/d/")[0] + "/login")
    check(login and "X-Frame-Options" not in login[1], "Grafana permite incrustarse (sin X-Frame-Options)")
    dashboard = http(runner.grafana_url(kiosk=False))
    check(dashboard and dashboard[0] == 200, "el tablero responde (redirige al login: sin acceso anónimo)")
    api = http(runner.grafana_url().split("/d/")[0] + "/api/dashboards/home")
    check(api and api[0] == 401, "la API de Grafana exige autenticación (401 sin credenciales)")
    k6 = wait(lambda: http(runner.k6_panel_url()), 600, "el panel de k6")
    check(k6[0] == 200, "el panel de k6 responde")

    final = wait(lambda: (r := runner.refresh(run["id"]))["status"] != "running" and r, 900, "el fin de la corrida")
    check(final["status"] == "finished", f"la corrida termina bien (estado {final['status']}, código {final['exit_code']})")
    rows = results.step_results(final["folder"], runner.PREFIX, run_config.hold)
    check(len(rows) == 1 and rows[0]["Solicitudes"] > 0, "tabla de resultados: " + str({k: v for k, v in rows[0].items() if k != 'reporte_k6'}))
    check(rows[0]["reporte_k6"] is not None, f"reporte HTML de k6: {rows[0]['reporte_k6']}")
    md = results.report_markdown(final["folder"], runner.PREFIX, run_config.hold)
    check("Latencia y errores en la meseta" in md, "report_pico.py lee los resultados con el prefijo del laboratorio")
    check(not runner.leftover_containers(), "no quedan contenedores tras terminar")

    run2 = runner.start(runner.RunConfig(scenario_id=info.id, steps=[(1, 50)], ramp=20, hold=60, down=5))
    wait(lambda: runner.current_step(run2["id"]) or runner.refresh(run2["id"])["status"] != "running", 600, "que arranque el paso")
    wait(lambda: runner.busy_ports({"lb": 18080}), 600, "el balanceador")
    time.sleep(10)
    t0 = time.time()
    stopped, left = runner.stop(run2["id"])
    check(stopped["status"] == "stopped", f"la corrida se detiene a la mitad ({time.time() - t0:.0f} s)")
    check(left == [], "no quedan contenedores tras detener")
    check(not runner.busy_ports({"balanceador": 18080, "Grafana": 3000, "k6": 5665}), "los puertos quedan libres")
    print("\nTODO BIEN")


if __name__ == "__main__":
    main()
