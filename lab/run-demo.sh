#!/usr/bin/env bash
# Enciende la demo (cliente web /app/) con el despliegue seguro de deploy/ (lo usa la pestaña "5. Demo" del laboratorio).
#
#   lab/run-demo.sh          # prepara, levanta, espera y carga el catálogo de demostración
#   lab/run-demo.sh stop     # apaga la demo (conserva el historial del catálogo)
#   lab/run-demo.sh stop -v  # apaga la demo y BORRA su historial (volúmenes)
#   SIN_CATALOGO_DEMO=1 lab/run-demo.sh   # no carga demo.json: el catálogo lo pondrá el SDK (sdk/README.md). Sin catálogo
#                                         # /ready responde 503, así que no espera a /app/: arranque luego la universidad y el SDK.
#
# Se ejecuta desde cualquier carpeta; trabaja desde la raíz del repositorio. Nunca regenera secretos: si ya existen
# deploy/certs, deploy/keys y deploy/.env se usan tal cual. Los puertos 8080 y 50051 quedan SOLO en 127.0.0.1 gracias a
# lab/docker-compose.demo.yml. Solo para desarrollo. No imprime contraseñas ni llaves.
set -euo pipefail

REPO=$(cd "$(dirname "$0")/.." && pwd -P)
cd "$REPO"
COMPOSE=(docker compose -f "$REPO/deploy/docker-compose.yml" -f "$REPO/lab/docker-compose.demo.yml")
PROJECT=sched-engine
URL=http://127.0.0.1:8080/app/
JAR=simulation/target/sched-simulation.jar
CATALOG=simulation/fixtures/demo.json
WAIT_SECONDS=${DEMO_WAIT_SECONDS:-180}

say() { echo "==> $*"; }
fail() { echo "error: $*" >&2; exit 1; }

case "${1:-up}" in
  stop)
    say "Apagando la demo"
    if [ "${2:-}" = "-v" ]; then
      "${COMPOSE[@]}" down -v
      say "Demo apagada y historial borrado"
    else
      "${COMPOSE[@]}" down
      say "Demo apagada (el historial del catálogo se conserva)"
    fi
    exit 0 ;;
  up) ;;
  *) echo "uso: lab/run-demo.sh [up|stop [-v]]" >&2; exit 2 ;;
esac

docker info >/dev/null 2>&1 || fail "no se puede hablar con Docker. ¿Está en marcha y su usuario en el grupo docker?"

# 1. Secretos de desarrollo: solo se crean si faltan (sin --force, nunca se cambian los que ya existen).
if [ ! -f deploy/.env ] || [ ! -f deploy/keys/private/dev-1.key ] || [ ! -f deploy/certs/ca/ca.crt ]; then
  say "Faltan certificados, llaves o deploy/.env: se crean con deploy/setup-dev.sh (solo desarrollo)"
  deploy/setup-dev.sh >/dev/null
else
  say "Certificados, llaves y deploy/.env ya existen: se usan tal cual"
fi

# 2. Puertos: si la demo ya está encendida no hay nada que comprobar; si no, 8080 y 50051 deben estar libres.
port_busy() { (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null; }
if [ -n "$(docker compose -p "$PROJECT" ps -q lb 2>/dev/null)" ]; then
  say "La demo ya estaba encendida: se revisa que todo esté en orden"
else
  for port in 8080 50051; do
    if port_busy "$port"; then
      fail "el puerto $port ya está en uso en 127.0.0.1. Apague lo que lo usa (¿otro despliegue del motor o el motor de desarrollo?) y vuelva a intentarlo."
    fi
  done
  say "Puertos 8080 y 50051 libres"
fi

# 3. Levantar. Con buildx (su máquina) se reconstruye la imagen del motor si el código cambió. Sin buildx (el contenedor
# del laboratorio solo trae el cliente de Docker y Compose) Docker no puede construir estas imágenes (usan BuildKit):
# se usa la que ya existe, la misma que usa la prueba de carga (lab/start.sh la construye).
ENGINE_IMAGE=sched-engine-java:dev
SIMULATOR_IMAGE=sched-simulator-java:dev
if docker buildx version >/dev/null 2>&1; then
  say "Levantando el motor con docker compose (la primera vez construye la imagen, puede tardar varios minutos)"
  "${COMPOSE[@]}" up -d --build
  # El simulador está en el perfil «tools»: «up --build» no lo reconstruye y cargaría el catálogo con código viejo.
  "${COMPOSE[@]}" --profile tools build simulator
else
  docker image inspect "$ENGINE_IMAGE" >/dev/null 2>&1 \
    || fail "falta la imagen $ENGINE_IMAGE y aquí no se puede construir. En su máquina: docker build -t $ENGINE_IMAGE ."
  say "Levantando el motor con la imagen $ENGINE_IMAGE ya construida (si cambió el código, reconstruya: docker build -t $ENGINE_IMAGE .)"
  "${COMPOSE[@]}" up -d
fi

# 4. Catálogo de demostración: se regenera en cada arranque (es determinista y tarda un segundo; así trae los campos
# nuevos si el simulador cambió) y se carga con el simulador del contenedor. Está ignorado por git.
# Va ANTES de esperar a /app/: sin catálogo los motores no están listos (/ready responde 503) y Traefik contesta 404.
# Con SIN_CATALOGO_DEMO=1 se omite todo esto y también la espera de /app/: el catálogo lo cargará el SDK.
if [ "${SIN_CATALOGO_DEMO:-}" = 1 ]; then
  say "SIN_CATALOGO_DEMO=1: no se carga el catálogo de demostración (lo pondrá el SDK)"
  say "MOTOR ARRANCADO sin catálogo. Siguiente: university/start.sh y luego sdk/start.sh; cuando el SDK cargue, $URL responderá"
  exit 0
fi
if command -v java >/dev/null || [ ! -f "$CATALOG" ]; then
  say "Generando el catálogo de demostración ($CATALOG)"
  command -v java >/dev/null || fail "se necesita Java para generar el catálogo de demostración (el laboratorio ya lo trae)"
  if [ ! -f "$JAR" ]; then
    say "Compilando el simulador (primera vez)"
    ./mvnw -B -q package -DskipTests -pl simulation -am
  fi
  java -jar "$JAR" demo-catalog --out "$CATALOG"
fi
if ! docker buildx version >/dev/null 2>&1 && ! docker image inspect "$SIMULATOR_IMAGE" >/dev/null 2>&1; then
  fail "falta la imagen $SIMULATOR_IMAGE y aquí no se puede construir. En su máquina: docker build --target simulator -t $SIMULATOR_IMAGE ."
fi
say "Cargando el catálogo de demostración en el motor (la primera vez construye la imagen del simulador)"
loaded=0
for attempt in 1 2 3 4 5 6; do
  if "${COMPOSE[@]}" --profile tools run --rm simulator load simulation/fixtures/demo.json; then
    loaded=1
    break
  fi
  echo "   intento $attempt de 6 sin éxito; se reintenta en 5 s (la ingesta puede estar arrancando)"
  sleep 5
done
[ "$loaded" = 1 ] || fail "no se pudo cargar el catálogo. Pruebe a mano: docker compose -f deploy/docker-compose.yml -f lab/docker-compose.demo.yml run --rm simulator load simulation/fixtures/demo.json"

# 5. Esperar a que /app/ responda.
say "Esperando a que $URL responda (hasta ${WAIT_SECONDS} s)"
deadline=$((SECONDS + WAIT_SECONDS))
until curl -fsS -o /dev/null --max-time 3 "$URL" 2>/dev/null; do
  if [ "$SECONDS" -ge "$deadline" ]; then
    fail "$URL no respondió en ${WAIT_SECONDS} s. Revise los contenedores: docker compose -p $PROJECT ps"
  fi
  sleep 2
done
say "El cliente web responde"

say "LISTA: abra $URL y pegue un token (genérelo en la pestaña 5. Demo)"
