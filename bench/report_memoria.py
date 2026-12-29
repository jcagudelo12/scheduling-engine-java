#!/usr/bin/env python3
"""Resume las corridas de bench/run-memoria.sh: una fila por corrida (TSV) y el estado de cada una.

Uso: python3 bench/report_memoria.py <carpeta de corridas> [salida.tsv]

Cada subcarpeta terminada (archivo `done`) trae lo que deja bench/run-pico.sh con MEM_STATS=1. Las latencias, la CPU, la
memoria de `docker stats` y las pausas de GC se miden en la meseta; memory.peak y VmHWM cubren toda la vida del proceso.
"""

import json
import re
import sys
from pathlib import Path

MIB = 1024 * 1024
UNITS = {"B": 1 / MIB, "KiB": 1 / 1024, "MiB": 1.0, "GiB": 1024.0}
PAUSE = re.compile(r"^\[(\d+)ms\] GC\(\d+\) Pause (\w+).*?(\d+)M->(\d+)M\((\d+)M\) ([\d.]+)ms")


def read(path):
    return path.read_text(errors="replace") if path.exists() else ""


def first(directory, suffix):
    found = sorted(directory.glob(f"*{suffix}"))
    return found[0] if found else directory / "no-existe"


def pairs(text):
    out = {}
    for line in text.splitlines():
        parts = line.replace(":", " ").split()
        if len(parts) >= 2 and parts[1].isdigit():
            out[parts[0]] = int(parts[1])
    return out


def search(pattern, text, cast=float):
    m = re.search(pattern, text, re.M)
    return cast(m.group(1)) if m else None


def prom(text, metric, *labels):
    values = [float(line.rsplit(" ", 1)[1]) for line in text.splitlines()
              if line.startswith(metric + "{") and all(label in line for label in labels)]
    return sum(values) if values else None


def first_full_gc(log, samples, hold_ms):
    """Primer GC completo de la meseta: cuándo fue, cuánto subía la memoria por minuto antes y cuánto había antes y después."""
    for line in log.splitlines():
        m = PAUSE.match(line)
        if m and m.group(2) == "Full" and "Heap Inspection" not in line and int(m.group(1)) >= hold_ms:
            break
    else:
        return {"full_gc_first_s": None, "mib_min_before_full": None, "mib_before_full": None, "mib_after_full": None}
    at = (int(m.group(1)) - hold_ms) / 1000
    before = [(t, used) for t, used in samples if 0 <= t < at - 2]
    after = [used for t, used in samples if at <= t <= at + 30]
    slope = None
    if len(before) > 5:
        mean_t = sum(t for t, _ in before) / len(before)
        mean_used = sum(used for _, used in before) / len(before)
        slope = round(60 * sum((t - mean_t) * (used - mean_used) for t, used in before)
                      / sum((t - mean_t) ** 2 for t, _ in before), 1)
    return {"full_gc_first_s": round(at), "mib_min_before_full": slope,
            "mib_before_full": round(before[-1][1]) if before else None,
            "mib_after_full": round(max(after)) if after else None}


def summarize(directory):
    meta = dict(line.split("=", 1) for line in read(directory / "done").splitlines())
    k6 = json.loads(read(first(directory, ".json")))["metrics"]
    hold_ms = int(read(first(directory, "_hold_start_ms.txt")))
    hold_s = float(search(r"meseta (\d+) s", read(directory / "m_environment.md")) or 60)
    end_ms = hold_ms + hold_s * 1000

    def value(name, key):
        return k6.get(name, {}).get("values", {}).get(key)

    duration = "http_req_duration{phase:hold}"
    failed = k6.get("http_req_failed{phase:hold}", {}).get("values", {})

    cpu, rss, whole, samples, last_s = [], [], [], [], None
    for line in read(first(directory, "_stats.txt")).splitlines():
        parts = line.split()
        if len(parts) < 4 or "engine1" not in parts[1]:
            continue
        m = re.match(r"([\d.]+)(\w+)", parts[3])
        used = float(m.group(1)) * UNITS[m.group(2)]
        if not used:  # contenedor detenido
            continue
        whole.append(used)
        samples.append((int(parts[0]) - hold_ms / 1000, used))
        last_s = round((int(parts[0]) * 1000 - hold_ms) / 1000)
        if hold_ms <= int(parts[0]) * 1000 <= end_ms:
            cpu.append(float(parts[2].rstrip("%")))
            rss.append(used)

    mem_text = read(first(directory, "_mem_engine1.txt"))
    mem = pairs(mem_text)
    state = search(r"^(\d+ (?:true|false) \w+)$", mem_text, str)
    log = read(first(directory, "_log_engine1.txt"))
    pauses, full, after, committed = [], 0, [], []
    for line in log.splitlines():
        m = PAUSE.match(line)
        if not m:
            continue
        t, kind = int(m.group(1)), m.group(2)
        if kind == "Full" and "Heap Inspection" not in line:
            full += 1
        if hold_ms <= t <= end_ms:
            pauses.append(float(m.group(6)))
            after.append(int(m.group(4)))
            committed.append(int(m.group(5)))
    prom_text = read(first(directory, "_prom_engine1.txt"))

    def mib(x):
        return None if x is None else round(x / MIB, 1)

    live = search(r"^Total\s+\d+\s+(\d+)\s*$", log, int)
    ready = mem.get("ready_ms")
    errors = len(re.findall(r"java\.lang\.OutOfMemoryError(?!;|\s*\(java\.base)|^Exception in thread| ERROR ", log, re.M))
    return {
        "run": directory.name,
        "variant": meta["variant"],
        "programs": int(meta["programs"]),
        "rate": int(meta["rate"]),
        "busy_before_pct": meta.get("busy_before"),
        "busy_after_pct": meta.get("busy_after"),
        "hold_s": int(hold_s),
        "rps": round((value("http_reqs{phase:hold}", "count") or 0) / hold_s),
        "p50_ms": round(value(duration, "med") or 0, 2),
        "p95_ms": round(value(duration, "p(95)") or 0, 2),
        "p99_ms": round(value(duration, "p(99)") or 0, 2),
        "max_ms": round(value(duration, "max") or 0),
        "failed_pct": round(100 * (failed.get("rate") or 0), 3),
        "dropped": int(value("dropped_iterations", "count") or 0),
        "rejected_422_pct": round(100 * (value("rejected_422{phase:hold}", "rate") or 0), 3),
        "incomplete_pct": round(100 * (value("incomplete{phase:hold}", "rate") or 0), 3),
        "cpu_pct": round(sum(cpu) / len(cpu)) if cpu else None,
        "stats_max_mib": round(max(rss)) if rss else None,
        "stats_run_max_mib": round(max(whole)) if whole else None,
        "died_after_hold_start_s": last_s if state and "true" in state else None,
        "vmhwm_mib": round(mem["VmHWM"] / 1024) if "VmHWM" in mem else None,
        "peak_mib": mib(mem.get("memory.peak")),
        "anon_mib": mib(mem.get("anon")),
        "file_mib": mib(mem.get("file")),
        "swap_peak_mib": mib(mem.get("memory.swap.peak")),
        "limit_hits": mem.get("events_max"),
        "oom_kills": mem.get("events_oom_kill"),
        "restarts_oom_status": state,
        "log_errors": errors,
        "live_heap_mib": mib(live),
        "heap_after_gc_max_mib": max(after) if after else None,
        "heap_committed_max_mib": max(committed) if committed else None,
        "heap_max_mib": mib(prom(prom_text, "jvm_memory_max_bytes", 'area="heap"')),
        "nonheap_mib": mib(prom(prom_text, "jvm_memory_used_bytes", 'area="nonheap"')),
        "direct_mib": mib(prom(prom_text, "jvm_buffer_memory_used_bytes", 'id="direct"')),
        "gc_pauses": len(pauses),
        "gc_total_ms": round(sum(pauses)),
        "gc_max_ms": round(max(pauses), 1) if pauses else None,
        "gc_full": full,
        **first_full_gc(log, samples, hold_ms),
        "aot": "si" if mem.get("aot_mapped") and "caché AOT activa" in log else "no",
        "started_s": search(r"Started SchedServer in ([\d.]+) seconds", log),
        "warmup_ms": search(r"calentamiento terminado: duración=(\d+) ms", log, int),
        "ready_ms": ready,
    }


def main():
    runs = Path(sys.argv[1])
    rows = [summarize(d) for d in sorted(runs.iterdir()) if (d / "done").exists()]
    if not rows:
        sys.exit(f"no hay corridas terminadas en {runs}")
    lines = ["\t".join(rows[0])]
    lines += ["\t".join("" if v is None else str(v) for v in row.values()) for row in rows]
    text = "\n".join(lines) + "\n"
    if len(sys.argv) > 2:
        Path(sys.argv[2]).write_text(text)
        print(f"{len(rows)} corridas en {sys.argv[2]}")
    else:
        print(text, end="")


if __name__ == "__main__":
    main()
