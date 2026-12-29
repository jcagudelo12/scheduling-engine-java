#!/usr/bin/env bash
# ¿Cuánta memoria necesita una réplica de consulta? Corre bench/run-pico.sh variando el tope del contenedor y el heap,
# con token (AUTH=jwt), sin swap y k6 directo contra la réplica (2 núcleos). Método y resultados: bench/results/memoria-512.md.
#
#   PYTHON=<python con cryptography> ENGINE_IMAGE=sched-engine-java:mem512 bench/run-memoria.sh barrido
#
# Fases (una o varias, en el orden dado): barrido catalogo sobrecarga prolongada mitigacion traefik
# decisivas peor sostenida arranque.
# Una corrida detrás de otra, nunca en paralelo. Datos crudos en bench/lab-runs/memoria/ (ignorada por git);
# resumen: python3 bench/report_memoria.py bench/lab-runs/memoria/runs
set -euo pipefail
cd "$(dirname "$0")/.."

export PROJECT=${PROJECT:-mem512} AUTH=jwt MEM_STATS=1 DIRECT=1
export ENGINE_IMAGE=${ENGINE_IMAGE:-sched-engine-java:dev}
BASE=bench/lab-runs/memoria
RUNS=$BASE/runs
GC_OPTS="-Xlog:gc:stdout:timemillis -XX:+PrintClassHistogram"
mkdir -p "$BASE" "$RUNS"

# Catálogos itm: 24 programas (el de siempre), 120, 240 y 480.
scenario() { # programas → carpeta
  local dir="$BASE/p$1"
  if [ ! -f "$dir/drain.txt" ]; then
    mkdir -p "$dir"
    python3 bench/generate_scenario.py --profile itm --programs "$1" --out-dir "$dir" > "$dir/scenario.txt"
  fi
  echo "$dir"
}

# CPU ocupada del equipo (% de todos los núcleos) durante 5 s. Entre corridas no debe haber nada más trabajando.
busy_pct() {
  awk 'NR==1 { t=0; for (i=2;i<=9;i++) t+=$i; idle=$5+$6; if (seen) printf "%d", 100*(1-(idle-i0)/(t-t0)); else { seen=1; t0=t; i0=idle; system("sleep 5"); while ((getline < "/proc/stat") > 0) if ($1=="cpu") { t=0; for (i=2;i<=9;i++) t+=$i; printf "%d", 100*(1-($5+$6-i0)/(t-t0)); exit } } }' /proc/stat
}
wait_quiet() { # hasta MAX_BUSY % (8 por defecto); tras una hora sigue igual y lo deja anotado
  local deadline=$(( $(date +%s) + 3600 )) busy
  while :; do
    busy=$(busy_pct)
    if [ "$busy" -le "${MAX_BUSY:-8}" ] || [ "$(date +%s)" -ge "$deadline" ]; then echo "$busy"; return 0; fi
    echo "   equipo ocupado ($busy % de CPU): espero" >&2
    sleep 30
  done
}

# Variante "<tope>[-xmx<heap>][-conn<n>]": 512m usa el 75 % de la imagen (384 MB); -xmx307m fija el heap (60 %);
# -conn1000 limita las conexiones simultáneas de Tomcat (server.tomcat.max-connections, por defecto 8192).
run() { # nombre-de-la-corrida variante programas tasa [VAR=valor...]
  local name=$1 variant=$2 programs=$3 rate=$4; shift 4
  local limit=${variant%%-*} opts=$GC_OPTS part parts busy
  IFS=- read -r -a parts <<< "$variant"
  for part in "${parts[@]:1}"; do
    case "$part" in
      xmx*) opts="$opts -X${part#x}" ;;
      conn*) opts="$opts -Dserver.tomcat.max-connections=${part#conn}" ;;
      *) echo "variante desconocida: $variant" >&2; exit 1 ;;
    esac
  done
  local dir="$RUNS/$name"
  if [ -f "$dir/done" ]; then echo "-- $name ya medida"; return 0; fi
  mkdir -p "$dir"
  busy=$(wait_quiet)
  echo "-- $(date '+%H:%M:%S') $name (CPU ocupada antes: $busy %)"
  env ENGINE_MEM_LIMIT="$limit" ENGINE_MEMSWAP_LIMIT="$limit" ENGINE_JAVA_OPTS="$opts" \
    SCENARIO_DIR="$(scenario "$programs")" OUT="$dir" PREFIX=m STEPS="1:$rate" RAMP=30 HOLD=60 DOWN=5 "$@" \
    bench/run-pico.sh > "$dir/run.log" 2>&1 || { echo "   falló; ver $dir/run.log" >&2; return 0; }
  sleep 5
  printf 'variant=%s\nprograms=%s\nrate=%s\ndate=%s\nbusy_before=%s\nbusy_after=%s\n' "$variant" "$programs" "$rate" "$(date +%s)" \
    "$busy" "$(busy_pct)" > "$dir/done"
}

VARIANTS=${VARIANTS:-"1g 768m 640m 512m 512m-xmx307m"}
for phase in "$@"; do
  case "$phase" in
    barrido)    # catálogo normal: tasa normal (2.000/s), cerca de la capacidad (4.000/s) y sobrecarga breve (8.000/s)
      for rate in 2000 4000; do for v in $VARIANTS; do run "barrido-$v-p24-t$rate" "$v" 24 "$rate"; done; done
      for v in $VARIANTS; do run "barrido-$v-p24-t8000" "$v" 24 8000 HOLD=30; done ;;
    catalogo)   # catálogos mucho mayores
      for p in 120 240 480; do
        for v in ${CATALOG_VARIANTS:-1g 512m 512m-xmx307m}; do run "catalogo-$v-p$p-t3000" "$v" "$p" 3000; done
      done ;;
    decisivas)  # repeticiones alternando el orden
      read -r -a list <<< "${DECISIVE_VARIANTS:-1g 512m}"
      for rep in $(seq 1 "${REPS:-3}"); do
        for rate in ${DECISIVE_RATES:-4000 8000}; do
          hold=60; [ "$rate" = 8000 ] && hold=30
          order=("${list[@]}")
          if (( rep % 2 == 0 )); then order=(); for (( i=${#list[@]}-1; i>=0; i-- )); do order+=("${list[i]}"); done; fi
          for v in "${order[@]}"; do run "decisiva-$v-p${DECISIVE_PROGRAMS:-24}-t$rate-r$rep" "$v" "${DECISIVE_PROGRAMS:-24}" "$rate" HOLD=$hold; done
        done
      done ;;
    sobrecarga) # 8.000/s (el doble de lo sostenible): ¿la réplica sobrevive? Repetida, prolongada y también por Traefik
      read -r -a list <<< "${OVERLOAD_VARIANTS:-1g 768m 640m 512m-xmx307m}"
      for rep in 1 2; do
        order=("${list[@]}")
        if (( rep % 2 == 1 )); then order=(); for (( i=${#list[@]}-1; i>=0; i-- )); do order+=("${list[i]}"); done; fi
        for v in "${order[@]}"; do run "sobrecarga-$v-p24-t8000-r$rep" "$v" 24 8000 HOLD=30; done
      done
      for v in ${LONG_VARIANTS:-1g 768m}; do run "prolongada-$v-p24-t8000" "$v" 24 8000 HOLD=120; done
      for v in ${PROXY_VARIANTS:-1g 512m}; do run "traefik-$v-p24-t8000" "$v" 24 8000 HOLD=30 DIRECT=0; done ;;
    mitigacion) # lo mismo con las conexiones simultáneas acotadas (no cambia ningún valor por defecto del despliegue)
      for rep in 1 2; do
        for v in ${MITIGATION_VARIANTS:-512m-conn1000 768m-conn1000}; do run "mitigada-$v-p24-t8000-r$rep" "$v" 24 8000 HOLD=30; done
      done
      for v in ${MITIGATION_VARIANTS:-512m-conn1000}; do
        run "mitigada-$v-p24-t4000" "$v" 24 4000
        run "mitigada-larga-$v-p24-t8000" "$v" 24 8000 HOLD=120
        run "mitigada-traefik-$v-p24-t8000" "$v" 24 8000 HOLD=30 DIRECT=0
      done ;;
    prolongada) # sobrecarga larga: con 30 s no basta para ver si la memoria deja de crecer
      for rep in $(seq 1 "${REPS:-1}"); do
        for v in ${LONG_VARIANTS:-1g 768m}; do
          run "prolongada${LONG_HOLD:-120}-$v-p24-t8000-r$rep" "$v" 24 8000 HOLD="${LONG_HOLD:-120}"
        done
      done ;;
    traefik)    # sobrecarga de 30 s entrando por Traefik, como en el despliegue
      for v in ${PROXY_VARIANTS:-1g 512m}; do run "traefik-$v-p24-t8000" "$v" 24 8000 HOLD=30 DIRECT=0; done ;;
    peor)       # solo perfiles 7x8 (MODE=worst no lleva ráfaga)
      for rep in 1 2; do
        for v in ${DECISIVE_VARIANTS:-1g 512m}; do run "peor-$v-p24-t200-r$rep" "$v" 24 200 MODE=worst STORM_RATE=0; done
      done ;;
    sostenida)  # carga normal durante muchos minutos: el primer GC completo del heap tarda en llegar y es el momento de más memoria
      p=${SUSTAINED_PROGRAMS:-24}; rate=${SUSTAINED_RATE:-4000}
      for v in ${SUSTAINED_VARIANTS:-1g 768m 640m 512m}; do
        run "sostenida-$v-p$p-t$rate" "$v" "$p" "$rate" HOLD="${SUSTAINED_HOLD:-780}" STORM_RATE="${SUSTAINED_STORM:-1}"
      done ;;
    arranque)   # sin ráfaga, para medir el tiempo hasta /ready al reiniciar con el catálogo ya cargado
      for rep in 1 2 3; do
        for p in ${START_PROGRAMS:-24 480}; do
          for v in ${START_VARIANTS:-1g 512m 512m-xmx307m}; do
            run "arranque-$v-p$p-t200-r$rep" "$v" "$p" 200 RAMP=5 HOLD=10 STORM_RATE=0
          done
        done
      done ;;
    *) echo "fase desconocida: $phase" >&2; exit 1 ;;
  esac
done
