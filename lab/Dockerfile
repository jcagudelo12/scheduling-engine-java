# Imagen del laboratorio de pruebas (ver lab/README.md y docs/adr/0012-laboratorio-de-pruebas.md).
# Trae lo que necesitan la página y bench/run-pico.sh, para que en tu máquina solo haga falta Docker:
#   - Python 3 + Streamlit (la página) y pytest (las pruebas), en versiones fijas (requirements.txt)
#   - JDK 25 (para ./mvnw y el simulador de institución)
#   - cliente de Docker + plugin Compose (hablan con el Docker de tu máquina por el socket; ver el ADR: seguridad)
#   - curl, openssl, procps (free), util-linux (taskset): los usa run-pico.sh
#   - git: el simulador anota la versión (git describe) en metadata.json de cada experimento
# El código de la página NO se copia a la imagen: se lee del repositorio montado, así que cambiar lab/*.py
# no obliga a reconstruir. Construye con lab/start.sh (pasa tu UID y GID) o con docker compose (ver lab/docker-compose.yml).

# Cliente de Docker y plugin Compose: se copian de la imagen oficial, que ya los trae con versión fija.
FROM docker:29.10.1-cli@sha256:960ff7847fdf81be967b26b92fb38d89a2c887452d9c4e235e82b39737183967 AS dockercli

FROM eclipse-temurin:25.0.5.1_2-jdk-noble@sha256:0538ad255ad3893e3598b0b46f0314ae258481d483428c28f0ec3743602ac210

COPY --from=dockercli /usr/local/bin/docker /usr/local/bin/docker
COPY --from=dockercli /usr/local/libexec/docker/cli-plugins/docker-compose /usr/local/libexec/docker/cli-plugins/docker-compose

RUN apt-get update \
    && apt-get install -y --no-install-recommends python3 python3-venv curl openssl procps util-linux ca-certificates git \
    && rm -rf /var/lib/apt/lists/*

COPY requirements.txt /tmp/requirements.txt
RUN python3 -m venv /opt/venv \
    && /opt/venv/bin/pip install --no-cache-dir -r /tmp/requirements.txt \
    && rm /tmp/requirements.txt

# Usuario sin privilegios con el MISMO UID y GID que el tuyo en el host: así los archivos que la página escriba en
# el repositorio (datos, resultados, target/ de Maven) te pertenecen a ti y no a root.
ARG UID=1000
ARG GID=1000
RUN (getent passwd "$UID" | cut -d: -f1 | xargs -r userdel -r 2>/dev/null || true) \
    && (getent group "$GID" >/dev/null || groupadd -g "$GID" lab) \
    && useradd -m -u "$UID" -g "$GID" -s /bin/bash lab \
    && mkdir -p /home/lab/.m2 && chown -R "$UID:$GID" /home/lab \
    && chmod -R a+rwX /home/lab

ENV HOME=/home/lab \
    PATH=/opt/venv/bin:$PATH \
    PYTHONUNBUFFERED=1 \
    PYTHONDONTWRITEBYTECODE=1 \
    MAVEN_ARGS=-B
USER lab
WORKDIR /home/lab
EXPOSE 8090
