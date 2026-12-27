#!/usr/bin/env bash
# Perfil del motor (async-profiler) bajo la mezcla del pico de matrícula, con 1 réplica y k6 directo.
# Mide en qué se va la CPU por solicitud: perfil de CPU, de asignación y (opcional) de espera.
#
#   bench/profile-server.sh                       # sin token (SCHED_AUTH=none), como bench/run-pico.sh
#   AUTH=jwt bench/profile-server.sh              # con JWT EdDSA, como producción
#   AUTH=jwt RATE=3000 WORK=/tmp/perfil bench/profile-server.sh
#   SCENARIO_DIR=bench/lab-runs/<id>/real-esc RATE=3000 bench/profile-server.sh   # escenario ya generado
#
# Escenario ya generado (como bench/run-pico.sh): SCENARIO_DIR=<carpeta dentro de bench/> con scenario.json, students.json,
# alternatives.json y drain.txt (los escribe generate_scenario.py --out-dir). Sin SCENARIO_DIR se regenera y se usa el de siempre.
#
# El motor corre como jar en el host (no en contenedor) para poder adjuntar `asprof` sin permisos
# especiales: con 2 núcleos fijos (taskset), heap de 768 MB (lo que da MaxRAMPercentage=75 con 1 GB, igual
# que la imagen) y los mismos parámetros que docker-compose.pico.yml. NATS va en contenedor; la ingesta,
# k6 y la ráfaga de cupos, en núcleos aparte. Todo se detiene al terminar.
# Requiere: Docker, Java 25 con async-profiler 4.x (asprof y jfrconv; ASPROF_DIR), Python 3 con `cryptography` (solo AUTH=jwt).
# Salida en $WORK: <auth>_cpu.collapsed / .html, <auth>_alloc.collapsed / .html, <auth>_wall.*, <auth>_ventanas.txt, k6.
# Después: python3 bench/profile-breakdown.py $WORK/<auth>_cpu.collapsed ... (ver bench/results/profile-server.md).
set -euo pipefail
# k6 fijado por versión exacta y huella (no "latest"): los resultados dependen de la versión de k6.
K6_IMAGEN=${K6_IMAGEN:-grafana/k6:2.4.0@sha256:d41bb79cd8de5a7ad619b53570e3712633e8bff0937010a5c6c57a4747e7a276}
export LC_ALL=C   # awk y sleep con punto decimal
cd "$(dirname "$0")/.."

AUTH=${AUTH:-none}                       # none | jwt
RATE=${RATE:-4000}                       # solicitudes/s en la meseta
RAMP=${RAMP:-20}
BOOT=${BOOT:-15}
WARM=${WARM:-30}                         # segundos en la meseta antes de medir
BASE_S=${BASE_S:-30}                     # ventana sin profiler (CPU por solicitud de referencia)
CPU_S=${CPU_S:-60}
ALLOC_S=${ALLOC_S:-60}
WALL_S=${WALL_S:-30}                     # 0 = sin perfil de espera
STORM_RATE=${STORM_RATE:-6}
ENGINE_CPUS=${ENGINE_CPUS:-4,6}
NATS_CPUS=${NATS_CPUS:-5,7}
STORM_CPUS=${STORM_CPUS:-7}
K6_CPUS=${K6_CPUS:-8-15}
ENGINE_HEAP=${ENGINE_HEAP:-768m}
ENGINE_OPTS=${ENGINE_OPTS:-}                # flags de JVM extra, p. ej. -XX:+UseSerialGC (la imagen lo usa; por defecto aquí es G1)
ASPROF_DIR=${ASPROF_DIR:-/usr/lib/jvm/java-25-amazon-corretto}
WORK=${WORK:-$(mktemp -d /tmp/sched-profile.XXXXXX)}
GUARD=5
HOLD=$(( WARM + BASE_S + CPU_S + ALLOC_S + WALL_S + 5 * GUARD ))
ASPROF=$ASPROF_DIR/bin/asprof
JFRCONV=$ASPROF_DIR/bin/jfrconv
SIMULATOR=simulation/target/sched-simulation.jar
ENGINE=server/target/sched-server-exec.jar
SCENARIO_DIR=${SCENARIO_DIR:-}           # carpeta (dentro de bench/) con un escenario ya generado; vacío: se regenera el de siempre
ISSUER=perfil-iss; AUDIENCE=sched-engine; KID=perfil-1
mkdir -p "$WORK" bench/results/profile
tag=$AUTH

pids=()
cleanup() {
  for p in "${pids[@]}"; do kill "$p" 2>/dev/null || true; done
  docker rm -f perfil-nats perfil-k6 >/dev/null 2>&1 || true
}
trap cleanup EXIT

# DATA_DIR lo leen el simulador y la ráfaga (desde la raíz); DATA_REL es la misma carpeta vista desde bench/ (lo que k6 monta).
DATA_DIR=bench; DATA_REL=""
if [ -n "$SCENARIO_DIR" ]; then
  [ -d "$SCENARIO_DIR" ] || { echo "error: SCENARIO_DIR=$SCENARIO_DIR no es una carpeta." >&2; exit 1; }
  abs_scenario=$(cd "$SCENARIO_DIR" && pwd -P); abs_bench=$(cd bench && pwd -P)
  case "$abs_scenario/" in
    "$abs_bench"/?*) ;;
    *) echo "error: SCENARIO_DIR debe estar dentro de bench/ (k6 solo ve esa carpeta); recibido: $SCENARIO_DIR" >&2; exit 1 ;;
  esac
  DATA_REL=${abs_scenario#"$abs_bench"/}; DATA_DIR="bench/$DATA_REL"
  for f in scenario.json students.json alternatives.json drain.txt; do
    [ -f "$DATA_DIR/$f" ] || { echo "error: falta $DATA_DIR/$f" >&2; exit 1; }
  done
  echo "==> Datos ya generados: $DATA_DIR (y jars)"
  { cat "$DATA_DIR/scenario.txt" 2>/dev/null || echo "escenario de $DATA_DIR"; } > "$WORK/scenario.txt"
else
  echo "==> Datos con semilla fija (perfil itm) y jars"
  python3 bench/generate_scenario.py --profile itm > "$WORK/scenario.txt"
fi
./mvnw -q -pl server,simulation -am package -DskipTests

wait_until() { local what=$1; shift; local deadline=$(( $(date +%s) + 120 ))
  until "$@" >/dev/null 2>&1; do [ "$(date +%s)" -ge "$deadline" ] && { echo "timeout esperando $what" >&2; exit 1; }; sleep 0.2; done; }

echo "==> NATS e ingesta"
docker rm -f perfil-nats >/dev/null 2>&1 || true
docker run -d --name perfil-nats --cpuset-cpus "$NATS_CPUS" -p 127.0.0.1:4222:4222 nats:2.15.4@sha256:a12897667ebef56d372cf2d3cc18bdea3491c1af362e641e28668f71e83fe23d -js >/dev/null
wait_until nats bash -c 'exec 3<>/dev/tcp/127.0.0.1/4222'
SCHED_ROLE=ingest SCHED_NATS_URL=nats://127.0.0.1:4222 SCHED_AUTH=none SCHED_GRPC_TLS=disabled \
  SCHED_HTTP_PORT=8082 SCHED_MANAGEMENT_PORT=8083 LOGGING_LEVEL_ROOT=warn \
  taskset -c "$NATS_CPUS" java -Xmx256m --enable-native-access=ALL-UNNAMED -jar "$ENGINE" > "$WORK/ingest.log" 2>&1 &
pids+=($!)
wait_until ingesta bash -c 'exec 3<>/dev/tcp/127.0.0.1/50051'
for attempt in $(seq 1 50); do
  SCHED_INGEST_TLS=disabled SCHED_INGEST_URL=localhost:50051 java -jar "$SIMULATOR" load "$DATA_DIR/scenario.json" >/dev/null 2>&1 && break
  [ "$attempt" = 50 ] && { echo "no se pudo cargar el catálogo" >&2; exit 1; }
  sleep 0.3
done

engine_env=(SCHED_ROLE=query SCHED_NATS_URL=nats://127.0.0.1:4222 SCHED_MAX_COMBINATIONS=5 SCHED_SEARCH_TIMEOUT_MS=150
  LOGGING_LEVEL_ROOT=warn LOGGING_LEVEL_SCHED_SERVER=info)
# Variables extra del motor (VAR=valor VAR=valor), p. ej. ENGINE_ENV="SCHED_WARMUP=off".
# shellcheck disable=SC2206
engine_env+=(${ENGINE_ENV:-})
k6_env=()
if [ "$AUTH" = jwt ]; then
  echo "==> Llaves y tokens JWT (fuera del repo, en $WORK/jwt)"
  mkdir -p "$WORK/jwt/keys"; rm -f "$WORK/jwt/keys/$KID".*
  java -jar "$SIMULATOR" keygen --out "$WORK/jwt/keys" --kid "$KID"
  python3 bench/profile-tokens.py --key "$WORK/jwt/keys/$KID.key" --kid "$KID" --iss "$ISSUER" --aud "$AUDIENCE" --out "$WORK/jwt"
  mkdir -p "$WORK/jwt/pub"; cp "$WORK/jwt/keys/$KID.pem" "$WORK/jwt/pub/"
  engine_env+=(SCHED_AUTH=jwt SCHED_JWT_PUBLIC_KEYS="$WORK/jwt/pub" SCHED_JWT_ISSUER="$ISSUER" SCHED_JWT_AUDIENCE="$AUDIENCE")
  k6_env=(-v "$WORK/jwt:/tokens:ro" -e TOKENS_COMBOS_FILE=/tokens/tokens-combos.json -e TOKENS_ALTS_FILE=/tokens/tokens-alts.json)
else
  engine_env+=(SCHED_AUTH=none SCHED_ALLOW_INSECURE_AUTH=true)
fi

echo "==> Motor (núcleos $ENGINE_CPUS, heap $ENGINE_HEAP, auth=$AUTH)"
# -XX:+DebugNonSafepoints: atribución de líneas más fiel en el perfil.
env "${engine_env[@]}" taskset -c "$ENGINE_CPUS" java -Xmx"$ENGINE_HEAP" -XX:+UnlockDiagnosticVMOptions -XX:+DebugNonSafepoints $ENGINE_OPTS \
  --enable-native-access=ALL-UNNAMED -jar "$ENGINE" > "$WORK/engine.log" 2>&1 &
engine=$!; pids+=($engine)
# /ready tarda ahora el calentamiento de la JVM (SCHED_WARMUP, hasta SCHED_WARMUP_MAX_S = 60 s; SCHED_WARMUP=off en ENGINE_ENV
# lo desactiva para repetir el arranque en frío de profile-server.md): el motor ya está caliente cuando empieza la carga.
wait_until "motor listo" bash -c 'curl -fs localhost:8080/ready'
sleep 3

now_ms=$(( $(date +%s%3N) ))
start_ms=$(( now_ms + BOOT * 1000 ))
hold_start_ms=$(( start_ms + RAMP * 1000 ))
SCHED_INGEST_TLS=disabled SCHED_INGEST_URL=localhost:50051 taskset -c "$STORM_CPUS" \
  java -jar "$SIMULATOR" seat-storm --plaintext --rate "$STORM_RATE" --duration "$HOLD" \
  --sections "$DATA_DIR/drain.txt" --seq 2 --start-at "$hold_start_ms" > "$WORK/storm.txt" 2>&1 &
pids+=($!)
docker rm -f perfil-k6 >/dev/null 2>&1 || true
docker run --rm --name perfil-k6 --network host --cpuset-cpus "$K6_CPUS" -u "$(id -u):$(id -g)" \
  -v "$PWD/bench:/bench" -v "$WORK:/out" -w /bench "${k6_env[@]}" \
  -e TARGET=http://localhost:8080 -e START_MS="$start_ms" -e RATE="$RATE" -e RAMP="$RAMP" -e HOLD="$HOLD" -e DOWN=5 \
  -e ALT_SHARE=0.2 -e COMBOS_FILE="${DATA_REL:+$DATA_REL/}students.json" -e ALTS_FILE="${DATA_REL:+$DATA_REL/}alternatives.json" -e DRAIN_FILE="${DATA_REL:+$DATA_REL/}drain.txt" -e STORM_AT_MS="$hold_start_ms" -e STORM_RATE="$STORM_RATE" \
  -e E1_SAMPLE=3 -e OUT="/out/${tag}_k6.json" \
  "$K6_IMAGEN" run --quiet load-pico.js > "$WORK/${tag}_k6.txt" 2>&1 &
k6=$!; pids+=($k6)

# --- Ventanas de medición dentro de la meseta -------------------------------------------------------
requests() { curl -s localhost:8081/actuator/prometheus | awk '/^sched_http_latency_seconds_count/ {s+=$NF} END {printf "%d", s}'; }
cpu_ticks() { awk '{print $14+$15}' "/proc/$engine/stat"; }   # utime+stime (ticks de 10 ms)
sleep_until_ms() { local t=$1 n; n=$(date +%s%3N); [ "$t" -gt "$n" ] && sleep "$(awk "BEGIN{print ($t-$n)/1000}")"; return 0; }
: > "$WORK/${tag}_ventanas.txt"
window() { # nombre segundos [comando...]  — mide solicitudes y CPU del proceso durante la ventana
  local name=$1 secs=$2; shift 2
  local r0 c0 t0 r1 c1 t1
  r0=$(requests); c0=$(cpu_ticks); t0=$(date +%s%3N)
  if [ $# -gt 0 ]; then "$@"; else sleep "$secs"; fi
  r1=$(requests); c1=$(cpu_ticks); t1=$(date +%s%3N)
  echo "$name solicitudes=$(( r1 - r0 )) cpu_ms=$(( (c1 - c0) * 10 )) wall_ms=$(( t1 - t0 ))" | tee -a "$WORK/${tag}_ventanas.txt"
}
convert() { # jfr nombre modo(--cpu|--alloc --total|--wall)
  local jfr=$1 out=$2; shift 2
  "$JFRCONV" "$@" --threads -o collapsed "$jfr" "$out.collapsed" >/dev/null
  "$JFRCONV" "$@" -o html "$jfr" "$out.html" >/dev/null
}

sleep_until_ms $(( hold_start_ms + WARM * 1000 ))
echo "==> Meseta: ventanas de medición"
window base "$BASE_S"
sleep $GUARD
window cpu "$CPU_S" "$ASPROF" -d "$CPU_S" -e ctimer -i 1ms -o jfr -f "$WORK/${tag}_cpu.jfr" "$engine"
sleep $GUARD
window alloc "$ALLOC_S" "$ASPROF" -d "$ALLOC_S" -e alloc -o jfr -f "$WORK/${tag}_alloc.jfr" "$engine"
if [ "$WALL_S" != 0 ]; then
  sleep $GUARD
  window wall "$WALL_S" "$ASPROF" -d "$WALL_S" -e wall -i 5ms -o jfr -f "$WORK/${tag}_wall.jfr" "$engine"
fi
convert "$WORK/${tag}_cpu.jfr" "$WORK/${tag}_cpu" --cpu
convert "$WORK/${tag}_alloc.jfr" "$WORK/${tag}_alloc" --alloc --total
[ "$WALL_S" != 0 ] && convert "$WORK/${tag}_wall.jfr" "$WORK/${tag}_wall" --wall || true

curl -s localhost:8081/actuator/prometheus > "$WORK/${tag}_prom.txt" || true
echo "==> Esperando a k6"
wait "$k6" || true
true  # los HTML se copian a bench/results/profile/ a mano si pesan poco
echo "==> Listo. Salida en $WORK (copie los HTML a bench/results/profile/ si pesan poco)"
