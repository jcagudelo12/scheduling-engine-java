# Día de matrícula de punta a punta (universidad + SDK + motor)

Fecha de las corridas: 2026-12-09. Una sola corrida por configuración (sin repeticiones: lea las diferencias pequeñas con cuidado).

> **Si es tu primera vez.** Una *prueba de carga* hace que muchos usuarios falsos usen el sistema a la vez para ver dónde se rompe o se vuelve lento.
> Aquí cada usuario falso es un **estudiante** que hace lo mismo que la página `/app/`. Un *percentil* (p50, p95, p99) dice cuánto tardó la solicitud más
> lenta del 50 %, 95 % o 99 % de los casos (p95 = 1.500 ms significa que 95 de cada 100 solicitudes tardaron 1.500 ms o menos). Un *cuello de botella*
> es la pieza que se llena primero y limita a todas las demás. Los términos de red y Docker están en [conceptos-base.md](../../docs/conceptos-base.md).

## Qué se simuló

Un "primer día de matrícula": a las 8:00 se abre el sistema y llegan miles de estudiantes. Cada uno, con la pila **completa** y todo por el mismo origen (Traefik):

1. `POST /universidad/auth/login` con su código y clave: recibe el token.
2. `POST /combinations` al motor. Mezcla: 70 % sin filtros; 25 % con filtros (`shifts`, `campuses`, `free_days`, `max_daily_minutes`) y, de ellos, el 60 % también con `criteria`;
   5 % solo con `criteria`. Si los filtros no dejan ninguna combinación, quita los filtros y vuelve a pedir.
3. "Piensa" de 1 a 3 segundos (elige la primera combinación el 60 % de las veces; si no, otra de las ofrecidas) y hace `POST /universidad/inscripciones/lote` (todo o nada).
4. Si la universidad responde un conflicto (casi siempre `sin_cupo`), pide `POST /alternatives`, elige una distinta y reintenta, **hasta 4 inscripciones**. Si no quedan opciones o se agotan los intentos, abandona.

- **Llegadas:** un pico de apertura. En 100 s: rampa de 15 s (de 1 a la tasa pico por segundo), meseta de 45 s y descenso de 40 s hasta el 5 % del pico. Con 8.000 estudiantes el pico es de **109 estudiantes por segundo**.
- **Universidad:** 8.000 estudiantes, 909 asignaturas, 2.183 grupos y **40.977 cupos** (los de `seed.py --apertura --factor-cupo 0.5`: todos los grupos con el cupo completo libre y la mitad de los cupos habituales). Hay competencia real:
  el motor ordena las combinaciones de forma determinista, así que a todos les ofrece primero los mismos grupos (el "efecto manada").
- **Pila:** NATS, ingesta, **2 réplicas del motor**, Traefik, Prometheus, el SDK (modo incremental, lee cada 2 s, su valor por defecto), la universidad (1 proceso de uvicorn, como la imagen) y PostgreSQL 17.
  Cada servicio va en **núcleos fijos** para saber quién se satura (16 hilos = 8 núcleos con 2 hilos): k6 `0-3`, Traefik `4,5`, motor `6-9` (compartidos por las 2 réplicas), universidad `10,11`, PostgreSQL `12,13`, NATS, ingesta, SDK y Prometheus `14,15`.
- **Límites de Traefik quitados** (`DM_LIMITES=libres`): todo el tráfico sale de una sola IP (k6) y los límites por IP de `deploy/` (50 solicitudes por segundo, 5 inicios de sesión por segundo)
  medirían el limitador, no el sistema. Con estudiantes reales cada uno tiene su IP; ver la recomendación 6.

Cada nivel parte de cero (sin inscripciones, cupos completos, motor sincronizado con la base). Al terminar, se espera a que la base quede quieta y a que el motor coincida con ella, y solo entonces se verifica.

## Cómo correrlo

```sh
bench/dia-de-matricula.sh                  # niveles 1.000, 2.500, 5.000 y 8.000 estudiantes (unos 20 minutos)
DM_LOGIN=omitir bench/dia-de-matricula.sh  # con la sesión ya abierta (sin bcrypt), como las tablas de abajo
```

Las variables y los archivos están en [bench/README.md](../README.md#día-de-matrícula-de-punta-a-punta-universidad--sdk--motor) y en el encabezado del script. Las corridas de este informe:

| Corrida | Comando (resumido) | Archivos |
|---|---|---|
| `antes` | `DM_NIVELES="300 600 1000" DM_DURACION=60` con el código de la universidad **antes** de corregirlo (población de 1.000) | `tablas-antes.md` |
| `despues` | igual, con la corrección del pool y del inicio de sesión | `tablas-despues.md` |
| `sesion` | `DM_LOGIN=omitir DM_NIVELES="1000 2500 5000 8000"` (con las dos correcciones) | `tablas-sesion.md` |
| `escala` | `sesion` con 2 procesos de la API en 4 hilos y PostgreSQL en 4 hilos (`DM_API_TRABAJADORES=2 DM_API_CPUS=8-11 DM_DB_CPUS=12-15`, k6 en `0,1`, Traefik `2,3`, motor `4,5`), niveles 5.000 y 8.000 | `tablas-escala.md` |
| `sdk500` | `sesion` a 2.500 con el SDK leyendo cada 500 ms (`DM_SDK_INTERVALO_MS=500`) | `tablas-sdk500.md` |

Todos los datos por nivel están en `nivel-<corrida>-<estudiantes>.json` (esta carpeta). Los registros crudos de k6 y el muestreo de CPU quedan en `crudos/` y no se versionan.

## Resultados por nivel

### Inicio de sesión real (con bcrypt), antes y después de la corrección

La universidad verifica cada clave con bcrypt (~0,25 s de CPU). Aquí la universidad tiene **un solo núcleo (2 hilos)**.

| Corrida | Estudiantes (pico/s) | Éxito | Login p50 / p95 | Inscripción p50 / p95 | Fallos | CPU API / PostgreSQL (media) |
|---|---|---:|---|---|---|---|
| antes | 300 (6,8) | 99,0 % | 1,7 s / 2,5 s | 0,5 s / 1,3 s | 0 | 154 % / 21 % |
| antes | 600 (13,6) | **6,2 %** | 30 s / 30 s | 30 s / 30 s | 512 de tiempo agotado; **216 `PoolTimeout` (500) en el registro** | 32 % / 3 % |
| antes | 1.000 (22,7) | **0,0 %** | 30 s / 30 s | - | 822 inicios de sesión sin respuesta; 240 `PoolTimeout` | 8 % / 2 % |
| después | 300 (6,8) | 99,3 % | 1,6 s / 2,9 s | 79 ms / 121 ms | 0 | 156 % / 21 % |
| después | 600 (13,6) | 61,7 % | 23 s / 30 s | 76 ms / 131 ms | 220 inicios de sesión de más de 30 s; **0 `PoolTimeout`** | 199 % / 20 % |
| después | 1.000 (22,7) | 34,0 % | 30 s / 30 s | 78 ms / 124 ms | 552 inicios de sesión de más de 30 s; 0 `PoolTimeout` | 200 % / 15 % |

El "antes" se **desplomaba** (la API quedaba casi ociosa, con la CPU en 8 %, pero nadie conseguía respuesta). El "después" degrada de forma ordenada: la inscripción sigue en ~80 ms y lo único que
se encola es el inicio de sesión, que es CPU pura (la API está al 200 % de sus 2 hilos y PostgreSQL al 20 %).

### Estudiantes con la sesión ya abierta (`sesion`): el resto del flujo

Las tablas completas (con CPU de cada contenedor) están en `tablas-sesion.md`. Los tiempos son milisegundos; "éxito" es el % de estudiantes que **llegaron al sistema** y terminaron inscritos.

| Estudiantes (pico/s) | Éxito | Intentos por estudiante (media) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx y tiempos agotados | Descartados por k6 |
|---|---:|---:|---|---|---|---:|---:|
| 1.000 (13,6) | 98,6 % | 1,19 | 3 / 3 / 5 | 37 / 77 / 92 | 3 / 3 / 4 | 0 | 0 |
| 2.500 (34) | 91,6 % | 1,54 | 2 / 3 / 4 | 42 / 99 / 147 | 2 / 2 / 3 | 0 | 0 |
| 5.000 (68) | 72,7 % | 2,05 | 2 / 3 / 5 | **3.522 / 6.165 / 6.463** | 2 / 2 / 3 | 0 | 565 |
| 8.000 (109) | 58,8 % | 2,29 | 2 / 3 / 4 | **11.032 / 16.952 / 17.172** | 2 / 3 / 3 | 0 | 1.922 |

- **El motor no es el límite.** `/combinations` y `/alternatives` responden en 2 a 5 ms en todos los niveles (hasta ~100 solicitudes por segundo de `/combinations` en una ventana de 5 s) y sus réplicas usan ~7 a 12 % de CPU. El tiempo medio que el motor dice haber gastado por solicitud es de **menos de 1,3 ms**.
- **Qué terminó pasando con los estudiantes (8.000):** 3.582 inscritos, 1.929 agotaron los 4 intentos, 576 no tenían opciones (una de sus asignaturas se quedó sin ningún grupo con cupo; el token fija las asignaturas, así que no pueden pedir menos) y 1.922 nunca entraron porque k6 los descartó (ver "Lo que no se verificó").
- **Éxito bajo con cupos de sobra.** En el nivel de 8.000 solo se ocuparon 19.803 de 40.977 cupos y 438 de 2.183 grupos se llenaron: la mayoría de los fracasos son de estudiantes cuyas combinaciones caen justo en los mismos grupos populares
  (efecto manada) y de que la inscripción es **todo o nada** (un grupo agotado de 7 tira la combinación entera).

### `sin_cupo` y "sugerencia vieja"

`sin_cupo` es la respuesta de la universidad cuando un grupo de la combinación ya no tiene cupo. Cada una se clasifica con la hora en que PostgreSQL **confirmó** la transacción que tomó el último cupo del grupo:

- **Vieja:** el grupo ya estaba agotado **cuando el estudiante pidió** la sugerencia: el motor ofreció algo que la universidad ya no tenía (retraso del SDK).
- **En vuelo:** se agotó mientras el motor calculaba la respuesta (casi nunca).
- **Carrera:** se agotó **después** de recibir la sugerencia y **antes** de inscribir (mientras el estudiante "pensaba"): no se evita con un SDK más rápido.

| Estudiantes | `sin_cupo` | Vieja | Carrera | Edad de la vieja p50 / p95 (ms) | Al pedir alternativas el motor aún ofrecía el grupo agotado | Reintentos con los mismos grupos |
|---|---:|---:|---:|---|---:|---:|
| 1.000 | 207 | 93 (45 %) | 113 | 911 / 1.855 | 47 de 194 | 0 |
| 2.500 | 1.529 | 630 (41 %) | 897 | 801 / 2.119 | 317 de 1.341 | 0 |
| 5.000 | 5.704 | 1.328 (23 %) | 4.372 | 886 / 2.261 | 714 de 4.692 | 1 |
| 8.000 | 10.107 | 1.434 (14 %) | 8.670 | 884 / 2.247 | 679 de 8.178 | 4 |
| 2.500 con el SDK a 500 ms | 1.132 | **184 (16 %)** | 946 | 230 / 683 | 19 de 1.009 | 0 |

A mayor carga, más fracasos son de **carrera** (más gente compitiendo durante el mismo "pensar"). La edad de las sugerencias viejas (p50 ~0,9 s, p95 ~2,2 s) coincide con el intervalo de lectura del SDK (2 s). Con el SDK leyendo cada 500 ms
las sugerencias viejas bajan del 41 % al 16 % de los `sin_cupo` y el éxito sube de 91,6 % a 94,2 % (una sola corrida por configuración).

### Retraso del SDK (base → motor)

Tiempo entre el cambio en la base y su confirmación por el motor (histograma `sdk_retraso_publicacion_seconds`), con lectura cada 2 s:

| Estudiantes | p50 | p95 | p99 | Cambios publicados | Lectura de la base p95 | Errores del SDK |
|---|---:|---:|---:|---:|---:|---:|
| 1.000 | 1,55 s | 3,58 s | 4,72 s | 5.646 | 0,07 s | 0 |
| 2.500 | 1,54 s | 3,64 s | 4,73 s | 11.493 | 0,07 s | 0 |
| 5.000 | 1,52 s | 2,93 s | 4,35 s | 15.628 | 0,10 s | 0 |
| 8.000 | 1,56 s | 2,95 s | 4,44 s | 17.122 | 0,10 s | 0 |
| 2.500 a 500 ms | 0,55 s | 1,36 s | 2,41 s | - | - | 0 |

El retraso **no crece con la carga**: lo domina el intervalo de lectura, no el trabajo (el SDK usa ~10 % de un hilo, leyó entre 53.000 y 77.000 filas por nivel y no tuvo errores, reconexiones ni cargas completas).

## El cuello de botella

La respuesta depende de qué se mida; en este orden aparecen:

1. **El inicio de sesión (bcrypt) de la universidad.** Con sesión real, un núcleo de la API atiende **unos 5 inicios de sesión por segundo** (cada clave cuesta ~0,25 s de CPU).
   Evidencia (`despues`): con 6,8 llegadas por segundo todo va bien (login p50 1,6 s), pero con 13,6 y 22,7 por segundo el login se encola hasta los 30 s mientras la API está **al 200 % de sus 2 hilos** y PostgreSQL al 15-20 %.
   El motor y el resto del flujo seguían sanos (inscripción 76 a 78 ms). En una universidad real esto lo haría su sistema de identidad.
2. **PostgreSQL (CPU), después de quitar el login.** En `sesion` la inscripción pasa de p95 99 ms (2.500 estudiantes) a 6,2 s (5.000) y 17 s (8.000). Con 5.000 estudiantes PostgreSQL promedia **157 % de sus 200 %** (p95 198 %)
   y la API 80 %; con 8.000, 170 % y 86 %. Los motores, 11-12 %; Traefik, 18-24 %; el SDK, 12 %; k6, 30-39 %. En `pg_stat_statements`, la consulta que bloquea el grupo para inscribir (`SELECT ... FOR UPDATE`) pasa de 0,17 ms
   de media (1.000 estudiantes) a **3,9 ms (5.000), con 125 s de espera en total**, mientras el resto de las consultas siguen en 0,1 a 0,35 ms: es la **cola de los grupos más populares** (todos compiten por las mismas filas).
   Además `grupos` no admite actualizaciones "HOT" (`n_tup_hot_upd = 0` de 49.677 actualizaciones) porque la migración de lectura incremental indexa `actualizado_en`, que cada inscripción cambia: cada inscripción escribe versiones nuevas de la fila y de su índice.
3. **Al darle más núcleos se mueve, no desaparece** (`escala`: API con 2 procesos y 4 hilos, PostgreSQL con 4 hilos):

   | Estudiantes | Éxito | inscripción p50 / p95 / p99 (ms) | CPU API (media) | CPU PostgreSQL (media / p95, de 400 %) | Descartados |
   |---|---:|---|---:|---|---:|
   | 5.000 | 73,4 % | **72 / 131 / 176** (antes 3.522 / 6.165 / 6.463) | 110 % | 175 % / 288 % | 58 |
   | 8.000 | 55,1 % | **394 / 1.159 / 1.442** (antes 11.032 / 16.952 / 17.172) | 128 % | 231 % / 398 % | 472 |

   La latencia de inscripción cae 30 a 50 veces, pero con 8.000 estudiantes PostgreSQL vuelve a tocar el techo de sus 4 hilos en el pico (p95 398 %): el siguiente límite sigue siendo la base de datos.
   (El éxito de `escala` es casi el mismo que el de `sesion`: lo limitan los cupos y el efecto manada, no la capacidad.)

## Consistencia

Al final de **cada** nivel (`sesion`, `escala`, `sdk500`, `antes` y `despues`) se consulta PostgreSQL directamente y el motor. En todos los niveles:

| Comprobación | Resultado |
|---|---|
| Grupos con más inscritos que su capacidad | **0** |
| Cupo libre negativo o mayor que el total; o `cupo_total - cupo_libre` distinto de las inscripciones del grupo | **0** |
| Inscripciones a medias (lo que hay en la base de cada estudiante es exactamente lo que la universidad le confirmó, o nada) | **0** |
| Estudiantes con choque de horario | **0** |
| Estudiantes por encima del tope de créditos; asignatura repetida; asignatura no habilitada | **0** |
| Deadlocks de PostgreSQL | **0** |
| Catálogo del motor frente a la base (el cupo **exacto** de cada uno de los ~2.183 grupos, tres pasadas) | **0 discrepancias** |
| Errores 5xx del motor | **0** |

El cupo del motor se lee con un token de una sola asignatura y `POST /alternatives` con `criteria: ["seats"]`, que devuelve el cupo exacto del grupo (o lo lista sin cupo). Se comparan todos los grupos, no una muestra.

Dos aclaraciones: (1) tras terminar k6, la API **sigue procesando solicitudes que el cliente ya abandonó por tiempo de espera**; una corrida preliminar a 8.000 comparó el motor con una base que aún se movía y mostró 26 grupos
con un cupo de más, que era un artefacto de medición, no un fallo del SDK. Por eso el script espera a que la base quede quieta y a que el motor la alcance antes de verificar. (2) Esas solicitudes abandonadas **sí se inscriben**: en esa misma corrida, de 3.814
inscripciones que el estudiante vio como error por tiempo agotado, **1.056 (28 %) sí quedaron completas** en la base (y ninguna a medias).

## Errores encontrados y corregidos

### 1. El pool de conexiones se bloqueaba: `PoolTimeout` (500) con la base casi ociosa (universidad)

- **Síntoma** (`antes`): con 13,6 llegadas por segundo (un solo núcleo para la API), 216 `PoolTimeout` en el registro, 30 s para cualquier cosa, 6 % de éxito y 0 % con 22,7 por segundo, con PostgreSQL al 3 % y la API al 8-32 %.
- **Causa.** Dos cosas combinadas: (a) el inicio de sesión **mantenía una conexión del pool (10 en total) mientras bcrypt verificaba la clave**; (b) cada solicitud pedía su conexión dentro de una dependencia de FastAPI que corre en el grupo
  de hilos (40). Con más de 40 solicitudes simultáneas, todos los hilos quedaban esperando una conexión, y las solicitudes que **ya la tenían** no conseguían un hilo para terminar: un bloqueo mutuo que solo se soltaba a los 30 s con `PoolTimeout`.
  Afectaba a todos los endpoints, no solo al login.
- **Corrección** (`university/app/main.py`): a la base entran, a la vez, tantas solicitudes como conexiones tiene el pool (un semáforo asíncrono: las demás esperan sin ocupar un hilo); el login ya no retiene una conexión durante bcrypt
  y limita cuántas claves verifica a la vez (por defecto, los núcleos del proceso). Nuevas variables `UNIVERSIDAD_DB_POOL`, `UNIVERSIDAD_DB_POOL_TIMEOUT` y `UNIVERSIDAD_LOGIN_SIMULTANEOS`.
- **Pruebas** (`university/tests/test_inscripcion.py`): `test_login_no_retiene_una_conexion_mientras_verifica_la_clave`, `test_una_avalancha_de_inicios_de_sesion_no_bloquea_el_resto` y `test_muchas_solicitudes_a_la_vez_no_bloquean_el_pool_de_conexiones`
  (70 solicitudes con un pool de 2). Se comprobó que **las tres fallan con el código anterior** (la tercera con 500) y pasan con el nuevo.

### 2. Sin descriptores de archivo: "Too many open files" y 340.000 errores en el registro (universidad, Docker)

- **Síntoma** (corrida preliminar de 8.000, con el arreglo 1 ya aplicado): éxito de 28 a 31 %, 3.800 inscripciones sin respuesta y el registro de la API con **2 millones de líneas y 339.000 trazas** `OSError: [Errno 24] Too many open files` de `socket.accept()`.
- **Causa:** Docker deja el límite de archivos abiertos del proceso en **1.024**. Con miles de solicitudes en espera, a través de Traefik, la API ya no podía aceptar conexiones (y el bucle de aceptación se quedaba reintentando sin parar).
- **Corrección** (`university/docker-compose.yml`): `ulimits: nofile` de 65.536. Con eso, el mismo nivel de 8.000 estudiantes sube de ~30 % a **58,8 %** de éxito y el registro de la API queda sin una sola traza.
- **Sin prueba automática** (es configuración de Docker): se verificó con la corrida `sesion` a 8.000 (0 trazas, 0 `Too many open files`).

### Observaciones que no son errores del código (para decidir)

- **Una solicitud abandonada por el cliente sigue ejecutándose** en la universidad: el estudiante ve "no respondió a tiempo" y, en 28 % de esos casos, quedó inscrito. La página ya le dice que revise su inscripción antes de reintentar; sería mejor una clave de idempotencia.
- **No hubo errores del motor ni del SDK:** ningún 5xx, ninguna reconexión, ninguna carga completa de respaldo, el catálogo siempre coincidió y **no se cambió código del motor ni del SDK**.

## Recomendaciones

1. **Inicio de sesión.** No verificar claves con bcrypt en la misma API que inscribe: delegarlo en el sistema de identidad (SSO) o, mientras no, dedicarle núcleos (~5 inicios de sesión por segundo por núcleo) y subir `UNIVERSIDAD_LOGIN_SIMULTANEOS` solo si hay núcleos.
2. **PostgreSQL es el límite del flujo de inscripción.** Dar más núcleos a la base y a la API lo mueve (lo comprobó `escala`), pero lo que más pesa es la **cola de los grupos populares** y las escrituras por inscripción.
   Ideas, sin medirlas: validar el cupo de todos los grupos del lote **antes** de bloquear (los fracasos por `sin_cupo` son la mayoría de los lotes y hoy hacen trabajo y reversión inútiles), y revisar si el índice `actualizado_en` vale lo que cuesta (impide las actualizaciones HOT).
3. **El SDK a 500 ms** reduce a menos de la mitad las sugerencias viejas y cuesta poco (lectura de ~0,07 s; ~10 % de un hilo). Para un día de matrícula merece la pena; sigue habiendo `sin_cupo` de carrera (la mayoría) que ningún intervalo evita.
4. **Efecto manada.** Más del 75 % de los `sin_cupo` son carreras del tiempo de "pensar": todos reciben primero los mismos grupos. Hipótesis a probar: que `/app/` use por defecto `criteria: ["seats"]` (prefiere combinaciones con más cupo) y reparta la demanda. No se midió.
5. **Contar con las solicitudes que el cliente abandona.** Una inscripción lenta no se cancela: el lote sigue y el estudiante puede inscribirse sin saberlo. Añadir un límite de concurrencia/espera en la API (responder 503 pronto en vez de encolar 30 s) y una clave de idempotencia.
6. **Límites por IP de Traefik** (50 solicitudes por segundo y 5 inicios de sesión por segundo): con estudiantes detrás de un NAT o proxy (una red de campus), **todos compartirían esa IP** y se bloquearían entre sí. Si el sistema se expone así, ajustar `ipstrategy` o los límites; esta prueba los quitó a propósito.
7. **El motor sobra para esta carga:** con 2 réplicas en 4 hilos (compartidos) atiende más de 100 solicitudes por segundo con ~10 % de CPU y 2 a 5 ms.

## Lo que no se verificó (y limitaciones)

- Una sola corrida por configuración: no hay intervalos de confianza. Las diferencias de unos pocos puntos (por ejemplo, 73,4 % frente a 72,7 %) no son concluyentes. `antes`/`despues` usan una población de 1.000 estudiantes (1.829 grupos); el resto, de 8.000 (2.183 grupos).
- **Estudiantes descartados por k6** ("Descartados" en las tablas: 565 con 5.000 y 1.922 con 8.000 en `sesion`): iteraciones que k6 no pudo iniciar porque no tenía una VU libre mientras las anteriores esperaban la inscripción lenta. No entran en el % de éxito (que cuenta a quienes sí llegaron). Con la API lenta,
  su efecto real es de más carga acumulada, no menos.
- El nivel de 8.000 es mucho mayor que lo que atienden ~4 hilos de PostgreSQL: el límite de `escala` (4 hilos) es de esta máquina, no una cifra de producción. PostgreSQL no se ajustó (`shared_buffers`, `synchronous_commit`, etc.) ni se perfiló por dentro: la causa de la CPU alta se atribuye a la cola de bloqueos y a las escrituras por la evidencia de `pg_stat_statements` y de las tablas, no con un perfilador.
- El inicio de sesión real solo se midió hasta 1.000 estudiantes con un núcleo (`antes`/`despues`); el resto de los niveles omiten el login (tokens firmados con la llave de desarrollo, con los mismos `courses` que daría el login). No se midió un día de matrícula con login real y más núcleos.
- Los "segundos hasta catálogo consistente" de las tablas (~6,6 s) incluyen los 5 s que el script espera a que la base quede quieta: el motor alcanzó a la base ~1 s después.
- Los límites de Traefik se quitaron (ver arriba); los tiempos incluyen Traefik pero no un cliente real (red, TLS, navegador). Los resultados valen para esta máquina (16 hilos) y esta configuración de núcleos.

## Después de la revisión de calidad y seguridad (2026-12-13)

Se repitió la prueba tras fusionar la revisión de calidad y seguridad (ver el resumen de cambios abajo). Se reconstruyeron todas las imágenes (`DM_CONSTRUIR=1`) y se usó **la misma configuración** que las corridas de arriba para poder comparar: mismos niveles, 100 s de ventana, factor de cupo 0,5, 2 réplicas del motor, mismos núcleos fijos (la máquina sigue siendo de 16 hilos). Una sola corrida por configuración, así que las diferencias pequeñas no son concluyentes.

> **Qué cambió entre las dos tandas.** Universidad: la inscripción por lote bloquea todos los grupos en **una** consulta (8 consultas por lote de 6 grupos en vez de 49), límite de intentos fallidos de inicio de sesión por cuenta (429 tras 5 fallos), dependencias nuevas (fastapi 0.168, starlette 1.10) y contenedor sin root.
> Despliegue: dos usuarios de NATS (`ingest` y `query`), Traefik habla con Docker a través de un docker-socket-proxy, límites de recursos (motor 1 GB y 2 núcleos por réplica) y chequeos de salud, puertos solo en 127.0.0.1. Java: refactores sin cambio de rendimiento previsto.

| Corrida nueva | Comando (resumido) | Se compara con | Archivos |
|---|---|---|---|
| `cs-sesion` | `DM_LOGIN=omitir DM_SDK_INTERVALO_MS=2000 DM_ETIQUETA=cs-sesion`, niveles 1.000, 2.500, 5.000 y 8.000 | `sesion` | `tablas-cs-sesion.md` |
| `cs-sdk500` | 2.500 estudiantes, `DM_SDK_INTERVALO_MS=500`, población de 8.000 | `sdk500` | `tablas-cs-sdk500.md` |
| `cs-escala` | `DM_API_TRABAJADORES=2 DM_API_CPUS=8-11 DM_DB_CPUS=12-15`, k6 `0,1`, Traefik `2,3`, motor `4,5`, niveles 5.000 y 8.000 | `escala` | `tablas-cs-escala.md` |
| `cs-login` | inicio de sesión **real**, niveles 300, 600 y 1.000, 60 s | `despues` | `tablas-cs-login.md` |

El SDK se fijó a 2 s (`DM_SDK_INTERVALO_MS=2000`) porque las corridas de referencia son anteriores al intervalo adaptable (2026-12-10); sin eso, el SDK de hoy leería cada 0,5 a 2 s y no sería comparable.

### Resultado en una frase

**La inscripción es entre 2 y 600 veces más rápida y la API ya no se encola; no hubo ningún error nuevo ni de consistencia.** Con 8.000 estudiantes y la configuración base (1 proceso de la API, 2 hilos), la inscripción pasó de p95 = 16,9 s a 77 ms.

### Antes y después, por nivel (sesión ya abierta)

Milisegundos. "Antes" = `sesion` (2026-12-09); "Después" = `cs-sesion`.

| Estudiantes | Éxito (antes → después) | Intentos medios | Inscripción p50 / p95 / p99, antes | Inscripción p50 / p95 / p99, después | Combinaciones p95 / p99 (antes → después) | Descartados por k6 | 5xx, 429, tiempos agotados |
|---|---|---|---|---|---|---|---|
| 1.000 | 98,6 → 98,7 % | 1,19 → 1,20 | 37 / 77 / 92 | **16 / 22 / 28** | 3 / 5 → 3 / 6 | 0 → 0 | 0 |
| 2.500 | 91,6 → 92,6 % | 1,54 → 1,51 | 42 / 99 / 147 | **16 / 29 / 39** | 3 / 4 → 3 / 5 | 0 → 0 | 0 |
| 5.000 | 72,7 → 73,7 % | 2,05 → 1,88 | 3.522 / 6.165 / 6.463 | **16 / 34 / 46** | 3 / 5 → 2 / 4 | 565 → 39 | 0 |
| 8.000 | 58,8 → 54,6 % | 2,29 → 2,16 | 11.032 / 16.952 / 17.172 | **19 / 77 / 131** | 3 / 4 → 3 / 4 | 1.922 → 312 | 0 |

Las alternativas (p50 2 a 3 ms) y las combinaciones (p50 2 a 3 ms) quedan igual. Los 429 y los 401 son **0** en todos los niveles y corridas.

**Con más núcleos y el SDK a 500 ms:**

| Corrida | Éxito (antes → después) | Inscripción p50 / p95 / p99, antes | Inscripción p50 / p95 / p99, después |
|---|---|---|---|
| `sdk500`, 2.500 | 94,2 → 94,1 % | 45 / 107 / 200 | **17 / 32 / 68** |
| `escala`, 5.000 | 73,4 → 73,1 % | 72 / 131 / 176 | **16 / 27 / 34** |
| `escala`, 8.000 | 55,1 → 54,2 % | 394 / 1.159 / 1.442 | **16 / 29 / 40** |

### Qué mejoró y por qué

- **La inscripción por lote.** La consulta que bloquea los grupos con `SELECT ... FOR UPDATE` ya no se hace grupo por grupo. Con 8.000 estudiantes (1 proceso de la API), antes tardaba en total **154 s** (44.110 llamadas, 3,49 ms de media) y ahora **29 s** (13.487 llamadas, 2,18 ms); con 5.000 estudiantes, de 125 s a 9,9 s. Con menos viajes a la base y menos tiempo con los bloqueos tomados, la cola de los grupos populares (el cuello de botella 2 de arriba) casi desaparece.
- **La CPU de PostgreSQL bajó mucho** con la misma carga. En 8.000: media de 170 % a 60 % (p95 de 198 % a 102 %) en la configuración base; con `escala` a 8.000, de 231 % a 77 %. Y ya no toca el techo de sus hilos. La API también baja de 86 % a 73 % (media).
- **Menos estudiantes descartados por k6** (1.922 a 312 en 8.000): como la inscripción ya no se encola, k6 no se queda sin VUs libres.
- **Se inscribieron más estudiantes y se ocuparon más cupos**: 4.202 inscritos con 8.000 (antes 3.582) y 23.227 cupos ocupados (antes 19.803). Con `escala`, 23.114.
- **Retraso del SDK** igual o algo menor (p50 1,36 a 1,61 s, p95 2,8 a 3,4 s; antes p50 1,5 s y p95 2,9 a 3,6 s). La lectura de la base del SDK bajó de ~0,07-0,10 s a ~0,05 s (p95).

### Qué empeoró, con su causa probable

- **El éxito con 8.000 bajó de 58,8 a 54,6 %** (y con `escala`, de 55,1 a 54,2 %). No es un deterioro del sistema: ahora entran muchos más estudiantes a competir de verdad (312 descartados frente a 1.922), terminan antes y llenan los grupos populares con más rapidez; subió de 576 a 1.855 los estudiantes que quedaron **sin opciones** (una de sus asignaturas se quedó sin un solo grupo con cupo). En términos absolutos hay más inscritos que antes. Los niveles pequeños suben 1 punto (98,7 y 92,6 %), dentro del ruido de una sola corrida.
- **Más `sin_cupo` por "sugerencia vieja" en el nivel alto** (8.000: 47 % de 9.285, frente a 14 % de 10.107). Causa probable: la inscripción rápida llena los grupos antes de que el SDK (2 s) avise al motor, así que la ventana de desfase pesa más y las "carreras" de pensar pesan menos. Con SDK a 500 ms, la vieja cae a 218 de 1.167 (19 %; antes 16 %). No es una regresión del SDK ni del motor (el retraso del SDK es igual o menor).
- **La memoria del motor aparece como ~225 a 235 MiB, no ~400 MiB**, y la de PostgreSQL como ~120 a 140 MiB frente a 56 a 70 MiB. Causa no investigada (probablemente cómo cuenta Docker la memoria con límites de recursos y el tamaño de la JVM bajo un límite de 1 GB; hipótesis). Ningún contenedor se acercó a su límite (el motor tiene 1 GB).
- **Inicio de sesión real: igual de limitado.** `cs-login`: 300 estudiantes, 99,3 % de éxito (login p50 1,4 s, igual que antes, 1,6 s); 600 y 1.000, la API sigue al ~200 % de sus 2 hilos y el login se encola hasta los 30 s (208 y 544 tiempos agotados; antes 220 y 552). Es bcrypt (el cuello de botella 1) y no cambió. La inscripción de quienes sí entran es mucho más rápida (p50 19 ms, antes 76 a 79 ms).

### Qué quedó igual

- **Combinaciones y alternativas**: p50 de 2 a 3 ms y p99 de 4 a 6 ms. El motor sigue sin ser el límite (CPU media de 6 a 15 % por réplica en los núcleos 6-9; ~15 a 26 % en `escala`, con solo 2 núcleos para las dos réplicas).
- **Consistencia, en todas las corridas y niveles** (incluidas las de login real): 0 grupos sobreinscritos, 0 cupos fuera de rango o que no cuadran, 0 inscripciones a medias, 0 choques de horario, 0 estudiantes sobre el tope de créditos, **0 discrepancias del catálogo del motor frente a la base** (los 2.183 grupos), 0 deadlocks.
- **Errores**: 0 de 5xx, 0 de 401 y 0 de 429 (el límite de intentos fallidos por cuenta no se disparó con estudiantes que entran bien). 409 solo como `sin_cupo` normal (por ejemplo 9.285 de 13.487 inscripciones con 8.000). En los registros de la API, el motor y el SDK: 0 trazas, 0 `PoolTimeout`.
- **El SDK**: 0 errores, 0 reconexiones, lectura de ~0,05 s.
- **El inicio de sesión (bcrypt) como primer cuello de botella.**

### Contenedores nuevos y límites

- El nuevo **docker-socket-proxy** de Traefik usa ~1 % de un hilo y ~29 MiB: sin impacto visible.
- Con los permisos de NATS separados (`ingest` / `query`), el motor y el SDK se conectaron, la ingesta funcionó y el catálogo coincidió siempre con la base: sin errores en los registros.
- El contenedor de la universidad sin root arrancó y atendió todo el tráfico sin errores de escritura.
- Memoria máxima por réplica del motor: ~236 MiB (límite 1 GB).

### Cambios hechos al arnés de la prueba

Ninguno: el script y los archivos de Compose de `bench/` funcionaron tal cual con la fusión.

### Lo que no se verificó

- Una sola corrida por configuración (sin repeticiones ni intervalos de confianza).
- No se inspeccionó `docker inspect` / eventos de Docker en busca de `OOMKilled` ni el contador de reinicios durante la corrida (el script apaga y borra la pila al terminar). La evidencia indirecta: memoria máxima del motor de ~236 MiB frente a su límite de 1 GB, ningún error de conexión de los clientes, el muestreo de CPU sin cortes y sin errores en los registros.
- La corrida `cs-sdk500` usó una población de 8.000 estudiantes (la corrida `sdk500` original no documenta cuál usó); el nivel simulado es el mismo (2.500 estudiantes).
- No se midió un día de matrícula con inicio de sesión real y más núcleos (igual que antes), ni los 429 por intentos fallidos con clave incorrecta (las claves fueron siempre correctas, por diseño).
- La causa de la subida de las sugerencias viejas con 8.000 estudiantes es una hipótesis (no se probó con un SDK más rápido en ese nivel).
