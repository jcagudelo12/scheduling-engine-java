#!/usr/bin/env bash
# Compara variantes de la imagen del motor en el arranque de UNA réplica de consulta (ADR 0015, bench/results/aot.md):
# segundos desde que arranca el contenedor hasta "Started SchedServer", hasta el fin del calentamiento y hasta /ready = 200;
# memoria residente (RSS) de la JVM justo al estar lista; y latencia de las primeras solicitudes tras /ready (k6, bench/first-requests.js).
# Las corridas se alternan (a, b, c, a, b, c...) para repartir entre las variantes el ruido de un equipo compartido.
#
# Mismas condiciones que bench/docker-compose.pico.yml: motor con 2 núcleos fijos (ENGINE_CPUS) y 1 GB, SCHED_AUTH=none, NATS e
# ingesta aparte, catálogo del perfil `itm` ya cargado cuando arranca el motor. Requiere Docker, Java 25 (simulador) y las imágenes.
#
#   python3 bench/generate_scenario.py --profile itm --out-dir "$DATA"          # datos (una vez)
#   DATA=$DATA REPS=5 VARIANTS="antes|sched-engine-java:base-aot-antes| sinaot|sched-engine-java:aot-despues|JAVA_TOOL_OPTIONS=-XX:AOTMode=off conaot|sched-engine-java:aot-despues|" \
#     OUT=/tmp/aot-run bench/aot-compare.sh
#
# VARIANTS: "etiqueta|imagen|VAR=valor+VAR=valor" separadas por espacios (el tercer campo puede ir vacío; use "-" para vacío si hay
# espacios). Resultado: $OUT/runs.tsv (una fila por corrida) y, al final, el resumen de bench/aot-summary.py.
set -euo pipefail
# k6 fijado por versión exacta y huella (no "latest"): los resultados dependen de la versión de k6.
K6_IMAGEN=${K6_IMAGEN:-grafana/k6:2.4.0@sha256:d41bb79cd8de5a7ad619b53570e3712633e8bff0937010a5c6c57a4747e7a276}
cd "$(dirname "$0")/.."
DATA=${DATA:?indique DATA=<carpeta con scenario.json, students.json y alternatives.json>}
REPS=${REPS:-5}
OUT=${OUT:-$(mktemp -d /tmp/sched-aot-compare.XXXXXX)}
ENGINE_CPUS=${ENGINE_CPUS:-4,6}
NATS_CPUS=${NATS_CPUS:-5,7}
K6_CPUS=${K6_CPUS:-8-15}
RATE=${RATE:-400}
TOTAL=${TOTAL:-2000}
FIRST=${FIRST:-500}
INGEST_IMAGE=${INGEST_IMAGE:-sched-engine-java:base-aot-antes}
VARIANTS=${VARIANTS:?indique VARIANTS}
NET=aotcmp
HTTP_PORT=${HTTP_PORT:-28080}
GRPC_PORT=${GRPC_PORT:-25051}
SIMULATOR=simulation/target/sched-simulation.jar
mkdir -p "$OUT"
DATA=$(cd "$DATA" && pwd -P)

cleanup() { docker rm -f aotcmp-engine aotcmp-ingest aotcmp-nats >/dev/null 2>&1 || true; docker network rm "$NET" >/dev/null 2>&1 || true; }
trap cleanup EXIT
cleanup
docker network create "$NET" >/dev/null
docker run -d --name aotcmp-nats --network "$NET" --network-alias nats --cpuset-cpus "$NATS_CPUS" nats:2.15.4@sha256:a12897667ebef56d372cf2d3cc18bdea3491c1af362e641e28668f71e83fe23d -js >/dev/null
docker run -d --name aotcmp-ingest --network "$NET" --cpuset-cpus "$NATS_CPUS" -m 1g -p "127.0.0.1:$GRPC_PORT:50051" \
  -e SCHED_ROLE=ingest -e SCHED_NATS_URL=nats://nats:4222 -e SCHED_AUTH=none -e SCHED_GRPC_TLS=disabled \
  -e LOGGING_LEVEL_ROOT=warn "$INGEST_IMAGE" >/dev/null
for _ in $(seq 1 100); do
  SCHED_INGEST_TLS=disabled SCHED_INGEST_URL="localhost:$GRPC_PORT" java -jar "$SIMULATOR" load "$DATA/scenario.json" >/dev/null 2>&1 && break
  sleep 0.5
done

ts_of() { # patrón -> instante (epoch con decimales) de la primera línea del log del motor que lo contiene; vacío si no hay
  docker logs --timestamps aotcmp-engine 2>&1 | grep -m1 -- "$1" | awk '{print $1}' | xargs -r -I{} date -d {} +%s.%N
}

run_one() { # etiqueta imagen env n
  local label=$1 image=$2 envs=$3 n=$4
  local env_args=()
  for kv in ${envs//+/ }; do [ "$kv" = "-" ] || env_args+=(-e "$kv"); done
  docker rm -f aotcmp-engine >/dev/null 2>&1 || true
  docker run -d --name aotcmp-engine --network "$NET" --cpuset-cpus "$ENGINE_CPUS" -m 1g -p "127.0.0.1:$HTTP_PORT:8080" \
    -e SCHED_ROLE=query -e SCHED_NATS_URL=nats://nats:4222 -e SCHED_AUTH=none -e SCHED_ALLOW_INSECURE_AUTH=true -e SCHED_MAX_COMBINATIONS=5 \
    -e LOGGING_LEVEL_ROOT=warn -e LOGGING_LEVEL_SCHED_SERVER=info "${env_args[@]}" "$image" >/dev/null
  local t0 ready_at=""
  t0=$(date -d "$(docker inspect -f '{{.State.StartedAt}}' aotcmp-engine)" +%s.%N)
  local deadline=$(( $(date +%s) + 150 ))
  while [ "$(date +%s)" -lt "$deadline" ]; do
    if [ "$(curl -s -o /dev/null -w '%{http_code}' --max-time 1 "http://127.0.0.1:$HTTP_PORT/ready" || true)" = 200 ]; then
      ready_at=$(date +%s.%N); break
    fi
    sleep 0.05
  done
  [ -n "$ready_at" ] || { echo "la réplica ($label #$n) no llegó a /ready" >&2; return 1; }
  local rss
  rss=$(docker exec aotcmp-engine sh -c "grep VmRSS /proc/1/status" | awk '{print $2}')
  # k6 empieza ya: es lo que hace el balanceador al ver la réplica sana.
  docker run --rm --network "$NET" --cpuset-cpus "$K6_CPUS" -u "$(id -u):$(id -g)" -v "$DATA:/data" -v "$PWD/bench:/bench:ro" -v "$OUT:/out" -w /data \
    -e TARGET=http://aotcmp-engine:8080 -e RATE="$RATE" -e TOTAL="$TOTAL" -e FIRST="$FIRST" -e OUT="/out/$label-$n.json" \
    "$K6_IMAGEN" run --quiet /bench/first-requests.js >"$OUT/$label-$n.k6.txt" 2>&1 || true
  local started warm
  started=$(ts_of "Started SchedServer")
  warm=$(ts_of "calentamiento terminado")
  docker logs --timestamps aotcmp-engine >"$OUT/$label-$n.log" 2>&1
  python3 - "$OUT/runs.tsv" "$label" "$n" "$t0" "${started:-nan}" "${warm:-nan}" "$ready_at" "$rss" "$OUT/$label-$n.json" <<'EOF'
import json, sys
out, label, n, t0, started, warm, ready, rss, k6 = sys.argv[1:]
t0 = float(t0)
d = json.load(open(k6))
row = [label, n, float(started) - t0, float(warm) - t0, float(ready) - t0, int(rss) / 1024,
       d["first"]["p50"], d["first"]["p99"], d["rest"]["p50"], d["rest"]["p99"], d["all"]["p50"], d["all"]["p99"], d["bad"], d["dropped"]]
with open(out, "a") as f:
    f.write("\t".join(f"{v:.3f}" if isinstance(v, float) else str(v) for v in row) + "\n")
print("  ", label, n, "started=%.2f warm=%.2f ready=%.2f rss=%.0fMB first p50=%.1f p99=%.1f ms" % (row[2], row[3], row[4], row[5], row[6], row[7]))
EOF
  docker rm -f aotcmp-engine >/dev/null 2>&1 || true
}

printf 'label\trun\tstarted_s\twarm_end_s\tready_s\trss_mb\tfirst_p50\tfirst_p99\trest_p50\trest_p99\tall_p50\tall_p99\tbad\tdropped\n' >"$OUT/runs.tsv"
for n in $(seq 1 "$REPS"); do
  for variant in $VARIANTS; do
    IFS='|' read -r label image envs <<<"$variant"
    echo "==> $label #$n $(date +%T)"
    run_one "$label" "$image" "${envs:--}" "$n" || echo "falló $label #$n" >&2
    sleep 3
  done
done
echo "==> Resultados crudos: $OUT/runs.tsv"
python3 bench/aot-summary.py "$OUT/runs.tsv"
