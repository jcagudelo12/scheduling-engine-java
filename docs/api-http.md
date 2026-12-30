# API HTTP

> **Términos técnicos.** Si alguno de estos términos es nuevo, cada enlace lo explica desde cero en [conceptos-base.md](conceptos-base.md), y el [glosario](glosario.md) traduce el vocabulario del dominio: [JSON/HTTP](conceptos-base.md#http-json-y-rest) (formato de los datos y protocolo de la API); [JWT/Bearer](conceptos-base.md#jwt-y-bearer) (token firmado enviado en `Authorization: Bearer`); [EdDSA/Ed25519](conceptos-base.md#firma-eddsa-ed25519-y-llaves-pública-y-privada) (algoritmo de firma con llave pública y privada); [kid](conceptos-base.md#kid-el-identificador-de-la-llave) (nombre de la llave con que se firmó el token); [NATS/JetStream](conceptos-base.md#nats-y-jetstream) (mensajería que guarda en orden el historial del catálogo); [ADR](conceptos-base.md#adr-decisiones-de-arquitectura) (registro de una decisión de arquitectura); [SDK](conceptos-base.md#piezas-del-sdk-propuesto-sql-jdbc-postgresql-yaml-y-cdc) (agente que cada universidad instalaría para enviar su catálogo; todavía no existe); [JVM/JIT](conceptos-base.md#jit-y-calentamiento) (la máquina virtual de Java y su compilador que optimiza el código mientras corre); [Traefik](conceptos-base.md#traefik) (balanceador de carga).

La API que usa el portal de matrícula para pedir combinaciones, más las sondas de salud. Escucha
en `SCHED_HTTP_PORT` (por defecto `8080`) en las instancias con rol `query` o `all`. En el
despliegue con Docker se llega a ella a través de Traefik, en `localhost:8080`.

> **Nota.** El motor devuelve las `SCHED_MAX_COMBINATIONS` mejores combinaciones (**5 por
> defecto**). Si el estudiante no elige criterios, las ordena con **"más cupo primero"** (`seats`; desde el 2026-12-13,
> [ADR 0019](adr/0019-orden-por-defecto-mas-cupo-primero.md); es configurable, ver
> [Orden por defecto](#orden-por-defecto-más-cupo-primero)) y, si pidió evitar franjas, primero cuentan esas (`avoid`). El estudiante puede, además, pedir
> **filtros estrictos** (jornada, sede, franjas en que puede asistir, días libres, máximo de minutos de clase
> por día y mínimo de créditos), que descartan grupos o combinaciones
> ([ADR 0013](adr/0013-filtros-estrictos-del-estudiante.md)), y **elegir y ordenar los criterios**
> con que se comparan las combinaciones (menos días, menos huecos, más cupo, menos cambios de sede,
> `avoid`): campo `criteria`, ver [Criterios de orden](#criterios-de-orden).

> **Rutas que no son del motor.** En el despliegue de desarrollo, el mismo Traefik puede publicar bajo `/universidad/...` la API de la
> [universidad simulada](../university/README.md#entrar-desde-la-página-del-motor-app-con-esta-universidad) (inicio de sesión e
> inscripción), para que el cliente web `/app/` hable con las dos desde un solo origen. No forman parte de este contrato: el motor no las
> conoce ni cambia ninguna de sus rutas o respuestas. El token que esa universidad emite en `POST /universidad/auth/login` es del
> formato descrito abajo.

## Autenticación

Las solicitudes de consulta (`/combinations`, `/alternatives`) exigen un **token firmado por la
institución** ([ADR 0004](adr/0004-contexto-del-estudiante-en-token-firmado.md)) en
`Authorization: Bearer <token>`. `/health`, `/ready` y el [cliente web de demostración](inicio-rapido.md#cliente-de-demostración) (`GET /app/**`, recursos estáticos sin datos de estudiantes) no lo necesitan.

El token es un JWS compacto firmado con **EdDSA (Ed25519)**. El motor lo verifica con la llave
pública de la institución (`SCHED_JWT_PUBLIC_KEYS`); sin la firma válida no confía en nada de su
contenido.

| Parte | Valor |
|---|---|
| Cabecera | `alg` = `EdDSA` (exacto; cualquier otro, incluido `none`, se rechaza). `kid` = llave con que se firmó (obligatorio si hay más de una llave configurada; así se rota). `typ` opcional (`JWT`) |
| `iss` | Debe ser igual a `SCHED_JWT_ISSUER` |
| `aud` | Debe ser, o contener, `SCHED_JWT_AUDIENCE` |
| `sub` | **Identificador del estudiante** (`student_id`) |
| `courses` | **Cursos habilitados** del estudiante (`eligible_courses`): arreglo de ids |
| `max_credits` | **Opcional.** Tope de créditos propio del estudiante: entero de 1 a 500 que **reemplaza** el del periodo (mayor o menor; aplica aunque el periodo no tenga tope). Ausente o `null` = el del periodo. Cualquier otro valor (también `18.0`, `1e1` o `"18"`) invalida el token. Ver [ADR 0024](adr/0024-tope-de-creditos-por-estudiante.md) |
| `iat`, `exp` | Obligatorios. `exp - iat` no puede superar `SCHED_JWT_MAX_TTL_S` (900 s por defecto) |
| `nbf` | Opcional |

Se admite una tolerancia de reloj de `SCHED_JWT_CLOCK_SKEW_S` (30 s por defecto) en `exp`, `nbf` e
`iat`. Un token de más de 8 KB se rechaza sin procesarlo. `sub` y `courses` siguen las mismas
reglas de ids y de cantidad de cursos que el cuerpo ([límites](#límites-de-la-solicitud)).

Con un token válido:

- `student_id` y `eligible_courses` **salen del token**; el cuerpo puede omitirlos. Si el cuerpo
  también los trae y **no coinciden** con el token (el mismo estudiante y el mismo conjunto de
  cursos), la respuesta es `400` en lugar de elegir uno en silencio.
- El tope de créditos también **sale del token**. El cuerpo puede omitir `max_credits` o repetirlo; si trae uno
  distinto, o trae uno y el token no, la respuesta es `400`.
- Las preferencias (`avoid`), `selection` y `enrolled` siguen viniendo en el cuerpo: no las firma
  la institución porque son elecciones del estudiante.

Sin token, con uno inválido, vencido o de otro emisor, la respuesta es siempre la misma, para no
dar pistas: `401` con `WWW-Authenticate: Bearer` y `{ "error": "unauthorized" }`. El motivo
(genérico) y el `kid` quedan en el log del motor; el token y su contenido, nunca.

Para desarrollo, `SCHED_AUTH=none` desactiva la verificación (el contexto vuelve a llegar en el
cuerpo, sin firmar). Como deja la API abierta, una instancia que atiende consultas solo arranca así
si además se define `SCHED_ALLOW_INSECURE_AUTH=true`, y lo advierte en el log. **No lo use fuera de
desarrollo ni de pruebas.** Para generar tokens de prueba: `keygen` y `token` del
[simulador](simulador.md#token-firmado-de-prueba).

Todos los nombres JSON van en `snake_case`.

## `POST /combinations`

Devuelve las combinaciones de grupos sin cruces de horario para los cursos habilitados del
estudiante. Cada combinación tiene exactamente un grupo por curso.

### Solicitud

```http
POST /combinations
Authorization: Bearer <token>
Content-Type: application/json

{
  "avoid": [{ "day": "monday", "start_minute": 360, "end_minute": 480 }],
  "shifts": ["diurna"],
  "campuses": ["Sede Norte"]
}
```

(El estudiante y los cursos salen del token. Con `SCHED_AUTH=none` el cuerpo lleva además
`student_id` y `eligible_courses`, y puede llevar `max_credits`.)

| Campo | Tipo | Obligatorio | Descripción |
|---|---|---|---|
| `student_id` | string | solo con `SCHED_AUTH=none` | Identificador del estudiante en la institución. Con token sale de `sub` |
| `eligible_courses` | string[] | solo con `SCHED_AUTH=none` | Cursos que puede matricular. Los repetidos se ignoran. Con token salen de `courses` |
| `max_credits` | entero | no | Tope de créditos propio del estudiante, de 1 a 500. Con `SCHED_AUTH=none`, un valor inválido es un `400` y ausente o `null` deja el del periodo. Con token manda el claim `max_credits`: aquí solo se puede repetir ([Autenticación](#autenticación)) |
| `avoid` | objeto[] | no | Ventanas que el estudiante prefiere evitar. Mismo formato que `slots` de la respuesta: `day` (`monday` … `sunday`, sin distinguir mayúsculas), `start_minute` y `end_minute` (`[inicio, fin)`, con `0 <= start_minute < end_minute <= 1440`). Ausente o vacío = sin preferencias |
| `shifts` | string[] | no | **Filtro estricto.** Jornadas que el estudiante acepta, por ejemplo `["diurna", "nocturna"]`. Son los textos que la institución puso en cada grupo (campo `shift`); se comparan sin distinguir mayúsculas ni espacios en los extremos. Un grupo sin jornada queda fuera, salvo que sea un [grupo sin horario](#grupos-sin-horario). Ausente o vacío = sin filtro. **No se combina con `allowed`** |
| `campuses` | string[] | no | **Filtro estricto.** Sedes que acepta, por ejemplo `["Sede Norte"]` (campo `campus` del grupo). Misma comparación que `shifts`; un grupo sin sede queda fuera, salvo que sea un [grupo sin horario](#grupos-sin-horario). Ausente o vacío = sin filtro. Se puede combinar con `shifts` o con `allowed` |
| `allowed` | objeto[] | no | **Filtro estricto.** Ventanas en que el estudiante **sí puede asistir**, con el mismo formato que `avoid`. Un grupo solo se acepta si **todas** sus clases caen por completo dentro de estas ventanas. Ausente o vacío = sin filtro. **No se combina con `shifts`** |

| `free_days` | string[] | no | **Filtro estricto.** Días en que el estudiante **no quiere ninguna clase**, con los mismos nombres de día que `avoid` (`monday` … `sunday`, sin distinguir mayúsculas), por ejemplo `["saturday", "friday"]`. Un grupo con alguna clase en esos días queda fuera. Ausente o vacío = sin filtro. Un día desconocido o repetido, o más de 7, es un `400` |
| `max_daily_minutes` | entero | no | **Filtro estricto.** Máximo de **minutos de clase en un mismo día**, sumando todas las asignaturas de la combinación (por ejemplo `360` = 6 horas). De 1 a 1440; un decimal, `0`, un negativo o algo mayor es un `400`. Ausente = sin tope. Se usan minutos, como en `start_minute`: un cliente que pregunta en horas multiplica por 60 |
| `min_credits` | entero | no | **Filtro estricto.** Créditos mínimos que deben sumar las asignaturas pedidas (de 1 a 500; fuera de rango o decimal es un `400`). Ausente = sin mínimo. Si `total_credits` no lo alcanza, no hay combinaciones y la respuesta trae `empty_reason` |
| `criteria` | string[] | no | **Cómo ordenar.** Criterios que el estudiante prioriza, **del más al menos importante**, sin repetir: `days`, `gaps`, `avoid`, `seats`, `campus_changes` (ver [Criterios de orden](#criterios-de-orden)). **Ausente (o `null`) = el orden por defecto del motor**: "más cupo primero" (ver [Orden por defecto](#orden-por-defecto-más-cupo-primero)); `[]` = ninguno (solo la penalización de `avoid`, como antes del 2026-12-13). Un nombre desconocido, repetido, un elemento `null` dentro de la lista (`[null]`) o más de 5 elementos es un `400`; el campo entero en `null` **no** lo es |
| `drop_order` | string[] | no | **Prioridad por materia** ([ADR 0020](adr/0020-prioridad-por-materia-en-combinaciones.md)). Ids de `eligible_courses` que se pueden **quitar** si no existe horario con todas, **de la que se sacrifica primero (la menos importante) a la que se sacrifica al final**. Las que no estén en la lista son obligatorias. Ver [Prioridad por materia](#prioridad-por-materia). Ausente, `null` o `[]` = todas obligatorias, como siempre. Un id inválido, repetido o que no está en las materias de la solicitud es un `400` |

`avoid` es una **restricción suave**: nunca descarta combinaciones, solo las ordena (ver
[Orden y penalización](#orden-y-penalización)). En cambio `shifts`, `campuses`, `allowed`, `free_days`,
`max_daily_minutes` y `min_credits` son **filtros estrictos**: descartan grupos o combinaciones (ver
[Filtros del estudiante](#filtros-del-estudiante)).

### Respuesta `200`

```json
{
  "catalog_seq": 1,
  "stale": false,
  "total_credits": 7,
  "max_credits": 18,
  "complete": true,
  "courses_without_options": [],
  "schedules": [
    {
      "penalty": 0,
      "sections": [
        {
          "section_id": "MAT101-01",
          "course_id": "MAT101",
          "slots": [
            { "day": "monday", "start_minute": 360, "end_minute": 480 },
            { "day": "wednesday", "start_minute": 360, "end_minute": 480 }
          ],
          "shift": "diurna",
          "campus": "Sede Norte",
          "seats_left": 12,
          "almost_full": false
        },
        {
          "section_id": "FIS101-02",
          "course_id": "FIS101",
          "slots": [{ "day": "friday", "start_minute": 480, "end_minute": 600 }],
          "shift": "diurna",
          "campus": "Sede Norte",
          "seats_left": 2,
          "almost_full": true,
          "start_date": "2027-02-01",
          "end_date": "2027-03-28"
        }
      ]
    }
  ]
}
```

| Campo | Descripción |
|---|---|
| `catalog_seq` | Versión del catálogo con que se calculó la respuesta. Es el mismo `seq` que asigna la institución, así que ambos lados saben a qué estado corresponde ([ADR 0003](adr/0003-replica-del-catalogo.md)) |
| `stale` | `true` si la réplica podría no estar al día. Ver [Cuándo `stale` es `true`](#cuándo-stale-es-true) |
| `total_credits` | Suma de créditos de los cursos pedidos (sin contar repetidos). Un curso sin créditos informados por la institución cuenta 0 |
| `max_credits` | Tope de créditos **aplicado**: el propio del estudiante o, si no tiene, el del periodo. `0` significa que no hay tope |
| `complete` | `true` si la búsqueda terminó y el resultado es exacto. `false` si venció el [tiempo máximo de búsqueda](#tiempo-máximo-de-búsqueda). Ver abajo |
| `courses_without_options` | Cursos pedidos que se quedaron **sin ningún grupo candidato**, ya sea por falta de cupo, porque no existen en el catálogo o porque los filtros los descartaron todos. Lista vacía si todos tienen al menos uno. Mientras no esté vacía, `schedules` llega vacío: sirve para decirle al estudiante cuál filtro lo dejó sin opciones |
| `empty_reason` | **Solo aparece cuando la respuesta está vacía por algo que no son los grupos.** Hoy un valor: `"min_credits_not_met"` (los cursos pedidos suman menos que `min_credits`; `schedules` llega vacío y `courses_without_options` también). Sin él, el campo no existe y la respuesta es idéntica a la de antes |
| `dropped_courses` | **Solo aparece cuando no está vacío:** ids de las materias que el motor **quitó** (de las de `drop_order`) para encontrar horario, en el orden de `drop_order`. Con ella, `total_credits` cuenta solo las materias que quedaron y `schedules` solo trae grupos de ellas. `courses_without_options` sigue siendo sobre la solicitud completa. Sin `drop_order`, o si todas cupieron, el campo no existe y la respuesta es idéntica a la de antes |
| `schedules` | Combinaciones compatibles; como máximo `SCHED_MAX_COMBINATIONS` (por defecto 5) |
| `schedules[].penalty` | Penalización de la combinación según `avoid`: número de franjas elegidas que caen en las ventanas a evitar. `0` si no hay `avoid` o no se incumple. Se informa siempre, aunque `avoid` no esté en `criteria` |
| `schedules[].scores` | Solo si la solicitud trae `criteria`: un valor por cada criterio pedido, por nombre y en el mismo orden (ver [Criterios de orden](#criterios-de-orden)). **Sin `criteria`, el campo no aparece**, aunque el orden venga del [valor por defecto](#orden-por-defecto-más-cupo-primero) |
| `schedules[].sections` | Un grupo por cada curso pedido |
| `section_id`, `course_id` | Identificadores del grupo y del curso, tal como los envía la institución |
| `shift`, `campus` | Jornada y sede del grupo, tal como las envió la institución. `null` si no las informó |
| `seats_left` | **Cupo que le quedaba al grupo** en el catálogo con que se calculó la respuesta (el mismo de `catalog_seq`). Se informa solo de los grupos que aparecen en la respuesta y se calcula después de la búsqueda; no influye en ella. Se omite si no se conoce (por ejemplo, un grupo que el estudiante ya tiene inscrito en `/alternatives`). Es el cupo que el motor *sabía*: la universidad puede haberlo llenado ya (ver `stale` y [Sugerencias viejas](../bench/results/dia-de-matricula.md#sugerencias-viejas-de-dónde-viene-el-retraso-y-qué-lo-reduce-2026-12-13)) |
| `almost_full` | `true` si `seats_left` es `SCHED_ALMOST_FULL_SEATS` o menos (**2 por defecto**; `0` = nunca). Es una señal para el cliente (por ejemplo, avisar "casi lleno" antes de inscribirse), no cambia el orden ni descarta nada. Se omite junto con `seats_left` |
| `start_date`, `end_date` | **Solo aparecen en un [grupo con fechas](#grupos-con-fechas)**, que no dura todo el periodo: primer y último día de clases, incluidos, como `AAAA-MM-DD`. Sin ellas los campos no existen y la respuesta es idéntica a la de antes |
| `slots` | Franjas semanales del grupo. **Llega vacío (`[]`)** en un [grupo sin horario](#grupos-sin-horario), por ejemplo uno virtual asincrónico |
| `slots[].day` | `monday` … `sunday` |
| `slots[].start_minute`, `end_minute` | Minutos desde la medianoche. La franja es `[inicio, fin)`: 360–480 es de 06:00 a 08:00, y una clase que termina a las 08:00 no se cruza con otra que empieza a las 08:00 |

Reglas del cálculo:

- **Los créditos se verifican antes de buscar.** Dependen de los cursos y no de los grupos:
  si la suma de créditos de `eligible_courses` supera el tope aplicado (`max_credits` de la respuesta), no se hace la búsqueda y la
  respuesta es `422` (ver [Errores](#errores)). La suma igual al tope se acepta. Los créditos de cada curso y
  el tope del periodo los define la institución en la carga completa
  ([contrato](contrato-institucion.md#créditos-y-reglas-del-periodo)); el tope propio de un estudiante, si lo
  tiene, viene en su token y reemplaza al del periodo.

- Solo se consideran grupos con **cupo disponible** (mayor que 0). Si un cambio deja un grupo en
  0, deja de aparecer en la siguiente respuesta.
- Si algún curso pedido **no tiene grupos con cupo** o no existe en el catálogo, o los filtros
  descartaron todos sus grupos, no hay combinación completa posible y `schedules` llega vacío, con
  código `200`. Esos cursos vienen en `courses_without_options`.
- Las combinaciones salen según los criterios de la solicitud (`criteria`) o, si no los trae, según el
  [orden por defecto](#orden-por-defecto-más-cupo-primero) ("más cupo primero"; con `[]`, **de menor a mayor `penalty`**,
  con empate por ids de grupo). Ver [Orden y penalización](#orden-y-penalización) y
  [Criterios de orden](#criterios-de-orden).

### Prioridad por materia

Por defecto todas las materias de la solicitud son obligatorias: si no hay combinación con todas, `schedules` llega vacío. Con `drop_order` el estudiante dice **cuáles puede sacrificar y en qué orden**, y el motor devuelve el mejor horario con el conjunto de materias **más valioso** que sí quepa.

Ejemplo: `MAT101` y `FIS101` se ofrecen solo a la misma hora, y `QUI101` no se cruza con nada. El estudiante prefiere conservar `MAT101` antes que `FIS101`:

```json
{ "eligible_courses": ["MAT101", "FIS101", "QUI101"], "drop_order": ["FIS101", "MAT101"] }
```

```json
{
  "catalog_seq": 1, "stale": false, "total_credits": 7, "max_credits": 18, "complete": true,
  "courses_without_options": [],
  "dropped_courses": ["FIS101"],
  "schedules": [{ "penalty": 0, "sections": [ "...solo grupos de MAT101 y QUI101..." ] }]
}
```

Reglas:

- **Qué se conserva.** El motor conserva el conjunto lexicográficamente mejor: primero la materia más importante (la **última** de `drop_order`) si cabe, luego la siguiente, y así. No quita "hasta que quepa" desde la menos importante: una materia menos importante que no estorba se conserva (ver el contraejemplo en el [ADR 0020](adr/0020-prioridad-por-materia-en-combinaciones.md)).
- **Si todas caben**, no se quita nada y la respuesta es la de siempre (sin `dropped_courses`).
- **Si ni las obligatorias caben** (las que no están en `drop_order`), la respuesta es vacía y no se quita nada.
- **Créditos.** `max_credits` (el `422`) se verifica sobre la solicitud completa, antes de buscar. `min_credits` se evalúa sobre las materias que **quedan**: si no llega, `schedules` va vacío con `"empty_reason": "min_credits_not_met"` y `dropped_courses` informado.
- **Tiempo.** Todo el proceso comparte el mismo [tiempo máximo de búsqueda](#tiempo-máximo-de-búsqueda). Si se agota antes de probar una materia, esa materia no se agrega (se informa como quitada) y `complete` es `false`: podría haber cabido. Si la primera búsqueda se corta sin hallar nada, no se quita ninguna materia.
- **`/alternatives` también lo usa**, con las reglas propias de la selección y de los grupos inscritos: ver [`POST /alternatives`](#prioridad-por-materia-en-alternatives).

### Filtros del estudiante

`shifts`, `campuses`, `allowed`, `free_days`, `max_daily_minutes` y `min_credits` son **filtros
estrictos**: a diferencia de `avoid`, descartan. Los de grupo (`shifts`, `campuses`, `allowed`, `free_days`) se
aplican **antes de buscar**, junto con el cupo, y después la búsqueda arma, como
siempre, solo combinaciones sin cruces con los grupos que quedaron. Por eso una combinación nunca
trae un grupo que el estudiante filtró.

- **Jornada y sede las define la institución, por grupo, como texto libre** (por ejemplo
  `diurna`, `nocturna`, `sabatina`, `Sede Norte`). El motor no las calcula desde las horas ni
  conoce una lista fija: el cliente debe usar los mismos nombres que la institución
  ([contrato](contrato-institucion.md#datos)). Un grupo al que la institución no le puso
  jornada queda fuera cuando el estudiante filtra por jornada; con la sede, igual (la excepción son los
  [grupos sin horario](#grupos-sin-horario)).
- **Franjas permitidas (`allowed`).** Un grupo se acepta solo si **cada una** de sus clases
  queda **entera** dentro de las ventanas permitidas. Las ventanas del mismo día que se tocan o se
  solapan se unen primero: permitir 06:00–07:00 y 07:00–08:00 acepta una clase de 06:00 a 08:00.
  Una clase de 07:00 a 09:00 con solo 06:00–08:00 permitido **no** se acepta, aunque se solape.
- **Jornada y franjas son excluyentes ("una a la vez").** Enviar `shifts` y `allowed` no vacíos a
  la vez es un `400`. La sede (`campuses`) se combina con cualquiera de las dos.
- **Días libres (`free_days`).** Un grupo con **alguna** clase en uno de esos días no es candidato. Se decide por
  grupo, antes de buscar, igual que la sede.
- **Máximo de minutos por día (`max_daily_minutes`).** A diferencia de los anteriores, **depende de la
  combinación completa**: la suma de minutos de clase de todos los grupos elegidos en cada día no puede pasar del
  máximo (cada clase cuenta en el día en que empieza). Un grupo que **él solo** ya pasa el máximo en algún día
  se descarta antes de buscar; el resto lo comprueba la búsqueda mientras arma la combinación, y descarta los
  grupos de los cursos que faltan que ya no caben. Una clase de 90 minutos con un máximo de 60 deja fuera ese
  grupo. Este tope aplica también a los grupos inscritos de `/alternatives`: es una propiedad de la combinación,
  no del grupo.
- **Mínimo de créditos (`min_credits`).** Toda combinación incluye **todos** los cursos pedidos (el motor nunca
  omite uno), así que sus créditos son siempre los de `total_credits` y no dependen de los grupos. Se compara una
  sola vez, antes de buscar: si `total_credits` es menor, no se busca nada y la respuesta es `200` vacía con
  `"empty_reason": "min_credits_not_met"` (en `/alternatives`, además, `selection_valid` es `false`). Si el
  total supera el tope aplicado (`max_credits`) sigue mandando el `422` de siempre.
- Los filtros se combinan con "y": un grupo debe cumplir todos los que se pidieron. `avoid` sigue
  funcionando igual (ordena) y se puede usar con cualquier filtro.
- En [`/alternatives`](#post-alternatives) los grupos que el estudiante ya tiene **inscritos**
  (`enrolled`) quedan exentos de los filtros.

#### Grupos sin horario

Un grupo **sin franjas** (`"slots": []`), por ejemplo uno virtual asincrónico, no ocupa tiempo: no se cruza con
ningún otro ([ADR 0022](adr/0022-grupos-sin-horario.md)). Los filtros lo tratan así:

| Filtro | ¿Pasa? |
|---|---|
| `allowed`, `free_days`, `max_daily_minutes` | Siempre: no tiene clases que revisar |
| `shifts` | Sí, si no tiene jornada. Si la tiene, debe estar en la lista |
| `campuses` | Sí, si no tiene sede. Si la tiene (por ejemplo `"Virtual"`), debe estar en la lista |

En los criterios de orden aporta 0 días y 0 huecos y no cuenta en los cambios de sede; por eso, con `days`
primero, las combinaciones que lo usan salen arriba. No hay todavía un filtro propio para pedir o evitar los
virtuales: si la institución les pone la sede "Virtual", el estudiante puede incluirla o no en `campuses`.

#### Grupos con fechas

Un grupo puede durar solo parte del periodo, por ejemplo medio semestre o un módulo de cinco semanas
([ADR 0025](adr/0025-grupos-con-fechas.md)). Las fechas las envía la universidad; el estudiante no las pide.

- **Cruce:** dos grupos se cruzan solo si sus franjas se solapan **y** coinciden en alguna fecha de ese día de la semana. Dos mitades a la
  misma hora pueden salir en la misma combinación.
- **`max_daily_minutes`:** se cumple en cada momento del periodo; lo que no coincide en fechas no se suma.
- **`gaps` y `campus_changes`:** si algún grupo de las materias pedidas tiene fechas, el periodo se
  parte en tramos en los que no cambian los grupos vigentes, y vale el **peor tramo**.
- **`days`:** los días distintos de la semana con clase en todo el periodo.
- Lo demás (`avoid`, `allowed`, `free_days`, jornada, sede, cupo y créditos) es igual que en cualquier grupo.
- No se pueden expresar semanas alternas.

### Tiempo máximo de búsqueda

Cada búsqueda tiene un tiempo máximo (`SCHED_SEARCH_TIMEOUT_MS`, por defecto 150 ms; `0` lo
desactiva; [ADR 0009](adr/0009-tiempo-maximo-de-la-busqueda.md)). Si vence antes de terminar, la
respuesta sigue siendo `200` con lo encontrado hasta ese momento y `"complete": false`:

- Cada combinación devuelta es válida (un grupo por curso, sin cruces).
- **No está garantizado** que sean las mejores según `avoid`, ni que lleguen al máximo pedido;
  puede incluso llegar `schedules` vacío aunque exista alguna combinación.
- Con `"complete": true` el resultado es exacto, igual que sin tiempo máximo.

El portal debería avisar al estudiante cuando `complete` es `false`: podría haber mejores
combinaciones.

### Orden y penalización

Las preferencias son restricciones suaves. Si E es el conjunto de ventanas de `avoid`, la
penalización de una combinación es p = Σ |franjas del grupo ∩ E|, sumada sobre sus grupos: cuenta
las franjas elegidas que caen en E. Una franja del grupo "cae" en E si se solapa con alguna
ventana de `avoid` (intervalos `[inicio, fin)`): una clase que termina justo cuando empieza la
ventana no cuenta, un solape parcial sí, y cada franja cuenta una sola vez aunque toque varias
ventanas.

Con `avoid` se devuelven las `SCHED_MAX_COMBINATIONS` combinaciones de **menor penalización de
todas las posibles** (búsqueda exacta), no las primeras encontradas. Sin `avoid` todas tienen
`penalty` 0 y el orden es el de ids de grupo.

### Criterios de orden

El estudiante puede elegir **qué le importa y en qué orden** con `criteria`. Las combinaciones se comparan en
**orden lexicográfico**: gana la que sea mejor en el primer criterio; si empatan, decide el segundo; y así. Si
empatan en todos, salen por ids de grupo (en el orden de los cursos de la solicitud), así que el resultado es único.
No es una suma ponderada: un criterio posterior nunca compensa uno anterior. En todos, **menor es mejor**
salvo `seats`, donde mejor es un cupo mayor.

| Nombre | Qué mide (`scores.<nombre>`) | Mejor |
|---|---|---|
| `days` | Días de la semana con al menos una clase | menos días |
| `gaps` | **Minutos libres entre clases consecutivas de un mismo día**, sumados en la semana (huecos). Una clase que empieza justo cuando termina la anterior no deja hueco; un día con una sola clase tampoco | menos minutos |
| `avoid` | La misma penalización de `avoid` (franjas elegidas que caen en las ventanas a evitar) | menos penalización |
| `seats` | El **menor cupo disponible** entre los grupos elegidos (el grupo más escaso es el que se puede agotar primero) | **mayor** cupo |
| `campus_changes` | Pares de clases consecutivas de un mismo día en **sedes distintas**. Un grupo sin sede informada cuenta como una sede propia ("sin sede"): pasar de un grupo con sede a otro sin sede cuenta como cambio | menos cambios |

Los huecos se miden en minutos y no como cantidad de huecos, porque un hueco de 15 minutos y uno de 4 horas no
pesan igual para el estudiante. El cupo es el
**mínimo** de los grupos (no el promedio) porque el riesgo de quedarse sin uno de los grupos lo marca el más escaso.

Ejemplo:

```http
POST /combinations
{ "criteria": ["days", "gaps", "seats"], "avoid": [] }
```

```json
{
  "schedules": [
    {
      "penalty": 0,
      "scores": { "days": 2, "gaps": 0, "seats": 8 },
      "sections": [ ... ]
    }
  ]
}
```

Notas:

- La búsqueda sigue siendo **exacta** (ramificación y poda con cotas por criterio, [ADR 0006](adr/0006-mejores-combinaciones-con-ramificacion-y-poda.md#nota-2026-12-08-criterios-ordenados-del-estudiante))
  y respeta el [tiempo máximo](#tiempo-máximo-de-búsqueda): si vence, `complete` es `false`.
- Con `criteria` el desempate entre combinaciones iguales es siempre por ids de grupo. Sin él, entre las que
  empatan en la penalización y no caben en el top, cuáles salen depende del orden interno de búsqueda.
- `seats` usa el cupo disponible que el motor tiene en su réplica del catálogo.
- `criteria` solo ordena: no descarta combinaciones ni grupos (eso lo hacen los [filtros](#filtros-del-estudiante)).

#### Orden por defecto: "más cupo primero"

Desde el 2026-12-13 ([ADR 0019](adr/0019-orden-por-defecto-mas-cupo-primero.md)), una solicitud **sin `criteria`** (campo ausente o
`null`) se ordena por `seats`: gana la combinación cuyo grupo más escaso tiene más cupo. Es lo que más reduce las sugerencias
"viejas" (grupos que la universidad ya había llenado): en la prueba de matrícula con 8.000 estudiantes, −75 % de sugerencias
viejas y −33 % de intentos por estudiante, con el mismo éxito ([medición](../bench/results/dia-de-matricula.md#sugerencias-viejas-de-dónde-viene-el-retraso-y-qué-lo-reduce-2026-12-13)).

- **Un `criteria` explícito siempre manda**, incluida la lista vacía: `"criteria": []` pide "ningún criterio" (solo la
  penalización de `avoid` y los ids), que es el orden de antes del ADR 0019.
- **Lo que el estudiante dijo expresamente pesa más que el valor por defecto:** si la solicitud trae `avoid` y no trae
  `criteria`, el orden es `avoid`, luego `seats`. Así "más cupo primero" no ignora las franjas que quiere evitar.
- **No agrega `scores`:** el orden viene del valor por defecto y no de lo que pidió el cliente, así que la respuesta tiene la
  misma forma de siempre (más `seats_left` y `almost_full` en cada grupo).
- **Se configura con `SCHED_DEFAULT_CRITERIA`** (por defecto `seats`; nombres de criterio separados por coma, por ejemplo
  `days,seats`). **Vacío** (`SCHED_DEFAULT_CRITERIA=`) restaura el orden anterior: sin `criteria`, solo `avoid`. Un nombre
  desconocido impide arrancar el servidor.
- Aplica igual a [`/alternatives`](#orden): después de la distancia a la selección, que siempre manda.
- Costo: `seats` usa la búsqueda con criterios (más nodos que la de un solo costo): ~18 µs a ~130 µs de media en el solver (p99 de 0,07 a 1 ms)
  con el catálogo real, sigue muy por debajo del milisegundo (ver [ADR 0019](adr/0019-orden-por-defecto-mas-cupo-primero.md)).

### Límites de la solicitud

Acotan el trabajo que una sola solicitud puede pedir (la búsqueda crece de forma exponencial con
los cursos). Los valores por defecto son los de un pregrado y se cambian con variables de entorno
(ver [inicio rápido](inicio-rapido.md#configuración)):

| Límite | Por defecto | Variable | Aplica a |
|---|---|---|---|
| Cursos por solicitud | 12 | `SCHED_MAX_COURSES` | `eligible_courses`; también `selection` y `enrolled` de `/alternatives` |
| Ventanas a evitar o permitir | 42 | `SCHED_MAX_AVOID` | `avoid` y `allowed` |
| Jornadas por solicitud | 10 | `SCHED_MAX_SHIFTS` | `shifts` |
| Sedes por solicitud | 20 | `SCHED_MAX_CAMPUSES` | `campuses` |
| Longitud de una jornada o sede | 64 caracteres | `SCHED_MAX_FILTER_TEXT_LENGTH` | Cada elemento de `shifts` y `campuses` (no vacío y sin caracteres de control) |
| Longitud de un id | 64 | `SCHED_MAX_ID_LENGTH` | `student_id`, cursos y grupos |
| Tamaño del cuerpo | 65536 bytes (64 KiB) | `SCHED_MAX_BODY_BYTES` | Cuerpo HTTP completo |

Los ids (estudiante, curso y grupo) deben ser no vacíos y usar solo letras ASCII, dígitos, `-`,
`_` y `.`. Estar justo en el límite se acepta; excederlo es un `400` (o `413` para el cuerpo).

### Id de correlación

Toda respuesta (también las de error y los `401`) trae la cabecera `X-Request-Id`. Si la solicitud
envía una, con letras, dígitos, `.`, `_` o `-` (hasta 64 caracteres), se conserva; si no, el motor
genera un UUID. El mismo id aparece en los logs del motor para esa solicitud: indíquelo al reportar un
problema.

### Errores

| Código | Cuándo | Cuerpo |
|---|---|---|
| `401` | Falta el token, o es inválido, vencido, de otro emisor o audiencia, o supera los 8 KB, o trae un `max_credits` inválido. Ver [Autenticación](#autenticación) | `{ "error": "unauthorized" }` y `WWW-Authenticate: Bearer` |
| `400` | El cuerpo trae `student_id` o `eligible_courses` distintos a los del token | `{ "error": "invalid_request", "message": "student_id no coincide con el del token" }` |
| `400` | El cuerpo trae un `max_credits` distinto al del token, o trae uno y el token no | `{ "error": "invalid_request", "message": "max_credits no coincide con el del token" }` |
| `400` | `max_credits` del cuerpo no es un entero entre 1 y 500 | `{ "error": "invalid_request", "message": "max_credits: debe ser un entero entre 1 y 500" }` |
| `400` | El cuerpo falta, no es JSON válido, o un campo tiene un tipo incorrecto (por ejemplo `eligible_courses` como texto) | `{ "error": "invalid_request", "message": "..." }` |
| `400` | Falta `student_id` o `eligible_courses`, o son nulos o vacíos (`se requiere al menos una asignatura`); un id con caracteres no permitidos o demasiado largo; se excede un [límite](#límites-de-la-solicitud) | `{ "error": "invalid_request", "message": "falta student_id" }` |
| `400` | Una ventana de `avoid` es inválida (día desconocido o ausente, `end_minute` no mayor que `start_minute`, fuera de `0..1440`) | `{ "error": "invalid_request", "message": "avoid[0]: ..." }` |
| `400` | Un filtro es inválido: ventana de `allowed` mal formada (`allowed[0]: ...`), jornada o sede vacía, demasiado larga o con caracteres de control, demasiados elementos, o `shifts` y `allowed` enviados a la vez | `{ "error": "invalid_request", "message": "shifts y allowed no se pueden usar a la vez: filtre por jornada o por franjas permitidas, no por las dos" }` |
| `400` | `drop_order` inválido: un id con caracteres no permitidos (`drop_order[0]: solo se permiten letras...`), repetido (`drop_order: 'FIS101' está repetido`), que no está en las materias de la solicitud (`drop_order: 'XXX' no está en eligible_courses`) o con más elementos que materias | `{ "error": "invalid_request", "message": "drop_order: 'FIS101' está repetido" }` |
| `400` | (Solo `/alternatives`) `drop_order` incluye un curso cuyo grupo de `selection` está en `enrolled` | `{ "error": "invalid_request", "message": "drop_order: 'FIS101' tiene el grupo 'FIS101-01' ya inscrito y no se puede quitar" }` |
| `400` | `free_days`, `max_daily_minutes` o `min_credits` inválidos: día desconocido (`free_days[0]: día inválido 'lunes' (monday ... sunday)`), repetido (`free_days: 'monday' está repetido`), más de 7; o un número que no es entero o está fuera de rango (`max_daily_minutes: debe ser un entero entre 1 y 1440`, `min_credits: debe ser un entero entre 1 y 500`) | `{ "error": "invalid_request", "message": "max_daily_minutes: debe ser un entero entre 1 y 1440" }` |
| `400` | `criteria` inválido: un nombre desconocido (se distinguen mayúsculas; los válidos son `days`, `gaps`, `avoid`, `seats`, `campus_changes`), repetido, un elemento nulo dentro de la lista (`"criteria": [null]`) o más de 5 elementos. **No** es un error que todo el campo sea `null` (`"criteria": null`): se trata como si no viniera y se aplica el [orden por defecto](#orden-por-defecto-más-cupo-primero). En `/alternatives` es igual | `{ "error": "invalid_request", "message": "criteria: criterio desconocido 'fama' (use days, gaps, avoid, seats, campus_changes)" }` |
| `413` | El cuerpo supera `SCHED_MAX_BODY_BYTES`. Se corta sin procesarlo | `{ "error": "payload_too_large", "message": "..." }` |
| `422` | Los créditos de los cursos pedidos superan el tope aplicado (el del estudiante o el del periodo), que es el `max_credits` del cuerpo. No se buscó | `{ "error": "credit_limit_exceeded", "total_credits": 21, "max_credits": 18 }` |
| `503` | El motor aún no recibió ninguna carga completa del catálogo, o un puerto de salida (por ejemplo NATS) no está disponible | `{ "error": "service_unavailable", "message": "el servicio no está disponible por ahora; inténtelo de nuevo en un momento" }` |
| `500` | Error interno, incluido un historial inconsistente | `{ "error": "internal_error", "message": "error interno del servidor" }` |
| `405` | Método distinto de `POST` | |

Un cuerpo malo (campo ausente, tipo incorrecto, JSON roto) nunca es un `500`.

Los `503` y `500` siempre traen un cuerpo JSON con `error` y `message`, y el mensaje es **fijo**: nunca incluye el texto de la
excepción interna (podría revelar datos del catálogo, de NATS o del código). El detalle real queda solo en el log del servidor,
que registra apenas el tipo del error. Si ves uno de estos errores, reintenta en unos segundos; si persiste, avisa a quien opera el motor.

Sin asignaturas no hay nada que combinar: `eligible_courses` vacío (o un token con `courses`
vacío) es un `400` con `{ "error": "invalid_request", "message": "se requiere al menos una asignatura" }`,
en `/combinations` y en `/alternatives`. Con un token válido pero sin cursos es `400` y no `401`: la
firma es correcta, lo que no tiene sentido es la solicitud.

### Cuándo `stale` es `true`

La réplica se marca como desactualizada cuando ya no hay garantía de que refleje lo último de la
institución:

- Llegó un cambio con un hueco de `seq`, es decir, se perdió algún evento.
- Se cerró la conexión de cambios (`SyncChanges`) con la institución.

Vuelve a `false` con una carga completa nueva o cuando, tras reconectarse, llega el `seq`
siguiente sin huecos. Mientras tanto **el motor sigue respondiendo** con lo que tiene. El
portal debería avisar al estudiante que los cupos podrían no estar actualizados.

> Con el simulador es normal ver `stale: true` después de un `seats`: cada ejecución abre la
> conexión de cambios, envía un evento y la cierra, y ese cierre cuenta como pérdida de
> conexión. El SDK real mantendrá la conexión abierta.

### Ejemplo con curl

```sh
# TOKEN: ver docs/inicio-rapido.md (la institución lo firma; en desarrollo lo genera el simulador)
curl -X POST localhost:8080/combinations -H "Authorization: Bearer $TOKEN" \
  -H 'content-type: application/json' -d '{}'

# Solo grupos diurnos de la Sede Norte
curl -X POST localhost:8080/combinations -H "Authorization: Bearer $TOKEN" \
  -H 'content-type: application/json' -d '{"shifts":["diurna"],"campuses":["Sede Norte"]}'

# Solo puedo asistir los lunes de 6:00 a 8:00 y de 18:00 a 20:00
curl -X POST localhost:8080/combinations -H "Authorization: Bearer $TOKEN" \
  -H 'content-type: application/json' \
  -d '{"allowed":[{"day":"monday","start_minute":360,"end_minute":480},{"day":"monday","start_minute":1080,"end_minute":1200}]}'
```

## `POST /alternatives`

Cuando un grupo de la selección del estudiante se quedó sin cupo, o la selección tiene un cruce,
propone combinaciones que **conservan la mayor cantidad posible de sus elecciones** y cambian
solo lo necesario, filtradas por cupo. Cada cambio indica qué conflicto resuelve.

### Solicitud

```http
POST /alternatives
Authorization: Bearer <token>
Content-Type: application/json

{
  "avoid": [{ "day": "monday", "start_minute": 360, "end_minute": 480 }],
  "allowed": [{ "day": "tuesday", "start_minute": 480, "end_minute": 720 }],
  "selection": { "MAT101": "MAT101-01", "FIS101": "FIS101-02" },
  "enrolled": ["MAT101-01"]
}
```

La autenticación y los campos son los de [`/combinations`](#solicitud) (el estudiante y los cursos
salen del token; con `SCHED_AUTH=none` el cuerpo trae también `student_id` y `eligible_courses`) más:

| Campo | Tipo | Obligatorio | Descripción |
|---|---|---|---|
| `selection` | objeto | no | Selección actual: `{ "<curso>": "<grupo>" }`. Puede no cubrir todos los cursos. Ausente = sin elecciones |
| `shifts`, `campuses`, `allowed`, `free_days`, `max_daily_minutes`, `min_credits` | | no | Los mismos [filtros estrictos](#filtros-del-estudiante) de `/combinations` (`shifts` y `allowed` no se combinan). Solo los grupos que los cumplen son candidatos, y las alternativas respetan el máximo por día. Con `min_credits` no alcanzado, `alternatives` llega vacío con `empty_reason` |
| `criteria` | string[] | no | Los mismos [criterios de orden](#criterios-de-orden) de `/combinations`, con las mismas reglas: ausente o `null` = orden por defecto, `[]` = ninguno, y un nombre desconocido, repetido, un elemento `null` dentro de la lista o más de 5 es un `400`. Van **después** de la distancia, que siempre manda (ver [Orden](#orden)) |
| `drop_order` | string[] | no | **Prioridad por materia**, como en `/combinations` ([ADR 0020](adr/0020-prioridad-por-materia-en-combinaciones.md#nota-2026-12-13-prioridad-por-materia-también-en-alternatives)): ids de `eligible_courses` que se pueden quitar si no hay ninguna alternativa con todas, de la menos a la más importante. **No puede incluir un curso cuyo grupo de `selection` esté en `enrolled`** (esos no se quitan): es un `400`. Ver [Prioridad por materia en `/alternatives`](#prioridad-por-materia-en-alternatives). Ausente, `null` o `[]` = todas obligatorias, como siempre |
| `enrolled` | lista de grupos | no | Grupos de la `selection` que el estudiante **ya tiene inscritos**. Cuentan como con cupo aunque la réplica marque 0 (quizá el último cupo lo tomó él), no generan `no_seats`, **quedan exentos de los filtros** (ya están inscritos, aunque no cumplan la jornada, la sede o las franjas) y pueden conservarse con `distance` 0. Cada uno debe estar en `selection`, o es un `400`. Ausente = ninguno |

Un curso **sin elección** se elige libremente: aporta distancia 0 con cualquier grupo y aparece
en `changes` con razón `not_selected`. Una elección para un curso que no está en
`eligible_courses`, o un grupo que pertenece a otro curso, es un `400` (también un `enrolled` que no está en `selection`). Un grupo elegido que no
existe en el catálogo cuenta como sin cupo.

### Respuesta `200`

```json
{
  "catalog_seq": 1,
  "stale": false,
  "total_credits": 7,
  "max_credits": 18,
  "selection_valid": false,
  "complete": true,
  "courses_without_options": [],
  "conflicts": {
    "without_seats": [{ "course": "MAT101", "section": "MAT101-01" }],
    "clashes": []
  },
  "alternatives": [
    {
      "distance": 1,
      "penalty": 0,
      "changes": [
        { "course": "MAT101", "from": "MAT101-01", "to": "MAT101-02", "reason": "no_seats" }
      ],
      "sections": [
        {
          "section_id": "MAT101-02",
          "course_id": "MAT101",
          "slots": [{ "day": "tuesday", "start_minute": 480, "end_minute": 600 }],
          "shift": "diurna",
          "campus": "Sede Norte",
          "seats_left": 12,
          "almost_full": false
        },
        {
          "section_id": "FIS101-02",
          "course_id": "FIS101",
          "slots": [{ "day": "friday", "start_minute": 480, "end_minute": 600 }],
          "shift": "diurna",
          "campus": "Sede Norte",
          "seats_left": 2,
          "almost_full": true
        }
      ]
    }
  ]
}
```

| Campo | Descripción |
|---|---|
| `catalog_seq`, `stale`, `total_credits`, `max_credits` | Igual que en `/combinations` |
| `complete` | `true` si la búsqueda terminó y las alternativas son exactas; `false` si venció el [tiempo máximo de búsqueda](#tiempo-máximo-de-búsqueda): las alternativas son válidas pero pueden no ser las mejores |
| `empty_reason` | Igual que en `/combinations`: solo aparece con `"min_credits_not_met"` |
| `dropped_courses` | **Solo aparece cuando no está vacío:** materias que el motor quitó (de las de `drop_order`) para encontrar alternativas, en el orden de `drop_order`. Con ella, `total_credits` cuenta solo las que quedaron y las alternativas solo traen grupos de ellas. Sin `drop_order`, o si no hizo falta quitar nada, el campo no existe |
| `courses_without_options` | Igual que en `/combinations`: cursos pedidos sin ningún grupo candidato (cupo o filtros). El grupo inscrito de un curso cuenta como candidato aunque no pase los filtros |
| `selection_valid` | `true` si la selección cubre todos los cursos, todos sus grupos tienen cupo, cumplen los filtros (salvo los inscritos) y no se cruzan. Entonces la primera alternativa es la propia selección (`distance` 0) |
| `conflicts.without_seats` | Grupos de la selección sin cupo o inexistentes |
| `conflicts.clashes` | Pares `{first, second}` de grupos de la selección con cupo que se cruzan entre sí |
| `alternatives` | Como máximo `SCHED_MAX_ALTERNATIVES` (por defecto 5), en el orden descrito abajo. Vacío si no hay ninguna combinación completa posible |
| `alternatives[].distance` | Cursos con elección cuyo grupo difiere de la selección |
| `alternatives[].penalty` | Igual que `schedules[].penalty` de `/combinations` |
| `alternatives[].scores` | Igual que `schedules[].scores`: solo aparece si la solicitud trae `criteria` |
| `alternatives[].changes` | Un elemento por curso cuyo grupo difiere de la selección, con `from` (`null` si no había elección), `to` y `reason` |
| `alternatives[].sections` | Un grupo por curso pedido, en el mismo formato que `/combinations` |

Razones (`reason`):

| Valor | Significado |
|---|---|
| `no_seats` | El grupo elegido no tiene cupo o no existe |
| `clash` | El grupo elegido tiene cupo pero se cruza con otro grupo con cupo de la selección |
| `not_selected` | El curso no tenía elección (no suma a `distance`) |
| `filtered` | El grupo elegido tiene cupo pero no cumple los filtros del estudiante (jornada, sede o franjas permitidas) y no está inscrito |
| `rearranged` | El grupo elegido era válido; cambia para acomodar los cambios de otros cursos |

### Orden

Las alternativas se ordenan **lexicográficamente**: primero menor `distance` y, entre igual
distancia, menor `penalty`; los empates se resuelven por ids de grupo. No es una suma
ponderada: conservar los grupos elegidos tiene prioridad absoluta sobre `avoid`, así que una
alternativa de distancia 1 con penalización alta va antes que una de distancia 2 con
penalización 0. La búsqueda es exacta: son las mejores de todas las posibles.

Con `criteria`, el orden es: primero menor `distance` (sigue mandando, para conservar la selección), luego los
criterios del estudiante en el orden que dio (en lugar de solo `penalty`; `avoid` cuenta solo si lo incluyó) y, por
último, los ids de grupo. Sin `criteria` se usa el [orden por defecto](#orden-por-defecto-más-cupo-primero) (con `"criteria": []`, todo igual que antes del 2026-12-13). La *prioridad por materia* (qué curso sacrificar
primero) está en la sección siguiente.

### Prioridad por materia en `/alternatives`

Funciona como en [`/combinations`](#prioridad-por-materia) (mismo `drop_order`, mismo `dropped_courses`, mismo conjunto conservado: el lexicográficamente mejor por importancia), con estas reglas propias:

- **Solo si no hay ninguna alternativa con todas las materias.** Si existe al menos una (aunque cambie muchos grupos), se devuelve esa y no se quita nada.
- **Las materias inscritas no se quitan.** Si el grupo que la `selection` tiene para un curso está en `enrolled`, ese curso no puede estar en `drop_order` (`400`, por ejemplo `drop_order: 'FIS101' tiene el grupo 'FIS101-01' ya inscrito y no se puede quitar`). Para el motor es una materia obligatoria.
- **Un curso quitado que estaba en `selection`** no aparece en las alternativas ni en sus `changes`, y `distance` solo cuenta los cursos que se conservan.
- **`selection_valid` y `conflicts`** siguen describiendo la selección original completa, así que con `dropped_courses` lo normal es `selection_valid: false`.
- **Créditos y tiempo**: como en `/combinations` (el `422` sobre la solicitud completa, `min_credits` sobre lo conservado, un único presupuesto de tiempo; una búsqueda vacía que se cortó por tiempo no quita nada).

### Errores

Los de [`/combinations`](#errores): `400` (cuerpo inválido, campos ausentes, límites excedidos,
`avoid` o filtros inválidos, `selection` con un curso no pedido, un grupo de otro curso o un grupo vacío;
cuerpo `{ "error": "invalid_request", "message": "..." }`), `401`, `413`, `422` por créditos, `503` y
`500`. Los límites de `selection` y `enrolled` son los de [cursos](#límites-de-la-solicitud).

### Ejemplo con curl

```sh
curl -X POST localhost:8080/alternatives -H "Authorization: Bearer $TOKEN" \
  -H 'content-type: application/json' \
  -d '{"selection":{"MAT101":"MAT101-01","FIS101":"FIS101-02"}}'
```

## Sondas

| Endpoint | Responde `200` cuando | Si no | Lo usa |
|---|---|---|---|
| `GET /health` | El proceso está vivo | | Orquestador (liveness) |
| `GET /ready` | La réplica está al día (leyó el historial de NATS, tiene un catálogo cargado y no está `stale`) **y** la JVM ya se calentó (solo roles `query` y `all`, con `SCHED_WARMUP=on`) | `503` | Healthcheck de Docker, Traefik y readiness en Kubernetes |

`/ready` refleja el estado **actual**, no solo el arranque. Responde `503` mientras no haya
catálogo cargado (historial vacío), si se pierde la sincronía (hueco de `seq`, cierre del
stream de cambios, caída de NATS en el follower) y mientras la instancia relee el historial.
Vuelve a `200` cuando se aplica una carga completa (o, si solo se cerró el stream sin hueco,
con el siguiente cambio en orden). Así el balanceador no envía tráfico a una réplica `stale`.
Ver [ADR 0005](adr/0005-varias-instancias-con-historial-compartido.md).

Con `SCHED_WARMUP=on` (por defecto), cuando la réplica tiene por primera vez un catálogo al día la instancia ejecuta consultas
sintéticas en proceso durante 10-60 s y **sigue respondiendo `503` en `/ready` hasta que termina**; `/health` responde `200`
desde el arranque. El calentamiento se hace una sola vez por proceso: si después la réplica queda `stale` y se recupera, `/ready`
vuelve a `200` sin calentar otra vez. Ver [Calentamiento de la JVM](inicio-rapido.md#calentamiento-de-la-jvm).
