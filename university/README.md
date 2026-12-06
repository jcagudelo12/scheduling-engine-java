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
8. **GET /estudiantes/me/inscripciones** muestra lo inscrito y los créditos; **DELETE /inscripciones/{grupo}**
   cancela y devuelve el cupo.

El token es el mismo que aceptará el motor de horarios: su campo `courses` trae las asignaturas habilitadas del
nivel del estudiante que tienen grupos (hasta 12, el máximo del motor). La universidad usa ese mismo token para
reconocerlo (verifica la firma con la llave pública derivada de la privada).

## Administrar el catálogo

Los endpoints `/admin/...` piden la cabecera `X-Admin-Clave` con el valor de `UNIVERSIDAD_CLAVE_ADMIN`. En `/docs`,
llene ese campo en cada endpoint de la sección *administración*.

| Operación | Endpoint |
|---|---|
| Crear un grupo (con horario, jornada, sede y cupo) | `POST /admin/grupos` |
| Cambiar cupo, cupo libre, jornada, sede u horario | `PUT /admin/grupos/{codigo}` |
| Borrar un grupo (con inscripciones, solo con `?forzar=true`) | `DELETE /admin/grupos/{codigo}` |
| Cambiar los créditos de una asignatura | `PUT /admin/asignaturas/{codigo}/creditos` |
| Cambiar el tope de créditos del periodo | `PUT /admin/periodo/max-creditos` |

Al cambiar `cupo_total`, `cupo_libre` se mueve lo mismo, así los cupos ocupados no se pierden. Son los tipos de
cambio que el SDK tendrá que propagar: cupos, altas, bajas y, con créditos o reglas, una carga completa.

## Lo que leerá el SDK

El SDK **no lee las tablas**: lee tres **vistas** (el contrato estable) con el usuario `sdk_lector`, que solo tiene
`SELECT` sobre ellas. Así no puede ver estudiantes ni claves, ni escribir nada por error, y si el esquema interno cambia
solo se reescriben las vistas. Muestran solo el periodo activo.

| Vista | Columnas | Una fila por |
|---|---|---|
| `sdk_grupos` | `section_id`, `course_id`, `capacity`, `available_seats`, `shift` (jornada), `campus` (sede), `day` (1 a 7), `start_minute`, `end_minute` (minutos desde la medianoche) | franja horaria de cada grupo (un grupo sin horario no aparece) |
| `sdk_asignaturas` | `course_id`, `credits` | asignatura con grupos |
| `sdk_reglas` | `max_credits` (0 = sin tope) | periodo activo |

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

## Pruebas

```sh
cd university
uv venv --python 3.12 .venv && uv pip install --python .venv/bin/python -r requirements.txt   # una vez (o python3.12 -m venv)
.venv/bin/python -m pytest -q tests
```

Las pruebas que usan base de datos lanzan un PostgreSQL desechable con Docker (puerto aleatorio en `127.0.0.1`) y
**se omiten con un aviso** si Docker no está disponible. Cubren el token, las reglas de inscripción, la
concurrencia (dos pedidos por el último cupo: gana uno), la administración, el sembrado determinista y las vistas con
el usuario de solo lectura.
