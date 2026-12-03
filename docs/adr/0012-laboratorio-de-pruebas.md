# 0012. Construir un laboratorio de pruebas como página web local en Python

- **Estado:** Aceptado
- **Fecha:** 2026-12-02
- **Relacionado con:** [0009](0009-tiempo-maximo-de-la-busqueda.md) (las pruebas de carga que se lanzan desde el
  laboratorio), [0011](0011-repartir-la-demanda-entre-grupos.md) (el experimento de la tesis usa el mismo simulador)

## Contexto

Hoy el proyecto tiene **tres tipos de prueba**, cada uno con su propia puerta de entrada:

| Prueba | Para qué sirve | Cómo se lanza hoy |
|---|---|---|
| **Prueba de carga** (k6) | Medir latencia, errores y CPU del motor en el pico de matrícula | `bench/run-pico.sh` con variables de entorno (`STEPS`, `RAMP`, `HOLD`, `OBSERVE`...) |
| **Experimento de la tesis** (simulador) | Comparar políticas de recomendación con una población simulada de estudiantes | Comandos de `simulation/` con archivos JSON de configuración |
| **Demo `/app/`** | Mostrar el motor funcionando a quien no programa | Una consola web aparte, con su propia configuración |

Todas se configuran **en la consola**, con variables de entorno o editando JSON. Eso funciona para quien conoce el
proyecto, pero a dos compañeros nuevos les exige aprender bash, Docker Compose y los formatos de cada archivo antes de
poder ver una sola gráfica. Además, el escenario de la prueba de carga está fijo: `bench/generate_scenario.py --profile itm`
siempre produce 24 programas, 9 semestres y 29.755 estudiantes repartidos con una regla interna; no se puede preguntar
"¿y si hubiera la mitad de estudiantes en primer semestre?" sin editar el código.

Se necesita una forma **única, visual y guiada** de configurar un escenario, lanzar la prueba y verla en vivo, que no
obligue a instalar nada más que Docker.

## Decisión

Construir el **laboratorio de pruebas** (`lab/`): una página web **local**, escrita en Python con
[Streamlit](../conceptos-base.md#streamlit-y-el-laboratorio-de-pruebas), que corre **dentro de un contenedor** y
lanza los scripts que ya existen (`bench/run-pico.sh`, `bench/generate_scenario.py`) sin reemplazarlos.

- **Una página, pestañas por tipo de prueba.** Cada pestaña es un formulario con ayudas en lenguaje sencillo, un botón
  para lanzar y un lugar para ver el resultado.
- **Los scripts siguen siendo la fuente de verdad.** La página solo traduce el formulario a variables de entorno
  (`STEPS`, `RAMP`, `SCENARIO_DIR`...) y vigila el proceso. Quien prefiera la consola sigue usando
  `bench/run-pico.sh` exactamente como antes: sin las variables nuevas el comportamiento y los datos son idénticos
  byte a byte (lo comprueba una prueba automática con el hash de los archivos).
- **Solo Docker en la máquina del usuario.** El laboratorio trae Python, JDK 25, el cliente de Docker y Compose. Se
  arranca con `lab/start.sh`.
- **Solo en `127.0.0.1` y solo para desarrollo** (ver [Seguridad](#seguridad)).

### Fases

| Fase | Contenido | Estado |
|---|---|---|
| **1** | Pestañas **Escenario** (generar datos con estudiantes por semestre) y **Prueba de carga** (lanzar, ver en vivo con Grafana y k6, tabla de resultados) | Esta decisión; construida |
| **2** | **Experimento de la tesis** con progreso y resultados | Construida (ver la [nota del 2026-12-02](#nota-2026-12-02-fase-2-y-variante-opcional-de-semestres)) |
| **3** | **Historial y comparación** de corridas y **Demo** (`/app/`) | Pendiente |

### Explorar y demostrar frente a medir cifras oficiales

El laboratorio **consume CPU en la misma máquina que la prueba**: la página, Grafana, Prometheus, cAdvisor y el panel
de k6 compiten por los núcleos con el motor y con k6. Por eso:

- El laboratorio sirve para **explorar** ("¿qué pasa si...?") y **demostrar** (verlo en vivo). La interfaz lo advierte.
- Las **cifras oficiales** (las de `bench/results/report-pico.md` y la tesis) se siguen midiendo con
  `bench/run-pico.sh` en la consola y **sin** observadores (`OBSERVE` y `K6_DASHBOARD` apagados), como ya documenta
  [`bench/README.md`](../../bench/README.md#seguir-una-prueba-en-vivo).

## Seguridad

Para lanzar los contenedores de la prueba, el laboratorio necesita hablar con Docker. Se le **monta el socket de Docker**
(`/var/run/docker.sock`) ([qué es](../conceptos-base.md#socket-de-docker)). **Quien controla ese socket controla la
máquina entera**: puede crear un contenedor que monte el disco del equipo, leer cualquier archivo o ejecutar lo que
quiera como root. Por eso:

1. La página **solo escucha en `127.0.0.1:8090`**, nunca en `0.0.0.0`: nadie de la red puede abrirla.
2. Es una **herramienta de desarrollo**: se usa en el equipo de quien programa. **Nunca se despliega** en un servidor,
   ni se expone por un túnel o un proxy.
3. El contenedor corre con un **usuario sin privilegios** (con tu mismo UID y GID, para no dejar archivos de root en el
   repositorio); lo único elevado es la pertenencia al grupo del socket.
4. Grafana **no abre acceso anónimo**: para incrustarlo solo se quita su cabecera `X-Frame-Options`
   (`GF_SECURITY_ALLOW_EMBEDDING=true`); sigue pidiendo usuario y contraseña.
5. La página solo ejecuta `bench/run-pico.sh` con valores validados (réplicas 1 o 3, tasas y tiempos acotados, variables
   avanzadas de una lista cerrada): no ejecuta texto libre del usuario.

## Consecuencias

**Más fácil**

- Un compañero nuevo ve el motor trabajando (escenario, carga, Grafana, resultados) con `lab/start.sh` y un navegador.
- Probar variantes ("más estudiantes en primeros semestres", "grupos más pequeños") no requiere editar código.
- Los escenarios y corridas quedan guardados con su configuración (`bench/lab-runs/`, ignorado por git).

**Más difícil / costos**

- Hay **un componente más que mantener**: alrededor de mil líneas de Python, una imagen y un compose. Se mitiga con pruebas
  (`lab/tests/`, `bench/tests/`) y una prueba de humo real (`lab/smoke.py`).
- El contenedor del laboratorio comparte el **Docker del equipo** y debe ver el repositorio **en la misma ruta absoluta
  que en el equipo** (los compose que lanza `run-pico.sh` llevan rutas de montaje que resuelve el demonio del equipo).
  `lab/start.sh` lo resuelve con `REPO_DIR`.
- Usa `network_mode: host` para que `run-pico.sh` y los enlaces vean `127.0.0.1` del equipo. Eso **solo funciona en
  Linux**; en Docker Desktop (Windows y macOS) no está probado y tiene limitaciones (ver [`lab/README.md`](../../lab/README.md)).
- Las cifras del laboratorio **no son oficiales** (ver arriba).
- Solo una prueba a la vez (los puertos y los núcleos fijados son únicos): la página lo impone.

**Pendiente**: fase 3.

## Alternativas consideradas

- **Locust** (pruebas de carga en Python con interfaz web). Reemplazaría a k6, y las cifras publicadas están medidas
  con k6 y su script (`bench/load-pico.js`). Cambiar de generador de carga invalidaría la comparación con todo lo
  medido y, además, Locust no configura escenarios ni levanta el entorno: solo genera carga.
- **Jenkins o Rundeck** (lanzar trabajos con parámetros). Resuelven "lanzar un script con un formulario", pero son
  servicios pesados que hay que instalar y mantener, su interfaz es genérica (sin vista previa de escenarios ni gráficas
  propias) y no resuelven el seguimiento en vivo. Más infraestructura que el problema.
- **GitHub Actions con formulario** (`workflow_dispatch`). Corre en máquinas de GitHub, no en la del usuario: no sirve
  para ver Grafana en vivo ni para probar contra el equipo local, y las cifras dependerían de un hardware compartido y
  variable. Sí encaja en la integración continua, no aquí.
- **Solo Grafana.** Ya se usa y sirve para ver, pero no para configurar ni lanzar nada: no reemplaza al formulario.
  Se incrusta en el laboratorio en vez de sustituirse.
- **Módulo Spring Boot propio** (otra aplicación Java en el proyecto). Cuadra con el stack del motor, pero obliga a
  escribir interfaz web (HTML, JavaScript o plantillas) y a mantener otro módulo Maven con sus dependencias. Los
  scripts a orquestar son de Python y bash y el generador ya es Python: Python es la herramienta más barata. Además, una
  herramienta de desarrollo no debería entrar en el módulo que se despliega.
- **Streamlit frente a FastAPI + HTML a mano.** FastAPI daría control total, pero exige escribir y mantener
  HTML, CSS y JavaScript (formularios, gráficas, actualización en vivo). Streamlit entrega formularios editables,
  gráficas, pestañas y actualización periódica en unas decenas de líneas de Python, que es lo que los dos compañeros
  nuevos pueden leer y modificar. Costo aceptado: Streamlit vuelve a ejecutar el script en cada interacción y exige
  cuidar el estado (la corrida vive en un proceso aparte y su estado en disco, así sobrevive a recargas). Si en el
  futuro la interfaz se queda corta, la lógica (`scenarios.py`, `runner.py`, `results.py`) no depende de Streamlit y se
  puede mover a FastAPI.

## Nota (2026-12-02): fase 2 y variante opcional de semestres

**Decisión sobre semestres: variante opcional.** La duda de la fase 2 era si el experimento debía incorporar los
semestres. En realidad **ya los tenía**: cada perfil saca su semestre de la distribución de la consulta del ITM (tabla
A4, 10 semestres). Lo que no existía era cambiarla. Se decidió:

- **Por defecto se usa la distribución calibrada**, la de la tesis. Nada cambia en los resultados oficiales.
- El laboratorio permite **reemplazarla** (campo opcional `population.semesterWeights`, 10 pesos relativos) como
  experimento «¿y si...?». Esas corridas se **marcan como variante** («VARIANTE — no son resultados de la tesis») en la
  página, en la lista de corridas y en `metadata.json`, y viven en `bench/lab-runs/experiments/`, separadas de
  `simulation/experiments/resultados/`.
- Cambio mínimo en el simulador: sin el campo, el generador de perfiles usa **el mismo código y la misma secuencia de
  números aleatorios**. Se comprobó con el sha256 de `results.csv` y de `analysis.json` (modo `zero`, semilla 7, 100 y
  30 perfiles) antes y después, y una prueba Java fija la huella de los perfiles. Además, el simulador escribe su avance
  en stderr (`PROGRESS A 120/500`) para la barra de la página, sin tocar los archivos de resultados.

**Fase 2 construida:** pestaña «3. Experimento» (formulario con ayudas, avance en vivo, detener, resultados con
resumen por condición, pruebas estadísticas, gráficas, descargas, comparación con los oficiales y lista de corridas).
Detalles en [`lab/README.md`](../../lab/README.md#3-experimento).

- **Una corrida a la vez y excluyente con la prueba de carga.** Comparten CPU: el experimento en modo `measured` suma el
  tiempo real del solver (una carga lo falsearía) y, al revés, un hilo al 100 % falsearía las cifras de la carga. La
  exclusión es en las dos direcciones.
- **Modo de tiempo `zero` por defecto en el laboratorio** (reproducible); `measured` queda disponible, con su
  explicación, para parecerse a la tesis.
- **Coste:** el jar del simulador se compila dentro del contenedor la primera vez (o si el código cambió), y la imagen
  trae ahora `git` para que `metadata.json` anote la versión.
