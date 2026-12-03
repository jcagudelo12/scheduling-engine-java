# Laboratorio de pruebas

Una **página web local** para configurar un escenario de prueba (por ejemplo, cuántos estudiantes hay en cada
semestre), lanzar la prueba de carga del motor y **verla en vivo** (Grafana, panel de k6, registro) sin escribir
comandos largos. Por qué existe y qué se descartó: [ADR 0012](../docs/adr/0012-laboratorio-de-pruebas.md).

> **Dos advertencias antes de empezar**
>
> 1. **Las cifras del laboratorio no son las oficiales.** La página, Grafana y el panel de k6 gastan CPU en la misma
>    máquina que la prueba. Úselo para explorar y demostrar; las cifras que se publican se miden con
>    `bench/run-pico.sh` sin observadores ([bench/README.md](../bench/README.md#seguir-una-prueba-en-vivo)).
> 2. **Solo para su máquina de desarrollo.** Para lanzar contenedores, el laboratorio recibe el
>    [socket de Docker](../docs/conceptos-base.md#socket-de-docker), y quien lo controla controla toda la máquina.
>    Escucha solo en `127.0.0.1`. **Nunca lo despliegue en un servidor.**

Fase actual: **1** (pestañas *Escenario* y *Prueba de carga*). El experimento de la tesis, el historial y la demo
llegarán en las fases 2 y 3 (ver el ADR).

## Qué necesita

**Solo Docker** (con Compose v2) en **Linux**. No hace falta instalar Java, Python ni nada más: todo viene en la
imagen del laboratorio. Su usuario debe poder usar Docker sin `sudo` (ver el [README](../README.md#requisitos-previos)).

Docker Desktop (Windows y macOS): **no está probado**, ver [más abajo](#docker-desktop-windows-y-macos).

## Arrancarlo

Desde la **raíz del repositorio**:

```sh
lab/start.sh
```

La primera vez tarda unos minutos (construye la imagen del laboratorio y, si falta, la del motor
`sched-engine-java:dev`). Cuando termine, abra **<http://127.0.0.1:8090>**. Escriba `127.0.0.1` y no `localhost`:
así el navegador comparte la sesión de Grafana con la página (ver [Grafana](#grafana-dentro-de-la-página)).

Otros comandos: `lab/start.sh stop` (apagarlo), `lab/start.sh logs` (ver su registro), `lab/start.sh build` (reconstruir
la imagen).

### El mismo arranque, a mano, con `docker compose`

`lab/start.sh` solo rellena cuatro variables que el compose necesita. A mano, desde la raíz del repositorio:

```sh
docker build -t sched-engine-java:dev .          # solo si aún no existe la imagen del motor
REPO_DIR="$PWD" HOST_UID=$(id -u) HOST_GID=$(id -g) DOCKER_GID=$(stat -c %g /var/run/docker.sock) \
  docker compose -f lab/docker-compose.yml up -d --build
```

| Variable | Para qué |
|---|---|
| `REPO_DIR` | Ruta **absoluta** del repositorio. Se monta en el contenedor **en la misma ruta** que tiene en su máquina: los archivos de Compose que lanza el laboratorio llevan rutas que resuelve el Docker de su máquina, y si la ruta fuera otra no encontraría nada |
| `HOST_UID`, `HOST_GID` | Su usuario. Así los archivos que el laboratorio escribe en el repositorio (datos, resultados, `target/`) le pertenecen a usted y no a `root` |
| `DOCKER_GID` | Grupo dueño del socket de Docker. El contenedor entra a ese grupo para poder usar Docker sin ser `root` |

## Qué hace cada pestaña

### 1. Escenario

Un **escenario** son los datos de la prueba: el catálogo (asignaturas y grupos) y los estudiantes que piden horarios.

1. Elija **programas** y **semestres**.
2. En la **tabla de estudiantes por semestre**, edite los números (el total es la suma). Cada campo del formulario
   tiene un signo de interrogación con su explicación.
3. Ajuste preferencias «evitar», estudiantes regulares, grupos llenos al inicio, cupos, tope de créditos y semilla.
4. Pulse **Generar escenario**. Aparece una **vista previa**: asignaturas, grupos, estudiantes, gráfica de estudiantes
   por semestre, materias por estudiante y porcentaje de grupos llenos.

Con la misma configuración y la misma semilla sale exactamente lo mismo. Los datos se guardan en
`bench/lab-runs/scenarios/<id>/` junto con la configuración (`lab.json`).

Por debajo se usa [`bench/generate_scenario.py`](../bench/README.md#generar-un-escenario-propio): sin opciones nuevas
genera el escenario ITM de siempre, idéntico byte a byte.

### 2. Prueba de carga

1. Elija el **escenario** (uno generado, o el ITM por defecto).
2. Defina los **pasos**: cada fila es una prueba completa con *réplicas* (1 o 3 copias del motor) y *tasa pico*
   (solicitudes por segundo). Empiece con tasas bajas: las altas saturan su máquina.
3. Defina **rampa** (subida), **meseta** (donde se mide) y **descenso**, el porcentaje de `/alternatives` y si hay
   **ráfaga de cupos** (grupos populares que se van llenando durante la meseta).
4. Pulse **Arrancar la prueba**. La página comprueba antes que Docker responda, que exista la imagen del motor y que los
   puertos estén libres.

Mientras corre ve:

- el **estado y el registro en vivo** (se actualiza cada 2 segundos);
- el **tablero de Grafana** «Motor de horarios» dentro de la página, y un botón para abrirlo en otra pestaña;
- un botón al **panel web de k6** (solo existe mientras k6 genera la carga);
- el botón **Detener la prueba**: envía Ctrl+C al script, que apaga todos los contenedores de la prueba, y la página
  confirma que no queda ninguno.

Al terminar aparece la **tabla de resultados por paso** (p50, p95 y p99 en milisegundos, solicitudes, errores, CPU),
un botón para **descargar el reporte HTML de k6** y, en un desplegable, el informe completo de
[`bench/report_pico.py`](../bench/README.md). Las corridas anteriores se pueden consultar en la misma pestaña.

Solo puede haber **una prueba a la vez**.

#### Grafana dentro de la página

Grafana nunca permite acceso anónimo. La primera vez, el recuadro muestra su pantalla de inicio de sesión: escriba
usuario `admin` y la contraseña (`GRAFANA_ADMIN_PASSWORD` de `deploy/.env`; la página la muestra en el desplegable
«Contraseña de Grafana»). El navegador recuerda la sesión. Si el recuadro no carga, use el botón «Abrir Grafana en otra
pestaña». Detalles:

- Grafana se apaga y vuelve a levantar en **cada paso**, así que entre pasos el recuadro puede quedar vacío unos segundos.
- Si abrió la página como `localhost` en lugar de `127.0.0.1`, el navegador no comparte la sesión con Grafana: use
  `127.0.0.1`.

## Detenerlo

- **Una prueba:** botón *Detener la prueba* (o espere a que termine).
- **El laboratorio:** `lab/start.sh stop`. Los datos de `bench/lab-runs/` se conservan; para borrarlos, elimine esa carpeta.
- **Comprobar que no queda nada** de una prueba: `docker ps -a --filter name=bench-pico --filter name=obs-` no debe mostrar nada.

## Problemas comunes

| Síntoma | Causa y solución |
|---|---|
| `lab/start.sh` dice que no puede hablar con Docker | Docker no está en marcha o su usuario no está en el grupo `docker` ([README](../README.md#requisitos-previos)) |
| «El puerto 3000 (Grafana) ya está en uso» | Otro programa (o el despliegue de `deploy/` con observabilidad) usa ese puerto: apáguelo. Ver [bench/README.md](../bench/README.md#puertos-ocupados-detener-y-limpiar) |
| «Falta la imagen sched-engine-java:dev» | `docker build -t sched-engine-java:dev .` en la raíz (`lab/start.sh` lo hace solo) |
| Los contenedores de la prueba no arrancan y su máquina tiene menos de 16 hilos | La distribución de núcleos está pensada para 16. Ajuste los núcleos en «Avanzado» (ver [Ajustar los núcleos](../bench/README.md#ajustar-los-núcleos-a-tu-máquina)) |
| El recuadro de Grafana pide usuario | Es lo esperado la primera vez (ver [arriba](#grafana-dentro-de-la-página)) |
| La página se queda en «preparando» varios minutos | La primera vez se compila el simulador y Maven descarga dependencias (se guardan en el volumen `sched-lab_maven-cache`). Mire el registro en vivo |
| `permission denied` al hablar con Docker dentro del laboratorio | `DOCKER_GID` no coincide con el grupo del socket: arranque con `lab/start.sh`, que lo detecta |
| Quedaron contenedores de una prueba | `docker compose -f bench/docker-compose.pico.yml -f bench/docker-compose.observe.yml --profile r3 down -v --remove-orphans` |

## Docker Desktop (Windows y macOS)

**Probado solo en Linux.** En Docker Desktop se esperan estas limitaciones:

- El laboratorio usa `network_mode: host` para que `127.0.0.1` dentro del contenedor sea el de su máquina (así
  `run-pico.sh` ve el balanceador y los puertos de Grafana y k6). En Docker Desktop, «host» es la máquina virtual de
  Docker, no su Windows o macOS, así que la página y los enlaces no quedarían en `127.0.0.1` de su equipo.
- La ruta del repositorio (`REPO_DIR`) debe existir igual en la máquina virtual de Docker; en Windows (`C:\...`) no hay
  una ruta que sirva a la vez para el contenedor y para el demonio.
- `taskset`, `cpuset` y la distribución de núcleos de `run-pico.sh` son de Linux (ver [bench/README.md](../bench/README.md)).
- `lab/start.sh` es un script de bash (en Windows requiere WSL2).

Si necesita probarlo en Windows o macOS, lo más viable es **WSL2 con Docker dentro de la distribución Linux** (ahí
sí es Linux). Si lo prueba y funciona, documéntelo aquí.

## Cómo está hecho

| Archivo | Qué hace |
|---|---|
| `app.py` | La página (Streamlit): solo dibuja formularios, tablas y gráficas |
| `scenarios.py` | Pestaña Escenario: validar, generar (usa `bench/generate_scenario.py`), guardar y listar escenarios |
| `runner.py` | Pestaña Prueba de carga: lanza `bench/run-pico.sh` en su propio grupo de procesos, lo vigila, lo detiene y limpia |
| `results.py` | Tabla de resultados por paso (mismas definiciones que `bench/report_pico.py`) |
| `paths.py` | Rutas (todo lo generado va a `bench/lab-runs/`, ignorado por git) |
| `smoke.py` | Prueba de humo real contra Docker (ver abajo) |
| `Dockerfile`, `docker-compose.yml`, `start.sh`, `requirements.txt` | La imagen (Python, JDK 25, cliente de Docker, versiones fijas), cómo se arranca y sus dependencias |
| `tests/` | Pruebas con pytest |

El código de la página **no se copia a la imagen**: el contenedor lee `lab/` del repositorio montado. Cambiar un `.py`
y recargar la página basta; solo hay que reconstruir si cambia `Dockerfile` o `requirements.txt`.

## Probarlo

Con el laboratorio arrancado:

```sh
docker exec sched-lab python -m pytest lab/tests bench/tests    # pruebas (segundos)
docker exec sched-lab python lab/smoke.py                       # prueba de humo REAL (varios minutos)
```

`lab/smoke.py` genera un escenario pequeño con estudiantes por semestre propios, lanza una prueba corta con Grafana y
el panel de k6, comprueba que responden y que termina con la tabla de resultados, y después lanza otra que **detiene a
la mitad** comprobando que no quedan contenedores. No lance una prueba mientras corre otra.
