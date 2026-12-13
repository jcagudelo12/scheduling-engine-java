#!/usr/bin/env bash
# Simulación de un DÍA DE MATRÍCULA de punta a punta: miles de estudiantes concurrentes que entran a la universidad simulada,
# piden combinaciones al motor, se inscriben (todo o nada) y, si un grupo se llena, piden alternativas y reintentan.
# Pila completa (universidad + PostgreSQL + SDK + motor con Traefik + Prometheus) en proyectos de Compose propios (dm-motor,
# dm-universidad, dm-sdk), con SUS volúmenes y redes. Ver bench/results/dia-de-matricula.md y bench/README.md.
#
#   bench/dia-de-matricula.sh                       # los niveles por defecto, de menos a más estudiantes
#   DM_NIVELES="500 2000" DM_DURACION=60 bench/dia-de-matricula.sh   # otra escala (estudiantes por nivel y segundos de la ventana)
#   bench/dia-de-matricula.sh limpiar               # apaga y borra todo lo de la prueba (si se interrumpió muy mal)
#
# Variables (todas opcionales):
#   DM_NIVELES            estudiantes de cada nivel, separados por espacios        (por defecto "1000 2500 5000 8000")
#   DM_POBLACION          estudiantes de la universidad; debe ser >= al mayor nivel (por defecto el mayor nivel)
#   DM_DURACION           segundos de la ventana de llegadas de cada nivel          (100: 15 % rampa, 45 % meseta, 40 % descenso)
#   DM_FACTOR_CUPO        multiplica los cupos de los grupos: menos = más competencia (0.5)
#   DM_MAX_INTENTOS       inscripciones que intenta cada estudiante antes de abandonar (4)
#   DM_PIENSA_MIN/MAX     segundos que "piensa" antes de inscribirse (1 y 3)
#   DM_REPLICAS           réplicas del motor (2)
#   DM_API_TRABAJADORES   procesos de uvicorn de la universidad (1, como la imagen)
#   DM_SDK_INTERVALO_MS   intervalo FIJO de lectura del SDK (p. ej. 2000 = como antes de 2026-12-10; 500). Sin definir: el SDK usa su
#                         intervalo adaptable por defecto (200 ms a 2 s desde el 2026-12-13; antes 500 ms a 2 s). No se combina con DM_SDK_INTERVALO_MIN_MS / _MAX_MS
#   DM_SDK_INTERVALO_MIN_MS, DM_SDK_INTERVALO_MAX_MS   límites del intervalo adaptable del SDK (vacío = el valor por defecto del SDK)
#   DM_SDK_ENVIOS_EN_VUELO cambios que el SDK deja enviados sin confirmar a la vez (1 = de uno en uno, como antes del 2026-12-13; vacío = su valor por defecto, 32)
#   DM_SDK_HUELLA_CADA_MS cada cuánto, como mínimo, calcula el SDK la huella del catálogo (vacío = 10 000 ms, su valor por defecto)
#   DM_SOMBRA             medición del cupo que el motor tenía al sugerir (0 = no; 1 = el menor cupo de cada combinación sugerida; 2 = además
#                         el de cada grupo si ese menor es <= 5). Añade llamadas baratas a /alternatives; ver el encabezado de load-matricula.js
#   DM_FORZAR_CRITERIOS   criterios que piden los estudiantes que no eligieron ninguno (p. ej. "seats": experimento "cupo primero")
#   DM_SONDA              cambios de cupo manuales (con todo en reposo, tras cada nivel) para medir cuánto tarda UN cambio en verse en el motor
#                         (0 = no; p. ej. 20). Resultado en SALIDA/sonda-<etiqueta>-<nivel>.json
#   DM_ETIQUETA           prefijo de los archivos de resultados (base); sirve para guardar otra configuración sin pisar la anterior
#   DM_SALIDA             carpeta de resultados (bench/results/dia-de-matricula); los registros crudos van en SALIDA/crudos (no se versionan)
#   DM_CALENTAMIENTO      estudiantes del nivel de calentamiento que se descarta (300; 0 = sin calentar)
#   DM_LOGIN              "real" (por defecto): cada estudiante inicia sesión con su clave (bcrypt) en la universidad. "omitir": los estudiantes
#                         llegan con un token ya firmado (sesión abierta de antes), para medir el resto del flujo sin que el inicio de sesión domine
#   DM_LIMITES            "libres" (por defecto) quita los límites por IP de Traefik: k6 sale de UNA sola IP y mediría el limitador, no
#                         el sistema (con estudiantes reales cada uno tiene su IP). "defecto" los deja como en deploy/ y la universidad.
#   DM_CONSTRUIR=1        reconstruye las imágenes (por defecto solo si faltan; hágalo si cambió código del motor, el SDK o la universidad)
#   DM_CONSERVAR=1        no apaga nada al final (apague con bench/dia-de-matricula.sh limpiar)
#   Núcleos (cpuset): DM_K6_CPUS (0-3), DM_LB_CPUS (4,5), DM_MOTOR_CPUS (6-9, las réplicas los comparten), DM_API_CPUS (10,11),
#   DM_DB_CPUS (12,13), DM_AUX_CPUS (14,15: NATS, ingesta, SDK y Prometheus). Puertos locales: DM_PUERTO_MOTOR (18180),
#   DM_PUERTO_UNIVERSIDAD (18170), DM_PUERTO_PROMETHEUS (19090).
#
# Secretos: igual que scripts/e2e-universidad.sh. Si faltan deploy/certs, deploy/keys y deploy/.env se generan con deploy/setup-dev.sh y
# SOLO si los generó esta ejecución se borran al terminar. Las claves de la universidad son temporales y se borran. Nada se imprime.
set -euo pipefail
# k6 fijado por versión exacta y huella (no "latest"): los resultados dependen de la versión de k6.
K6_IMAGEN=${K6_IMAGEN:-grafana/k6:2.4.0@sha256:d41bb79cd8de5a7ad619b53570e3712633e8bff0937010a5c6c57a4747e7a276}

REPO=$(cd "$(dirname "$0")/.." && pwd -P)
cd "$REPO"
NIVELES=${DM_NIVELES:-"1000 2500 5000 8000"}
POBLACION=${DM_POBLACION:-$(for n in $NIVELES; do echo "$n"; done | sort -n | tail -1)}
DURACION=${DM_DURACION:-100}
FACTOR_CUPO=${DM_FACTOR_CUPO:-0.5}
MAX_INTENTOS=${DM_MAX_INTENTOS:-4}
PIENSA_MIN=${DM_PIENSA_MIN:-1}
PIENSA_MAX=${DM_PIENSA_MAX:-3}
REPLICAS=${DM_REPLICAS:-2}
ETIQUETA=${DM_ETIQUETA:-base}
SALIDA=${DM_SALIDA:-bench/results/dia-de-matricula}
CALENTAMIENTO=${DM_CALENTAMIENTO:-300}
LIMITES=${DM_LIMITES:-libres}
LOGIN=${DM_LOGIN:-real}
export DM_API_TRABAJADORES=${DM_API_TRABAJADORES:-1}
export DM_PUERTO_MOTOR=${DM_PUERTO_MOTOR:-18180} DM_PUERTO_UNIVERSIDAD=${DM_PUERTO_UNIVERSIDAD:-18170} DM_PUERTO_PROMETHEUS=${DM_PUERTO_PROMETHEUS:-19090}
export DM_LB_CPUS=${DM_LB_CPUS:-4,5} DM_MOTOR_CPUS=${DM_MOTOR_CPUS:-6-9} DM_API_CPUS=${DM_API_CPUS:-10,11} DM_DB_CPUS=${DM_DB_CPUS:-12,13} DM_AUX_CPUS=${DM_AUX_CPUS:-14,15}
K6_CPUS=${DM_K6_CPUS:-0-3}
# Vacío = el valor por defecto del SDK (sdk/docker-compose.yml pasa las variables vacías tal cual).
export SDK_INTERVALO_MS=${DM_SDK_INTERVALO_MS:-} SDK_INTERVALO_MIN_MS=${DM_SDK_INTERVALO_MIN_MS:-} SDK_INTERVALO_MAX_MS=${DM_SDK_INTERVALO_MAX_MS:-}
export SDK_HUELLA_CADA_MS=${DM_SDK_HUELLA_CADA_MS:-}
export SDK_ENVIOS_EN_VUELO=${DM_SDK_ENVIOS_EN_VUELO:-}
PROY_MOTOR=dm-motor
PROY_UNI=dm-universidad
PROY_SDK=dm-sdk

say() { echo "==> $*"; }
fail() { echo "error: $*" >&2; exit 1; }

TMP=""
GENERO_SECRETOS=0
ENV_UNI=""
MUESTREO_PID=""

compose_motor() { docker compose -p "$PROY_MOTOR" -f "$REPO/deploy/docker-compose.yml" -f "$REPO/bench/matricula/motor.yml" --profile observability "$@"; }
compose_uni() {
  docker compose -p "$PROY_UNI" -f "$REPO/university/docker-compose.yml" -f "$REPO/university/docker-compose.motor.yml" \
    -f "$REPO/bench/matricula/universidad.yml" --env-file "$ENV_UNI" "$@"
}
compose_sdk() { docker compose -p "$PROY_SDK" -f "$REPO/sdk/docker-compose.yml" -f "$REPO/bench/matricula/sdk.yml" --env-file "$ENV_UNI" "$@"; }

if [ "$LIMITES" = libres ]; then
  # Todo el tráfico sale de la IP de k6: sin esto Traefik respondería 429 a casi todos (50/s por IP; 5/s el inicio de sesión).
  export INFLIGHT_MAX=1000000 RATE_LIMIT_AVERAGE=1000000 RATE_LIMIT_BURST=1000000 UNIVERSIDAD_LOGIN_RATE=1000000 UNIVERSIDAD_LOGIN_BURST=1000000
fi

apagar() {
  [ -z "$MUESTREO_PID" ] || kill "$MUESTREO_PID" 2>/dev/null || true
  docker rm -f dm-k6 >/dev/null 2>&1 || true
  if [ -n "$ENV_UNI" ] && [ -f "$ENV_UNI" ]; then
    compose_sdk down -v --remove-orphans >/dev/null 2>&1 || true
    compose_uni down -v --remove-orphans >/dev/null 2>&1 || true
  fi
  compose_motor down -v --remove-orphans >/dev/null 2>&1 || true
  [ -z "$TMP" ] || rm -rf "$TMP"
  if [ "$GENERO_SECRETOS" = 1 ]; then
    rm -rf "$REPO/deploy/keys" "$REPO/deploy/.env"
    find "$REPO/deploy/certs" -mindepth 1 ! -name generate.sh -delete 2>/dev/null || true
  fi
}

registros() {
  echo "---- registros (últimas líneas) ----" >&2
  for f in compose_motor compose_uni compose_sdk; do
    "$f" ps -a 2>&1 | tail -n 15 >&2 || true
    "$f" logs --no-color --tail 30 2>&1 | sed 's/^/    /' >&2 || true
  done
}

if [ "${1:-}" = "limpiar" ]; then
  TMP=$(mktemp -d); ENV_UNI="$TMP/universidad.env"
  printf 'UNIVERSIDAD_DB_CLAVE=x\nUNIVERSIDAD_SDK_CLAVE=x\nUNIVERSIDAD_CLAVE_DEMO=x\nUNIVERSIDAD_CLAVE_ADMIN=x\nNATS_INGEST_PASSWORD=x\nNATS_QUERY_PASSWORD=x\n' > "$ENV_UNI"
  export NATS_INGEST_PASSWORD=x NATS_QUERY_PASSWORD=x
  apagar
  say "Prueba del día de matrícula apagada (contenedores, redes y volúmenes de dm-*)"
  exit 0
fi

for cmd in docker openssl python3; do command -v "$cmd" >/dev/null || fail "se requiere $cmd"; done
docker info >/dev/null 2>&1 || fail "no se puede hablar con Docker. ¿Está en marcha y su usuario en el grupo docker?"
docker compose version >/dev/null 2>&1 || fail "se requiere Docker Compose v2"
python3 -c "import cryptography" 2>/dev/null || fail "el resumen necesita la biblioteca 'cryptography' de Python (pip install -r bench/requirements.txt)"
for n in $NIVELES; do [ "$n" -le "$POBLACION" ] || fail "el nivel $n supera la población ($POBLACION): suba DM_POBLACION"; done

port_busy() { (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null; }
for port in "$DM_PUERTO_MOTOR" "$DM_PUERTO_UNIVERSIDAD" "$DM_PUERTO_PROMETHEUS"; do
  port_busy "$port" && fail "el puerto $port ya está en uso en 127.0.0.1 (¿otra corrida? bench/dia-de-matricula.sh limpiar)"
done
# El Traefik de esta prueba solo debe ver sus contenedores (misma razón que en scripts/e2e-universidad.sh).
otros=$(docker ps -q --filter label=sched.stack=deploy --filter "label=com.docker.compose.project" | while read -r id; do
  p=$(docker inspect -f '{{ index .Config.Labels "com.docker.compose.project" }}' "$id"); case "$p" in dm-*) ;; *) echo "$p";; esac
done | sort -u | tr '\n' ' ')
[ -z "$otros" ] || fail "hay otra pila del motor encendida ($otros). Apáguela primero para no mezclar el balanceador."

mkdir -p "$SALIDA/crudos"
SALIDA=$(cd "$SALIDA" && pwd -P)
CRUDOS="$SALIDA/crudos"
TMP=$(mktemp -d)
ENV_UNI="$TMP/universidad.env"
trap 'codigo=$?; if [ "$codigo" -ne 0 ]; then registros; fi; if [ "${DM_CONSERVAR:-0}" = 1 ]; then say "DM_CONSERVAR=1: queda encendido (bench/dia-de-matricula.sh limpiar lo apaga)"; else say "Limpiando"; apagar; fi; exit $codigo' EXIT

# 1. Secretos de desarrollo del despliegue
if [ ! -f deploy/.env ] && [ ! -d deploy/keys ] && [ ! -f deploy/certs/ca/ca.crt ]; then
  say "Generando certificados, llaves y deploy/.env con deploy/setup-dev.sh (se borran al terminar)"
  GENERO_SECRETOS=1
  deploy/setup-dev.sh >/dev/null
elif [ ! -f deploy/.env ] || [ ! -f deploy/keys/private/dev-1.key ] || [ ! -f deploy/certs/ca/ca.crt ]; then
  fail "deploy/ tiene secretos a medias: ejecute deploy/setup-dev.sh (o bórrelos) y vuelva a intentarlo."
else
  say "Certificados, llaves y deploy/.env ya existen: se usan tal cual"
fi
# 2. Claves de la universidad (temporales)
(
  umask 077
  {
    echo "UNIVERSIDAD_DB_CLAVE=d$(openssl rand -hex 16)"
    echo "UNIVERSIDAD_SDK_CLAVE=s$(openssl rand -hex 16)"
    echo "UNIVERSIDAD_CLAVE_DEMO=c$(openssl rand -hex 8)"
    echo "UNIVERSIDAD_CLAVE_ADMIN=a$(openssl rand -hex 16)"
  } > "$ENV_UNI"
)
export HOST_UID; HOST_UID=$(id -u)
export HOST_GID; HOST_GID=$(id -g)
CLAVE=$(grep '^UNIVERSIDAD_CLAVE_DEMO=' "$ENV_UNI" | cut -d= -f2-)
export CLAVE   # k6 la toma del entorno (-e CLAVE): no aparece en la lista de procesos

CONSTRUIR=()
[ "${DM_CONSTRUIR:-0}" != 1 ] || CONSTRUIR=(--build)
for img in sched-engine-java:dev sched-sdk-java:dev universidad-api:dev; do
  if ! docker image inspect "$img" >/dev/null 2>&1; then say "Falta la imagen $img: se construye"; CONSTRUIR=(--build); fi
done

# 3. Motor, universidad, SDK y Prometheus
say "Levantando el motor ($REPLICAS réplicas), Traefik y Prometheus"
compose_motor up -d "${CONSTRUIR[@]}" --scale engine="$REPLICAS" nats ingest engine lb
compose_motor up -d --no-deps prometheus
say "Levantando la universidad (PostgreSQL + API con $DM_API_TRABAJADORES trabajador(es))"
compose_uni up -d "${CONSTRUIR[@]}" --wait
DB=$(compose_uni ps -q db)
API=$(compose_uni ps -q api)
say "Cargando $POBLACION estudiantes en modo apertura (cupos completos, factor $FACTOR_CUPO)"
compose_uni exec -T api python seed.py --estudiantes "$POBLACION" --apertura --factor-cupo "$FACTOR_CUPO"
docker exec "$DB" psql -U universidad -d universidad -qc "CREATE EXTENSION IF NOT EXISTS pg_stat_statements" >/dev/null
if [ -n "$SDK_INTERVALO_MS" ]; then DESC_INTERVALO="intervalo fijo de $SDK_INTERVALO_MS ms"
else DESC_INTERVALO="intervalo adaptable ${SDK_INTERVALO_MIN_MS:-200}-${SDK_INTERVALO_MAX_MS:-2000} ms"; fi
say "Levantando el SDK ($DESC_INTERVALO)"
compose_sdk up -d "${CONSTRUIR[@]}"
SDK=$(compose_sdk ps -q sdk)

say "Esperando a que el motor tenga el catálogo"
inicio=$SECONDS
until [ "$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:$DM_PUERTO_MOTOR/ready" || true)" = 200 ]; do
  [ $((SECONDS - inicio)) -lt 300 ] || fail "el motor no estuvo listo en 300 s"
  sleep 2
done
say "Motor listo en $((SECONDS - inicio)) s"

RESUMEN=(python3 -I "$REPO/bench/matricula_resumen.py")
CONEXION=(--motor "http://127.0.0.1:$DM_PUERTO_MOTOR" --db "$DB")

# El muestreo de CPU y memoria (docker stats) de los contenedores de la prueba: una línea por contenedor cada ~2-3 s.
muestrear() { # archivo
  while [ ! -f "$1.alto" ]; do
    docker stats --no-stream --format "$(date +%s) {{.Name}} {{.CPUPerc}} {{.MemUsage}}" 2>/dev/null | grep ' dm-' >> "$1" || true
  done
}

correr_k6() { # estudiantes etiqueta duración
  local tok=()
  if [ "$LOGIN" = omitir ]; then
    "${RESUMEN[@]}" tokens "${CONEXION[@]}" --cuantos "$POBLACION" --salida "$CRUDOS/tokens.json"
    tok=(-e TOKENS=/out/tokens.json)
  fi
  docker run --rm --name dm-k6 --network "${PROY_MOTOR}_default" --cpuset-cpus "$K6_CPUS" --user "$(id -u):$(id -g)" \
    -v "$REPO/bench:/bench:ro" -v "$CRUDOS:/out" -e CLAVE "${tok[@]}" \
    -e TARGET=http://lb -e ESTUDIANTES="$1" -e DURACION="$3" -e MAX_INTENTOS="$MAX_INTENTOS" -e SOMBRA="${DM_SOMBRA:-0}" -e FORZAR_CRITERIOS="${DM_FORZAR_CRITERIOS:-}" -e PIENSA_MIN="$PIENSA_MIN" -e PIENSA_MAX="$PIENSA_MAX" \
    "$K6_IMAGEN" run --quiet --log-format raw /bench/load-matricula.js > /dev/null 2> "$CRUDOS/$2.k6.log" || true
  rm -f "$CRUDOS/tokens.json"
  [ ! -f "$CRUDOS/k6-resumen.json" ] || mv "$CRUDOS/k6-resumen.json" "$CRUDOS/$2.k6-resumen.json"
}

reiniciar_datos() {
  # Vuelve a la apertura: sin inscripciones y con todo el cupo libre. Para el SDK es un cambio de cupos más (lo ve y lo publica).
  docker exec -i "$DB" psql -U universidad -d universidad -qc "BEGIN; DELETE FROM inscripciones; UPDATE grupos SET cupo_libre = cupo_total, actualizado_en = now(); COMMIT;" >/dev/null
  docker exec "$DB" psql -U universidad -d universidad -qc "VACUUM (ANALYZE) inscripciones, grupos" >/dev/null
  "${RESUMEN[@]}" esperar-catalogo "${CONEXION[@]}" --espera 180 >/dev/null || fail "el motor no volvió a coincidir con la base tras reiniciar los datos"
}

if [ "$CALENTAMIENTO" -gt 0 ]; then
  say "Calentamiento ($CALENTAMIENTO estudiantes en 40 s; se descarta)"
  reiniciar_datos
  correr_k6 "$CALENTAMIENTO" calentamiento 40
fi

for n in $NIVELES; do
  tag="${ETIQUETA}-$n"
  say "Nivel $n estudiantes en ${DURACION} s"
  reiniciar_datos
  sleep 3
  "${RESUMEN[@]}" pg-instantanea --db "$DB" --salida "$CRUDOS/$tag.pg.json"
  docker exec "$DB" psql -U universidad -d universidad -qc "SELECT pg_stat_statements_reset()" >/dev/null
  rm -f "$CRUDOS/$tag.stats" "$CRUDOS/$tag.stats.alto"
  muestrear "$CRUDOS/$tag.stats" &
  MUESTREO_PID=$!
  t_ini=$(date +%s)
  correr_k6 "$n" "$tag" "$DURACION"
  t_fin=$(date +%s)
  touch "$CRUDOS/$tag.stats.alto"; wait "$MUESTREO_PID" 2>/dev/null || true; MUESTREO_PID=""; rm -f "$CRUDOS/$tag.stats.alto"
  # El tráfico paró: cuánto tarda el motor en coincidir con la base (el SDK se pone al día)
  say "  esperando a que el motor coincida con la base"
  # (primero espera a que la base quede quieta: la API puede seguir con solicitudes que k6 ya abandonó por tiempo de espera)
  conv=$("${RESUMEN[@]}" esperar-catalogo "${CONEXION[@]}" --quietud --espera 240) || true
  seg=$(echo "$conv" | python3 -c "import json,sys; print(json.load(sys.stdin).get('segundos', ''))" 2>/dev/null || true)
  cola=$(echo "$conv" | python3 -c "import json,sys; print(json.load(sys.stdin).get('segundos_cola_de_la_api', ''))" 2>/dev/null || true)
  echo "  $conv"
  sleep 6   # que Prometheus raspe el final (cada 5 s)
  t_asent=$(date +%s)
  "${RESUMEN[@]}" nivel "${CONEXION[@]}" --nombre "$n" --estudiantes "$n" --k6-log "$CRUDOS/$tag.k6.log" \
    --k6-resumen "$CRUDOS/$tag.k6-resumen.json" --stats "$CRUDOS/$tag.stats" --prometheus "http://127.0.0.1:$DM_PUERTO_PROMETHEUS" \
    --t0 "$t_ini" --t1 "$t_fin" --tfin "$t_asent" ${seg:+--convergencia "$seg"} ${cola:+--cola "$cola"} --pg-ini "$CRUDOS/$tag.pg.json" \
    --registros "api=$API" "motor=$(compose_motor ps -q engine | head -1)" "sdk=$SDK" \
    --salida "$SALIDA/nivel-$tag.json"
  if [ "${DM_SONDA:-0}" -gt 0 ]; then
    say "  sonda de propagación (${DM_SONDA} cambios de cupo con todo en reposo)"
    "${RESUMEN[@]}" sonda "${CONEXION[@]}" --veces "$DM_SONDA" --prometheus "http://127.0.0.1:$DM_PUERTO_PROMETHEUS" --salida "$SALIDA/sonda-$tag.json" > /dev/null
  fi
done

"${RESUMEN[@]}" tabla --dir "$SALIDA" --patron "nivel-${ETIQUETA}-*.json" | tee "$SALIDA/tablas-$ETIQUETA.md"
say "Listo. Resultados en $SALIDA (nivel-*.json, tablas-$ETIQUETA.md); registros crudos en $CRUDOS"
