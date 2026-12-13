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
- La causa de la subida de las sugerencias viejas con 8.000 estudiantes es una hipótesis (no se probó con un SDK más rápido en ese nivel). **Se probó después**: ver la sección "Sugerencias viejas: de dónde viene el retraso y qué lo reduce (2026-12-13)" (confirmada: es el retraso del SDK).

## Sugerencias viejas: de dónde viene el retraso y qué lo reduce (2026-12-13)

**Para quien llega nuevo.** Una *sugerencia vieja* es cuando el motor le ofrece al estudiante un grupo que la universidad **ya había llenado antes** de que el estudiante pidiera la sugerencia: el motor no se había enterado porque el cambio de cupo todavía iba de camino (el SDK lee la base cada cierto tiempo y se lo cuenta al motor). La inscripción falla con `sin_cupo` y el estudiante tiene que reintentar. Arriba (sección anterior) con 8.000 estudiantes y el SDK a 2 s fijos, el 47 % de los `sin_cupo` eran de este tipo. Esta sección responde: **¿en qué parte del camino se pierde ese tiempo?** y **¿qué cambio de producto lo reduce más sin dañar el rendimiento?** (No se cambió código de producto: solo el arnés de medición.)

Todas las corridas son de **8.000 estudiantes** con la misma configuración que `cs-sesion` (`DM_LOGIN=omitir`, población de 8.000, 100 s de ventana, factor de cupo 0,5, 2 réplicas, núcleos fijos), salvo lo que dice cada una. Una sola corrida por configuración, pero las configuraciones clave se repitieron (ver "Cuánto ruido hay").

### Resultado en una frase

El 47 % de sugerencias viejas **se reproduce** (48 %) y viene casi todo del **retraso del SDK**: la mitad es esperar a la próxima lectura y la otra mitad es el SDK publicando los cambios **de uno en uno** (el motor y NATS no cuentan: ~0 ms). Bajar el intervalo mínimo del SDK de 500 a 200 ms reduce las viejas otro 43 % (1.798 a 1.023) casi sin costo; **ordenar por "más cupo primero" por defecto** las reduce un 75 % (y baja un tercio los intentos por estudiante y ~30 % la CPU de la base) sin bajar el éxito; las dos juntas, un 86 % más allá del intervalo adaptable (1.798 a 248; 95 % menos que con 2 s fijos).

### 1. Reproducción: 2 s fijos, intervalo adaptable y piso de 200 ms

| Corrida | Configuración del SDK | `sin_cupo` | Sugerencias viejas | Éxito | Inscripción p50 / p95 / p99 (ms) | Retraso del SDK p50 / p95 / p99 (s) | CPU de PostgreSQL media / p95 | Edad de la vieja p50 / p95 (ms) |
|---|---|---:|---:|---:|---|---|---|---|
| `cs-sesion` (ya existía, 2026-12-13) | fijo 2 s | 9.285 | 4.323 (**46,6 %**) | 54,6 % | 19 / 77 / 131 | 1,61 / 3,36 / 4,67 | 60 / 102 % | 945 / 2.511 |
| `cl-fijo2000` (repetida) | fijo 2 s | 9.425 | 4.545 (**48,2 %**) | 54,2 % | 18 / 56 / 81 | 1,77 / 4,39 / 4,89 | 59 / 96 % | 997 / 2.869 |
| `cl-adaptable` | **por defecto** (adaptable 0,5 a 2 s) | 7.463 | 1.798 (**24,1 %**) | 54,5 % | 18 / 55 / 248 | 0,71 / 1,86 / 2,41 | 57 / 101 % | 388 / 1.165 |
| `cl-min200` | adaptable con **piso de 200 ms** (`DM_SDK_INTERVALO_MIN_MS=200`) | 6.916 | 1.023 (**14,8 %**) | 54,5 % | 18 / 52 / 465 | 0,39 / 1,36 / 2,22 | 56 / 99 % | 178 / 577 |

(`SDK_INTERVALO_MIN_MS=200` lo acepta el SDK sin cambios: el máximo sigue siendo 2 s.) Con 5.000 estudiantes: `cs-sesion` 44,5 % (2.232 de 5.020) frente a **19,9 %** (813 de 4.088) con el intervalo adaptable (`cl-adaptable-5000`), éxito 73,7 → 75,4 %.

Lo que cuesta ir más rápido (mismas corridas; el SDK es un proceso aparte y lee la base con una consulta incremental):

| Corrida | Lecturas del SDK | Filas leídas | Tiempo total de lectura en la base | Intervalo medio (con carga) | CPU del SDK media / p95 | CPU de la API (media) |
|---|---:|---:|---:|---:|---|---:|
| `cl-fijo2000` | 52 | 75.360 | 1,1 s | 2,0 s | 17 / 69 % | 72 % |
| `cl-adaptable` | 165 | 211.594 | 2,7 s | 0,5 s | 22 / 54 % | 69 % |
| `cl-min200` | 351 | 395.283 | 5,0 s | 0,23 s | 26 / 52 % | 67 % |

Cada lectura dura ~15 a 20 ms (p95 ~45 ms) en los tres casos. Con el piso de 200 ms el SDK hace **6,7 veces más lecturas que con 2 s fijos y 2,1 veces más que el adaptable**, pero eso son **5 s de consultas en ~160 s** (~3 % de **un** hilo de la base) y **la CPU de PostgreSQL no cambia** (media 56 a 59 %, p95 96 a 101 %: la dominan las escrituras de las inscripciones). El éxito y las inscripciones totales tampoco cambian (4.165 / 4.228 / 4.235 estudiantes inscritos).

**Cuánto ruido hay.** Repeticiones (`sl-*` con la medición "sombra" de abajo, que casi no perturba; `rl-adaptable`): sugerencias viejas **48,9 %** (2 s), **24,6 y 22,4 %** (adaptable) y **13,5 %** (piso de 200 ms): la repetición cae a ±1 a 2 puntos de la primera. En cambio **el p99 de la inscripción salta sin patrón** (2 s: 81 y 627 ms; adaptable: 248, 113 y 63 ms; piso de 200 ms: 465 y 69 ms): son valores atípicos de una corrida, no un efecto del intervalo. El p95 se queda entre 43 y 56 ms (salvo 112 ms en `sl-fijo2000`). Conclusión: la diferencia de **viejas** entre configuraciones es real (24 → 15 → 13 % es más de lo que varía una repetición); la del **p99** de inscripción no es concluyente.

### 2. De dónde viene el retraso (el recorrido de un cambio de cupo)

El recorrido es: (1) la inscripción se confirma en PostgreSQL → (2) el SDK espera a su próxima lectura y lee los grupos cambiados → (3) el SDK los envía **de uno en uno** al ingest por gRPC, esperando la confirmación de cada uno (`enviarUno` en `Sincronizador`) → (4) el ingest los publica en NATS JetStream → (5) las réplicas de consulta del motor los aplican → (6) la siguiente solicitud ya los ve. La métrica `sdk_retraso_publicacion_seconds` cubre del paso 1 (hora de inicio de la transacción, `actualizado_en`) al 3 (cada confirmación). Lo que sigue sale de métricas que ya existían, de dos mediciones nuevas (la sonda y las series de Prometheus) y de un modelo sencillo; **el reparto de abajo es una estimación** (ver "Qué no se verificó").

| Paso | `cl-fijo2000` | `cl-adaptable` | `cl-min200` | De dónde sale |
|---|---:|---:|---:|---|
| 1. Inscripción confirmada en la base | ~0 s (p50 de la inscripción: 18 ms) | ~0 s | ~0 s | tiempos de la inscripción |
| 2a. Esperar a la próxima lectura (≈ intervalo / 2) | **1,00 s** (57 %) | 0,26 s (39 %) | 0,12 s (24 %) | `sdk_intervalo_actual_seconds` (media con carga: 2,00 / 0,51 / 0,23 s) |
| 2b. Leer la base | 0,02 s | 0,02 s | 0,01 s | `sdk_lectura_duracion` (media por ciclo) |
| 3. Enviar los cambios uno a uno y esperar cada confirmación (incluye que el ciclo dura más) | **0,72 s** (41 %) | **0,38 s** (58 %) | **0,36 s** (73 %) | lo que falta para llegar al retraso medio (resta) |
| **Retraso medio del SDK durante la carga** | **1,74 s** | **0,66 s** | **0,49 s** | `sdk_retraso_publicacion` por ventanas de 10 s |
| 4 y 5. NATS, ingesta y réplica de consulta del motor | ≈ 0 s | ≈ 0 s | ≈ 0 s | sonda y "pendientes del seguidor" (abajo) |

- **El motor y NATS no son parte del problema.** La **sonda** (`bench/matricula_resumen.py sonda`: con todo en reposo cambia a mano el cupo de 20 grupos en la base y mide cuánto tarda el motor en contestar con el cupo nuevo) da un total de 1.107 ms de media con el SDK a 2 s y el SDK dice haber tardado 1.110 ms en confirmarlo: **el motor contestó con el cupo nuevo en −4 ms de diferencia** (es decir, antes de que el SDK terminara de anotar su confirmación). Con el piso de 200 ms: +18 ms; adaptable: −4 ms; "cupo primero": −5 ms (las 80 mediciones con 0 perdidas; cada consulta del motor tarda ~3 ms, así que la resolución es de unos pocos ms). Y durante las corridas limpias, el contador de mensajes pendientes del seguidor de las réplicas de consulta (`sched_follower_lag`, muestreado cada 5 s) fue **0 en todas las muestras** de las cuatro configuraciones (solo con la medición pesada `SOMBRA=2`, que le mete decenas de miles de llamadas al motor, llegó a 188 y 755 mensajes en dos de las tres corridas).
- **La mitad del retraso con el intervalo bajo es el envío en serie.** El SDK manda un cambio, espera la confirmación, manda el siguiente. Una ráfaga de 1.000 cambios simultáneos (`bench/matricula_resumen.py rafaga`, 11 ráfagas en 3 configuraciones, **muy ruidosas**: 1,0 a 2,8 s) da un retraso medio de 1,5 a 2,3 s frente a ~1,1 s de un cambio aislado: **~1,5 ms por confirmación**; el modelo de la tabla da 1,7 a 2,9 ms en carga. Como el ciclo del SDK es *leer + enviar + dormir el intervalo*, cuando hay cientos de cambios por ciclo el envío alarga el ciclo y se suma a la espera. Por eso bajar el intervalo de 2 s a 0,5 s ahorra ~1,1 s y de 0,5 s a 0,2 s solo ~0,17 s: **lo que queda (~0,4 s) es el envío en serie, no el intervalo**.
- **El techo del envío en serie está cerca.** A ~1,5 a 2,5 ms por confirmación el SDK sostiene unos 400 a 650 cambios por segundo; los picos de esta carga fueron de **290 (2 s), 338 (adaptable), 388 (piso de 200 ms) y 427 (cupo primero) cambios por segundo**. Con más de 8.000 estudiantes el envío se saturaría y el retraso crecería sin tope (no se probó).
- **Qué se ve en las sugerencias viejas.** La edad de una vieja (cuánto hacía que el grupo estaba lleno al pedir la sugerencia) tiene p50 de 997 ms con 2 s, 388 ms adaptable y 178 ms con piso de 200 ms: es más o menos la mitad del retraso (mientras el cambio viaja, el estudiante lo pide en un momento al azar). La proporción de `sin_cupo` que son viejas sigue casi lineal al retraso medio: 48 % con 1,9 s, 24 % con 0,76 s y 15 % con 0,46 s (~25 a 32 puntos por segundo); extrapolando, un retraso de 0,2 s daría ~6 %, pero **las sugerencias de carrera (el estudiante "piensa" 1 a 3 s) no bajan con ningún intervalo** (4.880 → 5.665 → 5.893): al bajar las viejas, la mayoría de los `sin_cupo` que quedan son de carrera.
- **Reintentos con un grupo que el estudiante ya sabía lleno.** Con 2 s fijos, el **22,6 %** de los `sin_cupo` de reintento (1.383 de 6.130) fueron por un grupo que el propio estudiante ya había visto fallar antes (el motor lo volvió a ofrecer); con el adaptable, 4,9 % (228 de 4.675); con piso de 200 ms, 0,7 % (32 de 4.291). Es un tipo de vieja que el cliente podría evitar solo, diciéndole al motor qué grupos ya vio llenos.

### 3. Mitigación A: avisar o penalizar los grupos casi llenos (riesgo de cupo)

**Qué cupo tenía el motor al sugerir.** Se añadió al arnés una llamada "sombra": justo al recibir cada sugerencia, `POST /alternatives` con esa selección y `criteria: ["seats"]`, que devuelve (`scores.seats`) el **menor cupo entre los grupos de la combinación según la réplica del motor en ese instante**. La respuesta normal de `/combinations` **no incluye cupos** por grupo (ver `docs/api-http.md`: solo `scores.seats` si se pide el criterio, y es el mínimo de la combinación). Las corridas `sl-*` (`DM_SOMBRA=1`) no cambian el resultado (viejas 48,9 / 24,6 / 13,5 % frente a 48,2 / 24,1 / 14,8 %).

**Cupo que el motor creía que quedaba en la combinación (el menor entre sus grupos) cuando la sugerencia terminó siendo vieja** (porcentaje acumulado de las viejas):

| Corrida | Viejas medidas | menor cupo ≤ 1 | ≤ 2 | ≤ 3 | ≤ 5 | ≤ 10 |
|---|---:|---:|---:|---:|---:|---:|
| `sl-fijo2000` (2 s) | 4.627 | 35 % | 60 % | 71 % | **87 %** | 99 % |
| `sl-adaptable` | 1.863 | 50 % | 73 % | 86 % | **97 %** | 100 % |
| `sl-min200` | 927 | 65 % | 88 % | 94 % | **99 %** | 100 % |

(Los grupos tienen entre 15 y 22 cupos en esta simulación, así que "≤ 5 % de su capacidad" es lo mismo que "≤ 1 cupo": 1 cupo de 15 a 22 es 4,5 a 6,7 %.) **El grupo exacto que falló** (medición `SOMBRA=2`, que pregunta el cupo de cada grupo cuando el menor es ≤ 5; es la corrida `sf-adaptable`, algo perturbada por las llamadas extra, 2.977 viejas): el motor creía que le quedaba **≤ 1 cupo en el 60 %**, **≤ 2 en el 73 %** y **≤ 5 en el 85 %**; ≤ 5 % de su capacidad: 46 %. (Un 20 % de esas viejas ya tenían cupo 0 en el motor unos milisegundos después de sugerirlas: se agotaron "justo ahora" para el motor; se cuentan como "≤ 1".)

**Costo de evitarlos: las inscripciones que sí salieron con grupos casi llenos** (porcentaje de las inscripciones exitosas cuya combinación tenía menor cupo ≤ k):

| Corrida | Inscripciones exitosas | ≤ 1 | ≤ 2 | ≤ 5 | ≤ 10 |
|---|---:|---:|---:|---:|---:|
| `sl-fijo2000` | 4.172 | 2,9 % (121) | 7,5 % (313) | 27,6 % (1.152) | 59,7 % |
| `sl-adaptable` | 4.223 | 2,9 % | 8,1 % | 30,4 % | 63,8 % |
| `sl-min200` | 4.259 | 3,6 % | 9,2 % | 32,7 % | 65,6 % |

**Cuánto sirve cada nivel de cupo** (`sl-adaptable`, todos los intentos de inscripción; 11.809 con medición):

| Menor cupo de la combinación según el motor | Intentos | Se inscribió | Vieja | Carrera |
|---|---:|---:|---:|---:|
| 1 | 2.326 (20 %) | 5 % | 40 % | 55 % |
| 2 | 1.780 (15 %) | 12 % | 24 % | 63 % |
| 3 a 5 | 3.602 (31 %) | 26 % | 12 % | 62 % |
| 6 a 10 | 2.481 (21 %) | 57 % | 2 % | 41 % |
| 11 a 20 | 1.599 (14 %) | 95 % | 0 % | 5 % |

La combinación con ≤ 2 cupos es **el 35 % de los intentos pero solo el ~8 % de los éxitos, el 73 % de las viejas y el 42 % de las carreras**: evitarlas elimina mucho trabajo inútil y casi no quita éxitos (los que quitarían se desplazan a otra combinación). Cuidado: **no se puede leer** de aquí que bastaría "no ofrecer grupos con ≤ 2 cupos", porque los estudiantes desplazados se irían a otros grupos y los llenarían; para saber cuánto ayuda de verdad hay que probar el cambio.

**Experimento: "más cupo primero" por defecto** (sin cambiar código del motor: `DM_FORZAR_CRITERIOS=seats` hace que los estudiantes que no eligieron criterios, ~70 %, pidan `criteria: ["seats"]`, que el motor ya soporta y ordena por **mayor menor-cupo**). Comparado con `cl-adaptable` (misma configuración del SDK):

| | `cl-adaptable` | `cl-cupo-primero` | `cl-min200-cupo-primero` (piso de 200 ms + cupo primero) |
|---|---:|---:|---:|
| `sin_cupo` totales | 7.463 | **2.533 (−66 %)** | **2.036 (−73 %)** |
| Sugerencias viejas | 1.798 | **458 (−75 %)** | **248 (−86 %)** |
| Éxito de los estudiantes / inscritos | 54,5 % / 4.228 | 54,0 % / 4.288 | 54,1 % / 4.290 |
| Intentos por estudiante (media) | 1,99 | **1,34** | **1,26** |
| Llamadas a `/alternatives` | 6.214 | **2.259** | 1.845 |
| Inscripción p50 / p95 | 18 / 55 ms | **16 / 34 ms** | 17 / 39 ms |
| CPU de PostgreSQL media / p95 | 57 / 101 % | **39 / 77 %** | 40 / 76 % |
| CPU de la API (media) | 69 % | **50 %** | 50 % |
| Grupos llenos al final | 663 | 518 | 515 |
| Cupos ocupados | 23.352 | 23.701 | 23.719 |
| `/combinations` en el motor (tiempo medio en el servidor / p95 del cliente) | 0,87 ms / 3 ms | 0,94 ms / 3 ms | 0,86 ms / 3 ms |

El éxito no sube (el límite es la cantidad de cupos de las asignaturas populares: más estudiantes quedan "sin opciones", 2.277 → 3.376, porque ven antes que no hay nada), pero **se llega al mismo resultado con un tercio menos de intentos**, menos carga en la base y la API (−31 y −27 % de CPU) y menos grupos agotados. La repartición de demanda no empeoró (el temor del [ADR 0011](../../docs/adr/0011-repartir-la-demanda-entre-grupos.md): que todos corran al mismo grupo "más libre"): las carreras bajaron de 5.665 a 2.075. Una sola corrida de cada una; con el efecto de este tamaño no parece ruido.

**Si el estudiante pudiera reordenar solo dentro de lo que ya recibe (sin tocar el solver)** (corrida `rl-adaptable`, `DM_SOMBRA=3`: para 1 de cada 4 estudiantes se midió el menor cupo de **cada una** de las ~5 combinaciones que devolvió `/combinations`; 1.472 listas): en el 27 % de las listas (398) la primera tenía menor cupo ≤ 2, pero solo en 99 de ellas había otra con ≥ 3 y en 47 con ≥ 6: las cinco combinaciones casi siempre comparten el mismo grupo agotándose. El éxito esperado al primer intento pasaría de 52,0 % a 59,5 % si tomara la de más cupo de la lista, frente a los −33 % de intentos del experimento que sí cambia el orden de búsqueda. **Reordenar solo el top 5 no basta.**

### 4. Qué cambio de producto recomiendo (y qué le pasa al camino caliente del motor)

> **Actualización (2026-12-13).** Las recomendaciones 1 a 4 se implementaron y se midieron juntas: ver la sección "Orden por defecto «más cupo primero», piso de 200 ms y envío en ventana (2026-12-13)" al final.

Orden recomendado, de más a menos efecto por esfuerzo y riesgo. Cifras de reducción de sugerencias viejas sobre `cl-adaptable` (1.798 viejas, 24 %), una corrida por configuración:

1. **Subir a "más cupo primero" por defecto cuando el estudiante no elige criterios** (o, equivalente y más barato, penalizar/dejar para el final las combinaciones cuyo menor cupo sea ≤ 2 o ≤ 3; el experimento usó `seats` completo). Efecto medido: **−75 % viejas, −66 % `sin_cupo`, −33 % intentos, −31 % CPU de la base y −27 % de la API**, mismo éxito. **Costo en el camino caliente: sí, hay que medirlo.** El criterio `seats` sube el tiempo del solver de ~17 µs a ~122 µs de media y de 65 µs a 917 µs de p99 en el escenario real ([`criterios-de-orden.md`](criterios-de-orden.md#2-costo-con-criterios-searcheffort-150-ms-3-pasadas-una-jvm-y-un-hilo), ~7 veces; 1 solicitud de 34.349 llega al tope de 150 ms); en la corrida de punta a punta casi no se ve (servidor 0,87 → 0,94 ms de media, p95 del cliente 3 ms; el 30 % de los estudiantes ya pedía criterios propios). Por lo tanto: o se acepta el costo (sigue por debajo del milisegundo), o se implementa **sin tocar la búsqueda**: antes de buscar, apartar los grupos con cupo ≤ N de cada asignatura **siempre que haya otro grupo con más cupo** (si todos son escasos se mantienen). Esa variante **achica** el espacio de búsqueda en vez de agrandar su costo, no cambia el solver y no se midió (hay que probarla: lo que está medido es `seats` completo).
2. **Bajar el piso por defecto del intervalo adaptable de 500 a 200 ms** (`INTERVALO_MIN_MS_POR_DEFECTO`, `sdk/.../Configuracion.java`). Efecto medido: **−43 % viejas (1.798 → 1.023)** y la repetición de reintentos con grupos ya vistos llenos de 4,9 a 0,7 %. Costo: 2,1 veces más lecturas, ~+1 % de un hilo de la base, +3 puntos de CPU del SDK; CPU de PostgreSQL y éxito sin cambio. Solo el SDK y la base; **el motor no se toca**. El adaptable ya vuelve a 2 s en reposo, así que fuera de la matrícula no cuesta. (Ojo: la medición de 2026-12-10 con 5 matrículas por segundo veía poca ganancia de 250 ms; con la carga de 8.000 sí se ve.)
3. **Enviar los cambios del SDK en paralelo (sin esperar cada confirmación)**, manteniendo el orden del `seq`: de **~0,4 s a ~0,1 s** del retraso de los casos rápidos (el envío en serie es el 58 a 73 % del retraso medio con el intervalo en 0,5 a 0,2 s, y el 41 % con 2 s) y evita saturar el SDK por encima de 8.000 estudiantes (hoy el pico ya es de 390 a 430 cambios por segundo con un techo estimado de 400 a 650). Cambio en el SDK y el ingest; **no toca el solver**. No se probó (el efecto 0,4 → 0,1 s es una estimación).
4. **Marcar en la respuesta los grupos casi llenos** (`seats` por grupo, o `low_seats: true` cuando queden ≤ N): no cambia las estadísticas por sí solo (depende de que el cliente avise o elija otra cosa) pero es lo único de la lista que ayudaría a la persona real a decidir; se calcula con los grupos de la respuesta (≤ ~35 objetos), **sin tocar la búsqueda**. Es complementario a la 1, no un reemplazo (el estudiante sigue escogiendo "lo bonito" aunque quede 1 cupo).
5. **Que el cliente le diga al motor qué grupos ya vio llenos** (campo opcional en `/combinations` y `/alternatives`): cubre los reintentos con grupos ya vistos llenos (22,6 % de los reintentos con 2 s; 4,9 % con el adaptable). Con 1 y 2 aplicados es poco; se anota solo como idea.

**Efecto esperado de combinar 1 y 2** (medido en `cl-min200-cupo-primero`): **viejas de 4.545 (2 s fijos) a 248 (−95 %)**, `sin_cupo` de 9.425 a 2.036 (−78 %), intentos por estudiante de 2,18 a 1,26, la misma tasa de éxito (54,1 %), CPU de la base 59 → 40 %. Con 3 se esperaría llegar aún más abajo, pero no hay medición.

**Lo que no ayuda:** bajar el piso más allá de 200 ms (ya queda ~0,36 s de envío en serie; ver arriba) y reordenar solo dentro del top 5.

### Cambios hechos al arnés (nada de producto)

- [`bench/load-matricula.js`](../load-matricula.js): `SOMBRA` (1 a 3, ver encabezado) guarda en cada intento el `catalog_seq` de la sugerencia y el menor cupo que tenía el motor; `FORZAR_CRITERIOS` (experimento "cupo primero"). El resto del flujo (decisiones, generador aleatorio) no cambia con `SOMBRA`.
- [`bench/matricula_resumen.py`](../matricula_resumen.py): análisis de riesgo de cupo (`sin_cupo.riesgo_cupo` en cada `nivel-*.json`), volcados en `crudos/` (`*.agotado.json`, `*.capacidad.json`, `*.series.json` con las series de Prometheus de 5 s: pendientes del seguidor, intervalo del SDK, retraso y cambios por segundo), subcomandos nuevos `riesgo` (recalcula desde los crudos, sin la base), `sonda` y `rafaga`, y nuevas métricas del SDK (`sdk_intervalo_medio_s`, `sdk_lectura_total_s`, `motor_seguidor_pendientes_max`).
- [`bench/dia-de-matricula.sh`](../dia-de-matricula.sh): variables `DM_SOMBRA`, `DM_FORZAR_CRITERIOS` y `DM_SONDA`.

Corridas (todas con `DM_LOGIN=omitir DM_POBLACION=8000 DM_NIVELES=8000`; etiqueta = `DM_ETIQUETA`; resultados en `bench/results/dia-de-matricula/nivel-<etiqueta>-8000.json` y `tablas-<etiqueta>.md`):

| Etiqueta | Qué cambia | Para qué |
|---|---|---|
| `cl-fijo2000`, `cl-adaptable`, `cl-min200` | `DM_SDK_INTERVALO_MS=2000`; ninguna; `DM_SDK_INTERVALO_MIN_MS=200` | tabla principal (sin medición extra) |
| `cl-cupo-primero`, `cl-min200-cupo-primero` | `DM_FORZAR_CRITERIOS=seats` (la segunda con `DM_SDK_INTERVALO_MIN_MS=200` y `DM_SOMBRA=1`) | experimento "cupo primero" |
| `sl-fijo2000`, `sl-adaptable`, `sl-min200` | las tres de arriba con `DM_SOMBRA=1` | cupo que tenía el motor al sugerir |
| `rl-adaptable` | `DM_SOMBRA=3` | cupo de cada combinación de la lista |
| `sf-adaptable`, `sf-min200`, `sf-cupo-primero` | `DM_SOMBRA=2 DM_SONDA=20` | cupo exacto de cada grupo y sonda de propagación (**perturban** la prueba: ver abajo) |
| `cl-adaptable` con `DM_NIVELES=5000` | | nivel de 5.000 |
| `rafaga-*.json` | `DM_CONSERVAR=1` con un nivel mínimo y `matricula_resumen.py rafaga` | costo por confirmación del SDK |

### Qué no se verificó (y limitaciones)

- **Una corrida por configuración.** Hay repeticiones solo para las tres del intervalo y el adaptable (±1 a 2 puntos de viejas; el p99 de inscripción es ruidoso). El experimento "cupo primero" tiene una repetición solo en parte (`cl-cupo-primero` y `cl-min200-cupo-primero`, que lo confirman en dirección).
- **El reparto del retraso es un modelo**, no una medición directa: el SDK no registra cuánto dura la fase de envío. Se obtiene de `retraso medio = intervalo/2 + lectura + envío` (restando) y se contrasta con la sonda y las ráfagas, que son ruidosas (11 ráfagas, 1,0 a 2,8 s). Para medirlo bien haría falta una métrica de duración del envío por ciclo en el SDK.
- **La medición `SOMBRA=2` perturba la prueba** (decenas de miles de llamadas extra al motor: CPU de las réplicas ~108 %, p95 de `/combinations` de 242 ms, 0 a 188 mensajes pendientes del seguidor en 5 s); por eso la tabla principal y la del cupo del combo salen de las corridas `cl-*` y `sl-*` y las de `sf-*` solo se usan para el cupo exacto del grupo que falló. Una primera corrida con `SOMBRA=2` y 2 s fijos (`sf-fijo2000`) salió además anómala (edades de hasta 65 s, inscripción p95 de 875 ms) y se **descartó**: no se versiona (sí su sonda).
- **"Cupo primero" usa `seats` completo**, no una penalización por umbral ni la variante de apartar grupos escasos; esas no se midieron. Tampoco se midió el efecto sobre el motor con otras cargas (el costo del criterio se tomó de [`criterios-de-orden.md`](criterios-de-orden.md)).
- Los estudiantes de k6 eligen la primera combinación el 60 % de las veces y piensan 1 a 3 s: las "carreras" y el efecto manada dependen de eso. La CPU de las réplicas del motor salió de ~28 a 33 % por réplica en las corridas nuevas frente a 14 % en `cs-sesion` con las mismas latencias del cliente (causa no investigada; no cambia la conclusión).
- La sonda y las ráfagas se hicieron con el SDK en reposo (el adaptable vuelve a 2 s: por eso en esas mediciones el "piso" no se nota).
- Todo sigue valiendo solo para esta máquina de 16 hilos y esta configuración de núcleos.

## Orden por defecto "más cupo primero", piso de 200 ms y envío en ventana (2026-12-13)

**Para quien llega nuevo.** La sección anterior ("Sugerencias viejas") midió de dónde viene el retraso con que el motor se entera de un cupo agotado y qué lo reduce. Aquí se **implementaron** las cuatro mejoras que esa sección recomendaba y se repitió la prueba de 8.000 estudiantes **con todos los valores por defecto** (sin `DM_SDK_INTERVALO_*`, sin `DM_FORZAR_CRITERIOS`, sin `DM_SDK_ENVIOS_EN_VUELO`): lo que se mide es lo que haría un despliegue nuevo. Rama `feat/sugerencias-frescas`.

### Qué cambió

1. **Orden por defecto "más cupo primero"** ([ADR 0019](../../docs/adr/0019-orden-por-defecto-mas-cupo-primero.md)). Sin `criteria`, `/combinations` y `/alternatives` ordenan por `seats` (con `avoid` antes si el estudiante lo pidió). Configurable con `SCHED_DEFAULT_CRITERIA` (vacío = el orden anterior); un `criteria` explícito, incluida `[]`, siempre gana.
2. **Piso del intervalo adaptable del SDK: de 500 a 200 ms.** En reposo sigue subiendo a 2 s.
3. **Envío en ventana en el SDK** (`SDK_ENVIOS_EN_VUELO`, 32 por defecto): hasta 32 cambios enviados sin confirmar por el mismo stream, en orden de `seq`. Con el envío en ventana, lo confirmado se vuelca a `anterior` y al archivo de estado por lotes (ver "Lo que se aprendió con la ventana").
4. **Cada grupo de la respuesta trae `seats_left` y `almost_full`** (`SCHED_ALMOST_FULL_SEATS`, 2 por defecto). Solo informa: no cambia el orden.

Además, la métrica nueva `sdk_envio_duracion_seconds` (y `sdk_envio_cambios_por_ciclo`) mide cuánto tarda el envío de cada ciclo con cambios: antes había que deducirlo restando.

### Las respuestas: los volcados de referencia

`SearchEffort`, 34.755 respuestas por escenario, tiempo máximo 5 s, 2 pasadas, con la rama construida (jar final). `DEFAULT_CRITERIA` vacío reproduce el orden anterior; `DEFAULT_CRITERIA=seats` es el orden por defecto nuevo:

| Escenario | Orden anterior (`DEFAULT_CRITERIA` vacío): **coincide con los de siempre** | Orden por defecto nuevo (`DEFAULT_CRITERIA=seats`): sha256 nuevo |
|---|---|---|
| Sintético | `d65a7c6b9c66789486c02e71fd52165ff3ed4cb88befc7dbe2084a15e6da9514` | `b06473e310921c1c3e0fd8531b7c1342bc8094268f69cd457a91a85a798fe9bc` |
| Real | `4a44b28fadd5e826ee4d2d2756f3b5f64086ca8d7892dd49e4b5b480b64f9dd9` | `e45586be6ccaa949b7074e1f74552d026849ed9d6390be3dbc7de5bc7455265c` |
| Jornada y sede | `a14f90d8f059f6cdaed88cadf78414d1f0ac3fad7338dfd7c3b03a76dd28065d` | `d93689a7f54a99a2f761c68725271c31b9be6895abcf7cc9655a8f1a5ccff830` |

(Cómo se producen: [cola-de-busqueda.md](cola-de-busqueda.md#3-evidencia-de-que-no-cambia-ninguna-respuesta), con `DEFAULT_CRITERIA=seats java -cp simulation/target/sched-simulation.jar sched.simulation.SearchEffort <carpeta> salida.tsv 5000 2 5 5 volcado.txt`.)

**El HTTP, caso por caso.** `ExportRequestCasesTest` (829 solicitudes HTTP reales contra el motor con Spring, Tomcat y los filtros de producción; es la herramienta de equivalencia que escribió el puerto en Rust, ya detenido) se corrió con la base `aef546a`, con la rama y `SCHED_DEFAULT_CRITERIA` vacío, y con la rama y el valor por defecto:

- **Base contra rama con el valor vacío:** 816 de 829 casos son idénticos byte a byte una vez quitados los dos campos nuevos de cada grupo (`seats_left`, `almost_full`) y el `Content-Length` que ellos agregan. Los 13 restantes son los archivos estáticos del cliente web (`/app/`, su JS y su CSS) que cambiaron a propósito.
- **Rama con el valor vacío contra la rama con `seats`:** difieren 424 casos y **todos** son solicitudes a `/combinations` (257) o `/alternatives` (167) **sin `criteria`**: cambia el orden (y cuáles combinaciones entran en las 5). Ninguna solicitud con `criteria` explícito cambia.

**Pruebas que codificaban el orden anterior:** ninguna del gateway, del servidor ni de las pruebas de punta a punta lo daba por supuesto del motor completo, así que no hubo que reescribir ninguna. Los constructores de los controladores sin `QueryDefaults` conservan el orden anterior (las pruebas del gateway, que arman los controladores a mano, siguen en él) y el orden nuevo tiene sus propias pruebas (`DefaultCriteriaHttpTest`, 9). Las pruebas integrales del servidor y `scripts/e2e-universidad.sh` ya corren con el valor por defecto nuevo (`seats`) y pasan sin cambios.

### Costo por solicitud del orden por defecto

`seats` manda las solicitudes por `RankedSearch` (la búsqueda con criterios), que cuesta más que la de un solo costo. Medido en silencio con `SearchEffort` (una JVM a la vez, 150 ms, 3 pasadas, dos rondas alternando las variantes; 34.349 solicitudes con resultado en el real y en jornada y sede, 34.635 en el sintético; **us por solicitud**, valores de las dos rondas). "Solver" es el tiempo de `solver.search`; "solicitud" es todo el caso de uso (leer el catálogo, armar el problema, buscar, armar la respuesta):

| Escenario | Variante | Solver: medio / p50 / p99 | Solicitud: medio / p50 / p99 | Nodos medios | Incompletas (150 ms) |
|---|---|---|---|---|---|
| **Real (ITM)** | antes (`aef546a`) | 17,7-17,4 / 13-12 / 69-67 | 28,4-27,9 / 21 / 114-109 | 11,4 | 0 |
| | rama, valor vacío (orden anterior) | 17,8-17,6 / 13 / 71-68 | 33,1-33,2 / 25 / 134-124 | 11,4 | 0 |
| | **rama, `seats` (nuevo defecto)** | **133,0-131,1 / 45-44 / 985-972** | **149,7-147,0 / 58-57 / 1.034-1.023** | 126,3 | 1 |
| | antes con `CRITERIA=seats` (lo que midió el experimento) | 120,4-121,4 / 42 / 956-965 | 134,3-135,5 / 53 / 995-1.019 | 129,5 | 1 |
| **Jornada y sede** | antes | 11,9-12,1 / 7-8 / 59-61 | 25,1-25,6 / 19 / 97-100 | 14,0 | 0 |
| | rama, valor vacío | 12,1 / 8 / 61 | 28,6-28,5 / 21 / 111-110 | 14,0 | 0 |
| | **rama, `seats`** | **50,0-49,7 / 18 / 400-397** | **67,8-66,7 / 34-33 / 445-440** | 52,4 | 0 |
| **Sintético** | antes | 7,1-7,4 / 6-7 / 20-21 | 11,5-11,7 / 10 / 32 | 13,1 | 0 |
| | rama, valor vacío | 6,9-6,8 / 6 / 20-19 | 13,3-13,5 / 12 / 37-38 | 13,1 | 0 |
| | **rama, `seats`** | **20,3-20,1 / 17 / 75** | **27,6-28,1 / 24 / 88-89** | 30,8 | 0 |

Lectura:

- **El orden por defecto cuesta ~6 veces más en el solver** (real: 17,7 a ~132 us de media; p99 de 69 a ~980 us) y **~5 veces más en la solicitud entera** (28 a ~148 us; p99 de 0,11 a 1,03 ms). Sigue en décimas de milisegundo de media y alrededor de 1 ms en el p99, pero no es gratis. Una solicitud de 34.349 llega al tope de 150 ms (`complete=false`) en el real, la misma que ya llegaba con `CRITERIA=seats`.
- **Leer el cupo de los grupos para marcarlos (`seats_left`) cuesta ~5 us por solicitud** cuando no se ordena por cupo (real: 28,4 a 33,1 us; la misma diferencia en las demás): armar el mapa de cupos de los ~110 candidatos. Con `seats` el mismo mapa sirve para ordenar y no hay costo extra.
- **No se aplicó ninguna optimización a la ruta `seats`** (el recorte sin tocar la búsqueda que sugería la sección anterior: apartar los grupos casi llenos antes de buscar). Cambiaría respuestas y no es barato de probar; con ~0,15 ms de media y el efecto medido abajo no se justificó. Queda anotado en el ADR 0019.
- En la prueba de punta a punta el costo casi no se ve: `/combinations` tarda en el servidor 0,87 ms de media antes y 0,96 ms ahora, y el cliente (que incluye la red y el balanceador) ve 2 / 3 / 5 ms en los tres percentiles, igual que antes.
- **Microbenchmarks (`SolverComparisonBenchmark`, JMH, 1 bifurcación, 3 calentamientos y 5 mediciones de 1 s, 2 rondas, base `aef546a` contra la rama):** los 16 casos (backtracking y forward-checking) quedan dentro del ruido, como se esperaba (**el solver no cambió**: `git diff aef546a -- solver` está vacío; los casos sin criterios usan el mismo camino). Por ejemplo `regular6x5` con forward-checking: 70,9 y 71,5 us contra 70,0 y 70,9 us; `enrollment500`: 139,9 y 139,4 contra 138,8 y 139,1; `enrollmentCost500`: 542,4 y 546,4 contra 544,1 y 548,3; `noSolution7x8`: 8,71 y 8,81 contra 8,79 y 8,79. La mayor diferencia entre la base y la rama (promedio de las dos rondas) es de +3,0 % y -3,4 %, y entre las dos rondas de un mismo lado llega a 6 %: ruido, sin sesgo en un sentido.

### La prueba de 8.000 estudiantes con todos los valores por defecto

Misma configuración que `cs-sesion` y que las corridas de la sección anterior (`DM_LOGIN=omitir DM_POBLACION=8000 DM_NIVELES=8000`, ventana de 100 s, factor de cupo 0,5, 2 réplicas, núcleos fijos), salvo `DM_ETIQUETA=pf-defectos` y `DM_CONSTRUIR=1` (imágenes reconstruidas con la rama). Una corrida por columna.

| | `cl-adaptable` (antes: SDK 0,5 a 2 s, sin orden por defecto) | `cl-min200-cupo-primero` (piso de 200 ms + cupo primero forzado por el cliente) | **`pf-defectos` (todo por defecto, esta rama)** |
|---|---|---|---|
| `sin_cupo` | 7.463 | 2.036 | **1.755 (−76 % frente a `cl-adaptable`)** |
| Sugerencias viejas (% de los `sin_cupo`) | 1.798 (24,1 %) | 248 (12,2 %) | **121 (6,9 %) (−93 %)** |
| Éxito de los estudiantes / inscritos | 54,5 % / 4.228 | 54,1 % / 4.290 | 53,9 % / 4.298 |
| Intentos por estudiante (media) / intentos totales | 1,99 / 11.691 | 1,26 / 6.326 | **1,22 / 6.053** |
| Llamadas a `/alternatives` | 6.214 | 1.845 | 1.608 |
| Inscripción p50 / p95 / p99 (ms) | 18 / 55 / 248,5 | 17 / 39 / 441 | 17 / 34 / 43 |
| `/combinations` visto por el cliente p50 / p95 / p99 (ms) | 2 / 3 / 5 | 2 / 3 / 5 | 2 / 3 / 5 |
| `/combinations` tiempo medio en el servidor (ms) | 0,87 | 0,86 | 0,96 |
| Retraso del SDK p50 / p95 / p99 (s) | 0,71 / 1,86 / 2,41 | 0,52 / 1,78 / 2,53 | **0,29 / 0,87 / 1,57** |
| **Envío del SDK por ciclo** p50 / p95 / p99 (s); cambios por ciclo (media) | no se medía | no se medía | **0,025 / 0,225 / 0,428**; 73 |
| Lecturas del SDK / intervalo medio con carga (s) | 165 / 0,63 | 335 / 0,36 | 403 / 0,37 |
| CPU de PostgreSQL media / p95 (%) | 56,8 / 100,7 | 39,5 / 75,9 | 40,6 / 78,4 |
| CPU de la API media (%) | 68,8 | 49,6 | 48,5 |
| CPU de cada réplica del motor media / p95 (%) | 29,8 / 74,0 y 30,8 / 74,5 | 31,4 / 83,8 y 27,2 / 62,6 | 27,3 / 76,2 y 26,8 / 75,9 |
| CPU del SDK media / p95 (%) | 22,5 / 54,0 | 28,1 / 71,1 | **14,5 / 39,1** |
| Edad de la sugerencia vieja p50 / p95 (ms) | 388 / 1.165 | 204 / 1.095 | 110 / 290 |
| Grupos llenos al final | 663 | 515 | 529 |

Consistencia de la corrida (`pf-defectos`): 0 sobreinscritos, 0 cupos que no cuadran, 0 inscripciones a medias, 0 choques, 0 diferencias entre el motor y la base (0 de 2.183 grupos), 0 deadlocks, 0 errores del SDK, 0 errores 5xx del motor, y los mensajes pendientes del seguidor de las réplicas siempre en 0. Los resultados completos están en `bench/results/dia-de-matricula/nivel-pf-defectos-8000.json` y `tablas-pf-defectos.md`.

**Qué dice.**

- **Las sugerencias viejas bajan de 24,1 % a 6,9 %** (de 1.798 a 121, −93 %) y los `sin_cupo` totales de 7.463 a 1.755 (−76 %), con el mismo éxito (53,9 % frente a 54,5 %: la diferencia de 0,6 puntos entra en el ruido entre corridas; los inscritos son 4.298 frente a 4.228). Sobre "piso de 200 ms + cupo primero" (la combinación de dos cambios que ya se había medido), el envío en ventana quita otro 51 % de las viejas (248 a 121).
- **Los estudiantes necesitan bastante menos intentos:** 1,22 intentos por estudiante frente a 1,99 (−39 %) y 1.608 llamadas a `/alternatives` frente a 6.214 (−74 %). La CPU de PostgreSQL baja de 57 a 41 % y la de la API de 69 a 49 %.
- **El retraso del SDK baja en todos los percentiles:** p50 de 0,71 a 0,29 s (−59 %), p95 de 1,86 a 0,87 s y p99 de 2,41 a 1,57 s. Lo que queda de retraso es sobre todo esperar a la próxima lectura (el intervalo medio con carga es 0,37 s, así que la espera media es ~0,19 s) más el envío (mediana 25 ms por ciclo con cambios, ~73 cambios por ciclo).
- **Enviar en ventana:** el envío de un ciclo tarda **0,82 ms por cambio** (con la ventana de 1, 1,62 ms). El p99 de la inscripción vuelve a 43 ms (en las otras columnas hubo valores atípicos de 248 y 441 ms; ver "ruido").
- **Costo en el motor:** la CPU de las réplicas no sube (27 % de media cada una; los 8.000 estudiantes piden ~9.400 `/combinations` y ~1.600 `/alternatives` en 100 s) y la latencia de `/combinations` que ve el cliente no cambia (2 / 3 / 5 ms).
- **Ruido.** Cada columna es una sola corrida. Sin el envío en ventana, repeticiones de la misma configuración daban viejas dentro de ±1 a 2 puntos (ver la sección anterior); y el **p99 de la inscripción salta sin patrón** entre corridas (43 a 497 ms con configuraciones casi iguales, ver la tabla siguiente): no es un efecto de estos cambios.

### Con 5.000 estudiantes

El mismo catálogo y la misma población que `cl-adaptable-5000` (`DM_POBLACION=8000 DM_NIVELES=5000`), `DM_ETIQUETA=pf-defectos-5000`:

| | `cl-adaptable-5000` | **`pf-defectos-5000`** |
|---|---|---|
| `sin_cupo` | 4.088 | **866** |
| Sugerencias viejas | 813 (19,9 %) | **53 (6,1 %)** |
| Éxito de los estudiantes / inscritos | 75,4 % / 3.760 | 79,2 % / 3.957 |
| Intentos por estudiante / totales | 1,75 / 7.848 | 1,14 / 4.823 |
| Llamadas a `/alternatives` | 3.497 | 797 |
| Inscripción p50 / p95 / p99 (ms) | 17 / 33 / 42 | 17 / 31 / 107 |
| `/combinations` cliente p50 / p95 / p99 (ms); servidor medio (ms) | 2 / 3 / 5; 0,99 | 2 / 4 / 6; 1,17 |
| Retraso del SDK p50 / p95 / p99 (s) | 0,58 / 1,61 / 2,12 | 0,24 / 0,58 / 1,77 |
| Envío del SDK por ciclo p50 / p95 / p99 (s); cambios por ciclo | no se medía | 0,043 / 0,192 / 0,250; 68 |
| CPU de PostgreSQL media / p95 (%) | 47,2 / 75,0 | 37,8 / 63,0 |
| CPU de la API media (%) | 55,2 | 43,6 |
| CPU de cada réplica del motor media (%) | 23,2 y 23,5 | 20,9 y 20,9 |
| CPU del SDK media / p95 (%) | 21,2 / 50,4 | 14,1 / 26,7 |

A 5.000 el éxito sube 3,8 puntos (con menos `sin_cupo`, menos estudiantes agotan sus 4 intentos: 591 antes y 69 ahora) y las sugerencias viejas bajan de 19,9 % a 6,1 %. Una sola corrida.

### Qué ventana por defecto: 1, 8, 32 y 64

`DM_SDK_ENVIOS_EN_VUELO` con el resto por defecto (8.000 estudiantes, una corrida por valor):

| Envíos en vuelo | 1 (de uno en uno, como antes) | 8 | **32 (defecto)** | 64 |
|---|---|---|---|---|
| Sugerencias viejas (`sin_cupo`) | 234 (12,8 %) (1.830) | 152 (8,8 %) (1.727) | **121 (6,9 %) (1.755)** | 118 (6,6 %) (1.783) |
| Retraso del SDK p50 / p95 / p99 (s) | 0,46 / 1,64 / 2,17 | 0,28 / 0,83 / 1,60 | 0,29 / 0,87 / 1,57 | 0,27 / 0,87 / 1,81 |
| Envío por ciclo p50 / p95 / p99 (s) | 0,047 / 0,548 / 0,982 | 0,027 / 0,233 / 0,460 | 0,025 / 0,225 / 0,428 | 0,029 / 0,226 / 0,429 |
| Envío, ms por cambio (total / cambios publicados) | 1,62 | 0,90 | 0,82 | 0,86 |
| CPU del SDK media / p95 (%) | 26,7 / 68,6 | 14,5 / 33,1 | 14,5 / 39,1 | 15,4 / 44,2 |
| Éxito de los estudiantes | 53,7 % | 53,8 % | 53,9 % | 53,8 % |

**La ganancia está en pasar de 1 a 8; de 8 a 64 las diferencias entran en el ruido** (la edad de las viejas y el retraso p50 apenas se mueven). Se dejó **32**: sobra para los ~75 cambios por ciclo de esta carga, cuesta unas decenas de eventos en la memoria del stream y deja margen a ráfagas mayores. El techo estimado de 400 a 650 cambios por segundo del envío en serie ya no es el límite: con ventana se envía a ~1,2 mil cambios por segundo medidos dentro de un ciclo (0,82 ms por cambio, de los cuales casi todo es trabajo local, no la espera del motor).

### Lo que se aprendió con la ventana

La primera versión del envío en ventana (confirmando cada `Ack` igual que antes: copiar la foto de ~2.000 grupos y reescribir el archivo de estado por cada cambio) solo bajó el envío de **1,62 a 1,20 ms por cambio** (`pf-ventana32-sinlote`: viejas 169 en vez de 121; retraso p50 0,36 s en vez de 0,29 s; CPU del SDK 24,7 % en vez de 14,5 %; envío p50 0,037 s en vez de 0,025 s). El costo no era la ida y vuelta sino el trabajo por confirmación del lado del SDK: con la ventana, `anterior` y el estado se actualizan ahora cada `SDK_ENVIOS_EN_VUELO` confirmaciones, al vaciarse la ventana, al caer el stream y al terminar, siempre sobre confirmaciones contiguas (el último `seq` en memoria avanza en cada `Ack`). Eso bajó el envío a 0,82 ms por cambio y la CPU del SDK a casi la mitad de la del envío de uno en uno. Las dos corridas intermedias se conservan (`nivel-pf-ventana32-sinlote-8000.json`; en esa corrida hubo además un 502 de la API de la universidad, que no es del motor ni del SDK).

### Qué no se verificó

- **Una sola corrida por configuración.** El ruido entre corridas de las sugerencias viejas es de ±1 a 2 puntos y el p99 de la inscripción salta sin patrón; las diferencias grandes (24,1 a 6,9 %, retraso p50 de 0,71 a 0,29 s) son bastante mayores que eso, pero las pequeñas entre las ventanas de 8, 32 y 64 no son concluyentes.
- **Con 10.000 estudiantes o más no se probó.** Con la ventana, el envío ya no satura a 8.000, pero no se midió el techo.
- **El costo del orden por defecto con catálogos más grandes que el del ITM** (2.183 grupos en la prueba, ~110 candidatos por solicitud) no se midió; `RankedSearch` crece con los candidatos por curso, y en el catálogo real una solicitud de 34.349 llega al tope de 150 ms.
- **Las pruebas de 5.000 y 8.000 usan una sola base PostgreSQL y un solo SDK** en una máquina de 16 núcleos con los núcleos repartidos; no son una medición de producción.

Corridas de esta sección (todas con `DM_LOGIN=omitir DM_POBLACION=8000`, resultados en `bench/results/dia-de-matricula/nivel-<etiqueta>-<nivel>.json` y `tablas-<etiqueta>.md`):

| Etiqueta | Qué cambia | Para qué |
|---|---|---|
| `pf-defectos` (8.000) | nada (todos los valores por defecto), `DM_CONSTRUIR=1` | la corrida principal |
| `pf-defectos-5000` | `DM_NIVELES=5000` | 5.000 estudiantes |
| `pf-ventana1`, `pf-ventana8`, `pf-ventana64` | `DM_SDK_ENVIOS_EN_VUELO=1`, `8`, `64` | elegir la ventana por defecto |
| `pf-ventana32-sinlote` | la rama antes de volcar por lotes (ventana 32) | lo que se aprendió con la ventana |
