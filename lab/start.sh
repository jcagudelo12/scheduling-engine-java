#!/usr/bin/env bash
# Arranca el laboratorio de pruebas con UN comando (solo necesita Docker). Ver lab/README.md.
#
#   lab/start.sh          # construye la imagen si hace falta y deja la página en http://127.0.0.1:8090
#   lab/start.sh stop     # apaga el laboratorio
#   lab/start.sh logs     # sigue el registro del laboratorio
#   lab/start.sh build    # reconstruye la imagen del laboratorio
#
# Qué resuelve por ti (y cómo hacerlo a mano con docker compose: lab/README.md):
#   REPO_DIR   ruta ABSOLUTA del repositorio en tu máquina; se monta en el contenedor en la MISMA ruta
#   HOST_UID, HOST_GID   tu usuario, para que los archivos creados te pertenezcan
#   DOCKER_GID   grupo dueño del socket de Docker, para que el usuario del contenedor pueda usarlo
# Importante: monta el socket de Docker, que equivale a control total de esta máquina. Solo para desarrollo.
set -euo pipefail

REPO_DIR=$(cd "$(dirname "$0")/.." && pwd -P)
export REPO_DIR
export HOST_UID=$(id -u)
export HOST_GID=$(id -g)
SOCKET=${DOCKER_SOCKET:-/var/run/docker.sock}
export DOCKER_GID=${DOCKER_GID:-$(stat -c %g "$SOCKET" 2>/dev/null || getent group docker | cut -d: -f3 || true)}
COMPOSE=(docker compose -f "$REPO_DIR/lab/docker-compose.yml")

if ! docker info >/dev/null 2>&1; then
  echo "error: no se puede hablar con Docker. ¿Está instalado y en marcha? ¿Tu usuario está en el grupo docker?" >&2
  exit 1
fi
if [ -z "$DOCKER_GID" ]; then
  echo "error: no pude averiguar el grupo del socket de Docker ($SOCKET). Indícalo: DOCKER_GID=<número> lab/start.sh" >&2
  exit 1
fi

case "${1:-up}" in
  stop) "${COMPOSE[@]}" down; exit 0 ;;
  logs) exec "${COMPOSE[@]}" logs -f lab ;;
  build) "${COMPOSE[@]}" build; exit 0 ;;
  up) ;;
  *) echo "uso: lab/start.sh [up|stop|logs|build]" >&2; exit 2 ;;
esac

# La prueba de carga usa la imagen del motor; si no existe, se construye (tarda unos minutos la primera vez).
if ! docker image inspect sched-engine-java:dev >/dev/null 2>&1; then
  echo "==> Falta la imagen del motor (sched-engine-java:dev): se construye ahora (unos minutos)"
  docker build -t sched-engine-java:dev "$REPO_DIR"
fi

echo "==> Arrancando el laboratorio"
"${COMPOSE[@]}" up -d --build --wait
echo
echo "Listo: abre http://127.0.0.1:8090 (escribe 127.0.0.1, no localhost)."
echo "Para apagarlo: lab/start.sh stop"
