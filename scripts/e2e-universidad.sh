#!/usr/bin/env bash
# Prueba de punta a punta: universidad simulada -> SDK -> motor, con Docker Compose. Ver README.md (raíz).
#
#   scripts/e2e-universidad.sh                    # construye las imágenes, levanta todo, comprueba y limpia
#   E2E_SIN_CONSTRUIR=1 scripts/e2e-universidad.sh   # usa las imágenes que ya existen (CI: las construye otro paso)
#   E2E_CONSERVAR=1 scripts/e2e-universidad.sh       # no apaga nada al final (para mirar qué pasó); límpielo con
#                                                    #   scripts/e2e-universidad.sh limpiar
#
# Qué levanta (proyectos de Compose propios, e2e-motor, e2e-universidad y e2e-sdk, con SUS volúmenes y redes: no toca la demo
# ni los datos de desarrollo): NATS, la ingesta y 2 réplicas del motor con Traefik (deploy/), la universidad (PostgreSQL + API,
# con su ruta /universidad en el Traefik) y el SDK. Comprueba lo que describe scripts/e2e_universidad.py y sale con un
# código distinto de 0 si algo falla (y, entonces, muestra el registro de cada servicio).
#
# Puertos locales (solo 127.0.0.1): 18080 (motor y /universidad) y 18070 (API de la universidad, para /admin);
# E2E_PUERTO_MOTOR y E2E_PUERTO_UNIVERSIDAD los cambian.
#
# Secretos: si faltan deploy/certs, deploy/keys y deploy/.env se generan con deploy/setup-dev.sh (como en la demo) y, SOLO
# si los generó esta ejecución, se borran al terminar. Las claves de la universidad se generan al vuelo en un directorio
# temporal que se borra al final: nada de esto se versiona ni se imprime.
set -euo pipefail

REPO=$(cd "$(dirname "$0")/.." && pwd -P)
cd "$REPO"
PUERTO_MOTOR=${E2E_PUERTO_MOTOR:-18080}
PUERTO_UNI=${E2E_PUERTO_UNIVERSIDAD:-18070}
ESPERA_LISTO=${E2E_ESPERA_SEGUNDOS:-300}
ESTUDIANTES=${E2E_ESTUDIANTES:-300}
PROY_MOTOR=e2e-motor
PROY_UNI=e2e-universidad
PROY_SDK=e2e-sdk

say() { echo "==> $*"; }
fail() { echo "error: $*" >&2; exit 1; }

TMP=""
GENERO_SECRETOS=0
ENV_UNI=""

# Los archivos de Compose de cada proyecto. Los complementos de scripts/e2e/ solo cambian puertos y nombres de red.
compose_motor() { docker compose -p "$PROY_MOTOR" -f "$REPO/deploy/docker-compose.yml" -f "$REPO/scripts/e2e/motor.yml" "$@"; }
compose_uni() {
  docker compose -p "$PROY_UNI" -f "$REPO/university/docker-compose.yml" -f "$REPO/university/docker-compose.motor.yml" \
    -f "$REPO/scripts/e2e/universidad.yml" --env-file "$ENV_UNI" "$@"
}
compose_sdk() { docker compose -p "$PROY_SDK" -f "$REPO/sdk/docker-compose.yml" -f "$REPO/scripts/e2e/sdk.yml" --env-file "$ENV_UNI" "$@"; }

apagar() {
  # Sin --env-file válido Compose no puede ni leer los archivos: si no llegó a crearse, no hay nada que apagar.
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
    "$f" logs --no-color --tail 40 2>&1 | sed 's/^/    /' >&2 || true
  done
}

if [ "${1:-}" = "limpiar" ]; then
  # Para después de E2E_CONSERVAR=1: no hay temporal que leer, pero Compose no necesita las variables para apagar.
  TMP=$(mktemp -d); ENV_UNI="$TMP/universidad.env"
  printf 'UNIVERSIDAD_DB_CLAVE=x\nUNIVERSIDAD_SDK_CLAVE=x\nUNIVERSIDAD_CLAVE_DEMO=x\nUNIVERSIDAD_CLAVE_ADMIN=x\nNATS_INGEST_PASSWORD=x\nNATS_QUERY_PASSWORD=x\n' > "$ENV_UNI"
  export NATS_INGEST_PASSWORD=x NATS_QUERY_PASSWORD=x
  apagar
  say "Pruebas de punta a punta apagadas (contenedores, redes y volúmenes de e2e-*)"
  exit 0
fi

for cmd in docker openssl python3 curl; do command -v "$cmd" >/dev/null || fail "se requiere $cmd"; done
docker info >/dev/null 2>&1 || fail "no se puede hablar con Docker. ¿Está en marcha y su usuario en el grupo docker?"
docker compose version >/dev/null 2>&1 || fail "se requiere Docker Compose v2"

port_busy() { (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null; }
for port in "$PUERTO_MOTOR" "$PUERTO_UNI"; do
  port_busy "$port" && fail "el puerto $port ya está en uso en 127.0.0.1 (¿otra corrida? scripts/e2e-universidad.sh limpiar). Use E2E_PUERTO_MOTOR / E2E_PUERTO_UNIVERSIDAD para otro."
done
# El Traefik de esta prueba solo debe ver sus contenedores: con la demo (o la prueba de carga) encendida, que usan la misma
# etiqueta de pila, intentaría repartir tráfico hacia contenedores de otra red.
otros=$(docker ps -q --filter label=sched.stack=deploy --filter "label=com.docker.compose.project" | while read -r id; do
  p=$(docker inspect -f '{{ index .Config.Labels "com.docker.compose.project" }}' "$id"); case "$p" in e2e-*) ;; *) echo "$p";; esac
done | sort -u | tr '\n' ' ')
[ -z "$otros" ] || fail "hay otra pila del motor encendida ($otros). Apáguela primero (lab/run-demo.sh stop) para no mezclar el balanceador."

TMP=$(mktemp -d)
ENV_UNI="$TMP/universidad.env"
trap 'codigo=$?; if [ "$codigo" -ne 0 ]; then registros; fi; if [ "${E2E_CONSERVAR:-0}" = 1 ]; then say "E2E_CONSERVAR=1: queda encendido (scripts/e2e-universidad.sh limpiar lo apaga)"; else say "Limpiando"; apagar; fi; exit $codigo' EXIT

# 1. Secretos de desarrollo del despliegue (certificados mTLS, llaves del token, contraseña de NATS).
if [ ! -f deploy/.env ] && [ ! -d deploy/keys ] && [ ! -f deploy/certs/ca/ca.crt ]; then
  say "Generando certificados, llaves y deploy/.env con deploy/setup-dev.sh (se borran al terminar)"
  GENERO_SECRETOS=1
  deploy/setup-dev.sh >/dev/null
elif [ ! -f deploy/.env ] || [ ! -f deploy/keys/private/dev-1.key ] || [ ! -f deploy/certs/ca/ca.crt ]; then
  fail "deploy/ tiene secretos a medias: ejecute deploy/setup-dev.sh (o bórrelos) y vuelva a intentarlo."
else
  say "Certificados, llaves y deploy/.env ya existen: se usan tal cual"
fi

# 2. Claves de la universidad, al vuelo y fuera del repositorio (como university/start.sh, pero en un temporal).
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
export E2E_PUERTO_MOTOR="$PUERTO_MOTOR" E2E_PUERTO_UNIVERSIDAD="$PUERTO_UNI"
# El SDK lee cada medio segundo (no cada 2 s): la prueba espera menos. La lectura completa de respaldo sigue en 60 s.
export SDK_INTERVALO_MS=${SDK_INTERVALO_MS:-500}

CONSTRUIR=(--build)
[ "${E2E_SIN_CONSTRUIR:-0}" != 1 ] || CONSTRUIR=()
if [ "${E2E_SIN_CONSTRUIR:-0}" = 1 ]; then
  for img in sched-engine-java:dev sched-sdk-java:dev universidad-api:dev; do
    docker image inspect "$img" >/dev/null 2>&1 || fail "E2E_SIN_CONSTRUIR=1 pero falta la imagen $img"
  done
fi

# 3. El motor: NATS, ingesta, 2 réplicas de consulta y Traefik. Sin catálogo todavía: lo pondrá el SDK.
say "Levantando el motor (NATS, ingesta, 2 réplicas y Traefik)"
compose_motor up -d "${CONSTRUIR[@]}" --scale engine=2

# 4. La universidad (con su ruta en el Traefik del motor) y sus datos.
say "Levantando la universidad (PostgreSQL + API)"
compose_uni up -d "${CONSTRUIR[@]}" --wait
say "Cargando $ESTUDIANTES estudiantes de la universidad simulada"
compose_uni exec -T api python seed.py --estudiantes "$ESTUDIANTES" >/dev/null

# 5. El SDK: lee la base de la universidad y publica el catálogo al motor.
say "Levantando el SDK"
compose_sdk up -d "${CONSTRUIR[@]}"

# 6. Esperar a que el motor tenga catálogo (/ready responde 200 solo con réplicas que ya lo cargaron).
say "Esperando a que el motor esté listo (el SDK le carga el catálogo)"
inicio=$SECONDS
until [ "$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:$PUERTO_MOTOR/ready" || true)" = 200 ]; do
  [ $((SECONDS - inicio)) -lt "$ESPERA_LISTO" ] || fail "el motor no estuvo listo en $ESPERA_LISTO s"
  sleep 2
done
say "Motor listo en $((SECONDS - inicio)) s"

# 7. Las comprobaciones. Las claves van por el entorno, no por argumentos (no salen en `ps`).
E2E_CLAVE_DEMO=$(grep '^UNIVERSIDAD_CLAVE_DEMO=' "$ENV_UNI" | cut -d= -f2-)
E2E_CLAVE_ADMIN=$(grep '^UNIVERSIDAD_CLAVE_ADMIN=' "$ENV_UNI" | cut -d= -f2-)
export E2E_CLAVE_DEMO E2E_CLAVE_ADMIN
# /metrics del SDK no se publica al equipo: se lee desde un contenedor de la misma red (la imagen de la universidad trae Python).
# El comando va como argumentos separados (un arreglo), sin pasar por una cadena que otro programa vuelva a partir.
METRICAS=(docker run --rm --network "${PROY_MOTOR}_default" --entrypoint python universidad-api:dev
  -c "import urllib.request; print(urllib.request.urlopen('http://sdk:9464/metrics', timeout=5).read().decode())")
say "Comprobando"
# --metricas va al final: recoge todo lo que sigue como el comando.
python3 -I "$REPO/scripts/e2e_universidad.py" \
  --motor "http://127.0.0.1:$PUERTO_MOTOR" --universidad "http://127.0.0.1:$PUERTO_UNI" --metricas "${METRICAS[@]}"
say "Prueba de punta a punta superada"
