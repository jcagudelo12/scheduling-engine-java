# Laboratorio de pruebas

Una **página web local** para configurar un escenario de prueba (por ejemplo, cuántos estudiantes hay en cada
semestre), lanzar la prueba de carga del motor y **verla en vivo** (Grafana, panel de k6, registro), comparar corridas
y encender la demo del motor sin escribir comandos largos. Por qué existe y qué se descartó: [ADR 0012](../docs/adr/0012-laboratorio-de-pruebas.md).

> **Dos advertencias antes de empezar**
>
> 1. **Las cifras del laboratorio no son las oficiales.** La página, Grafana y el panel de k6 gastan CPU en la misma
>    máquina que la prueba. Úselo para explorar y demostrar; las cifras que se publican se miden con
>    `bench/run-pico.sh` sin observadores ([bench/README.md](../bench/README.md#seguir-una-prueba-en-vivo)).
> 2. **Solo para su máquina de desarrollo.** Para lanzar contenedores, el laboratorio recibe el
>    [socket de Docker](../docs/conceptos-base.md#socket-de-docker), y quien lo controla controla toda la máquina.
>    Escucha solo en `127.0.0.1`. **Nunca lo despliegue en un servidor.**
>
>    En concreto, el riesgo es este: el socket se monta con lectura y escritura (el laboratorio crea y borra
>    contenedores, así que un proxy de solo lectura no sirve), el contenedor usa la red del equipo (`network_mode: host`)
>    y la página **no pide usuario ni contraseña**. Por eso el puerto `8090` debe quedarse en `127.0.0.1`: si lo abre a
>    la red (cambiando `STREAMLIT_SERVER_ADDRESS` en `lab/docker-compose.yml`), cualquiera de esa red podría controlar su
>    máquina. Como mitigación, el contenedor corre sin capacidades de Linux (`cap_drop: ALL`) y sin poder escalar
>    privilegios (`no-new-privileges`).

Fase actual: **3** (pestañas *Escenario*, *Prueba de carga*, *Experimento*, *Historial* y *Demo*). Es la última fase
prevista (ver el ADR).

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
   Opcional: marque **«Usar materias y créditos reales del ITM»** para que las asignaturas y sus créditos salgan de
   [`bench/itm/planes.json`](../bench/itm/README.md) (36 de 37 programas validados; una ingeniería y su tecnología con la
   misma malla cuentan una vez, 31 programas en total). Los grupos, horarios, cupos y estudiantes siguen siendo
   sintéticos. «Programas» elige los primeros N (máx. 31) y «Semestres» limita los niveles (máx. 10); el tope de
   créditos sube solo si hace falta. La vista previa muestra el origen y la fecha de `planes.json`. Con las materias
   reales se habilita **«Con jornada y sede (más realista)»**: los grupos llevan jornada (mañana, tarde, noche) y sede,
   con horarios dentro de su jornada, y cada estudiante pide solo lo de su jornada y su sede (70 % con jornada y sede,
   10 % con franjas permitidas, 20 % sin filtro). Así ve unas decenas de grupos y no los ~100 de una materia compartida.
   Sin la casilla queda el escenario «de estrés» de siempre. La vista previa muestra los candidatos por solicitud.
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

Solo puede haber **una prueba a la vez**, y **tampoco** mientras corre un experimento (pestaña 3) ni con la demo encendida (pestaña 5).

#### Grafana dentro de la página

Grafana nunca permite acceso anónimo. La primera vez, el recuadro muestra su pantalla de inicio de sesión: escriba
usuario `admin` y la contraseña (`GRAFANA_ADMIN_PASSWORD` de `deploy/.env`; la página la muestra en el desplegable
«Contraseña de Grafana»). El navegador recuerda la sesión. Si el recuadro no carga, use el botón «Abrir Grafana en otra
pestaña». Detalles:

- Grafana se apaga y vuelve a levantar en **cada paso**, así que entre pasos el recuadro puede quedar vacío unos segundos.
- Si abrió la página como `localhost` en lugar de `127.0.0.1`, el navegador no comparte la sesión con Grafana: use
  `127.0.0.1`.

### 3. Experimento

Es el **experimento de la tesis**: se simula un grupo de estudiantes que se matriculan y se compara el **flujo A
(reactivo)**, donde cada uno prueba grupos a mano y la plataforma le rechaza los que chocan o se llenaron, con el **flujo
B (asistido)**, donde antes de enviar nada le pide al motor combinaciones válidas. Los mismos estudiantes, grupos y cupos
pasan por las dos formas. Debajo se usa el comando `experiment` del simulador
([docs/simulador.md](../docs/simulador.md#experimento-pareado-reactivo-frente-a-asistido)).

**Paso a paso**

1. Abra la pestaña **3. Experimento**. El desplegable «¿Qué significa cada cosa?» explica A, B, T_total, R_traslape,
   R_cupo, R_total, semilla y modo de tiempo.
2. Elija la **configuración base**. Lista los JSON de `simulation/experiments/`; `calibrated.json` es la de la tesis.
3. Elija el número de **perfiles** (estudiantes; la tesis usa 500) y la **semilla** (la tesis usa 42).
4. Elija el **modo de tiempo**:
   - `zero` (por defecto aquí): el tiempo que tarda el motor en buscar no cuenta. Es **reproducible**: la misma
     configuración da los mismos resultados bit a bit, en cualquier máquina.
   - `measured`: se suma el tiempo real del solver en su máquina. Es lo que usa la tesis, pero el resultado cambia un
     poco entre corridas y la CPU ocupada (la propia página, por ejemplo) lo altera.
5. Marque o no el **análisis estadístico** (normalidad, Wilcoxon o t, intervalos de confianza, potencia).
6. (Opcional) Abra **«Variante: distribución de semestres»** y active el interruptor. Aparece una tabla con la
   distribución calibrada (la de la consulta del ITM) y una columna editable de pesos; una gráfica compara calibrada
   frente a variante. Ver [la variante](#la-variante-de-semestres).
7. Pulse **Lanzar el experimento**. La página guarda la configuración usada en
   `bench/lab-runs/experiments/<id>/config.json` y lanza el simulador en segundo plano.

**Mientras corre** ve una barra con los perfiles procesados y el **tiempo restante estimado**, y el registro. Cada
estudiante se simula dos veces: primero todos en A y luego todos en B, por eso la barra tiene dos tramos. El botón
**Detener el experimento** corta la simulación, borra lo que haya quedado a medias y confirma que no quedan procesos.

**Al terminar** ve:

- un **resumen por condición** (media, mediana, % de estudiantes con R_total > 0) y la **diferencia A − B**;
- las **pruebas estadísticas** si pidió el análisis, en lenguaje sencillo (reducción del tiempo, rechazos, condición de
  diseño, validez, potencia) y el `analysis.md` completo en un desplegable;
- **gráficas**: distribución de T_total y de R_total por condición, y T_total y R_total medios por semestre;
- una **comparación con los resultados oficiales** de la tesis (`simulation/experiments/resultados/`);
- **descargas**: `results.csv`, `analysis.md`, la configuración usada y `metadata.json`.

Las corridas anteriores aparecen en una lista (con su estado y el aviso de variante) para volver a verlas.

**Una sola corrida a la vez, y no junto a una prueba de carga.** El experimento usa un núcleo al 100 % y, en modo
`measured`, suma tiempo real del solver: una prueba de carga lo falsearía. Y al revés, el experimento le quitaría CPU
a la prueba de carga. Por eso la página no deja lanzar uno mientras corre el otro (en ninguna de las dos direcciones).

La primera vez, si el jar del simulador no existe o es más viejo que el código, se compila antes (en el registro
aparece «Compilando el simulador»; necesita red para bajar las dependencias de Maven la primera vez).

#### La variante de semestres

Por defecto los estudiantes se reparten en semestres como en la consulta real (tabla A4: 1-2 el 21,5 %, 3-4 el
13,3 %, 5-6 el 14,8 % y 7 o más el 50,4 %). La variante permite preguntar «¿y si hubiera muchos más estudiantes de
primeros semestres?».

- Es **opcional y está desactivada por defecto**: sin ella el experimento es idéntico al de la tesis.
- Los pesos son **relativos** (no hace falta que sumen 100). Un semestre con peso 0 no tendrá estudiantes.
- La corrida queda **marcada como variante** en todas partes: aviso «VARIANTE — no son resultados de la tesis» en el
  formulario, en los resultados y en la lista de corridas, y `"variant"` en `metadata.json`.
- Aunque deje la tabla igual que la calibrada, la corrida cuenta como variante: usa otro camino del azar y sus números
  no coinciden con los oficiales (la distribución sí es la misma).
- Los resultados oficiales de `simulation/experiments/resultados/` no se tocan nunca: el laboratorio escribe solo en
  `bench/lab-runs/experiments/`.

### 4. Historial

Junta **todas las corridas** de las pestañas 2 y 3 en una sola tabla, para encontrarlas, compararlas y limpiar.

- **La tabla** muestra, de la más nueva a la más vieja: el tipo (prueba de carga o experimento), el identificador, la
  fecha, el estado, un resumen de la configuración (en las pruebas de carga, los pasos como `1×1000, 3×8000` y la
  meseta; en los experimentos, perfiles, semilla y modo de tiempo) y el **resultado principal** (en las pruebas de
  carga, el peor p99 y si todos los pasos cumplen E2; en los experimentos, el T_total medio de A y de B y cuánto baja).
  Los experimentos con distribución de semestres propia llevan la marca **VARIANTE**. Se puede filtrar por tipo y por
  estado; por defecto se ven solo las **terminadas**.
- **Notas.** En «Poner una nota a una corrida» puede escribir una frase (hasta 200 caracteres, solo texto) para
  reconocerla después, por ejemplo «sin Grafana, 3 réplicas». Se guarda en un archivo `note.txt` dentro de la carpeta de
  la corrida; no se toca nada más de ella.
- **Comparar pruebas de carga.** Elija de 2 a 5 pruebas terminadas. Verá una tabla con **un paso por fila** (alineados por
  réplicas y tasa pico: si una corrida no hizo ese paso, sale vacío) con p50, p95, p99, errores, solicitudes
  descartadas, CPU y si cumple E2; una **gráfica del p99 por paso**; y una tabla con **solo lo que cambia** entre las
  configuraciones. La página avisa si las corridas usaron escenarios distintos o si tenían Grafana o el panel de k6
  encendidos (esas cifras no son oficiales). La casilla «Incluir la medición oficial» está desactivada porque los
  archivos crudos de `bench/results/` mezclan repeticiones y no coinciden uno a uno con el informe publicado
  (`bench/results/report-pico.md`); se compara contra ese informe a mano.
- **Comparar experimentos.** Igual, de 2 a 5 experimentos, con la casilla «Incluir resultados oficiales de la tesis».
  La tabla trae, por corrida y métrica (T_total, R_total, R_traslape, R_cupo), la media y la mediana de A y de B y su
  diferencia A − B, junto con perfiles, semilla, modo de tiempo y si es variante; hay una gráfica del T_total medio de A y de B.
  **Cuidado al leer:** las corridas con VARIANTE no son resultados de la tesis, y comparar el modo `zero` con
  `measured` (o con la tesis, que usa `measured`) no es justo: `zero` no cuenta el tiempo del solver. La página lo avisa.
- **Descargar** la tabla de cada comparación como CSV.
- **Borrar una corrida.** Está dentro de un desplegable y exige marcar «Confirmo que quiero borrar esta corrida».
  Borra **solo la carpeta de esa corrida** en `bench/lab-runs/` y no se puede deshacer. Una corrida en marcha no se
  puede borrar (deténgala antes). Los resultados oficiales nunca se tocan.

### 5. Demo

Enciende el **cliente web de demostración** (`/app/`) con el despliegue **seguro** de `deploy/` (token, TLS y tres
réplicas del motor) con un botón, y le da un token para pegar. Por debajo usa `lab/run-demo.sh`, que hace lo que
[inicio-rapido.md](../docs/inicio-rapido.md#cliente-de-demostración) describe a mano.

**Paso a paso**

1. Abra la pestaña **5. Demo** y pulse **Encender la demo**. El script:
   1. crea los certificados, llaves y `deploy/.env` de desarrollo **solo si faltan** (nunca cambia los que ya existen);
   2. comprueba que los puertos 8080 y 50051 estén libres;
   3. levanta el motor (`docker compose` sobre `deploy/docker-compose.yml`). Si su máquina puede construir imágenes,
      reconstruye la del motor **y la del simulador** (la que carga el catálogo) cuando el código cambió;
   4. **regenera en cada arranque** el **catálogo de demostración** (`simulation/fixtures/demo.json`; tarda un segundo y
      sale siempre igual, así trae los campos nuevos si el simulador cambió) y lo carga en el motor;
   5. espera a que `http://127.0.0.1:8080/app/` responda.

   El registro se ve en vivo. **La primera vez** puede tardar varios minutos (construye imágenes); las siguientes, menos de uno.
2. Cuando el estado diga **Encendida**, genere un **token** en el formulario (estudiante `P0001` por defecto; las
   asignaturas vienen del catálogo de demostración) y cópielo con el botón del recuadro.
3. Pulse **Abrir el cliente web** (se abre en otra pestaña), **pegue el token** en el campo de arriba y pruebe:
   filtros, franjas a evitar, combinaciones y alternativas (ver [Qué probar](#qué-probar-en-el-cliente-web)).
4. **Apáguela** cuando termine (ver abajo).

**Estados:** *Apagada*, *Arrancando* (el script está trabajando), *Encendida* (todos los contenedores corren; lo dice
Docker, no solo el script) y *Con error* (falta algún servicio o el último arranque falló; el registro se muestra).

#### Qué probar en el cliente web

El cliente tiene una sección **«3. Filtros»** que descarta grupos de forma **estricta** (los que no cumplen no se usan;
con los que quedan, el motor arma solo combinaciones sin choques y con cupo):

- **Filtrar horario por**, una sola opción a la vez:
  - *Sin filtro*.
  - *Jornada*: escriba una o varias separadas por coma. En el catálogo de demostración son `mañana`, `tarde` y `noche`
    (da igual mayúsculas o minúsculas).
  - *Franjas en que puedo asistir*: marque bloques en la cuadrícula verde. Un grupo solo queda si **todas** sus clases
    caen completas dentro de lo marcado.
- **Sedes que aceptas** (opcional, se suma a lo anterior): en el catálogo de demostración son `Fraternidad`, `Robledo`,
  `Castilla` y `Prado` (con el catálogo sintético, `Sede Norte` y `Sede Centro`).

Pruebas sugeridas con el estudiante `P0001` y sus 6 asignaturas (las del ejemplo que imprime `demo-catalog`; son materias
reales del ITM, así que los nombres y créditos son los del plan de estudios, pero los grupos y horarios son inventados):

| Qué hacer | Qué debería verse |
|---|---|
| *Sin filtro* → **Ver combinaciones** | Una o varias combinaciones; cada grupo muestra su jornada y su sede |
| *Jornada* `noche` | Lo más probable: «Con los filtros elegidos, estas asignaturas no tienen ningún grupo disponible: …» |
| *Franjas* de lunes a viernes, 18:00 a 22:00 | El mismo tipo de mensaje, con las asignaturas que no tienen grupos en esas horas |
| *Sede* `Robledo` | Menos combinaciones, o «No hay ninguna combinación…» si los grupos de esa sede chocan entre sí |

Con 6 asignaturas casi cualquier filtro deja alguna sin grupos. Para ver combinaciones que **sobrevivan** a un filtro,
genere el token con solo 2 o 3 de las asignaturas del ejemplo y filtre por una jornada amplia (`mañana, tarde`). Como la
semilla es fija, el catálogo sale siempre igual; si algún resultado de la tabla no coincide, cambie de asignaturas. Las reglas completas están en [docs/api-http.md](../docs/api-http.md) y en el
[ADR 0013](../docs/adr/0013-filtros-estrictos-del-estudiante.md).

#### Sin el laboratorio: desde la consola

La demo **no necesita** que el laboratorio esté encendido: el botón solo ejecuta un script que también puede correr usted
desde la raíz del repositorio. Es además la forma de **reconstruir las imágenes** cuando cambió el código del motor
(dentro del laboratorio no se puede, ver abajo).

```bash
lab/run-demo.sh
```

Hace los mismos pasos 1 a 5 de arriba y termina con `LISTA: abra http://127.0.0.1:8080/app/ ...`. Luego genere el
token (vale 10 minutos; con otras asignaturas cambie `--courses`):

```bash
java -jar simulation/target/sched-simulation.jar token --key deploy/keys/private/dev-1.key --kid dev-1 --student P0001 --courses <las asignaturas que imprimió demo-catalog> --iss institucion-dev --aud sched-engine
```

(Si `simulation/target/sched-simulation.jar` no existe, compílelo una vez con
`./mvnw -q -pl simulation -am package -DskipTests`.) Abra `http://127.0.0.1:8080/app/`, pegue el token y, al terminar:

```bash
lab/run-demo.sh stop
```

**Cosas que conviene saber**

- **No se ve dentro de la página.** El motor envía a propósito `frame-ancestors 'none'` para que ninguna otra página lo
  pueda incrustar; por eso la demo se abre en otra pestaña.
- **Seguridad.** Los puertos quedan **solo en `127.0.0.1`** (el archivo `lab/docker-compose.demo.yml` los limita; el de
  `deploy/` los deja por defecto también en `127.0.0.1`, pero la demo lo fija igualmente aunque alguien defina `SCHED_BIND`). Las llaves y contraseñas son de **desarrollo**. **Nunca** exponga
  la demo a una red ni a internet.
- **El token vale 10 minutos** (el motor rechaza tokens más largos): si el cliente web responde 401, genere otro.
- **No a la vez que las pruebas.** Con la demo encendida (o arrancando) no se pueden lanzar pruebas de carga ni
  experimentos, y mientras corre una prueba la demo no se enciende: comparten la CPU y se falsearían las cifras.
  La página muestra «Detén la demo en la pestaña 5. Demo».
- **Dentro del laboratorio no se construyen imágenes.** El contenedor del laboratorio no trae `buildx`, así que usa la
  imagen `sched-engine-java:dev` ya construida (la misma de la prueba de carga). Si cambió el código del motor o del
  simulador, encienda la demo una vez **desde la consola** (`lab/run-demo.sh`, ver arriba): reconstruye las dos imágenes.
  Si no, el catálogo se cargaría con un simulador viejo y, por ejemplo, la jornada y la sede saldrían vacías.

#### Con la universidad simulada y el SDK

La demo normal carga un catálogo fijo (`simulation/fixtures/demo.json`) una sola vez. Para verla como funcionaría con una
universidad de verdad (las inscripciones bajan cupos en la base de datos de la universidad y el motor se entera solo, en
uno o dos segundos), encienda tres cosas **en este orden** desde la consola:

```bash
SIN_CATALOGO_DEMO=1 lab/run-demo.sh
```

```bash
university/start.sh
```

```bash
sdk/start.sh
```

`SIN_CATALOGO_DEMO=1` enciende el motor **sin** cargarle `demo.json`: el catálogo lo pone el SDK con su primera carga
(hasta entonces `/app/` no responde). El token ya no se genera en esta pestaña: lo da la universidad al hacer login
(`POST /auth/login` en <http://127.0.0.1:8070/docs>). El paso a paso para probarlo está en
[university/README.md](../university/README.md) y [sdk/README.md](../sdk/README.md). Para volver a la demo normal, apague
el SDK (`sdk/start.sh stop`) y encienda la demo sin la variable: recarga `demo.json`.

**Apagarla.** Botón **Apagar la demo** (`docker compose down`): conserva el historial del catálogo, así que la próxima vez
no hace falta recargarlo. Si algo quedó raro, el desplegable «Apagar y borrar también el historial (volúmenes)» (pide
confirmación) borra además el volumen del motor. Desde la consola: `lab/run-demo.sh stop` (o `lab/run-demo.sh stop -v`),
o `docker compose -f deploy/docker-compose.yml -f lab/docker-compose.demo.yml down`.

## Detenerlo

- **Una prueba:** botón *Detener la prueba* (o espere a que termine).
- **La demo:** botón *Apagar la demo* de la pestaña 5 (o `lab/run-demo.sh stop`). `lab/start.sh stop` apaga el
  laboratorio pero **no** la demo: apáguela antes. Comprobar: `docker compose -p sched-engine ps` no debe mostrar nada.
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
| «Detén la demo en la pestaña 5. Demo» al lanzar una prueba | La demo está encendida: apáguela en esa pestaña |
| La demo dice que el puerto 8080 o 50051 está en uso | Otro programa (¿el motor de desarrollo o `deploy/` encendido a mano?) los usa: apáguelo |
| La demo falla con «requires BuildKit» o «falta la imagen» | Dentro del laboratorio no se pueden construir imágenes: `docker build -t sched-engine-java:dev .` en su máquina |
| El cliente web responde 401 | El token vale 10 minutos: genere otro en la pestaña 5 |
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
| `experiment_tab.py` | Pestaña Experimento (Streamlit): formulario, avance en vivo, resultados y gráficas |
| `experiments.py` | Pestaña Experimento, la lógica: validar, generar la config, lanzar y detener, progreso, resúmenes y análisis |
| `run-experiment.sh` | Compila el jar si hace falta y lanza el simulador (lo usa `experiments.py`) |
| `history_tab.py`, `history.py` | Pestaña Historial: dibujo y lógica (juntar corridas, alinear pasos, diferencias, notas, borrado) |
| `demo_tab.py`, `demo.py` | Pestaña Demo: dibujo y lógica (encender y apagar, estado de Docker, token, exclusión con las pruebas) |
| `run-demo.sh`, `docker-compose.demo.yml` | Enciende la demo con `deploy/`; el segundo archivo deja los puertos solo en `127.0.0.1` |
| `paths.py` | Rutas (todo lo generado va a `bench/lab-runs/`, ignorado por git) |
| `smoke.py`, `smoke_experiment.py` | Pruebas de humo reales: la de carga contra Docker, la del experimento con el simulador (ver abajo) |
| `Dockerfile`, `docker-compose.yml`, `start.sh`, `requirements.txt` | La imagen (Python, JDK 25, cliente de Docker, versiones fijas), cómo se arranca y sus dependencias |
| `tests/` | Pruebas con pytest |

El código de la página **no se copia a la imagen**: el contenedor lee `lab/` del repositorio montado. Cambiar un `.py`
y recargar la página basta; solo hay que reconstruir si cambia `Dockerfile` o `requirements.txt`.

## Probarlo

Con el laboratorio arrancado:

```sh
docker exec sched-lab python -m pytest lab/tests bench/tests    # pruebas (segundos)
docker exec sched-lab python lab/smoke.py                       # prueba de humo REAL de la carga (varios minutos)
docker exec sched-lab python lab/smoke_experiment.py            # prueba de humo REAL del experimento (menos de un minuto)
```

`lab/smoke.py` genera un escenario pequeño con estudiantes por semestre propios, lanza una prueba corta con Grafana y
el panel de k6, comprueba que responden y que termina con la tabla de resultados, y después lanza otra que **detiene a
la mitad** comprobando que no quedan contenedores. No lance una prueba mientras corre otra.

`lab/smoke_experiment.py` lanza un experimento pequeño (30 perfiles, modo `zero`, con análisis) y comprueba que los
resultados y el análisis se leen; otro con variante (todo en los semestres 1 y 2) y comprueba que queda marcado y que
`results.csv` solo trae esos semestres; y uno grande que **detiene a la mitad** comprobando que no quedan procesos.
