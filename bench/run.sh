#!/usr/bin/env bash
# Prueba de carga controlada del motor.
#
#   bench/run.sh                                         # 3 repeticiones, tasas por defecto
#   REPS=5 RATES="500 1000" DURATION=60s bench/run.sh
#   MAX_COMBINATIONS=50 OUT=bench/results-50 bench/run.sh # otra variante, en otra carpeta
#   K6_DASHBOARD=1 bench/run.sh                           # panel web de k6 en http://127.0.0.1:5665 y un reporte HTML por tasa
#
# Cada repetición parte de cero (NATS vacío), con el motor en núcleos fijos, el mismo catálogo
# y los mismos estudiantes en el mismo orden. Resultado: bench/results/report.md.
set -euo pipefail
# k6 fijado por versión exacta y huella (no "latest"): los resultados dependen de la versión de k6.
K6_IMAGEN=${K6_IMAGEN:-grafana/k6:2.4.0@sha256:d41bb79cd8de5a7ad619b53570e3712633e8bff0937010a5c6c57a4747e7a276}
cd "$(dirname "$0")/.."

REPS=${REPS:-3}
RATES=${RATES:-"1000 2000 4000 6000 8000"}
DURATION=${DURATION:-30s}
COOLDOWN=${COOLDOWN:-5}
export ENGINE_CPUS=${ENGINE_CPUS:-4,6}   # 2 núcleos físicos; sus hermanos (5, 7) quedan libres
export NATS_CPUS=${NATS_CPUS:-2,3}
K6_CPUS=${K6_CPUS:-8-15}
K6_DASHBOARD=${K6_DASHBOARD:-0}      # 1: panel web de k6 (127.0.0.1:5665); al terminar cada tasa, reporte HTML en $OUT
K6_DASHBOARD_PORT=${K6_DASHBOARD_PORT:-5665}
EXPECTED_CPUS=$(( $(tr ',' '\n' <<< "$ENGINE_CPUS" | wc -l) ))
export MAX_COMBINATIONS=${MAX_COMBINATIONS:-5}   # combinaciones por respuesta
OUT=${OUT:-bench/results}   # debe estar dentro de bench/ (se monta en el contenedor de k6)

ENGINE=java   # servicio de bench/docker-compose.yml y prefijo de los resultados
HTTP=18080
GRPC=15051
C="docker compose -f bench/docker-compose.yml"
SIMULATOR=simulation/target/sched-simulation.jar

mkdir -p "$OUT"
# Se conservan los microbenchmarks (micro.json, jmh.json), que genera bench/micro.sh.
find "$OUT" -maxdepth 1 -type f \( -name '*_rep*' -o -name 'environment.md' -o -name 'report.md' \) -delete

echo "==> Datos con semilla fija"
python3 bench/generate_scenario.py
./mvnw -q -pl simulation -am package -DskipTests

wait_http() { # url código [método] [cuerpo] — espera hasta 120 s
  local deadline=$(( $(date +%s) + 120 ))
  until [ "$(curl -s -o /dev/null -w '%{http_code}' -X "${3:-GET}" "$1" -H 'content-type: application/json' ${4:+-d "$4"})" = "$2" ]; do
    if [ "$(date +%s)" -ge "$deadline" ]; then echo "timeout esperando $1" >&2; exit 1; fi
    sleep 0.05
  done
}

# Muestra CPU y memoria del contenedor mientras corre k6.
sample() { # contenedor archivo
  while :; do docker stats --no-stream --format '{{.CPUPerc}} {{.MemUsage}}' "$1" >> "$2"; done
}

run_k6() { # prefijo tasa duración nombre
  local prefix=$1 rate=$2 duration=$3 name=$4
  local k6_extra=()
  if [ "$K6_DASHBOARD" = 1 ]; then
    k6_extra=(-p "127.0.0.1:$K6_DASHBOARD_PORT:5665" -e K6_WEB_DASHBOARD=true -e K6_WEB_DASHBOARD_PORT=5665
      -e K6_WEB_DASHBOARD_EXPORT="/${OUT}/${prefix}_${name}_k6_dashboard.html")
  fi
  sample "bench-$ENGINE-1" "$OUT/${prefix}_${name}_stats.txt" & local sampler=$!
  docker run --rm --network bench_default --cpuset-cpus "$K6_CPUS" "${k6_extra[@]}" -u "$(id -u):$(id -g)" \
    -v "$PWD/bench:/bench" -w /bench \
    -e TARGET="http://$ENGINE:8080" -e RATE="$rate" -e DURATION="$duration" \
    -e OUT="/${OUT}/${prefix}_${name}.json" \
    "$K6_IMAGEN" run --quiet load.js >/dev/null 2>&1 || true
  kill "$sampler" 2>/dev/null; wait "$sampler" 2>/dev/null || true
}

record_environment() {
  {
    echo "## Entorno"
    echo
    echo "| | |"
    echo "|---|---|"
    echo "| Fecha | $(date '+%Y-%m-%d %H:%M') |"
    echo "| CPU | $(grep -m1 'model name' /proc/cpuinfo | cut -d: -f2 | xargs) ($(nproc) hilos) |"
    echo "| Kernel | $(uname -r) |"
    echo "| Modo de frecuencia | $(cat /sys/devices/system/cpu/cpu0/cpufreq/scaling_governor 2>/dev/null || echo desconocido) |"
    echo "| Docker | $(docker version --format '{{.Server.Version}}') |"
    echo "| Imagen | $(docker image inspect -f '{{.Id}}' sched-engine-java:dev | cut -c8-19) ($(docker image ls -f reference=sched-engine-java:dev --format '{{.Size}}')) |"
    echo "| Java | $(docker run --rm --entrypoint java sched-engine-java:dev -version 2>&1 | head -1) |"
    echo "| k6 | $(docker run --rm "$K6_IMAGEN" version 2>/dev/null | head -1) |"
    echo "| Núcleos | motor \`$ENGINE_CPUS\`, NATS \`$NATS_CPUS\`, k6 \`$K6_CPUS\` |"
    echo "| Combinaciones por respuesta | hasta $MAX_COMBINATIONS |"
    echo "| Repeticiones | $REPS; $DURATION por tasa, $COOLDOWN s de pausa entre tasas |"
  } > "$OUT/environment.md"
}

$C build "$ENGINE" >/dev/null
record_environment

for rep in $(seq 1 "$REPS"); do
  prefix="${ENGINE}_rep${rep}"
  echo "==> Repetición $rep/$REPS"

  # Estado inicial idéntico: todo apagado y NATS vacío.
  $C down -v >/dev/null 2>&1 || true
  $C up -d nats >/dev/null 2>&1
  sleep 1
  cut -d' ' -f1-3 /proc/loadavg > "$OUT/${prefix}_loadavg.txt"

  start=$(date +%s%N)
  $C up -d "$ENGINE" >/dev/null 2>&1
  # /ready exige catálogo cargado, así que el arranque se mide hasta que el proceso responde.
  wait_http "http://localhost:$HTTP/health" 200
  echo $(( ($(date +%s%N) - start) / 1000000 )) > "$OUT/${prefix}_startup_ms.txt"

  cpus=$($C logs "$ENGINE" 2>&1 | grep -oE 'cpus[=:] ?[0-9]+' | grep -oE '[0-9]+$' | head -1 || true)
  echo "${cpus:-?}" > "$OUT/${prefix}_cpus.txt"
  if [ "${cpus:-0}" != "$EXPECTED_CPUS" ]; then
    echo "    AVISO: el motor detectó ${cpus:-?} CPUs; se esperaban $EXPECTED_CPUS" >&2
  fi

  # El gRPC de ingesta abre cuando el follower se pone al día: se reintenta como lo haría el SDK.
  for attempt in $(seq 1 50); do
    # SCHED_INGEST_TLS=disabled: el motor de la prueba corre con SCHED_GRPC_TLS=disabled.
    SCHED_INGEST_TLS=disabled SCHED_INGEST_URL="localhost:$GRPC" java -jar "$SIMULATOR" load bench/scenario.json >/dev/null 2>&1 && break
    [ "$attempt" = 50 ] && { echo "no se pudo cargar el catálogo" >&2; exit 1; }
    sleep 0.2
  done
  wait_http "http://localhost:$HTTP/combinations" 200 POST '{"student_id":"x","eligible_courses":["C0001"]}'
  docker stats --no-stream --format '{{.MemUsage}}' "bench-$ENGINE-1" | cut -d/ -f1 > "$OUT/${prefix}_idle_mem.txt"

  echo "    primeras solicitudes en frío (200/s, 20 s)"
  run_k6 "$prefix" 200 20s cold
  for rate in $RATES; do
    sleep "$COOLDOWN"
    echo "    $rate solicitudes/s durante $DURATION"
    run_k6 "$prefix" "$rate" "$DURATION" "r$rate"
  done
done

$C down -v >/dev/null 2>&1
python3 bench/report.py "$OUT" "$REPS" $RATES | tee "$OUT/report.md"

# Gráficas (requieren el entorno de bench/requirements.txt).
if [ -x bench/.venv/bin/python ]; then
  bench/.venv/bin/python bench/plot.py "$OUT" "$REPS" $RATES >/dev/null && echo "==> Gráficas en $OUT/*.png"
else
  echo "==> Para generar gráficas: python3 -m venv bench/.venv && bench/.venv/bin/pip install -r bench/requirements.txt"
fi
