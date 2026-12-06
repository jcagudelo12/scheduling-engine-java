#!/usr/bin/env python3
"""Resume bench/aot-compare.sh: media (mínimo-máximo) de cada medida por variante, en una tabla de Markdown.

    python3 bench/aot-summary.py /tmp/aot-run/runs.tsv
"""
import csv
import sys
from collections import OrderedDict

COLUMNS = [
    ("started_s", "Segundos hasta `Started SchedServer`", 1),
    ("warm_end_s", "Segundos hasta el fin del calentamiento", 1),
    ("ready_s", "Segundos hasta `/ready` = 200", 1),
    ("rss_mb", "RSS de la JVM al estar lista (MB)", 0),
    ("first_p50", "Primeras solicitudes: p50 (ms)", 1),
    ("first_p99", "Primeras solicitudes: p99 (ms)", 1),
    ("rest_p50", "Resto: p50 (ms)", 1),
    ("rest_p99", "Resto: p99 (ms)", 1),
    ("all_p99", "Todas: p99 (ms)", 1),
]


def main(path):
    groups = OrderedDict()
    with open(path) as f:
        for row in csv.DictReader(f, delimiter="\t"):
            groups.setdefault(row["label"], []).append(row)
    labels = list(groups)
    print("| Medida | " + " | ".join(f"{label} (n={len(groups[label])})" for label in labels) + " |")
    print("|---|" + "--:|" * len(labels))
    for key, title, digits in COLUMNS:
        cells = []
        for label in labels:
            values = [float(r[key]) for r in groups[label]]
            mean = sum(values) / len(values)
            cells.append(f"{mean:.{digits}f} ({min(values):.{digits}f}-{max(values):.{digits}f})")
        print(f"| {title} | " + " | ".join(cells) + " |")
    bad = {label: sum(int(r["bad"]) for r in rows) for label, rows in groups.items()}
    dropped = {label: sum(int(float(r["dropped"])) for r in rows) for label, rows in groups.items()}
    print("| Respuestas distintas de 200 y 422 | " + " | ".join(str(bad[label]) for label in labels) + " |")
    print("| Iteraciones que k6 no pudo lanzar a tiempo | " + " | ".join(str(dropped[label]) for label in labels) + " |")


if __name__ == "__main__":
    main(sys.argv[1])
