# Cómo contribuir

> **Términos técnicos.** Maven, gRPC, NATS, ArchUnit, JaCoCo, Testcontainers, ADR y Conventional Commits están explicados desde cero en [docs/conceptos-base.md](docs/conceptos-base.md); el vocabulario del dominio, en el [glosario](docs/glosario.md).

Convenciones para trabajar en el motor. Para correrlo, empieza por
[docs/inicio-rapido.md](docs/inicio-rapido.md); para entender cómo está armado,
[docs/arquitectura.md](docs/arquitectura.md).

## Flujo de trabajo

1. Crea una rama desde `main`: `git switch -c feat/filtro-jornada`.
2. Haz commits pequeños, cada uno con un solo propósito (ver [Commits](#commits)).
3. Antes de subir, corre `./mvnw verify` (y las pruebas de Python si tocaste `bench/`, `lab/` o
   `university/`, ver [Pruebas de Python](#pruebas-de-python)). Es lo mismo que corre la CI.
4. Abre un pull request hacia `main`. Todo cambio entra así: una regla de GitHub bloquea la subida
   directa (`git push` a `main`). La CI ([`.github/workflows/ci.yml`](.github/workflows/ci.yml))
   tiene que pasar antes de integrarlo; GitHub exige en verde los checks "Compilar y probar",
   "Punta a punta (universidad + SDK + motor)" y "Python (university)".

Qué revisa la CI en cada pull request y en `main`, en trabajos paralelos: `./mvnw verify` (Java 25),
las tres suites de Python (`bench`, `lab`, `university`, Python 3.14) y la construcción, sin publicar,
de las imágenes Docker del motor, del simulador (`--target simulator`) y del SDK (`--target sdk`). Una
ejecución nueva en la misma rama cancela la anterior. También puede lanzarse a mano desde la pestaña
Actions (`workflow_dispatch`).

## Arquitectura: la regla que no se rompe

Las dependencias apuntan **hacia adentro** ([ADR 0001](docs/adr/0001-arquitectura-hexagonal.md)):

```
adapters/*, server  →  application  →  solver  →  domain
```

- `domain` y `solver` no dependen de ningún framework: nada de Spring, gRPC, NATS ni Jackson.
- `application` define los puertos (interfaces) y los casos de uso. No sabe de HTTP ni de
  protobuf.
- Los adaptadores traducen entre el mundo exterior y los casos de uso. No contienen reglas de
  negocio.
- `server` es el único que conoce a todos y los conecta según `SCHED_ROLE`.

Maven lo hace cumplir: si un módulo no declara la dependencia, no compila. Y las reglas de
ArchUnit de [`quality`](quality/src/test/java/sched/architecture/ArchitectureTest.java) lo
vigilan en cada `verify` aunque el código compile: `domain` solo depende de `java.*`, `solver`
solo de `domain`, `application` no conoce adaptadores, Spring, gRPC, NATS, Jackson ni Micrometer,
los adaptadores no dependen entre sí, nada depende de `server` ni de `simulation`, y no hay ciclos
entre paquetes de primer nivel. Si sientes que necesitas importar algo "hacia afuera",
probablemente falta un puerto en `application` (así se midió el motor: puerto `EngineMetrics`).

Los adaptadores nuevos se descubren solos: la regla "no dependen entre sí" mira cada paquete bajo
`sched.adapters`, así que no hay que registrar el tuyo. Otra regla protege el SDK: el paquete raíz
`sched.sdk` (la configuración y el `main`, donde se arma todo) lo usan las demás capas del SDK, nunca al revés.

[docs/arquitectura.md](docs/arquitectura.md#dónde-agregar-cosas) indica dónde va cada tipo de
cambio.

### Módulos nuevos y el Dockerfile

Si agregas un módulo Maven (una carpeta con su `pom.xml`, declarada en el `pom.xml` raíz), añade también su línea
`COPY <módulo>/pom.xml <módulo>/` en la etapa `deps` del [`Dockerfile`](Dockerfile). Esa etapa copia **solo los `pom.xml`**
para bajar las dependencias una vez y guardarlas en una capa de Docker; si falta tu módulo, `docker build` falla al leer el
proyecto. Además, el [`.dockerignore`](.dockerignore) deja fuera de la imagen todo lo que no hace falta (secretos, `bench/`, `deploy/`,
entornos virtuales): si tu módulo necesita un archivo que ahí se excluye, revísalo.

## Comandos útiles

```sh
./mvnw verify                                   # todo: compila y corre todas las pruebas
./mvnw -q -pl solver -am test                   # pruebas de un módulo (y lo que necesita)
./mvnw -q -pl solver -am test -Dtest=BacktrackingSolverTest -Dsurefire.failIfNoSpecifiedTests=false
./mvnw -q -pl server -am package -DskipTests    # solo el jar del motor (server/target/sched-server-exec.jar)
./mvnw -q -pl quality -am verify                # reglas de arquitectura y reporte agregado de cobertura
./mvnw -q -pl simulation -am package -DskipTests
./mvnw -q -pl adapters/gateway-http -Pjs-tests test   # lógica del cliente web con `node --test` (opcional, Node 22.7+)
java -jar simulation/target/sched-simulation.jar simulate   # ver el resultado de un escenario sin red (usa BacktrackingSolver, no el solver por defecto)
```

`-pl` elige el módulo y `-am` compila también los módulos de los que depende. Al filtrar una
prueba con `-Dtest`, `-Dsurefire.failIfNoSpecifiedTests=false` evita que fallen los módulos
donde esa prueba no existe.

Para medir rendimiento: microbenchmarks con `bench/micro.sh` y prueba de carga con
`bench/run.sh` ([bench/README.md](bench/README.md)).

## Pruebas

| Dónde | Qué se prueba | Ejemplo |
|---|---|---|
| `domain/src/test` | Reglas del modelo, sin dependencias | [`CatalogTest`](domain/src/test/java/sched/domain/CatalogTest.java) |
| `solver/src/test` | La búsqueda de combinaciones | [`BacktrackingSolverTest`](solver/src/test/java/sched/solver/BacktrackingSolverTest.java) |
| `adapters/in-memory/src/test` | Casos de uso de punta a punta con el historial en memoria | [`UseCasesTest`](adapters/in-memory/src/test/java/sched/adapters/inmemory/UseCasesTest.java) |
| `proto/src/test` | Conversión entre protobuf y dominio | [`ConvertTest`](proto/src/test/java/sched/proto/ConvertTest.java) |
| `simulation/src/test` | Escenarios completos | [`SimulationTest`](simulation/src/test/java/sched/simulation/SimulationTest.java) |
| `quality/src/test` | Reglas de arquitectura (ArchUnit) sobre todos los módulos | [`ArchitectureTest`](quality/src/test/java/sched/architecture/ArchitectureTest.java) |
| `adapters/nats-bus/src/test` | El historial contra un NATS JetStream real (Testcontainers) | [`JetStreamIntegrationTest`](adapters/nats-bus/src/test/java/sched/adapters/nats/JetStreamIntegrationTest.java) |
| `server/src/test` | El motor completo con Spring Boot, NATS real, mTLS y token; métricas y logs | [`EngineEndToEndTest`](server/src/test/java/sched/server/EngineEndToEndTest.java) |

- Todo cambio de comportamiento lleva su prueba en el módulo más interno posible.
- Las pruebas usan JUnit 5. Solo las de integración (`JetStreamIntegrationTest` y
  `EngineEndToEndTest`) necesitan **Docker**, para levantar `nats:2.15.4-alpine` con Testcontainers; sin Docker
  se saltan limpiamente (`@Testcontainers(disabledWithoutDocker = true)`) y el resto pasa. Con
  Docker disponible, `./mvnw verify` las corre; en la CI siempre corren. La imagen `nats:2.15.4-alpine` se
  descarga la primera vez.
- Si una prueba nueva tarda más de unos 30 s, no la dejes en `verify`: muévela a un perfil Maven
  `integration`. Hoy no hace falta: la más lenta tarda unos 10 s.
- Un `@Testcontainers` en una clase nueva debe llevar `disabledWithoutDocker = true`.
- Las pruebas de logs capturan el log (Logback) y comprueban que no se filtran tokens, cuerpos ni
  ids de estudiante ([política](docs/arquitectura.md#observabilidad)). Un log nuevo no debe incluir
  datos de la solicitud.

### Cobertura

`verify` mide la cobertura con JaCoCo en cada módulo (`target/site/jacoco/index.html`) y produce un
reporte agregado en `quality/target/site/jacoco-aggregate/index.html` (la CI lo publica como artefacto
`jacoco`). El código generado de protobuf no cuenta.

`domain`, `solver` y `application` (el núcleo) tienen un **umbral mínimo** que hace fallar `verify`
si la cobertura baja. Se fija en el `pom.xml` de cada módulo (`jacoco.line.min`, `jacoco.branch.min`;
en el pom raíz valen 0, es decir, sin exigencia):

| Módulo | Líneas (mínimo) | Ramas (mínimo) | Medido al fijarlo |
|---|---|---|---|
| `domain` | 90 % | 75 % | 96 % líneas, 85 % ramas |
| `solver` | 93 % | 90 % | 98 % líneas, 96 % ramas |
| `application` | 90 % | 75 % | 95 % líneas, 81 % ramas |

Los umbrales dejan unos puntos de margen; no se bajan para hacer pasar un cambio: se agrega la
prueba que falta. Si un cambio sube la cobertura de forma sostenida, súbalos. Para ver qué línea
falta, abra el reporte del módulo (`./mvnw -q -pl application -am verify`).
- Para una regla nueva del horario, una prueba en `domain` o `solver` es más rápida y clara que
  una de punta a punta.

## Estilo de código

- **Identificadores en inglés** (`Catalog`, `openSectionsOf`); **comentarios, logs, mensajes de
  error y documentación en español**.
- Comentarios para explicar el *porqué*, no el *qué*. Las clases públicas llevan un Javadoc
  corto con su propósito.
- Java moderno: `record` para datos, `sealed` y `switch` con patrones, hilos virtuales.
- Valores inmutables en el dominio.

## Commits

Formato [Conventional Commits](https://www.conventionalcommits.org/), en inglés, como el resto
del historial:

```
<tipo>(<alcance opcional>): <resumen en imperativo>

<cuerpo opcional: el porqué del cambio>
```

| Tipo | Para |
|---|---|
| `feat` | Funcionalidad nueva |
| `fix` | Corrección de un error |
| `refactor` | Cambio interno sin cambio de comportamiento |
| `test` | Solo pruebas |
| `docs` | Solo documentación |
| `build` | Maven, Docker, dependencias |
| `ci` | GitHub Actions |
| `chore` | Mantenimiento menor |

Alcances habituales: `server`, `solver`, `simulation`, `deploy`, `bench`, `proto`, `docker`,
`adr`.

Ejemplos del historial:

```
feat(server): enable gRPC server reflection on the ingest port
build(docker): declare native access for Netty to silence JVM warnings
docs(adr): add architecture decision records
```

## Pruebas de Python

Cada carpeta tiene su `requirements.txt` (ver [Dependencias de Python](#dependencias-de-python)) y se prueba por separado, igual que la CI (usa un entorno
virtual limpio por suite; aquí con [`uv`](https://docs.astral.sh/uv/), con `python -m venv` también vale):

```sh
uv venv -p 3.14 /tmp/venv-bench && uv pip install -p /tmp/venv-bench -r bench/requirements.txt pytest
(cd bench && /tmp/venv-bench/bin/python -m pytest -q -rs)
# igual con lab/ y university/ (cambia el nombre del entorno y la carpeta; el entorno vive fuera del repo)
# university/ separa lo que necesita la imagen (requirements.txt) de lo que solo necesitan las pruebas (requirements-dev.txt: pytest, httpx...):
#   uv pip install -p /tmp/venv-university -r university/requirements-dev.txt
```

- `bench`: los tests de `test_import_planes.py` que leen PDF del ITM se omiten si no existe
  `bench/itm/cache/pdf/` (está en `.gitignore`; se llena con `bench/itm/import_planes.py`).
- `lab`: todo está simulado; solo un par de pruebas se omiten si no hay el jar del simulador.
- `university`: levanta un PostgreSQL desechable con Docker y se omite si no hay Docker. La de
  `deploy/keys/public/dev-1.pem` se omite hasta que corras `deploy/setup-dev.sh`.

## Dependencias de Python

Una dependencia **directa** es la que nuestro código usa; las **indirectas** son las que esa trae consigo (por ejemplo,
`fastapi` trae `anyio`). En `bench/`, `lab/` y `university/` hay dos archivos:

| Archivo | Qué tiene | ¿Se edita a mano? |
|---|---|---|
| `requirements.in` | Solo las directas, con su versión exacta | Sí |
| `requirements.txt` | Directas **e indirectas**, todas con versión exacta. Es lo que instalan la CI y las imágenes de Docker | No: lo genera `pip-compile` |

Así todos instalan lo mismo y los escáneres de vulnerabilidades revisan las versiones reales. `university/` tiene además
el par `requirements-dev.in` / `requirements-dev.txt` (lo de ejecución más las herramientas de prueba).

Para **agregar o subir** una dependencia: edita el `.in` y vuelve a generar el `.txt` **desde la carpeta** y **en Linux**
con Python 3.14 (en otro sistema salen paquetes distintos). El comando exacto está en la cabecera de cada `.txt`. Se corre con
[`pip-compile`](https://pip-tools.readthedocs.io/), que [`uvx`](https://docs.astral.sh/uv/) descarga sin instalar nada en el repositorio:

```sh
cd university        # o bench, o lab
alias pipc='uvx -p 3.14 --from pip-tools==7.6.1 --with click==8.1.8 pip-compile'
pipc --output-file=requirements.txt --strip-extras requirements.in
pipc --output-file=requirements-dev.txt --strip-extras requirements-dev.in   # solo university, y después del anterior
```

(`click==8.1.8` evita que `pip-compile` 7.6.1 escriba en la cabecera una opción `--no-index` que no se usó.)
`pip-compile` conserva las versiones que ya estaban en el `.txt`. Para subir solo una indirecta, agrega
`--upgrade-package <nombre>`. Revisa el cambio resultante e incluye el `.in` y el `.txt` en el mismo commit.
Dependabot entiende estos pares y propone las actualizaciones de los dos archivos juntos.

## Revisiones automáticas (CI)

Además de las pruebas, la integración continua (`.github/workflows/`) corre estas revisiones.
Unas **bloquean** el pull request si fallan; otras **solo informan** (el job queda en verde con un
aviso) porque hoy tienen hallazgos pendientes de corregir:

| Revisión | Qué mira | Efecto |
|---|---|---|
| `maven-enforcer` (dentro de `./mvnw verify`) | Java 25, Maven 3.9+ (ver nota abajo), sin versiones duplicadas | Bloquea |
| `ruff check university/` | Errores de Python (reglas en `ruff.toml`) | Bloquea |
| `shellcheck --severity=error` | Errores graves en los `.sh` de `scripts/`, `deploy/`, `university/` | Bloquea |
| `hadolint --failure-threshold error` | Errores en los `Dockerfile` | Bloquea |
| `shellcheck` y `hadolint` con avisos | Mala práctica (no errores) | Solo informa |
| `pip-audit` (`university`, `bench`, `lab`) | Vulnerabilidades conocidas en las dependencias de Python (única excepción: CVE-2026-137940 en `bench` y `lab`, explicada en `ci.yml`) | Bloquea |
| Trivy (repositorio e imagen del motor) | Vulnerabilidades CRITICAL (y secretos y errores de Dockerfile en el repositorio) | Bloquea |
| Trivy, HIGH | Vulnerabilidades HIGH | Solo informa |
| CodeQL (Java y Python) | Fallos de seguridad en el código | Solo informa |
| `osv-scanner` (semanal) | Vulnerabilidades en dependencias | Solo informa |

Sobre Maven: 3.9 es el mínimo que exige la regla. El wrapper (`./mvnw`) usa Maven 3.10.3 y la imagen de Docker que
construye el proyecto usa `maven:3.9.16`. Las dos versiones se suben a mano (`.mvn/wrapper/maven-wrapper.properties` y
el `Dockerfile`).

La compilación también muestra avisos de `javac` (`-Xlint:all`); no son errores. Para silenciarlos:
`./mvnw -Dlint.args=-Xlint:none verify`.

Las acciones de GitHub se fijan por el hash completo del commit (con un comentario `# vX.Y.Z`), no por
etiqueta; Dependabot (`.github/dependabot.yml`) propone cada semana las actualizaciones.

### Correrlas en tu máquina

Instálalas en un entorno virtual fuera del repositorio:

```sh
python3 -m venv /tmp/venv-lint
/tmp/venv-lint/bin/pip install ruff pip-audit shellcheck-py hadolint-py

/tmp/venv-lint/bin/ruff check university/
/tmp/venv-lint/bin/shellcheck scripts/*.sh deploy/*.sh university/*.sh
/tmp/venv-lint/bin/hadolint Dockerfile lab/Dockerfile university/Dockerfile
/tmp/venv-lint/bin/pip-audit -r university/requirements.txt
for r in bench lab; do /tmp/venv-lint/bin/pip-audit -r $r/requirements.txt --ignore-vuln CVE-2026-137940; done  # excepción explicada en ci.yml
```

(`shellcheck` y `hadolint` también existen como paquetes del sistema.) Para las vulnerabilidades del
repositorio completo puedes usar [Trivy](https://trivy.dev/): `trivy fs --severity HIGH,CRITICAL .`.

## Decisiones de arquitectura (ADR)

Escribe un ADR en [`docs/adr/`](docs/adr/) cuando una decisión:

- cambia la forma del sistema (un componente, un protocolo, una tecnología nueva);
- es difícil de revertir;
- o alguien preguntará dentro de seis meses "¿por qué se hizo así?".

Cómo hacerlo:

1. Copia [`0000-plantilla.md`](docs/adr/0000-plantilla.md) con el siguiente número y un título
   corto en imperativo.
2. Empieza con estado **Propuesto** y discútelo en el pull request.
3. Al aprobarlo, pasa a **Aceptado**. Un ADR aceptado no se reescribe: si la decisión cambia, se
   crea uno nuevo que lo reemplaza y se actualiza el estado del anterior.
4. Lo que sí se permite en un ADR aceptado son **notas fechadas** al final (`## Nota de
   implementación (AAAA-MM-DD)` o `## Nota de revisión (AAAA-MM-DD)`) que cuentan qué parte ya se
   hizo o qué dato nuevo matiza la decisión, sin borrar ni cambiar el texto original. Ejemplos:
   [ADR 0004](docs/adr/0004-contexto-del-estudiante-en-token-firmado.md#nota-de-implementación-2026-11-22) y
   [ADR 0006](docs/adr/0006-mejores-combinaciones-con-ramificacion-y-poda.md#nota-de-implementación-2026-11-23).
   Solo el estado (la línea `Estado:`) se actualiza en el texto original.
   Si lo decidido cambia de verdad, el camino sigue siendo un ADR nuevo.

## Contrato gRPC

Los `.proto` de [`proto/src/main/proto/institution/v1/`](proto/src/main/proto/institution/v1/)
son un contrato público: el SDK y las universidades dependen de él.

- **Cambios compatibles** (se pueden hacer en `v1`): agregar campos nuevos con números nuevos,
  mensajes nuevos o RPC nuevos.
- **Cambios incompatibles** (requieren `v2`): renombrar o renumerar campos, cambiar tipos o
  quitar campos. Nunca reutilices el número de un campo borrado; márcalo como `reserved`.
- Actualiza [docs/contrato-institucion.md](docs/contrato-institucion.md) en el mismo pull
  request.

## Documentación

La documentación vive en el repositorio y se actualiza **en el mismo pull request** que el
código que describe:

| Si cambias… | Actualiza… |
|---|---|
| Comandos, puertos o variables de entorno | [docs/inicio-rapido.md](docs/inicio-rapido.md) |
| La API HTTP | [docs/api-http.md](docs/api-http.md) |
| El contrato gRPC | [docs/contrato-institucion.md](docs/contrato-institucion.md) |
| Módulos o flujo de datos | [docs/arquitectura.md](docs/arquitectura.md) |
| El formato de escenarios o el simulador | [docs/simulador.md](docs/simulador.md) |
| Un término nuevo del dominio | [docs/glosario.md](docs/glosario.md) |
| Una tecnología nueva | [docs/conceptos-base.md](docs/conceptos-base.md) (una sección con qué es, para qué se usa, dónde está y cómo verla) y la tabla de tecnologías del [README](README.md#tecnologías) |
| Qué contiene, de qué depende o cómo se prueba un módulo | El `README.md` de ese módulo |
| Una decisión de arquitectura | Un [ADR](docs/adr/README.md) nuevo |
| Una cifra de rendimiento | [bench/README.md](bench/README.md#en-qué-condiciones-se-midió-cada-cifra) con las condiciones de la medición (token, calentamiento, catálogo, fecha ISO) |
