# Universidad simulada

Un **sistema académico falso** para que el proyecto tenga una "universidad" con la que jugar. El motor de
horarios no la consulta nunca (la institución le **empuja** los datos, [ADR 0002](../docs/adr/0002-roles-de-la-institucion.md));
por eso necesitamos una institución de mentira: guarda programas, asignaturas, grupos y estudiantes, deja
inscribirse y emite los tokens de ingreso. Por qué existe: [ADR 0014](../docs/adr/0014-universidad-simulada-y-sdk.md).

> **Solo para su máquina de desarrollo.** Las personas son inventadas, la clave es la misma para todos y la
> API no tiene protecciones de producción. Escucha solo en `127.0.0.1`. **Nunca la exponga a una red.**

## Cómo encaja

```text
  estudiante o administrador
          |  (navegador, /docs)
          v
   API de la universidad  <-->  PostgreSQL (tablas en español)
   (Python, FastAPI)                  |
   inscribe, emite tokens,            |  vistas de solo lectura (sdk_*)
   administra el catálogo             v
                              SDK (sdk/, agente en Java)
                                      |  gRPC
                                      v
                              motor de horarios (Java)
```

La universidad **no sabe que el motor existe**. El SDK (el "agente" del [ADR 0007](../docs/adr/0007-sdk-de-integracion-propio.md),
que se escribirá en Java) lee periódicamente la base con un usuario que solo puede mirar, y le avisa al motor (ver [sdk/README.md](../sdk/README.md)).

## Qué necesita

**Solo Docker** (con Compose v2) y `openssl`. Si faltan las llaves de firma de `deploy/keys/`, el script ejecuta
[deploy/setup-dev.sh](../deploy/setup-dev.sh). No hace falta instalar Python.

## Arrancar, apagar y reiniciar

Desde la **raíz del repositorio**:

```sh
university/start.sh           # crea las claves, levanta todo y carga datos si la base está vacía
university/start.sh stop      # apaga; los datos se conservan
university/start.sh reset     # BORRA la base (pide confirmación); luego `university/start.sh` la recarga
university/start.sh logs      # sigue el registro de la API
university/start.sh seed --estudiantes 30000 --reiniciar   # recarga con otro tamaño
```

La primera vez tarda un par de minutos (descarga PostgreSQL y construye la imagen). Cuando termine,
abra **<http://127.0.0.1:8070/docs>** (escriba `127.0.0.1`, no `localhost`).

Puertos (todos solo en esta máquina): API `8070`, PostgreSQL `5433`. No chocan con los del motor (8080, 15051),
el laboratorio (8090) ni Grafana (3000).

## Dónde están las claves

`start.sh` las genera al azar en `university/.env` (no se versiona) y **no las imprime**. Para leer la que
necesite:

```sh
grep UNIVERSIDAD_CLAVE_DEMO university/.env    # la clave de TODOS los estudiantes
grep UNIVERSIDAD_CLAVE_ADMIN university/.env   # la clave de administración
```

Las otras dos (`UNIVERSIDAD_DB_CLAVE` y `UNIVERSIDAD_SDK_CLAVE`) son las de la base de datos: la del dueño y la
del usuario de solo lectura del SDK. La llave que firma los tokens es la de desarrollo,
`deploy/keys/private/dev-1.key`, que el contenedor monta de solo lectura.

## Inscribirse paso a paso (en `/docs`)

`/docs` es la página interactiva de FastAPI (Swagger): permite probar cada endpoint con botones.

1. Abra <http://127.0.0.1:8070/docs>. Despliegue **POST /auth/login** y pulse *Try it out*.
2. Escriba como cuerpo `{"codigo": "E000001", "clave": "<UNIVERSIDAD_CLAVE_DEMO>"}` y pulse *Execute*.
   Los códigos de estudiante van de `E000001` a `E002000` con el tamaño por defecto.
3. De la respuesta copie el valor de `token` (solo el texto, sin comillas). Dura **10 minutos**.
4. Pulse el botón **Authorize** (arriba a la derecha), pegue el token y confirme. Si vence, repita el login.
5. **GET /estudiantes/me/asignaturas** lista lo que puede inscribir (las del semestre que cursa en su programa).
6. Copie un `codigo` de asignatura y úselo en **GET /asignaturas/{codigo}/grupos**: verá los grupos con su horario
   (día 1 = lunes), jornada, sede y cupo libre.
7. **POST /inscripciones** con `{"grupo": "<codigo del grupo>"}` lo inscribe. Si no se puede, responde en español:
   `403` asignatura no habilitada, `409` sin cupo, choque de horario o ya inscrito, `422` tope de créditos.
8. **GET /estudiantes/me/inscripciones** muestra lo inscrito, los créditos y `tope_creditos` (el que rige para usted; 0 = sin tope); **DELETE /inscripciones/{grupo}**
   cancela y devuelve el cupo.
9. **POST /inscripciones/lote** con `{"grupos": ["<grupo1>", "<grupo2>"]}` inscribe **varios grupos de una vez** (hasta 12; es lo que
   hace la página `/app/` con la combinación que elige el estudiante). Es **todo o nada**: si uno falla, no se inscribe ninguno. El error
   trae, además de `detail`, el `codigo` del motivo (`sin_cupo`, `choque_de_horario`, `tope_de_creditos`, `ya_inscrito`,
   `otro_grupo_de_la_asignatura`, `no_habilitada`, `grupo_no_existe`...) y el `grupo` que falló. La inscripción sencilla también trae `codigo`.

El token es el mismo que aceptará el motor de horarios: su campo `courses` trae las asignaturas habilitadas del
nivel del estudiante que tienen grupos (hasta 12, el máximo del motor). La universidad usa ese mismo token para
reconocerlo (verifica la firma con la llave pública derivada de la privada).

Si el estudiante tiene un tope de créditos propio, el token lleva además `max_credits` (un entero de 1 a 500); si no lo tiene,
el campo no aparece y rige el tope del periodo (ver [Tope de créditos de un estudiante](#tope-de-créditos-de-un-estudiante)).

## Entrar desde la página del motor (`/app/`) con esta universidad

El cliente web del motor (<http://127.0.0.1:8080/app/>) deja entrar con el código y la clave de un estudiante, pedirle al motor
combinaciones de horario e **inscribir la elegida aquí**. La universidad es la dueña de los datos: el motor solo **sugiere**.

```text
  navegador en http://127.0.0.1:8080  (UN solo origen: sin CORS)
    ├─ /app/, /combinations, /alternatives   ->  Traefik  ->  motor (verifica el token)
    └─ /universidad/...                      ->  Traefik  ->  esta API (le quita el prefijo /universidad)
```

1. La página hace `POST /universidad/auth/login` con el código y la clave. La universidad contesta con **el mismo token** que acepta
   el motor (firmado con la llave de desarrollo que el motor ya reconoce, 10 minutos). No hay intercambio de tokens ni llave nueva.
2. Con ese token, la página pide `/combinations` al motor: sus asignaturas (`courses`) salen del propio token.
3. Al elegir una combinación, el botón **"Inscribirme en esta combinación"** hace `POST /universidad/inscripciones/lote`. Si un grupo se
   llenó entre la sugerencia y la inscripción (o hay un choque, o se supera el tope de créditos), la página lo explica, **no se inscribe
   nada** y, si fue por cupo, le pide al motor alternativas que conserven el resto.

**Qué se publica por el motor.** Solo lo que el estudiante necesita: `/universidad/salud`, `/universidad/auth/login`,
`/universidad/estudiantes/me*` y `/universidad/inscripciones*`. **No** se publican `/admin`, `/docs` ni la consulta de catálogo
(`/asignaturas`): siguen solo en `127.0.0.1:8070`. El inicio de sesión tiene un límite propio mucho más estricto (5 por segundo por IP,
ráfaga de 10: verificar una clave cuesta CPU y es lo que se intentaría adivinar). Lo define
[`docker-compose.motor.yml`](docker-compose.motor.yml): etiquetas de Traefik y la unión a la red del motor.

**Cómo se activa.** Basta encender el motor **antes** de la universidad: `university/start.sh` añade ese complemento solo cuando existe
la red del motor (`sched-engine_default`).

```sh
lab/run-demo.sh                      # 1. el motor (con su catálogo de demostración, o SIN_CATALOGO_DEMO=1 para que lo ponga el SDK)
university/start.sh                  # 2. la universidad: dice "También por el motor..." si quedó publicada
sdk/start.sh                         # 3. (si quiere ver cambios reales) el SDK. Con el SDK, el catálogo del motor ES el de esta universidad
```

Abra <http://127.0.0.1:8080/app/>: aparece el formulario "Código de estudiante / Clave" (si la universidad no está publicada en ese origen,
la página sigue como antes, con el token a mano). Los códigos van de `E000001`; la clave es `UNIVERSIDAD_CLAVE_DEMO` (ver arriba).
Para que las combinaciones traigan los grupos **de esta** universidad hace falta el SDK; con el catálogo de demostración del motor
(`lab/run-demo.sh` a secas) los grupos son otros y la inscripción dirá que no existen.

**Solo desarrollo.** Es HTTP sin cifrar y todos los estudiantes comparten una clave. En una universidad real el inicio de sesión lo hace
su sistema de identidad y el TLS se termina en su ingress. Decisiones y pendientes: [ADR 0014](../docs/adr/0014-universidad-simulada-y-sdk.md#nota-2026-12-09-flujo-del-estudiante-métricas-del-sdk-y-prueba-de-punta-a-punta).

## Administrar el catálogo

Los endpoints `/admin/...` piden la cabecera `X-Admin-Clave` con el valor de `UNIVERSIDAD_CLAVE_ADMIN`. En `/docs`,
llene ese campo en cada endpoint de la sección *administración*.

| Operación | Endpoint |
|---|---|
| Crear un grupo (con horario, jornada, sede y cupo) | `POST /admin/grupos` |
| Cambiar cupo, cupo libre, jornada, sede u horario | `PUT /admin/grupos/{codigo}` |
| Crear un grupo virtual sin horario (`"sin_horario": true`, sin `horario`) | `POST /admin/grupos` |
| Volver virtual un grupo, o volver a ponerle horario | `PUT /admin/grupos/{codigo}` |
| Poner, cambiar o quitar las fechas de un grupo que dura solo parte del periodo | `POST /admin/grupos` o `PUT /admin/grupos/{codigo}` |
| Borrar un grupo (con inscripciones, solo con `?forzar=true`) | `DELETE /admin/grupos/{codigo}` |
| Cambiar los créditos de una asignatura | `PUT /admin/asignaturas/{codigo}/creditos` |
| Cambiar el tope de créditos del periodo | `PUT /admin/periodo/max-creditos` |
| Fijar o quitar el tope de créditos propio de un estudiante | `PUT /admin/estudiantes/{codigo}/max-creditos` |

Al cambiar `cupo_total`, `cupo_libre` se mueve lo mismo, así los cupos ocupados no se pierden. Son los tipos de
cambio que el SDK tendrá que propagar: cupos, altas, bajas y, con créditos o reglas, una carga completa.

### Tope de créditos de un estudiante

Todos los estudiantes comparten el tope del periodo, salvo los que tengan uno **propio**, guardado en la columna
`estudiantes.max_creditos` ([ADR 0024](../docs/adr/0024-tope-de-creditos-por-estudiante.md); la agrega la migración
[db/006_tope_por_estudiante.sql](db/006_tope_por_estudiante.sql), que se aplica sola sobre una base que ya tenga datos).
`NULL` significa "usa el del periodo". La semilla no le pone tope propio a nadie.

- `PUT /admin/estudiantes/{codigo}/max-creditos` con `{"max_creditos": 12}` lo fija (de 1 a 500) y con `{"max_creditos": null}` lo
  quita. Responde `404` si el estudiante no existe y `422` si el valor no es válido.
- El tope propio **reemplaza** al del periodo: puede ser mayor, menor o existir aunque el periodo no tenga tope.
- Bajarlo por debajo de lo ya inscrito no borra nada: solo impide inscribir más (`422`, `tope_de_creditos`).
- La universidad lo aplica de inmediato. El motor lo conoce por el token (`max_credits`), así que ve el cambio cuando el
  estudiante vuelve a iniciar sesión (un token dura 10 minutos).

### Grupos sin horario (virtuales)

Un grupo virtual asincrónico no tiene clases a una hora fija. Se marca con `sin_horario`
([ADR 0022](../docs/adr/0022-grupos-sin-horario.md)); las reglas son:

- Un grupo normal necesita **al menos una franja** en `horario`.
- `{"sin_horario": true}` exige `horario` vacío o ausente. En un grupo que ya existe, **borra sus franjas**.
- Mandar un `horario` con franjas quita la marca.
- `{"sin_horario": false}` sin franjas, en un grupo marcado, y cualquier combinación contradictoria responden `422`.

En las respuestas (grupos de una asignatura y mis inscripciones) el grupo trae `"horario": []` y `"sin_horario": true`.
Se inscribe como cualquiera: gasta cupo y créditos, y nunca choca con otro. La semilla no crea ninguno.

### Grupos con fechas (parte del periodo)

Un grupo que dura medio semestre o un módulo tiene `fecha_inicio` y `fecha_fin`: el primer y el último día de clases, ambos
incluidos, escritos `AAAA-MM-DD` ([ADR 0025](../docs/adr/0025-grupos-con-fechas.md)). La agrega la migración
[db/007_grupos_con_fechas.sql](db/007_grupos_con_fechas.sql), que se aplica sola al arrancar, también sobre una base con datos.

- Van **las dos o ninguna**, con inicio anterior o igual al fin; si no, `422`. Sin fechas, el grupo dura todo el periodo.
- Para quitarlas: `PUT /admin/grupos/{codigo}` con `{"fecha_inicio": null, "fecha_fin": null}`.
- Al inscribir, dos grupos chocan solo si tienen franjas que se pisan **y** hay una fecha en la que los dos tienen clase que
  cae en ese día de la semana (la misma regla del motor). Así, dos mitades a la misma hora se pueden inscribir juntas.
- Los créditos se suman todos, coincidan o no las fechas.
- Cambiar las fechas no revisa las inscripciones que ya existen (igual que cambiar el horario).
- Si usa fechas, póngalas a **todos** los grupos parciales: uno sin fechas choca con las dos mitades.
- Las respuestas de grupos y de inscripciones traen `fecha_inicio` y `fecha_fin` **solo** cuando el grupo las tiene.

La semilla no crea ningún grupo con fechas. Ejemplo (deja `GRUPO-1` en la primera mitad; la clave está en `university/.env`):

```sh
curl -X PUT http://127.0.0.1:8070/admin/grupos/GRUPO-1 -H "X-Admin-Clave: $UNIVERSIDAD_CLAVE_ADMIN" \
  -H "Content-Type: application/json" -d '{"fecha_inicio": "2027-01-18", "fecha_fin": "2027-03-14"}'
```

## Lo que lee el SDK

El SDK **no lee las tablas**: lee **vistas** (el contrato estable) con el usuario `sdk_lector`, que solo tiene
`SELECT` sobre ellas. Así no puede ver estudiantes ni claves, ni escribir nada por error, y si el esquema interno cambia
solo se reescriben las vistas. Muestran solo el periodo activo.

| Vista | Columnas | Una fila por |
|---|---|---|
| `sdk_grupos` | `section_id`, `course_id`, `capacity`, `available_seats`, `shift` (jornada), `campus` (sede), `day` (1 a 7), `start_minute`, `end_minute` (minutos desde la medianoche), `no_schedule` (0 o 1), `start_date`, `end_date` (`DATE`, `NULL` = todo el periodo) | franja horaria de cada grupo; un grupo marcado sin horario, una sola fila con la franja en `NULL`; un grupo sin franjas y sin marca no aparece |
| `sdk_asignaturas` | `course_id`, `credits` | asignatura con grupos |
| `sdk_reglas` | `max_credits` (0 = sin tope) | periodo activo |
| `sdk_grupos_cambios` | las de `sdk_grupos` más `updated_at` (cuándo se modificó el grupo por última vez) | franja horaria de cada grupo |
| `sdk_huellas` | `group_count`, `group_id_hash`, `credits_hash`, `max_credits` | una sola fila |

La columna `no_schedule` la agrega la migración [db/005_grupos_sin_horario.sql](db/005_grupos_sin_horario.sql), junto con la
columna `grupos.sin_horario`. Se aplica sola al arrancar la API, también sobre una base que ya tenga datos. `sdk_huellas`
cuenta los grupos con horario o marcados. Con un SDK anterior hay que actualizarlo antes de marcar grupos: descartaría la fila
sin franja.

Las dos últimas vistas de la tabla las agrega la migración [db/004_lectura_incremental.sql](db/004_lectura_incremental.sql) para la **lectura
incremental** del SDK ([ADR 0010](../docs/adr/0010-deteccion-de-cambios-en-el-sdk.md), opción B): solo crea esas dos vistas, un
índice (`grupos(actualizado_en)`) y sus permisos. **No cambia ninguna tabla ni usa disparadores**: es lo que cualquier universidad
podría aceptar. Cómo funciona, en [sdk/README.md](../sdk/README.md#detección-de-cambios-modo-incremental-y-modo-completa).

- `updated_at` es `grupos.actualizado_en`, que la API actualiza en **cada** inscripción, cancelación o cambio de administración de
  un grupo (cupos, jornada, sede, horario y fechas). Es la hora en que *empezó* la transacción (`now()`), no la de su confirmación.
  Una prueba ([tests/test_actualizado_en.py](tests/test_actualizado_en.py)) recorre cada camino de escritura y comprueba que lo hace.
- `sdk_huellas` cubre lo que `updated_at` no ve: borrar un grupo, cambiar los créditos de una asignatura o el tope de créditos
  (esas operaciones no tocan `grupos`). Usa `bit_xor(hashtextextended(...))`: un solo recorrido, sin ordenar, resultado de 64 bits
  que no depende del orden de las filas.

Para mirarlas a mano (se pedirá la contraseña `UNIVERSIDAD_SDK_CLAVE`):

```sh
docker exec -it universidad-db-1 psql -U sdk_lector -d universidad -c "SELECT * FROM sdk_reglas"
```

Las tablas internas están en [db/](db/) (`periodos`, `programas`, `asignaturas`, `plan_estudios`, `grupos`,
`horarios`, `estudiantes`, `inscripciones`); la API las crea sola al arrancar.

## De dónde salen los datos

- **Reales:** programas, asignaturas, créditos y planes de estudio de `bench/itm/planes.json` (información pública del
  ITM), con los mismos identificadores que usa la prueba de carga ([bench/README.md](../bench/README.md)).
- **Inventados:** grupos, horarios (bloques de 2 h), jornada (mañana, tarde o noche según la hora de inicio), sede
  (nombres de sedes del ITM repartidos al azar), cupos y estudiantes con sus nombres. Misma `--semilla`, mismos datos.

Tamaño por defecto (`--estudiantes 2000`, semilla 42): **31 programas, 909 asignaturas, 1 871 grupos, 2 000 estudiantes**,
periodo `2027-1` con tope de 22 créditos. Para algo parecido a la prueba de carga:
`university/start.sh seed --estudiantes 30000 --reiniciar` (unos 4 400 grupos; tarda algo más en cargar).

Para simular un **día de matrícula** ([bench/dia-de-matricula.sh](../bench/dia-de-matricula.sh)) el sembrado tiene dos opciones más:
`--apertura` deja **todos** los grupos con el cupo completo libre y sin inscripciones previas (así `cupo_libre = cupo_total - inscritos`
se cumple desde el primer momento y se puede comprobar al final) y `--factor-cupo 0.5` multiplica los cupos (0,5 = la mitad: más competencia).
Sin ellas, los datos son exactamente los de siempre (misma huella).

## Ajustes de rendimiento

Se leen de variables de entorno (los valores por defecto sirven para casi todo). Las claves (`UNIVERSIDAD_*_CLAVE*`) las genera
`university/start.sh` en `university/.env` y no aparecen aquí. Con Docker, `docker-compose.yml` pasa al contenedor las de la
llave (`JWT_*`, salvo la ruta, que es fija), el pool y `LOGIN_SIMULTANEOS`; `DB_HOST` lo fija en `db`. `DB_PUERTO`, `DB_NOMBRE`,
`DB_USUARIO`, `LOGIN_FALLOS_MAX` y `LOGIN_BLOQUEO_BASE` no las pasa: solo aplican si corres la API fuera de Compose o las añades allí.

| Variable | Por defecto | Para qué |
|---|---|---|
| `UNIVERSIDAD_DB_HOST` | `127.0.0.1` (en `docker-compose.yml`, `db`) | Servidor de PostgreSQL. `docker-compose.yml` fija `db`, el nombre del servicio de la base |
| `UNIVERSIDAD_DB_PUERTO` | 5432 | Puerto de PostgreSQL |
| `UNIVERSIDAD_DB_NOMBRE` | `universidad` | Nombre de la base de datos |
| `UNIVERSIDAD_DB_USUARIO` | `universidad` | Usuario con el que la API entra a la base |
| `UNIVERSIDAD_JWT_LLAVE` | `/run/secrets/jwt.key` | Ruta de la llave privada Ed25519 (PEM) con la que se firman los tokens |
| `UNIVERSIDAD_JWT_KID` | `dev-1` | Identificador de la llave, va en la cabecera del token |
| `UNIVERSIDAD_JWT_ISS` | `institucion-dev` | Quién emite el token (`iss`) |
| `UNIVERSIDAD_JWT_AUD` | `sched-engine` | Para quién es el token (`aud`) |
| `UNIVERSIDAD_LOGIN_RATE` | 5 | Inicios de sesión por segundo y por IP que deja pasar Traefik (solo con `docker-compose.motor.yml`) |
| `UNIVERSIDAD_LOGIN_BURST` | 10 | Ráfaga de inicios de sesión por IP que tolera Traefik (solo con `docker-compose.motor.yml`) |
| `UNIVERSIDAD_DB_POOL` | 10 | Conexiones a la base **por proceso** y, a la vez, cuántas solicitudes usan la base al mismo tiempo (las demás esperan sin ocupar un hilo) |
| `UNIVERSIDAD_DB_POOL_TIMEOUT` | 30 | Segundos que se espera una conexión antes de fallar |
| `UNIVERSIDAD_LOGIN_SIMULTANEOS` | 0 | Cuántas claves (bcrypt, ~0,25 s de CPU cada una) se verifican a la vez; 0 = los núcleos que el proceso puede usar |

El inicio de sesión es **lo más caro de la API**: una clave bcrypt cuesta ~0,25 s de CPU, así que un solo núcleo atiende unos 5 inicios de sesión por
segundo (medido en [bench/results/dia-de-matricula.md](../bench/results/dia-de-matricula.md)). Una universidad real delegaría esto en su sistema
de identidad. La imagen arranca con un solo proceso de uvicorn; para usar más núcleos hay que añadir `--workers N` al comando.

### Freno contra adivinación de claves

Los códigos de estudiante son consecutivos, así que `POST /auth/login` frena **por código**: con 5 claves erróneas seguidas, ese código
queda bloqueado 30 s, y el bloqueo se duplica con cada fallo más (hasta 15 min). Mientras dura se responde **429** con `Retry-After`
(segundos) y el mismo mensaje genérico de siempre, sin verificar la clave (ni la correcta). Un inicio correcto o una hora sin fallos lo
borra. Vive en la memoria del proceso (no añade consultas a la base); con `--workers N` cada proceso cuenta por su lado. Se ajusta con
`UNIVERSIDAD_LOGIN_FALLOS_MAX` (por defecto 5; 0 lo apaga) y `UNIVERSIDAD_LOGIN_BLOQUEO_BASE` (por defecto 30 s). La clave admite hasta
128 caracteres; bcrypt solo usa los primeros 72 bytes. Detalle en `app/freno.py`.

## Generar tráfico de matrícula y medir

[tools/](tools/) tiene tres programas de Python **sin dependencias** (solo hace falta `python3` en su máquina), que leen las
claves de `university/.env` sin imprimirlas:

| Programa | Para qué |
|---|---|
| `tools/trafico.py` | Genera inscripciones y cancelaciones reales por la API, a una tasa fija (`--tasa 5 --duracion 180`). Determinista en lo que decide el cliente (`--semilla`). Escribe un CSV con cada operación (`--salida`) |
| `tools/sonda_retraso.py` | Mide cuánto tarda un cambio de la base en verse en el motor: cambia el cupo de un grupo y consulta `POST /combinations` cada 150 ms hasta que lo refleja |
| `tools/verificar_motor.py` | Compara lo que ofrece el motor con el cupo de la base: ningún grupo lleno se ofrece y toda asignatura con cupo tiene opciones (y al revés) |

```sh
python3 university/tools/trafico.py --tasa 5 --duracion 180 --salida /tmp/trafico.csv   # 5 operaciones por segundo
python3 university/tools/sonda_retraso.py --muestras 20
python3 university/tools/verificar_motor.py --muestra 30
```

Con `--help` cada uno explica sus opciones. Las mediciones del SDK que los usan están en [sdk/medidas/](../sdk/medidas/README.md).
La base de esta universidad arranca con la extensión `pg_stat_statements` precargada (`command:` en `docker-compose.yml`); para
leerla hay que crearla una vez: `docker exec universidad-db-1 psql -U universidad -d universidad -c "CREATE EXTENSION IF NOT EXISTS pg_stat_statements"`
(lo hace `sdk/medidas/medir.py` solo). Si ya tenía la universidad encendida, `university/start.sh` la recrea con ese cambio y **conserva los datos**.

## Pruebas

```sh
cd university
uv venv --python 3.14 .venv && uv pip install --python .venv/bin/python -r requirements-dev.txt   # una vez (o python3.14 -m venv)
.venv/bin/python -m pytest -q tests
.venv/bin/python -m pytest -q tests --cov=app --cov-report=term-missing   # con cobertura
```

`requirements.txt` es lo que instala la imagen (solo ejecución); `requirements-dev.txt` le suma `pytest`, `pytest-cov` y `httpx` (lo usa el cliente de pruebas).
Los dos `.txt` se generan a partir de los `.in` y no se editan a mano: ver [Dependencias de Python](../CONTRIBUTING.md#dependencias-de-python).

Las pruebas que usan base de datos lanzan un PostgreSQL desechable con Docker (puerto aleatorio en `127.0.0.1`) y
**se omiten con un aviso** si Docker no está disponible, salvo con `CI=true` en el entorno: ahí **fallan** (en integración continua, no probar nada no puede pasar inadvertido). Cubren el token, las reglas de inscripción, la inscripción
en lote (todo o nada, con el motivo y el grupo que falló), la
concurrencia (dos pedidos por el último cupo: gana uno), la administración, el sembrado determinista, las vistas con
el usuario de solo lectura, el freno del inicio de sesión, el contrato JSON de cada ruta (`tests/golden_contrato.json`) y que cada escritura de un grupo actualiza `actualizado_en` (la marca de la lectura incremental).
