# deploy

**El despliegue local con varias instancias y la seguridad activada, con Docker Compose.** Levanta lo mismo que
un despliegue real: NATS, una instancia de ingesta, tres de consulta y Traefik como balanceador. Es para
**desarrollo**: los secretos se generan con un script y no se versionan.

## Qué hay dentro

| Archivo o carpeta | Qué es |
|---|---|
| `docker-compose.yml` | Define los servicios: `nats`, `ingest`, `engine` (3 réplicas), `lb` (Traefik), `docker-socket-proxy` (le da a Traefik una vista de solo lectura de Docker), `prometheus`, `grafana` y `cadvisor` (perfil `observability`) y `simulator` (solo con `run`). Los comentarios iniciales explican cada uno |
| `setup-dev.sh` | **Se corre una vez**: genera los certificados, el par de llaves del token y `deploy/.env` con las contraseñas de NATS (una para `ingest` y otra para `query`) y la de Grafana. Si `.env` ya existe, solo añade las que falten. `--force` lo regenera todo |
| `.env.example` | Plantilla de `deploy/.env`: emisor y audiencia de los tokens y los límites de Traefik (`RATE_LIMIT_*`, `INFLIGHT_MAX`, `MAX_BODY_BYTES`) |
| `certs/generate.sh` | Crea la CA de desarrollo y los certificados de la ingesta, de NATS y del cliente. Lo llama `setup-dev.sh` |
| `nats/nats.conf` | Configuración de NATS: dos usuarios (`ingest` y `query`), TLS y permisos mínimos |
| `prometheus/` | `prometheus.yml` (a quién raspa: motores, ingesta, el SDK de integración y cAdvisor), `rules.yml` (reglas y alertas de ejemplo) y `prometheus-bench.yml` (lo mismo para la prueba de carga, ver [`bench/`](../bench/README.md#seguir-una-prueba-en-vivo)) |
| `grafana/` | Grafana como código: `provisioning/` (origen de datos Prometheus y carga de tableros) `dashboards/motor-de-horarios.json`, el tablero "Motor de horarios", y `dashboards/sdk-de-integracion.json`, el tablero "SDK de integración" (lecturas de la base, cambios publicados, retraso, errores y reconexiones). Los usan este despliegue y `bench/docker-compose.observe.yml` |
| `certs/`, `keys/`, `.env` | **Generados y fuera de git.** Nunca los subas |

## De qué depende y quién lo usa

- **Depende de:** la imagen del motor, que se construye con el [`Dockerfile`](../Dockerfile) de la raíz (`sched-engine-java:dev`),
  y de las imágenes públicas `nats:2.15.4-alpine`, `traefik:v3.8.3`, `tecnativa/docker-socket-proxy:v0.5.0`, `prom/prometheus:v3.13.7` (LTS), `grafana/grafana:13.4.1` y
  `ghcr.io/google/cadvisor:v0.62.0` (las tres últimas solo con el perfil `observability`).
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

Puertos publicados en tu equipo: `8080` (HTTP, a través de Traefik) y `50051` (gRPC, solo con certificado de cliente),
**ambos solo en `127.0.0.1`** (ver la sección siguiente). El puerto de administración `8081` y NATS **no** se publican.

> **Si ves `falta NATS_INGEST_PASSWORD` (o `NATS_QUERY_PASSWORD`)**: tu `deploy/.env` es de una versión anterior, que tenía una sola
> contraseña de NATS. Ejecuta `deploy/setup-dev.sh` otra vez (no borra nada: solo añade las contraseñas que faltan y quita la vieja),
> y recrea NATS: `docker compose -f deploy/docker-compose.yml up -d --force-recreate`.

## Quién puede conectarse: puertos y red local

Por defecto, los puertos publicados **solo escuchan en `127.0.0.1`**, es decir, solo se alcanzan desde tu propio equipo. Es lo
más seguro para desarrollo: este despliegue no tiene TLS en el HTTP de los estudiantes y la ingesta, aunque exige certificado de
cliente, no debe quedar a la vista de cualquiera en tu red (la cafetería, la universidad...).

Si **quieres a propósito** que otro equipo de tu red local lo use (por ejemplo, para probar desde un celular o desde otro
portátil), define `SCHED_BIND` en `deploy/.env` con la dirección de tu equipo en esa red, o con `0.0.0.0` (todas las interfaces):

```sh
echo 'SCHED_BIND=0.0.0.0' >> deploy/.env
docker compose -f deploy/docker-compose.yml up -d     # recrea lb e ingest con el nuevo valor
```

Antes de hacerlo, piensa: cualquiera de esa red podrá llamar al puerto `8080` (los límites por IP de Traefik siguen
aplicando) y al `50051`. Para volver a lo seguro, borra la línea y ejecuta `up -d` otra vez. `SCHED_BIND` también lo
entienden `bench/docker-compose.yml` y `bench/docker-compose.pico.yml`, que corren **sin seguridad**: no los abras a la red.
Los puertos de Grafana y Prometheus (`observability`) ya estaban fijos en `127.0.0.1` y no usan esta variable.

## Usuarios de NATS (ingest y query)

NATS tiene dos usuarios con permisos distintos ([`nats/nats.conf`](nats/nats.conf)), para que una réplica de consulta
comprometida no pueda alterar el historial del catálogo que leen las demás:

| Usuario | Quién lo usa | Puede | No puede |
|---|---|---|---|
| `ingest` | la instancia de ingesta | publicar el historial (`sched.catalog.>`), crear y depurar el stream, y leerlo | borrar el stream |
| `query` | las réplicas `engine` | leer el historial (consumidores, confirmaciones, control de flujo, información del stream) | publicar en `sched.catalog.>`, crear, depurar o borrar el stream |

Como `query` no puede crear el stream, las réplicas esperan a que la ingesta esté sana (`depends_on` con `service_healthy`): es la
ingesta quien lo crea al arrancar. Si borras el volumen de NATS (`down -v`) y levantas todo otra vez, el orden se repite solo.

## Límites de memoria y CPU

Cada servicio principal tiene un tope (`deploy.resources.limits`), para que uno desbocado no deje sin recursos a los demás ni al equipo.
Se cambian con variables en `deploy/.env` (los valores de abajo son los de por defecto):

| Servicio | Memoria | CPU | Variables |
|---|---|---|---|
| `engine` (por réplica) | `1g` | `2` | `ENGINE_MEM_LIMIT`, `ENGINE_CPU_LIMIT` |
| `ingest` | `1g` | `2` | `INGEST_MEM_LIMIT`, `INGEST_CPU_LIMIT` |
| `nats` | `512m` | `1` | `NATS_MEM_LIMIT`, `NATS_CPU_LIMIT` |
| `lb` (Traefik) | `256m` | `1` | `LB_MEM_LIMIT`, `LB_CPU_LIMIT` |

**La memoria del motor fija su heap:** la JVM usa el 75 % de la memoria del contenedor (`-XX:MaxRAMPercentage=75` en el
[`Dockerfile`](../Dockerfile)), así que `1g` da un heap de 768 MB, que es justo lo que usó la prueba de carga
([`bench/`](../bench/README.md): `mem_limit: 1g`, 2 núcleos). Medido en esta pila: ~190 MB por réplica en reposo. No lo subas
"por si acaso": con el recolector Serial un heap grande no mejora la latencia (ver `bench/results/profile-server.md`).
**No bajes `ENGINE_MEM_LIMIT` de `1g`:** en las pruebas, con `640m` o menos la réplica se quedó sin memoria y murió tras unos minutos
de carga alta, y con `768m` murió en sobrecarga. La causa no es el tamaño del catálogo, sino el heap y las solicitudes que se acumulan
(medición: [`memoria-512.md`](../bench/results/memoria-512.md)).

## Traefik y el socket de Docker

Para saber qué réplicas hay, Traefik necesita leer la API de Docker. En vez de darle el socket entero (`/var/run/docker.sock`,
que equivale a ser administrador del equipo), el servicio `docker-socket-proxy` es el único que lo monta, en solo lectura, y solo
reenvía a Traefik la lectura de contenedores (`CONTAINERS=1`). Traefik habla con él por una red interna de Compose
(`socket`, sin salida a Internet). Si Traefik fuera atacado, no podría crear ni borrar contenedores.

## Endurecimiento de los contenedores

Cada contenedor que queda encendido (aquí y en [`university/`](../university/README.md) y [`sdk/`](../sdk/README.md)) tiene solo
los permisos que necesita ("mínimo privilegio"), para que un fallo en un programa le sirva de poco a un atacante:

- `no-new-privileges`: ningún proceso puede ganar más permisos de los que tenía al arrancar.
- `cap_drop: [ALL]`: sin *capabilities*, los permisos especiales de Linux que Docker da por defecto a `root`. No se devuelve ninguna.
- `read_only`: el contenedor no puede modificar sus propios programas ni archivos. Lo que escribe va a su volumen de datos o a un
  `tmpfs` (una carpeta en memoria, con tamaño máximo, que cuenta dentro del límite de memoria del contenedor).
- Usuario sin privilegios siempre que se puede (Traefik y PostgreSQL se fijan así en el compose).

Excepciones, también explicadas en cada archivo de Compose:

| Servicio | Excepción | Por qué |
|---|---|---|
| `nats`, `docker-socket-proxy` | corren como `root` (sin capabilities) | su volumen de datos o el socket de Docker son de `root` |
| `sdk` | sin `read_only` | la clave de la base llega como secreto leído de una variable, y Compose no puede crearlo en un contenedor de solo lectura |
| `cadvisor` | corre como `root` y usa el socket de Docker | es como mide los contenedores (ver el riesgo en [Comprobaciones de salud](#comprobaciones-de-salud)) |

Si añades algo que escriba en otra carpeta y ves `Read-only file system` en sus registros, dale un `tmpfs` o un volumen a esa
carpeta. Grafana no descarga ni actualiza complementos al arrancar (`GF_PLUGINS_PREINSTALL_DISABLED`).

## Comprobar la IP del cliente

Los límites de Traefik (`inflightreq` y `ratelimit`) cuentan por IP de origen. Con `ipstrategy.depth: "0"` esa IP es la de quien
abre la conexión TCP con Traefik. Si pones otro proxy delante (el ingress de la institución), Traefik vería siempre la IP del proxy y
todos los estudiantes compartirían un solo límite: ahí sube `depth` a 1 (cuenta desde la derecha en `X-Forwarded-For`). Para ver
qué IP ve de verdad, enciende el registro de accesos un momento: en `docker-compose.yml`, servicio `lb`, añade
`- --accesslog=true` a `command`, ejecuta `docker compose -f deploy/docker-compose.yml up -d lb`, haz una consulta
(`curl http://127.0.0.1:8080/ready`) y mira `docker compose -f deploy/docker-compose.yml logs lb`: la primera columna es la IP
del cliente. Desde tu propio equipo verás la IP de la puerta de enlace de la red de Docker (algo como `172.x.0.1`), no `127.0.0.1`;
desde otra máquina de la red local (con `SCHED_BIND` abierto) debe verse la IP real de esa máquina. Quita el `--accesslog` al terminar:
escribe una línea por solicitud.

## Comprobaciones de salud

`nats` (puerto de monitoreo `8222`, solo dentro del contenedor), `ingest` (puerto de administración `8081`), `lb` (`/ping` de
Traefik en un puerto interno) y `docker-socket-proxy` tienen `healthcheck`; los servicios que dependen de otros esperan
con `condition: service_healthy`. Míralos con `docker compose -f deploy/docker-compose.yml ps`. La ingesta no usa el `/ready` de la
imagen porque ese responde `503` hasta que se carga un catálogo, y cargarlo exige que la ingesta esté arriba.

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
- **Riesgo aceptado solo para desarrollo:** cAdvisor monta `/`, `/sys`, `/var/run` y `/var/lib/docker` del equipo para medir
  los contenedores. Aunque van en "solo lectura" (`:ro`), **eso no protege el socket de Docker** (está dentro de `/var/run`):
  solo impide cambiar el archivo, no enviarle órdenes. Quien controle ese contenedor tiene **acceso de administrador del
  equipo**. Además puede leer los datos que Docker guarda en `/var/lib/docker`. Enciende este perfil solo mientras lo
  necesites y no lo uses así en un servidor real.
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

## Llevar a producción

Este directorio levanta el sistema completo **para desarrollo y demostración**. Las versiones de todo lo que usa ya están listas para producción (versiones
estables, líneas con soporte, imágenes fijadas por etiqueta y huella, sin condiciones de licencia en lo que distribuimos), pero **para un despliegue real todavía falta**:

- **Publicar las imágenes en un registro.** La CI las construye pero no las publica (`push: false`), y este `docker-compose.yml` usa la etiqueta local `:dev`
  (`sched-engine-java:dev`, `sched-simulator-java:dev`). Hay que decidir el registro (GHCR, ECR, uno propio...), publicar con una etiqueta de versión (no `:dev`), **firmar** las imágenes
  (por ejemplo con cosign) y adjuntarles su lista de componentes (SBOM). Las imágenes públicas (NATS, Traefik, Prometheus...) ya van fijadas por huella.
- **Un certificado TLS de verdad en Traefik.** Hoy el punto de entrada es HTTP (`web`, puerto 80). En producción debe terminar TLS con un certificado válido (Let's Encrypt desde Traefik, o el de la universidad)
  y redirigir de HTTP a HTTPS; o ponerse detrás del *ingress* de la institución (y entonces ajustar `ipstrategy.depth`, ver [Comprobar la IP del cliente](#comprobar-la-ip-del-cliente)).
- **Gestión de secretos.** `.env`, `keys/` y `certs/` los genera `setup-dev.sh` para desarrollo. En producción las claves (de NATS, de firma del token, mTLS del SDK) deben salir de un gestor de secretos
  (Vault, el de la nube, Docker/Kubernetes secrets), con rotación, y no vivir en archivos del repositorio ni del equipo.
- **Operación y respaldo.** Dónde corre (un solo servidor con Compose o un orquestador), copias del volumen de NATS JetStream, alertas de Prometheus hacia una persona (hoy solo hay reglas y un panel en Grafana),
  y un plan de actualización de imágenes (Dependabot propone los cambios; alguien debe revisarlos y probarlos).
- **Revisiones de seguridad que hoy solo informan.** En la integración continua, Trivy (dependencias, secretos, Dockerfile y la imagen del motor) bloquea los hallazgos `CRITICAL`, y `pip-audit` bloquea las vulnerabilidades de las dependencias de Python. Los hallazgos `HIGH` de Trivy y los de CodeQL solo informan: conviene revisarlos antes de cada versión.
- **Licencias del SDK en la universidad.** Si usa MySQL, MariaDB u Oracle, el controlador viaja aparte ([ADR 0018](../docs/adr/0018-controladores-jdbc-aparte.md)): conserve el texto de su licencia junto al jar.

## Si algo falla

[solucion-de-problemas.md](../docs/solucion-de-problemas.md#docker): réplicas que no pasan a `healthy`, Traefik con `404`/`429`,
`falta deploy/.env`, etc.

## Para entender más

[Docker](../docs/conceptos-base.md#docker) · [Compose](../docs/conceptos-base.md#docker-compose) ·
[Healthcheck](../docs/conceptos-base.md#healthcheck) · [Traefik](../docs/conceptos-base.md#traefik) ·
[TLS y mTLS](../docs/conceptos-base.md#tls-mtls-certificados-ca-y-openssl) · [NATS](../docs/conceptos-base.md#nats-y-jetstream) ·
[ADR 0005](../docs/adr/0005-varias-instancias-con-historial-compartido.md)
