# Solución de problemas

> **Términos técnicos.** Si alguno de estos términos es nuevo, cada enlace lo explica desde cero en [conceptos-base.md](conceptos-base.md), y el [glosario](glosario.md) traduce el vocabulario del dominio: [gRPC](conceptos-base.md#grpc-y-protocol-buffers) (llamadas remotas entre programas con mensajes binarios); [TLS/mTLS](conceptos-base.md#tls-mtls-certificados-ca-y-openssl) (conexión cifrada; en mTLS el servidor también exige certificado al cliente); [CA](conceptos-base.md#tls-mtls-certificados-ca-y-openssl) (autoridad que firma certificados); [PEM/PKCS#8/SAN](conceptos-base.md#tls-mtls-certificados-ca-y-openssl) (formato de texto de llaves y certificados, tipo de llave privada y lista de nombres válidos de un certificado); [JWT/Bearer](conceptos-base.md#jwt-y-bearer) (token firmado enviado en `Authorization: Bearer`); [kid](conceptos-base.md#kid-el-identificador-de-la-llave) (nombre de la llave con que se firmó el token); [NATS/JetStream](conceptos-base.md#nats-y-jetstream) (mensajería que guarda en orden el historial del catálogo); [JVM/JIT](conceptos-base.md#jit-y-calentamiento) (la máquina virtual de Java y su compilador que optimiza el código mientras corre); [Traefik](conceptos-base.md#traefik) (balanceador de carga); [Maven](conceptos-base.md#maven-y-el-wrapper-mvnw) (herramienta de compilación y pruebas); [Docker/Compose](conceptos-base.md#docker) (contenedores y su orquestación local).

Errores comunes al correr el motor y cómo resolverlos. Si encuentras uno que no está aquí,
agrégalo.

## Compilación

### `release version 25 not supported` o `UnsupportedClassVersionError`

Estás usando un JDK anterior a 25. El proyecto compila para Java 25 y los jars no corren en
versiones anteriores.

```sh
java -version     # debe decir 25
```

Instala un JDK 25 (por ejemplo Temurin) y asegúrate de que `JAVA_HOME` y `PATH` apunten a él.
Si no quieres instalarlo, usa el camino con Docker de [inicio-rapido.md](inicio-rapido.md#b-sistema-completo-con-docker).

### `./mvnw: Permission denied`

```sh
chmod +x mvnw
```

En Windows usa `mvnw.cmd`.

### `permission denied while trying to connect to the Docker daemon socket`

Tu usuario no puede usar Docker sin `sudo`. En Linux, agrégalo al grupo `docker` y **cierra sesión y vuelve a
entrar** (o abre una terminal nueva con `newgrp docker`):

```sh
sudo usermod -aG docker $USER
docker run --rm hello-world     # debe funcionar sin sudo
```

Lo necesitan el camino B, la imagen del motor y las pruebas de integración con Testcontainers.

## Arranque del motor

### `Unable to connect to NATS servers: [nats://localhost:4222]`

El motor siempre necesita NATS, incluso con `SCHED_ROLE=all`. Levántalo:

```sh
docker run -d --rm --name sched-nats -p 127.0.0.1:4222:4222 nats:2.15.4 -js
```

Si NATS está en otra dirección, indícala con `SCHED_NATS_URL`. El `-js` es obligatorio: sin
JetStream no hay historial.

### `Unable to start embedded Tomcat server` (puerto 8080 ocupado)

Otro proceso usa el puerto 8080, que puede ser el despliegue de Docker (Traefik) si lo dejaste
corriendo. Opciones:

```sh
docker compose -f deploy/docker-compose.yml down   # si es el despliegue
SCHED_HTTP_PORT=8082 java -jar server/target/sched-server-exec.jar
```

Ojo al elegir el puerto alternativo: el `8081` **no** sirve. Es el puerto de administración
(`SCHED_MANAGEMENT_PORT`: métricas y estado interno, sin token). Si le das el mismo número a
`SCHED_HTTP_PORT`, el motor arranca, pero la API de los estudiantes y las rutas de administración
(`/actuator/prometheus`) quedan mezcladas en un solo puerto, y se pierde la separación que
protege las métricas. Usa otro libre (`8082` en el ejemplo) o cambia el de administración con
`SCHED_MANAGEMENT_PORT`.

Para ver qué usa el puerto: `ss -ltnp | grep 8080` en Linux, `lsof -i :8080` en macOS.

### `no se pudo abrir el puerto gRPC 50051`

Igual que el anterior, pero con el puerto de ingesta. Cambia `SCHED_GRPC_PORT` o detén el otro
proceso. Ojo: este error **no detiene** el motor; el HTTP sigue arriba pero no podrás cargar
datos.

### `SCHED_ROLE inválido: …`

Los únicos valores válidos son `ingest`, `query` y `all`.

### Quiero ver más detalle en el log del motor

Sube el nivel con una variable de entorno, por ejemplo `LOGGING_LEVEL_SCHED=DEBUG` (solo el código del motor).
Cómo se escriben estas variables y qué evitar: [Métricas y logs](inicio-rapido.md#métricas-y-logs).

## Datos y consultas

### `/combinations` responde `503 el catálogo aún no se ha cargado`

El motor no ha recibido ninguna carga completa. Carga el catálogo:

```sh
java -jar simulation/target/sched-simulation.jar load
# o con Docker:
docker compose -f deploy/docker-compose.yml run --rm simulator load
```

`/ready` responde `503` mientras no haya catálogo: ver [api-http.md](api-http.md#sondas).

### El simulador dice `error: la ingesta exige TLS con autenticación mutua`

La ingesta exige mTLS por defecto. Pasa `--tls-cert`, `--tls-key` y `--tls-ca` (o sus variables
`SCHED_INGEST_TLS_*`); con `deploy/setup-dev.sh` ya están en `deploy/certs/client`. Contra un
motor con `SCHED_GRPC_TLS=disabled` usa `--plaintext`. Ver [simulador.md](simulador.md).

### El simulador dice `error: UNAVAILABLE: ssl exception` o `Network closed for unknown reason`

El handshake TLS falló. Casos típicos: el certificado de cliente no está firmado por la CA que
configuró el motor (`SCHED_GRPC_TLS_CLIENT_CA`); el simulador no confía en la CA del servidor
(`--tls-ca`); el nombre de `SCHED_INGEST_URL` no figura en el SAN del certificado del servidor
(en desarrollo, `ingest` o `localhost`); o conectas sin TLS a una ingesta que lo exige (o al revés).
Los certificados vencen: regenera con `deploy/setup-dev.sh --force`.

### El motor no arranca: `SCHED_JWT_PUBLIC_KEYS no está configurado` o `SCHED_GRPC_TLS_CERT no está configurado`

Es intencional: con la seguridad por defecto el motor no arranca sin llaves públicas ni
certificados. Configúralos (ver la [tabla de seguridad](inicio-rapido.md#seguridad)) o, solo en
desarrollo, usa `SCHED_AUTH=none` (con `SCHED_ALLOW_INSECURE_AUTH=true`) y `SCHED_GRPC_TLS=disabled`.

### El motor no arranca: `SCHED_AUTH=none deja la API de consultas sin autenticación`

Sin token, cualquiera que llegue al puerto HTTP puede consultar como cualquier estudiante, así que el
motor exige que lo pidas a propósito. En un entorno real usa `SCHED_AUTH=jwt` (el valor por defecto) con
`SCHED_JWT_PUBLIC_KEYS`, `SCHED_JWT_ISSUER` y `SCHED_JWT_AUDIENCE`. Solo en desarrollo o pruebas, agrega
`SCHED_ALLOW_INSECURE_AUTH=true`. Si el mensaje es `SCHED_ALLOW_INSECURE_AUTH inválido`, los únicos
valores aceptados son `true` y `false`.

### `con SCHED_AUTH=jwt el entrenamiento necesita SCHED_AOT_TRAINING_KEY`

`SCHED_AOT_TRAINING` y `SCHED_AOT_TRAINING_KEY` son variables internas: solo las usa el `Dockerfile` al
construir la imagen. Si ves este error al arrancar el motor, quita `SCHED_AOT_TRAINING` de tu entorno.

### La API responde `401 {"error":"unauthorized"}`

Falta `Authorization: Bearer <token>`, o el token es inválido. El cuerpo es el mismo para todo
motivo; el motivo exacto (`firma_invalida`, `vencido`, `emisor_incorrecto`, `kid_desconocido`…)
queda en el log del motor, con el `kid` y sin el token (`token rechazado: motivo=…`). Revisa que
`iss` y `aud` coincidan con `SCHED_JWT_ISSUER` y `SCHED_JWT_AUDIENCE`, que el `kid` esté entre las
llaves del motor, que `exp - iat` no supere `SCHED_JWT_MAX_TTL_S` y que los relojes estén
sincronizados (tolerancia: `SCHED_JWT_CLOCK_SKEW_S`). `max_credits_invalido` significa que el claim opcional
`max_credits` no es un entero de 1 a 500. Los rechazos baratos (formato, `alg`, `kid`, vencimiento, `iss`, `aud`) se
evalúan antes que la firma: un token con la firma mala y además vencido se registra como `vencido`.

### El simulador dice `error: UNAVAILABLE: io exception`

No hay una ingesta escuchando en `SCHED_INGEST_URL` (por defecto `localhost:50051`).
Comprueba que:

- el motor está corriendo con rol `ingest` o `all`;
- ya se puso al día con el historial. La ingesta abre el gRPC solo cuando está lista; mira el
  log `ingesta escuchando en gRPC :50051`;
- en Docker, el puerto `50051` está publicado (`docker compose … ps`).

### Las respuestas llegan con `stale: true`

Es esperado después de usar `seats` del simulador, porque cierra la conexión de cambios, o
después de un hueco de `seq`. Mientras tanto `/ready` responde `503` y el balanceador deja de
enviar tráfico a la réplica; si todas están `stale`, no queda ninguna lista hasta el `load`. Se corrige con el siguiente cambio en orden o con un `load`. Ver
[api-http.md](api-http.md#cuándo-stale-es-true).

### `schedules` llega vacío

- Algún curso pedido no existe en el catálogo o no tiene grupos con cupo, y entonces no hay
  combinación completa posible.
- Los grupos de los cursos pedidos se cruzan todos entre sí.

Prueba pidiendo los cursos uno por uno para encontrar el que falla.

### `seats` responde `resync_required`

El `seq` que enviaste no es el siguiente esperado. El mensaje dice cuál se esperaba
(`esperado=3`). Usa ese número o haz un `load`, que acepta cualquier `seq`.

## Docker

### Las réplicas `engine` no pasan a `healthy`

El healthcheck consulta `/ready`, que responde `200` cuando la réplica terminó de leer el
historial de NATS y tiene un catálogo fresco (por eso, con el historial vacío, no pasan a
`healthy` hasta la primera carga con `load`). Revisa los logs:

```sh
docker compose -f deploy/docker-compose.yml logs engine
docker compose -f deploy/docker-compose.yml logs nats
```

Con `SCHED_WARMUP=on` (por defecto) la réplica tampoco está lista hasta que termina de calentar la JVM: tras
cargar el catálogo tarda entre 10 y 60 s más en pasar a `healthy` (la imagen declara `--start-period=90s` para
que ese tiempo no cuente como fallos). Lo ve en el log (`calentamiento iniciado` / `calentamiento terminado`)
y en la métrica `sched_warmup_duration_seconds` (`-1` mientras dura). Si el calentamiento falla con un error, la réplica queda
lista igualmente y `sched_warmup_failed` vale `1`: mira el log (`el calentamiento falló y se omite`). Para saltarlo en desarrollo:
`SCHED_WARMUP=off`.

Lo habitual es que NATS no esté arriba todavía. El motor se reinicia solo (`restart:
unless-stopped`) y se recupera cuando NATS responde.

### Traefik responde `404` o `Bad Gateway`

Ninguna réplica está `healthy` todavía (ver el punto anterior). El panel de Traefik está
desactivado por seguridad; para ver qué tiene registrado, usa `docker compose … logs lb`.

### Traefik responde `429` o `413`

Es el límite por IP (`RATE_LIMIT_AVERAGE` y `RATE_LIMIT_BURST` en `deploy/.env`), el de solicitudes
simultáneas (`INFLIGHT_MAX`) o el de cuerpo (`MAX_BODY_BYTES`). Con el despliegue local todas las
solicitudes llegan desde la misma IP, así que una prueba de carga las alcanza enseguida.

### `docker compose` dice `falta deploy/.env`

Ejecuta `deploy/setup-dev.sh`: genera los certificados, las llaves del token y las contraseñas de NATS (`NATS_INGEST_PASSWORD` y `NATS_QUERY_PASSWORD`).
Si viene de una versión anterior, con una sola contraseña (`NATS_ENGINE_PASSWORD`), el mismo script actualiza tu `deploy/.env` sin
borrar nada: después ejecuta `docker compose -f deploy/docker-compose.yml up -d --force-recreate`.

### Traefik no descubre los contenedores

Traefik ya no toca el socket de Docker (`/var/run/docker.sock`): le pregunta a un proxy de solo lectura,
`docker-socket-proxy`, que es el único que monta el socket. Si Traefik no ve las réplicas:

- Mira que el proxy esté sano: `docker compose -f deploy/docker-compose.yml ps docker-socket-proxy` (debe decir `healthy`) y
  `... logs docker-socket-proxy`. Si no arranca, Traefik tampoco (depende de él).
- En Docker Desktop (Windows y macOS) el socket que ve el proxy es el de la máquina virtual de Docker; suele funcionar tal cual,
  pero no está probado. Si el proxy no logra abrirlo, ajusta el volumen de `docker-socket-proxy` (no el de `lb`).
- Con Docker *rootless* o Podman la ruta del socket es otra: cámbiala en el volumen de `docker-socket-proxy`
  en [`deploy/docker-compose.yml`](../deploy/docker-compose.yml).

### Quiero empezar de cero

El historial de NATS se guarda en un volumen y sobrevive a `down`. Para borrarlo:

```sh
docker compose -f deploy/docker-compose.yml down -v
```

### Cambié el código y Docker sigue corriendo lo viejo

Hay que reconstruir la imagen:

```sh
docker compose -f deploy/docker-compose.yml up -d --build
docker compose -f deploy/docker-compose.yml build simulator   # si cambiaste el simulador
```

## Pruebas de carga y observación

### `bench/run-pico.sh` dice `error: el puerto … ya está en uso`

El script revisa, antes de levantar nada, que estén libres los puertos que va a publicar (`18080`, y con
`OBSERVE=1` / `K6_DASHBOARD=1` también `3000`, `9090` y `5665`). Casi siempre el culpable es el despliegue de
`deploy/` con el perfil `observability` (usa `9090` y `8080`) u otro programa en el `3000`. Apágalo o elige otro
puerto con la variable que indica el mensaje (`GRAFANA_PORT`, `PROMETHEUS_PORT`, `K6_DASHBOARD_PORT`). Detalle en
[Puertos ocupados, detener y limpiar](../bench/README.md#puertos-ocupados-detener-y-limpiar).

### Grafana no abre o el tablero está vacío

- **No abre:** mira qué puerto usaste (`GRAFANA_PORT`; por defecto `3000`) y que el contenedor esté `Up`
  (`docker ps | grep grafana`). Si quedó en `Created`, su puerto estaba ocupado.
- **Pide contraseña y no entra:** el usuario es `admin` y la contraseña es `GRAFANA_ADMIN_PASSWORD` de `deploy/.env`
  (`grep GRAFANA_ADMIN_PASSWORD deploy/.env`).
- **Paneles sin datos:** los de tráfico solo tienen datos mientras alguien consulta el motor. En `run-pico.sh` cada
  paso levanta todo de cero, así que entre pasos la gráfica se queda vacía unos segundos.

### Quedaron contenedores de una prueba de carga

Si cerraste la terminal de golpe, la siguiente corrida de `run-pico.sh` los borra sola. Para hacerlo a mano:

```sh
docker compose -f bench/docker-compose.pico.yml -f bench/docker-compose.observe.yml --profile r3 down -v --remove-orphans
```
