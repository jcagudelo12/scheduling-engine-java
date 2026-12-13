#!/usr/bin/env bash
# Prepara todo lo que necesita deploy/docker-compose.yml en desarrollo y que no se versiona:
#   - deploy/certs/  CA y certificados (gRPC de ingesta con mTLS, NATS con TLS, cliente simulado)
#   - deploy/keys/   par Ed25519 para firmar y verificar tokens (public/ la monta el motor;
#                    private/ queda en su máquina, para firmar tokens de prueba)
#   - deploy/.env    contraseñas de NATS (ingest y query) y de Grafana (aleatorias) y demás variables
#
#   deploy/setup-dev.sh            # crea lo que falta
#   deploy/setup-dev.sh --force    # regenera todo (cambia las credenciales)
#
# SOLO DESARROLLO. En producción la institución gestiona sus propias llaves y certificados.
set -euo pipefail

command -v openssl >/dev/null || { echo "se requiere openssl" >&2; exit 1; }
cd "$(dirname "$0")"
FORCE=${1:-}
KID=dev-1

echo "==> Certificados"
certs/generate.sh ${FORCE:+"$FORCE"}

echo "==> Llaves del token (Ed25519, kid=$KID)"
if [ "$FORCE" = "--force" ]; then rm -rf keys; fi
if [ -f "keys/private/$KID.key" ] && [ -f "keys/public/$KID.pem" ]; then
  echo "llaves ya generadas en $(pwd)/keys (use --force para regenerarlas)"
else
  rm -rf keys
  # umask 077 en un subshell: la llave privada nace ya con permisos 0600 (sin una ventana en que otros la lean).
  (
    umask 077
    mkdir -p keys/public keys/private
    openssl genpkey -algorithm ed25519 -out "keys/private/$KID.key"
    openssl pkey -in "keys/private/$KID.key" -pubout -out "keys/public/$KID.pem"
  )
  chmod 600 "keys/private/$KID.key"
  # La pública y su carpeta las lee el contenedor del motor, que corre con otro usuario.
  chmod 644 "keys/public/$KID.pem"
  chmod 755 keys keys/public
  chmod 700 keys/private
fi

echo "==> deploy/.env"
if [ -f .env ] && [ "$FORCE" != "--force" ]; then
  echo ".env ya existe (use --force para regenerarlo)"
else
  # Las contraseñas empiezan con una letra: NATS interpreta como número un valor que lo parezca.
  # umask 077 en un subshell: el archivo nace ya con permisos 0600.
  (
    umask 077
    sed -e "s|^NATS_INGEST_PASSWORD=.*|NATS_INGEST_PASSWORD=n$(openssl rand -hex 24)|" \
        -e "s|^NATS_QUERY_PASSWORD=.*|NATS_QUERY_PASSWORD=q$(openssl rand -hex 24)|" .env.example > .env
  )
  chmod 600 .env
  echo ".env creado con contraseñas de NATS nuevas (ingest y query)"
fi
# .env de una versión anterior (tenía una sola contraseña, NATS_ENGINE_PASSWORD): se añaden las dos nuevas sin tocar
# el resto de sus variables. Cambiar las contraseñas de NATS exige recrear NATS: docker compose ... up -d --force-recreate.
for var_prefix in NATS_INGEST_PASSWORD:n NATS_QUERY_PASSWORD:q; do
  var=${var_prefix%%:*}
  if ! grep -Eq "^${var}=.+" .env || grep -q "^${var}=cambiar-" .env; then
    sed -i "/^${var}=/d" .env
    printf '%s=%s\n' "$var" "${var_prefix##*:}$(openssl rand -hex 24)" >> .env
    chmod 600 .env
    echo "$var generada en .env"
  fi
done
sed -i '/^NATS_ENGINE_PASSWORD=/d' .env
# Contraseña de Grafana (perfil "observability"): se añade si falta, también en un .env anterior,
# sin tocar el resto de sus variables.
if ! grep -Eq '^GRAFANA_ADMIN_PASSWORD=.+' .env || grep -q '^GRAFANA_ADMIN_PASSWORD=cambiar-' .env; then
  grafana_password="g$(openssl rand -hex 24)"
  sed -i '/^GRAFANA_ADMIN_PASSWORD=/d' .env
  printf 'GRAFANA_ADMIN_PASSWORD=%s\n' "$grafana_password" >> .env
  chmod 600 .env
  echo "GRAFANA_ADMIN_PASSWORD generada en .env (usuario: admin)"
else
  echo "GRAFANA_ADMIN_PASSWORD ya está en .env"
fi

cat <<MSG

Listo. Siguientes pasos:
  docker compose -f deploy/docker-compose.yml up -d --build
  docker compose -f deploy/docker-compose.yml run --rm simulator load
  # ver el motor en el navegador (Grafana en http://127.0.0.1:3000, usuario admin, contraseña en deploy/.env):
  docker compose -f deploy/docker-compose.yml --profile observability up -d
  # token de prueba y consulta (ver docs/inicio-rapido.md):
  java -jar simulation/target/sched-simulation.jar token --key deploy/keys/private/$KID.key --kid $KID \\
    --student est-001 --courses MAT101,FIS101 --iss institucion-dev --aud sched-engine
MSG
