#!/usr/bin/env bash
# Arranca la universidad simulada (PostgreSQL + API) con UN comando. Ver university/README.md.
#
#   university/start.sh                       # prepara claves, levanta todo y carga datos si la base está vacía
#   university/start.sh stop                  # apaga (los datos se conservan)
#   university/start.sh reset                 # BORRA la base (pide confirmación) y la deja vacía
#   university/start.sh seed [opciones]       # carga datos a mano: --estudiantes N, --semilla S, --reiniciar
#   university/start.sh logs                  # sigue el registro de la API
#
# SOLO DESARROLLO. Las claves se generan al azar en university/.env (no se versiona) y nunca se imprimen.
set -euo pipefail

DIR=$(cd "$(dirname "$0")" && pwd -P)
REPO_DIR=$(dirname "$DIR")
export HOST_UID=$(id -u)
export HOST_GID=$(id -g)
COMPOSE=(docker compose -f "$DIR/docker-compose.yml")
CON_MOTOR=0

if ! docker info >/dev/null 2>&1; then
  echo "error: no se puede hablar con Docker. ¿Está instalado y en marcha? ¿Tu usuario está en el grupo docker?" >&2
  exit 1
fi

# Si el motor ya está encendido (existe su red de Docker), la API también se publica en su Traefik, en
# http://127.0.0.1:8080/universidad/..., para que el cliente /app/ hable con ella desde su mismo origen
# (docker-compose.motor.yml). Si el motor se enciende después, vuelva a ejecutar university/start.sh.
if docker network inspect sched-engine_default >/dev/null 2>&1; then
  COMPOSE+=(-f "$DIR/docker-compose.motor.yml")
  CON_MOTOR=1
fi
COMPOSE+=(--env-file "$DIR/.env")

preparar_env() {
  command -v openssl >/dev/null || { echo "error: se requiere openssl" >&2; exit 1; }
  if [ ! -f "$REPO_DIR/deploy/keys/private/dev-1.key" ]; then
    echo "==> Faltan las llaves del token: se ejecuta deploy/setup-dev.sh"
    "$REPO_DIR/deploy/setup-dev.sh"
  fi
  if [ -f "$DIR/.env" ]; then return; fi
  echo "==> Creando university/.env con claves al azar (no se muestran)"
  (
    umask 077
    {
      echo "UNIVERSIDAD_DB_CLAVE=d$(openssl rand -hex 16)"
      echo "UNIVERSIDAD_SDK_CLAVE=s$(openssl rand -hex 16)"
      echo "UNIVERSIDAD_CLAVE_DEMO=c$(openssl rand -hex 8)"
      echo "UNIVERSIDAD_CLAVE_ADMIN=a$(openssl rand -hex 16)"
    } > "$DIR/.env"
  )
}

esperar_api() {
  "${COMPOSE[@]}" up -d --build --wait
}

case "${1:-up}" in
  stop) "${COMPOSE[@]}" down; exit 0 ;;
  logs) exec "${COMPOSE[@]}" logs -f api ;;
  reset)
    read -r -p "Esto BORRA todos los datos de la universidad simulada. ¿Seguro? (escribe si): " r
    [ "$r" = "si" ] || { echo "Cancelado."; exit 1; }
    preparar_env
    "${COMPOSE[@]}" down -v
    echo "Base borrada. Para volver a empezar: university/start.sh"
    exit 0 ;;
  seed)
    preparar_env; shift
    "${COMPOSE[@]}" exec -T api python seed.py "$@"; exit 0 ;;
  up) ;;
  *) echo "uso: university/start.sh [up|stop|reset|seed|logs]" >&2; exit 2 ;;
esac

preparar_env
echo "==> Levantando la base de datos y la API"
esperar_api
# La API ya migró el esquema; si no hay datos, se cargan los de demostración.
if ! "${COMPOSE[@]}" exec -T api python seed.py 2>&1; then
  echo "(Si dice que la base ya tiene datos, todo está bien: no se vuelve a cargar.)"
fi
echo
echo "Listo: abre http://127.0.0.1:8070/docs (escribe 127.0.0.1)."
if [ "$CON_MOTOR" = 1 ]; then
  echo "También por el motor, para el cliente web: http://127.0.0.1:8080/universidad/salud (usado por http://127.0.0.1:8080/app/)."
else
  echo "(Con el motor encendido antes, la universidad también se publica en su Traefik para el cliente /app/: ver university/README.md.)"
fi
echo "Claves (en university/.env): grep UNIVERSIDAD_CLAVE_DEMO \"$DIR/.env\""
echo "Para apagarla: university/start.sh stop"
