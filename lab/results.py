"""Resultados de una corrida: tabla por paso con los mismos datos que `bench/report_pico.py`.

Lee los archivos que deja run-pico.sh (<prefijo>_r<réplicas>_t<tasa>.json de k6, _stats.txt de `docker stats`,
_hold_start_ms.txt) con las mismas definiciones del informe: todo se mide en la meseta (phase=hold). El informe
completo en Markdown (E1, métricas del motor...) se obtiene ejecutando el propio report_pico.py.
"""

import json
import re
import subprocess
import sys
from pathlib import Path

import paths


def _val(metrics, name, key):
    return metrics.get(name, {}).get("values", {}).get(key)


def _cpu_in_window(stats, start_s, end_s):
    acc = {}
    for line in stats.read_text().splitlines() if stats.exists() else []:
        parts = line.split()
        if len(parts) < 3 or not parts[2].endswith("%"):
            continue
        t, name = int(parts[0]), parts[1]
        if start_s <= t <= end_s:
            acc.setdefault(name, []).append(float(parts[2][:-1]))
    return {n: sum(v) / len(v) for n, v in acc.items()}


def step_results(folder, prefix, hold):
    """Una fila (dict) por paso terminado, ordenada por réplicas y tasa. Lista vacía si aún no hay resultados."""
    folder = Path(folder)
    found = []
    for f in folder.glob(f"{prefix}_r*_t*.json"):
        m = re.search(r"_r(\d+)_t(\d+)\.json$", f.name)
        if m:
            found.append((int(m.group(1)), int(m.group(2)), f))
    rows = []
    for replicas, rate, f in sorted(found):
        tag = f"{prefix}_r{replicas}_t{rate}"
        try:
            metrics = json.loads(f.read_text())["metrics"]
        except (ValueError, KeyError):
            continue
        h = "{phase:hold}"
        reqs = sum(_val(metrics, f"http_reqs{{phase:hold,endpoint:{e}}}", "count") or 0
                   for e in ("combinations", "alternatives"))
        fails = _val(metrics, f"http_req_failed{h}", "passes") or 0
        dropped = _val(metrics, "dropped_iterations", "count") or 0
        p99 = _val(metrics, f"http_req_duration{h}", "p(99)")
        hs = folder / f"{tag}_hold_start_ms.txt"
        start = int(hs.read_text()) // 1000 if hs.exists() else 0
        cpu = _cpu_in_window(folder / f"{tag}_stats.txt", start, start + hold)
        engines = [c for n, c in cpu.items() if "engine" in n]
        report = folder / f"{tag}_k6_dashboard.html"
        rows.append({
            "Réplicas": replicas,
            "Tasa pico (sol/s)": rate,
            "Solicitudes": int(reqs),
            "Logradas (sol/s)": round(reqs / hold),
            "p50 (ms)": _val(metrics, f"http_req_duration{h}", "med"),
            "p95 (ms)": _val(metrics, f"http_req_duration{h}", "p(95)"),
            "p99 (ms)": p99,
            "Errores (%)": round(100.0 * fails / max(reqs, 1), 3),
            "Descartadas": int(dropped),
            "CPU por motor (%)": round(sum(engines) / len(engines)) if engines else None,
            "CPU Traefik (%)": round(cpu["bench-pico-lb-1"]) if "bench-pico-lb-1" in cpu else None,
            "CPU k6 (%)": round(cpu["bench-pico-k6"]) if "bench-pico-k6" in cpu else None,
            # Mismo criterio que report_pico.py (E2): p99 < 200 ms, errores < 0,1 % y ninguna iteración descartada.
            "Cumple E2": (p99 or 1e9) < 200 and fails / max(reqs, 1) < 0.001 and dropped == 0,
            "reporte_k6": str(report) if report.exists() else None,
        })
    return rows


def report_markdown(folder, prefix, hold):
    """Informe completo: la salida de bench/report_pico.py sobre esa carpeta."""
    result = subprocess.run([sys.executable, str(paths.REPORT_SCRIPT), str(folder), prefix, str(hold)],
                            capture_output=True, text=True)
    return result.stdout if result.returncode == 0 else f"No se pudo generar el informe:\n{result.stderr or result.stdout}"
