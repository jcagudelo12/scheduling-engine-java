# Imagen única del motor; SCHED_ROLE decide si la instancia hace ingesta, consultas o ambas.
#   docker build -t sched-engine-java .
# Imagen del simulador de institución (herramienta de desarrollo, ver docs/simulador.md):
#   docker build --target simulator -t sched-simulator-java .
# Imagen del SDK de integración, el agente que instala la universidad (ver sdk/README.md):
#   docker build --target sdk -t sched-sdk-java .
# Imágenes base fijadas por versión EXACTA y por huella (digest): la misma construcción da siempre la misma base, y Dependabot sigue
# proponiendo las versiones nuevas (mira la etiqueta; la huella se actualiza con ella). La del JRE debe ser igual a la del JDK de lab/Dockerfile.
# Maven no publica etiquetas con el parche del JDK ("3.9.16-eclipse-temurin-25"); la huella fija el contenido exacto. Solo Java LTS (25).
# Dependencias de Maven: se resuelven primero, con SOLO los pom (sin el código), para que queden en una capa que solo se
# invalida cuando cambia un pom. Los tres compiladores de abajo parten de esta capa: cambiar una clase no vuelve a bajar
# nada. Si agrega un módulo a pom.xml, agregue aquí su "COPY <módulo>/pom.xml" (si falta, el build falla al leer el reactor).
# Nota: dependency:go-offline no baja los ejecutables que usa el plugin de protobuf al generar el código (protoc y
# protoc-gen-grpc-java, programas nativos según la arquitectura). Por eso el último RUN de esta etapa los baja a mano, con
# reintentos (Maven Central a veces responde "absent" por un fallo pasajero) y dejándolos en la capa cacheada: así los
# compiladores de abajo no los descargan. Las versiones se leen del pom.xml (protobuf.version y grpc.version) con sed, sin repetirlas y sin
# usar la red (help:evaluate necesitaría bajar un plugin más, y si fallaba se tragaba el error).
FROM maven:3.9.16-eclipse-temurin-25@sha256:93b8a14ea2f412782e4e842651273b4d903e35cc496284f178fbbe2d67d00976 AS deps
WORKDIR /app
COPY pom.xml ./
COPY .mvn .mvn
COPY domain/pom.xml domain/
COPY solver/pom.xml solver/
COPY application/pom.xml application/
COPY proto/pom.xml proto/
COPY adapters/in-memory/pom.xml adapters/in-memory/
COPY adapters/grpc-catalog/pom.xml adapters/grpc-catalog/
COPY adapters/grpc-events/pom.xml adapters/grpc-events/
COPY adapters/nats-bus/pom.xml adapters/nats-bus/
COPY adapters/gateway-http/pom.xml adapters/gateway-http/
COPY server/pom.xml server/
COPY simulation/pom.xml simulation/
COPY sdk/pom.xml sdk/
COPY benchmarks/pom.xml benchmarks/
COPY quality/pom.xml quality/
RUN mvn -q -B dependency:go-offline
RUN set -eu; \
    case "$(uname -m)" in \
        x86_64) classifier=linux-x86_64 ;; \
        aarch64) classifier=linux-aarch_64 ;; \
        *) echo "Arquitectura no soportada para protoc: $(uname -m)" >&2; exit 1 ;; \
    esac; \
    protobuf_version="$(sed -n 's:.*<protobuf\.version>\(.*\)</protobuf\.version>.*:\1:p' pom.xml)"; \
    grpc_version="$(sed -n 's:.*<grpc\.version>\(.*\)</grpc\.version>.*:\1:p' pom.xml)"; \
    if [ -z "$protobuf_version" ] || [ -z "$grpc_version" ]; then echo "No se encontraron protobuf.version o grpc.version en pom.xml" >&2; exit 1; fi; \
    for artifact in "com.google.protobuf:protoc:${protobuf_version}" "io.grpc:protoc-gen-grpc-java:${grpc_version}"; do \
        attempt=1; \
        until mvn -B -U --no-transfer-progress dependency:get -Dartifact="${artifact}:exe:${classifier}"; do \
            if [ "$attempt" -ge 5 ]; then echo "No se pudo descargar ${artifact}" >&2; exit 1; fi; \
            echo "Reintento ${attempt} de ${artifact} en $((attempt * 10)) s" >&2; \
            sleep $((attempt * 10)); \
            attempt=$((attempt + 1)); \
        done; \
    done

FROM deps AS builder
COPY . .
RUN mvn -q -B package -DskipTests -pl server -am

FROM deps AS simulator-builder
COPY . .
RUN mvn -q -B package -DskipTests -pl simulation -am

FROM eclipse-temurin:25.0.5.1_2-jre@sha256:daac5882d913911e9e6a8636545b89fa774963a97a2f18f57825d288246ff15a AS simulator
RUN useradd --system --no-create-home sched
WORKDIR /app
COPY --from=simulator-builder /app/simulation/target/sched-simulation.jar /app/sched-simulation.jar
# El escenario por defecto se busca en simulation/fixtures/sample.json, relativo a /app.
COPY simulation/fixtures /app/simulation/fixtures
USER sched
ENTRYPOINT ["java", "--enable-native-access=ALL-UNNAMED", "-jar", "/app/sched-simulation.jar"]

FROM deps AS sdk-builder
COPY . .
RUN mvn -q -B package -DskipTests -pl sdk -am

FROM eclipse-temurin:25.0.5.1_2-jre@sha256:daac5882d913911e9e6a8636545b89fa774963a97a2f18f57825d288246ff15a AS sdk
RUN useradd --system --no-create-home sched \
    && mkdir -p /var/lib/sched-sdk && chown sched /var/lib/sched-sdk
COPY --from=sdk-builder /app/sdk/target/sched-sdk.jar /app/sched-sdk.jar
# Controladores JDBC que NO van dentro del jar por su licencia (MySQL, MariaDB, Oracle; ADR 0018): jar originales sin modificar,
# cada uno con el texto de su licencia (LICENSE-*.txt), más LEEME.txt. La universidad puede borrar los de las bases que no usa:
# basta una imagen derivada (FROM esta imagen + RUN rm /app/drivers/<jar>) o no montar/copiar esa carpeta. PostgreSQL y SQL Server
# ya van dentro de sched-sdk.jar.
COPY --from=sdk-builder /app/sdk/target/drivers /app/drivers
# El estado (último seq confirmado) va en un volumen. Las claves y direcciones llegan por variables de entorno
# (SDK_*): nunca se guardan en la imagen.
ENV SDK_ESTADO=/var/lib/sched-sdk/estado.json
# 9464: métricas para Prometheus (GET /metrics, SDK_METRICAS_PUERTO); no debe publicarse fuera de la red interna.
EXPOSE 9464
VOLUME /var/lib/sched-sdk
USER sched
# Se arranca con -cp (no -jar) para que /app/drivers/* entre en el classpath; --enable-native-access sustituye al atributo del
# manifiesto, que solo se lee con -jar.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "--enable-native-access=ALL-UNNAMED", "-cp", "/app/sched-sdk.jar:/app/drivers/*", "sched.sdk.Main"]

# Llaves desechables SOLO para el entrenamiento de la caché AOT (ver el final): se crean aquí, se montan durante un único
# RUN del build y no quedan en ninguna capa de la imagen final. No son las de ningún servicio real.
FROM maven:3.9.16-eclipse-temurin-25@sha256:93b8a14ea2f412782e4e842651273b4d903e35cc496284f178fbbe2d67d00976 AS aot-keys
RUN mkdir -p /aot-keys/public \
    && openssl genpkey -algorithm ED25519 -out /aot-keys/private.pem \
    && openssl pkey -in /aot-keys/private.pem -pubout -out /aot-keys/public/aot-training.pem \
    && chmod -R a+rX /aot-keys && chmod 644 /aot-keys/private.pem

# La imagen del motor va al final: es la que se construye cuando no se indica --target.
FROM eclipse-temurin:25.0.5.1_2-jre@sha256:daac5882d913911e9e6a8636545b89fa774963a97a2f18f57825d288246ff15a
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system --no-create-home sched
WORKDIR /app
# Caché AOT de la JVM (JDK 25, Project Leyden; ADR 0015). 1) Se extrae el jar de Spring Boot: la caché exige el mismo
# classpath al entrenar y al ejecutar, y el jar "anidado" no lo da estable. Queda /app/sched-server-exec.jar + /app/lib/*.jar.
RUN --mount=type=bind,from=builder,source=/app/server/target,target=/build \
    java -Djarmode=tools -jar /build/sched-server-exec.jar extract --destination /app
# 2) Entrenamiento (una vez, al construir): la aplicación arranca en modo SCHED_AOT_TRAINING=on (sin NATS, catálogo inventado:
# AotTraining.java), recorre el calentamiento y las rutas HTTP y sale sola; la JVM escribe /app/app.aot con las clases
# cargadas y enlazadas y los perfiles de los métodos calientes (JEP 483, 514 y 515). Se hace en ESTA imagen base, no en la
# del compilador: la caché solo vale para la misma JVM exacta. Las opciones de la JVM deben ser las mismas que las del
# ENTRYPOINT (recolector y límite de heap). Si el entrenamiento falla, el build falla (no se publica una imagen sin caché
# sin que se note). -Xmx: sin él, el heap saldría del RAM de la máquina del build y cambiaría la codificación de punteros.
# Corre como "sched" (sin root): solo necesita escribir app.aot en /app (por eso el chown de la carpeta, no de los jars).
RUN chown sched /app
USER sched
RUN --mount=type=bind,from=aot-keys,source=/aot-keys,target=/aot-keys \
    SCHED_AOT_TRAINING=on SCHED_AOT_TRAINING_KEY=/aot-keys/private.pem \
    SCHED_ROLE=query SCHED_AUTH=jwt SCHED_JWT_PUBLIC_KEYS=/aot-keys/public \
    SCHED_JWT_ISSUER=aot-training SCHED_JWT_AUDIENCE=aot-training \
    LOGGING_LEVEL_ROOT=warn LOGGING_LEVEL_SCHED_SERVER=info \
    java -XX:AOTCacheOutput=/app/app.aot -Xlog:aot=error -XX:+UseSerialGC -Xmx768m --enable-native-access=ALL-UNNAMED \
        -jar /app/sched-server-exec.jar \
    && test -s /app/app.aot
# 8080: HTTP de los estudiantes; 50051: gRPC de ingesta; 8081: administración y métricas
# (/actuator/health y /actuator/prometheus, sin token): no debe publicarse fuera de la red interna.
EXPOSE 8080 8081 50051
# /ready responde 200 cuando la réplica está al día Y la JVM se calentó (SCHED_WARMUP, 10-60 s con 2 núcleos: ver
# docs/inicio-rapido.md): --start-period cubre el arranque (~5 s) más ese calentamiento (SCHED_WARMUP_MAX_S, 60 s por
# defecto). Dentro del periodo los fallos no cuentan como reintentos y el primer 200 la deja "healthy" al instante.
HEALTHCHECK --interval=5s --timeout=2s --retries=3 --start-period=90s CMD curl -fsS http://localhost:8080/ready || exit 1
# La JVM usa hasta el 75 % de la memoria asignada al contenedor.
# Recolector Serial, explícito: una réplica de ~2 núcleos y heap pequeño pierde con G1 (hilos concurrentes, barreras y
# recolecciones mixtas): -12 % de CPU por solicitud y p99 en estado estable de ~6 ms contra ~18 ms a 4.000/s
# (bench/results/profile-server.md, "Por qué se desborda la latencia con token"). Con menos de 2 núcleos o menos de
# 1.792 MB la JVM ya lo elegiría sola; así no depende de los límites del contenedor. Un recolector distinto (-XX:+UseG1GC...) en
# JAVA_TOOL_OPTIONS choca con este y la JVM no arranca: para cambiarlo, redefina el ENTRYPOINT (y vuelva a entrenar la caché).
# -XX:AOTCache=/app/app.aot: arranque y calentamiento más rápidos. Si el archivo no existe o no corresponde (otra JVM, otro
# classpath, otras opciones), la JVM lo ignora con una advertencia y arranca normal. Para desactivarla sin reconstruir:
# JAVA_TOOL_OPTIONS=-XX:AOTMode=off.
# Netty (gRPC) carga librerías nativas; Java 22+ pide declararlo para no advertir.
ENTRYPOINT ["java", "-XX:AOTCache=/app/app.aot", "-XX:+UseSerialGC", "-XX:MaxRAMPercentage=75", "--enable-native-access=ALL-UNNAMED", "-jar", "/app/sched-server-exec.jar"]
