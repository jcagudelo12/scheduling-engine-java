# deploy

**El despliegue local con varias instancias y la seguridad activada, con Docker Compose.** Levanta lo mismo que
un despliegue real: NATS, una instancia de ingesta, tres de consulta y Traefik como balanceador. Es para
**desarrollo**: los secretos se generan con un script y no se versionan.

## Qué hay dentro

| Archivo o carpeta | Qué es |
|---|---|
| `docker-compose.yml` | Define los servicios: `nats`, `ingest`, `engine` (3 réplicas), `lb` (Traefik), `prometheus`, `grafana` y `cadvisor` (perfil `observability`) y `simulator` (solo con `run`). Los comentarios iniciales explican cada uno |
| `setup-dev.sh` | **Se corre una vez**: genera los certificados, el par de llaves del token y `deploy/.env` con las contraseñas de NATS y de Grafana. Si `.env` ya existe, solo añade la de Grafana si falta. `--force` lo regenera todo |
| `.env.example` | Plantilla de `deploy/.env`: emisor y audiencia de los tokens y los límites de Traefik (`RATE_LIMIT_*`, `INFLIGHT_MAX`, `MAX_BODY_BYTES`) |
| `certs/generate.sh` | Crea la CA de desarrollo y los certificados de la ingesta, de NATS y del cliente. Lo llama `setup-dev.sh` |
| `nats/nats.conf` | Configuración de NATS: usuarios, TLS y permisos mínimos |
| `prometheus/` | `prometheus.yml` (a quién raspa: motores, ingesta, el SDK de integración y cAdvisor), `rules.yml` (reglas y alertas de ejemplo) y `prometheus-bench.yml` (lo mismo para la prueba de carga, ver [`bench/`](../bench/README.md#seguir-una-prueba-en-vivo)) |
| `grafana/` | Grafana como código: `provisioning/` (origen de datos Prometheus y carga de tableros) `dashboards/motor-de-horarios.json`, el tablero "Motor de horarios", y `dashboards/sdk-de-integracion.json`, el tablero "SDK de integración" (lecturas de la base, cambios publicados, retraso, errores y reconexiones). Los usan este despliegue y `bench/docker-compose.observe.yml` |
| `certs/`, `keys/`, `.env` | **Generados y fuera de git.** Nunca los subas |

## De qué depende y quién lo usa

- **Depende de:** la imagen del motor, que se construye con el [`Dockerfile`](../Dockerfile) de la raíz (`sched-engine-java:dev`),
  y de las imágenes públicas `nats:2`, `traefik:v3`, `prom/prometheus:v3.16.0`, `grafana/grafana:13.3.1` y
  `ghcr.io/google/cadvisor:v0.61.1` (las tres últimas solo con el perfil `observability`).
- **Lo usa:** la persona que desarrolla (camino B del [inicio rápido](../docs/inicio-rapido.md#b-sistema-completo-con-docker)).

## Cómo correrlo

> **Cada `--build` de la imagen del motor tarda ~40 s más** que antes: al construir la imagen del motor se ejecuta un entrenamiento de la
> [caché AOT de la JVM](../docs/conceptos-base.md#caché-aot-de-la-jvm) (el motor arranca solo, sin NATS, se calienta y se apaga) que
> deja las réplicas arrancando más rápido ([ADR 0015](../docs/adr/0015-cache-aot.md)). Cualquier cambio de código o de las opciones de la
> JVM en el `ENTRYPOINT` exige reconstruir la imagen. Para arrancar sin la caché: `JAVA_TOOL_OPTIONS: -XX:AOTMode=off` en el servicio.

```sh
deploy/setup-dev.sh                                                   # una vez
docker compose -f deploy/docker-compose.yml up -d --build             # construye la imagen y levanta todo
docker compose -f deploy/docker-compose.yml ps                        # espera a "healthy"
docker compose -f deploy/docker-compose.yml run --rm simulator load   # carga el catálogo de ejemplo
docker compose -f deploy/docker-compose.yml down                      # apaga (el historial queda); con -v lo borra
docker compose -f deploy/docker-compose.yml config                    # solo valida el archivo (no arranca nada)
```

Puertos publicados en tu equipo: `8080` (HTTP, a través de Traefik) y `50051` (gRPC, solo con certificado de cliente).
El puerto de administración `8081` y NATS **no** se publican.

**Ver el motor en el navegador (opcional, solo desarrollo).**

```sh
docker compose -f deploy/docker-compose.yml --profile observability up -d   # Prometheus, Grafana y cAdvisor
docker compose -f deploy/docker-compose.yml --profile observability down    # apagarlos (con el resto)
```

- **Grafana:** <http://127.0.0.1:3000>, usuario `admin`, contraseña `GRAFANA_ADMIN_PASSWORD` de `deploy/.env`
  (la crea `setup-dev.sh`; sin ella Grafana no arranca ni deja entrar). Sin acceso anónimo, sin registro de usuarios y sin
  telemetría. Si el 3000 está ocupado: `GRAFANA_PORT=3001 docker compose ... up -d`. Se abre directo en el tablero
  "Motor de horarios". Guía paso a paso: [inicio rápido](../docs/inicio-rapido.md#ver-el-motor-en-el-navegador).
- **Prometheus:** <http://127.0.0.1:9090>. **cAdvisor** no publica ningún puerto: solo Prometheus lo consulta.
- **Riesgo aceptado solo para desarrollo:** cAdvisor monta en solo lectura `/`, `/sys`, `/var/run` y `/var/lib/docker`
  del equipo para medir los contenedores. No lo uses así en un servidor real.
- **El SDK en Prometheus y Grafana.** Si el [SDK](../sdk/README.md#métricas-para-prometheus) está encendido (`sdk/start.sh`), se une a la
  red de este despliegue y Prometheus lo raspa solo (trabajo `sched-sdk`, `sdk:9464`; si el SDK no está, no hay objetivo y no hay ruido).
  En Grafana aparece el tablero **"SDK de integración"** (en *Dashboards*), y en Prometheus las alertas `SdkSinSincronizar` y
  `SdkRetrasoDePublicacionAlto`. El puerto de métricas del SDK **no se publica** al equipo.
- Grafana no guarda estado (sin volumen): el origen de datos y el tablero salen siempre de `deploy/grafana/`; lo que
  cambies en la interfaz no persiste. Para cambiar el tablero, edita el JSON.

## La universidad simulada en el mismo origen (solo desarrollo)

Si enciendes [`university/start.sh`](../university/README.md) con este despliegue ya arriba, Traefik también publica la API de la
universidad bajo **`/universidad`** (`university/docker-compose.motor.yml`: etiquetas de Traefik y la red `sched-engine_default`). Así la
página `/app/` habla con el motor y con la universidad desde el **mismo origen** (sin CORS). Solo se publican `/universidad/salud`,
`/auth/login` (con un límite de 5 por segundo por IP), `/estudiantes/me*` y `/inscripciones*`; la administración y `/docs` siguen en
`127.0.0.1:8070`. El router de Traefik de esta pila distingue sus contenedores con la etiqueta `sched.stack=deploy`: la universidad la
lleva para que `lb` la vea. Es HTTP sin cifrar.

## Prueba de punta a punta

[`scripts/e2e-universidad.sh`](../README.md#prueba-de-punta-a-punta-universidad--sdk--motor) usa este mismo `docker-compose.yml`
(con [`scripts/e2e/motor.yml`](../scripts/e2e/motor.yml): puerto local propio y 2 réplicas) junto con la universidad y el SDK, en
proyectos de Compose aparte (`e2e-*`), y lo apaga y borra todo al terminar. No toca la demo.

## Si algo falla

[solucion-de-problemas.md](../docs/solucion-de-problemas.md#docker): réplicas que no pasan a `healthy`, Traefik con `404`/`429`,
`falta deploy/.env`, etc.

## Para entender más

[Docker](../docs/conceptos-base.md#docker) · [Compose](../docs/conceptos-base.md#docker-compose) ·
[Healthcheck](../docs/conceptos-base.md#healthcheck) · [Traefik](../docs/conceptos-base.md#traefik) ·
[TLS y mTLS](../docs/conceptos-base.md#tls-mtls-certificados-ca-y-openssl) · [NATS](../docs/conceptos-base.md#nats-y-jetstream) ·
[ADR 0005](../docs/adr/0005-varias-instancias-con-historial-compartido.md)
