#!/usr/bin/env bash
# Arranca el SDK de integración (agente universidad -> motor) en Docker. Ver sdk/README.md.
#
#   sdk/start.sh           # comprueba el motor y la universidad, construye y levanta el SDK
#   sdk/start.sh stop      # lo apaga (conserva el volumen con el estado)
#   sdk/start.sh logs      # sigue su registro
#
# SOLO DESARROLLO. No imprime claves: la de la base se lee de university/.env dentro de Docker Compose.
set -euo pipefail

DIR=$(cd "$(dirname "$0")" && pwd -P)
REPO_DIR=$(dirname "$DIR")
COMPOSE=(docker compose -f "$DIR/docker-compose.yml" --env-file "$REPO_DIR/university/.env")

docker info >/dev/null 2>&1 || { echo "error: no se puede hablar con Docker." >&2; exit 1; }

case "${1:-up}" in
  stop) "${COMPOSE[@]}" down; exit 0 ;;
  logs) exec "${COMPOSE[@]}" logs -f sdk ;;
  up) ;;
  *) echo "uso: sdk/start.sh [up|stop|logs]" >&2; exit 2 ;;
esac

# El SDK se une a las redes de los otros dos proyectos: tienen que estar en marcha.
enmarcha() { [ -n "$(docker compose -p "$1" ps -q "$2" 2>/dev/null)" ]; }
faltan=0
if ! enmarcha sched-engine ingest; then
  echo "error: el motor no está en marcha. Arránquelo primero:  lab/run-demo.sh   (con SIN_CATALOGO_DEMO=1 para que el SDK ponga el catálogo)" >&2
  faltan=1
fi
if [ ! -f "$REPO_DIR/university/.env" ] || ! enmarcha universidad db; then
  echo "error: la universidad no está en marcha. Arránquela primero:  university/start.sh" >&2
  faltan=1
fi
[ "$faltan" = 0 ] || exit 1

echo "==> Construyendo y levantando el SDK (la primera vez tarda unos minutos)"
"${COMPOSE[@]}" up -d --build
echo
echo "Listo. Registro:  sdk/start.sh logs     Apagar:  sdk/start.sh stop"
