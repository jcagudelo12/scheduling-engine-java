# Filtros estrictos nuevos: días libres, máximo de minutos por día y mínimo de créditos

Fecha: 2026-12-08. Rama `feat/filtros-estrictos` (sobre `feat/criterios-de-orden`, `957d1e1`). Implementa los tres filtros que
quedaban pendientes del [ADR 0013](../../docs/adr/0013-filtros-estrictos-del-estudiante.md#nota-2026-12-08-días-libres-máximo-de-minutos-por-día-y-mínimo-de-créditos)
en `POST /combinations` y `POST /alternatives`. La API está en [api-http.md](../../docs/api-http.md#filtros-del-estudiante).

**Qué es cada filtro, en palabras simples**

- `free_days` (por ejemplo `["saturday"]`): el estudiante no quiere clase esos días. Es la poda más barata: antes de buscar se
  tiran los grupos que tengan alguna clase en esos días.
- `max_daily_minutes` (por ejemplo `360` = 6 horas): ningún día puede sumar más minutos de clase que esto, **contando todas las
  asignaturas juntas**. No se puede decidir grupo por grupo (un grupo de 3 horas cabe solo, pero no junto a otro de 4 el mismo día),
  así que lo comprueba el motor mientras arma la combinación y descarta, sobre la marcha, los grupos que ya no caben.
- `min_credits` (por ejemplo `12`): los créditos de lo que pidió el estudiante deben sumar al menos eso. Toda combinación
  incluye **todas** las asignaturas pedidas, así que la suma no depende de qué grupos se elijan: se compara una vez y, si no
  alcanza, la respuesta va vacía con `"empty_reason": "min_credits_not_met"` sin buscar nada.

## Resumen corto

- **Sin los filtros nuevos nada cambia, byte a byte.** Los tres volcados (sha256 de ~34.755 respuestas por escenario) son idénticos
  a los de la versión anterior, y también los nodos explorados por solicitud (§1). El tiempo es el mismo (§1).
- **`free_days` y `min_credits` cuestan menos que no usarlos o lo mismo**: descartan trabajo antes de buscar (§2).
- **`max_daily_minutes` es barato si el tope es holgado** (6 horas: 13,4 nodos contra 11,9; 29 us contra 17 us) **y caro si es
  estrecho** (4 horas: de 12 a 715 nodos de media; 278 de ~34.000 búsquedas llegan al tiempo máximo de 150 ms). Con los criterios
  de orden `days,gaps,avoid` y un tope de 6 horas, la búsqueda explora unas 5 veces más nodos que sin tope (§2). Ver "Por qué
  cuesta" más abajo.

## 1. Evidencia de que sin los filtros es idéntico

Se construyó `957d1e1` en un `git worktree` aparte y se corrió `SearchEffort` (los mismos casos de uso y solver que el servidor,
`students.json` y `alternatives.json`, tiempo máximo 5 s para que el reloj no intervenga, 2 pasadas) con la rama y con la base:

| Escenario | Respuestas | sha256 del volcado (base = rama) |
|---|---:|---|
| Sintético (`bench/`) | 34.755 | `d65a7c6b9c66789486c02e71fd52165ff3ed4cb88befc7dbe2084a15e6da9514` |
| Real (`bench/lab-runs/pico-1205/real-esc`) | 34.755 | `4a44b28fadd5e826ee4d2d2756f3b5f64086ca8d7892dd49e4b5b480b64f9dd9` |
| Realista jornada y sede (`bench/lab-runs/criterios/jornada-sede`) | 34.755 | `a14f90d8f059f6cdaed88cadf78414d1f0ac3fad7338dfd7c3b03a76dd28065d` |

Son los mismos valores de [criterios-de-orden.md](criterios-de-orden.md#1-evidencia-de-que-sin-criteria-es-idéntico). Costo sin los
filtros (media por solicitud, solver, mismas corridas; base → rama):

| Escenario | nodos | us solver medio | p99 us | bytes asignados por solicitud |
|---|---|---|---|---|
| Sintético | 13,06 → 13,06 | 7,94 → 7,14 | 21 → 20 | 11.936 → 11.953 |
| Real | 11,88 → 11,88 | 18,07 → 17,61 | 70 → 68 | 25.012 → 25.035 |
| Jornada y sede | 23,72 → 23,72 | 12,19 → 12,14 | 58 → 59 | 21.587 → 21.599 |

Los tiempos son los mismos dentro del ruido (cada corrida es de una sola JVM); la diferencia de memoria (unos 20 bytes por solicitud)
son los campos nuevos del resultado. Sin `max_daily_minutes` no se crea el estado del tope: el solver solo pregunta `if (daily != null)`.

```sh
java -cp simulation/target/sched-simulation.jar sched.simulation.SearchEffort <carpeta> salida.tsv 5000 2 5 5 volcado.txt
sha256sum volcado.txt
```

## 2. Costo con los filtros (`SearchEffort`, 150 ms, 3 pasadas, una JVM y un hilo)

`SearchEffort` acepta ahora variables de entorno opcionales que se agregan a **todas** las solicitudes (`/combinations` y
`/alternatives`, ~34.755 por escenario): `FREE_DAYS=saturday`, `MAX_DAILY_MINUTES=360` y `MIN_CREDITS=12` (y la ya existente
`CRITERIA`). Sin ellas, ninguna.

```sh
FREE_DAYS=saturday MAX_DAILY_MINUTES=360 MIN_CREDITS=12 java -cp simulation/target/sched-simulation.jar \
  sched.simulation.SearchEffort <carpeta> salida.tsv 150 3 5 5
```

Cómo leer las columnas: **con resultados** = respuestas con al menos una combinación (o alternativa); **sin resultados** = se
buscó y no hay; **sin búsqueda** = no hizo falta buscar (un curso se quedó sin grupos, el mínimo de créditos no se alcanza o el total
pasa el tope del periodo); **nodos** = pasos de la búsqueda (solo de las que buscaron); **incompletas** = la búsqueda llegó a los 150
ms y respondió con lo que tenía (`complete=false`).

#### Real (`bench/lab-runs/pico-1205/real-esc`, materias reales del ITM)

| variante | con resultados | sin resultados | sin búsqueda | cand. medios | nodos medio | nodos p99 | us solver medio | us solver p99 | incompletas |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| sin filtros nuevos | 34.239 | 110 | 406 | 111 | 11,9 | 32 | 17,3 | 67 | 0 |
| `FREE_DAYS=saturday` | 28.054 | 426 | 6.275 | 82 | 13,8 | 31 | 15,1 | 51 | 0 |
| `MAX_DAILY_MINUTES=360` (6 h) | 34.206 | 143 | 406 | 111 | 13,4 | 36 | 29,1 | 101 | 0 |
| `MAX_DAILY_MINUTES=240` (4 h) | 32.271 | 2.078 | 406 | 111 | 714,9 | 13.443 | 1.520,7 | 51.266 | 278 |
| `MIN_CREDITS=12` | 24.147 | 92 | 10.516 | 111 | 12,9 | 35 | 19,0 | 69 | 0 |
| los tres juntos (sábado libre, 6 h, 12 créditos) | 19.178 | 616 | 14.961 | 82 | 20,5 | 40 | 38,2 | 86 | 0 |
| `CRITERIA=days,gaps,avoid` | 34.239 | 110 | 406 | 111 | 227,1 | 2.901 | 1.130,7 | 17.438 | 26 |
| criterios + 6 h | 34.206 | 143 | 406 | 111 | 1.169,8 | 24.855 | 7.153,2 | 150.421 | 785 |
| criterios + 4 h (1 sola pasada, JVM fría) | 32.271 | 2.078 | 406 | 111 | 2.977,7 | 54.787 | 12.013,5 | 150.414 | 1.426 |

#### Realista con jornada y sede (`--plans --jornada-sede`)

| variante | con resultados | sin resultados | sin búsqueda | cand. medios | nodos medio | nodos p99 | us solver medio | us solver p99 | incompletas |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| sin filtros nuevos | 30.235 | 4.114 | 406 | 44 | 23,7 | 47 | 12,2 | 60 | 0 |
| `FREE_DAYS=saturday` | 20.794 | 4.486 | 9.475 | 33 | 10,3 | 36 | 9,5 | 45 | 0 |
| `MAX_DAILY_MINUTES=360` (6 h) | 30.228 | 4.121 | 406 | 44 | 23,7 | 48 | 18,6 | 81 | 0 |
| `MAX_DAILY_MINUTES=240` (4 h) | 28.374 | 5.975 | 406 | 44 | 241,6 | 313 | 394,3 | 316 | 64 |
| `MIN_CREDITS=12` | 20.554 | 3.697 | 10.504 | 44 | 29,8 | 59 | 13,3 | 61 | 0 |
| los tres juntos | 13.193 | 4.016 | 17.546 | 33 | 11,3 | 43 | 15,7 | 68 | 0 |
| `CRITERIA=days,gaps,avoid` | 30.235 | 4.114 | 406 | 44 | 89,7 | 964 | 322,5 | 4.713 | 5 |
| criterios + 6 h | 30.228 | 4.121 | 406 | 44 | 326,7 | 6.943 | 1.729,1 | 44.449 | 203 |

(`MIN_CREDITS=12` deja sin búsqueda a buena parte de las solicitudes porque muchas piden pocas asignaturas: no es un error, es la
respuesta vacía con `empty_reason`. En esas solicitudes el costo del motor es casi cero, porque ni siquiera lee los grupos.)

**Lectura**

- **Días libres** reduce los candidatos (111 → 82 con el sábado libre) y deja sin opciones a más cursos (de ahí las respuestas "sin
  búsqueda"); donde sí se busca, la búsqueda es igual o más corta.
- **Mínimo de créditos**: cuando no se alcanza, no se busca; cuando se alcanza, el costo es el de siempre (las diferencias son otras
  solicitudes, no un costo nuevo).
- **Máximo por día**: con 6 horas el costo medio sube de 17 a 29 us (más trabajo por nodo: hay que revisar los grupos que quedan en
  cada curso) y la cola no cambia (p99 101 us). Con 4 horas, muchas solicitudes pasan a ser difíciles (ver abajo): 2.078 sin
  resultados contra 110, y 278 llegan a los 150 ms.

### Por qué cuesta el máximo por día estrecho

Sin tope, casi todas las solicitudes se resuelven en pocos nodos porque hay muchas combinaciones y basta con encontrar 5. Con un tope
estrecho quedan **pocas o ninguna** combinaciones válidas, y para decir "no hay más" el motor debe revisar todo el espacio. La
verificación hacia adelante (quitar los grupos que ya no caben y fallar si lo mínimo que aportarán los cursos que faltan ya pasa el
tope en algún día) corta mucho, pero no todo: es una cota por día y no ve que, por ejemplo, dos cursos distintos solo caben juntos
en los mismos días. Con criterios de orden la búsqueda además debe demostrar que las `k` combinaciones son las mejores, así que el
efecto se multiplica (criterios + 6 h: 5 veces más nodos que solo criterios). Todas las búsquedas están acotadas por el tiempo máximo
(`SCHED_SEARCH_TIMEOUT_MS`), y las que lo alcanzan responden con `complete=false`, como siempre.

**Posible mejora futura** (no hecha): una cota por el total de minutos de toda la semana (suma de lo mínimo de cada curso contra
`días libres de clase x tope`) o ordenar los cursos de modo que los de más minutos se asignen primero.

## 3. Exactitud

- `DailyLimitTest` (solver): 3.000 casos aleatorios (1 a 5 cursos, hasta 6 grupos por curso, topes de 1 a 8 horas, con y sin criterios,
  con y sin costo, con y sin `idOrdered`) comparan `ForwardCheckingSolver` y `RankedSearch` con la enumeración exhaustiva de
  `BacktrackingSolver`: con criterios, mismas combinaciones, mismo orden y mismos puntajes; sin ellos, la misma cantidad (o los mismos
  costos) y todas cumplen el tope. Otro caso aleatorio comprueba que un tope enorme no cambia nada.
- Pruebas de dominio (`DayAndCreditFiltersTest`), de casos de uso (`DayAndCreditFiltersUseCasesTest`: con los tres solvers, con y sin
  criterios, y `/alternatives`), HTTP (`StudentFiltersHttpTest`: lectura en snake_case, `400` por valores inválidos y la respuesta sin
  los campos nuevos), y del cliente web (`logic.test.js`).
