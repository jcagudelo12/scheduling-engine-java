# Por qué el motor rinde menos con materias reales del ITM

Fecha: 2026-12-05. Solo se midió: no se tocó código de `src/main` (el solver y los casos de uso quedan igual).

> **Después:** las propuestas 1 a 4 de la [§6](#6-propuestas-ordenadas) se implementaron y se midieron en
> [armado-del-solver.md](armado-del-solver.md): en el escenario real el solver pasa de 78 a 18 us por solicitud, el motor de 320 a
> 264 us de CPU y de 85,6 a 43,7 KB asignados por solicitud, con resultados idénticos byte a byte. Este documento se conserva como
> el diagnóstico de "antes".

**Resumen corto**

- En la prueba de pico (`bench/lab-runs/pico-1205/`) el motor se degrada mucho con las materias reales: 1 réplica a 4.000
  solicitudes/s tiene p99 de 30 ms (2,9 ms con el escenario sintético) y a 8.000/s solo logra 3.348/s (sintético: 7.973/s).
- **La hipótesis inicial era que el árbol de búsqueda (ramificación y poda) crecía con los cursos de muchos grupos. Los
  datos la descartan**: la búsqueda explora ~10-12 nodos por solicitud en los dos escenarios, y el tiempo de la búsqueda en sí
  es el ~3 % del solver. Con `avoid` tampoco crece (11 nodos frente a 10 sin `avoid`).
- **La causa es el armado del problema, que se hace en cada solicitud y crece con el número de grupos candidatos `m`**
  (más que linealmente: de ~0,6 us por candidato con 100 a ~1 us con 400): `Search.<init>` calcula la matriz de cruces entre *todos* los pares de grupos (`SlotBitmaps.clash`),
  las máscaras de franjas (`SlotBitmaps.of`), ordena los grupos y calcula la penalización de cada uno con `streams`.
  En el escenario real el solicitante promedio ve **112 grupos candidatos (sintético: 20)**, y en el 44 % de las
  solicitudes algún curso pedido tiene 65 o más grupos. Ese armado es el **26,6 % de toda la CPU** del motor (sintético: 8 %).
- El costo por solicitud pasa de 254 a **320 us de CPU (+26 %)** a 3.000 solicitudes/s, y la asignación de memoria de 47 a
  **86 KB por solicitud (+84 %)**. A 3.000/s todavía no se nota (p99 4,1 ms frente a 1,7 ms), pero a 4.000/s el motor ya usa el
  137 % de sus 200 % de CPU (sintético: 104 %).
- Hay arreglos **exactos** (mismos resultados) y de poco riesgo que deberían devolver el costo por solicitud al nivel del
  sintético (~250 us): matriz de cruces perezosa, `penaltyOf` sin `streams` y máscaras de franjas calculadas una vez por
  catálogo. Ver [§6](#6-propuestas-ordenadas).
- **El catálogo real generado es exigente de más**: un solicitante ve todos los grupos de un curso (hasta 100). En una oferta
  real los grupos suelen estar repartidos por programa, jornada o sede, y el estudiante ve una parte. Ver [§5](#5-es-realista-que-un-curso-tenga-hasta-100-grupos).

## 1. Qué se corrió y cómo reproducirlo

| | |
|---|---|
| Escenario sintético | `generate_scenario.py --profile itm` (el de siempre): 1.023 asignaturas, 3.531 grupos, máx. 8 grupos por asignatura |
| Escenario real | `generate_scenario.py --profile itm --plans bench/itm/planes.json` (carpeta `bench/lab-runs/pico-1205/real-esc`): 916 asignaturas, 4.012 grupos, hasta 100 grupos por asignatura. Regenerarlo da archivos idénticos (comprobado con `cmp`) |
| Motor | `bench/profile-server.sh`: jar en el host, 1 réplica, núcleos `4,6`, heap 768 MB, G1, `SCHED_MAX_COMBINATIONS=5`, `SCHED_SEARCH_TIMEOUT_MS=150`, `SCHED_AUTH=none`, sin Traefik |
| Carga | k6 directo a la réplica, **3.000 solicitudes/s** (una tasa con la que los dos escenarios aguantan): 80 % `/combinations` (35 % con `avoid`), 20 % `/alternatives`, más la sonda y la ráfaga de cupos |
| Profiler | async-profiler 4.5 (el de Corretto): CPU (`ctimer`, 1 ms) 60 s y asignación 60 s; sin perfil de espera (`WALL_S=0`) |
| Máquina | Ryzen 7 2700 (la misma de `pico_environment.md`); sin otros procesos pesados durante las mediciones |

```sh
# sintético (sin SCENARIO_DIR todo es como siempre)
WORK=/tmp/perfil-sintetico RATE=3000 WALL_S=0 bench/profile-server.sh
# real: SCENARIO_DIR es una carpeta dentro de bench/ con scenario.json, students.json, alternatives.json y drain.txt
WORK=/tmp/perfil-real RATE=3000 WALL_S=0 SCENARIO_DIR=bench/lab-runs/pico-1205/real-esc bench/profile-server.sh
python3 bench/profile-breakdown.py cpu   /tmp/perfil-real/none_cpu.collapsed   186626 59810 --top 12   # solicitudes y cpu_ms de none_ventanas.txt
python3 bench/profile-breakdown.py alloc /tmp/perfil-real/none_alloc.collapsed 186034 --top 10

# esfuerzo de búsqueda por solicitud, sin red (una JVM, un hilo, 3 pasadas; se guarda la última, ya caliente)
./mvnw -q -pl simulation -am package -DskipTests
java -cp simulation/target/sched-simulation.jar sched.simulation.SearchEffort bench/lab-runs/pico-1205/real-esc real.tsv 150 3
python3 bench/search-effort-summary.py sintetico.tsv real.tsv
```

Cambios en scripts: `bench/profile-server.sh` acepta `SCENARIO_DIR` (igual que `run-pico.sh`; sin él, el comportamiento es idéntico) y
ahora le pasa a k6 también `ALTS_FILE` y `DRAIN_FILE` de esa carpeta (antes solo tomaba `students.json`). Nuevos:
`simulation/.../SearchEffort.java` (reproduce `students.json` y `alternatives.json` con `GenerateCombinations` y
`SuggestAlternatives` reales y registra nodos y tiempo por solicitud), `bench/search-effort-summary.py` y `bench/scenario-stats.py`.

Una corrida por escenario (sin repeticiones). La primera corrida del sintético se descartó: chocó con un contenedor de k6 de un intento
anterior y no generó carga; se repitió desde cero. Resúmenes pequeños en [`perfil-materias-reales/`](perfil-materias-reales/); los
`.jfr`, `.collapsed` y `.html` quedaron fuera del repositorio.

## 2. CPU y memoria por solicitud a 3.000/s

| | Sintético | Real |
|---|---:|---:|
| Solicitudes por segundo (k6, toda la corrida) | 2.773/s | 2.777/s |
| k6 en la meseta: p50 / p95 / p99 | 0,33 / 0,64 / 1,68 ms | 0,40 / 1,12 / 4,14 ms |
| CPU por solicitud, ventana sin profiler | 274 us | 344 us |
| **CPU por solicitud, ventana `cpu`** | **254 us** | **320 us** (+26 %) |
| Asignación por solicitud | 46,6 KB | **85,6 KB** (+84 %) |

(Las solicitudes y la CPU de cada ventana están en `perfil-materias-reales/ventanas-*.txt`.)

Desglose de la CPU (categorías de `profile-breakdown.py`, que no se solapan; completo en `cpu-desglose-*.txt`):

| Categoría | Sintético us | Real us | Diferencia |
|---|---:|---:|---:|
| **Solver (`ForwardCheckingSolver`, incluye `penaltyOf`)** | 28,1 (11,1 %) | **99,8 (31,1 %)** | **+71,7** |
| Casos de uso y dominio | 12,2 | 19,5 | +7,3 |
| Catálogo / réplica (`openSectionsOf`...) | 7,3 | 13,0 | +5,7 |
| Tomcat / E/S de red | 88,9 | 87,1 | -1,8 |
| Spring MVC | 31,3 | 24,9 | -6,4 |
| Serialización JSON de salida | 24,6 | 22,5 | -2,1 |
| Controladores (DTO) | 14,6 | 10,8 | -3,8 |
| GC | 1,9 | 3,1 | +1,2 |
| Total | 254,2 | 320,5 | +66,3 |

Lo único que crece de verdad es el solver (+72 us) y, en menor medida, lo que lee los grupos del catálogo. El resto (HTTP, JSON,
Spring) cuesta lo mismo: la respuesta tiene 5 combinaciones en los dos casos.

**Asignación:** el solver pasa de 7,9 KB a **38,3 KB por solicitud** (45 % del total). Quienes la provocan, en el real:
`Preferences.penaltyOf` y su lambda **33,5 KB (39 % de todo lo asignado)**, `Search.<init>` 7,2 KB, `SlotBitmaps.of` 3,9 KB
(`alloc-desglose-real.txt`).

## 3. Dónde se va el tiempo del solver

Dentro de `ForwardCheckingSolver.search` (% de la CPU **total** del motor; `solver-por-dentro-*.txt`):

| Parte | Sintético | Real |
|---|---:|---:|
| `Search.<init>` (armado del problema) | 8,0 % | **26,6 %** |
| &nbsp;&nbsp;`SlotBitmaps.of` (máscaras de franjas) | 3,2 % | 6,4 % |
| &nbsp;&nbsp;`SlotBitmaps.clash` (matriz de cruces, pares de grupos) | 0,3 % | **5,2 %** |
| &nbsp;&nbsp;código propio de `<init>` (llenar la matriz, ordenar grupos, dominios) | 2,1 % | 8,1 % |
| &nbsp;&nbsp;costo de cada grupo (`penaltyOf`, lambdas de los casos de uso) | 1,6 % | 3,8 % |
| &nbsp;&nbsp;`ranks()` (ordenar ids con `String.compareTo`) | 0,7 % | 2,4 % |
| **La búsqueda en sí** (`search`/`filter`/`run`/`record`) | 1,7 % | **0,9 %** |
| `Preferences.penaltyOf` en todo el motor | 2,6 % | 5,3 % |

La búsqueda en sí es **menos del 1 %** de la CPU. Los marcos hoja más calientes del real (`cpu-hojas-top40-real.txt`) son
`Search.<init>` (6,3 %), `SlotBitmaps.clash` (5,2 %), `Arrays.binarySearch` (2,1 %, de `SlotBitmaps.of` y `ranks`), `String.compareTo`
(2,9 %) y `Catalog.openSectionsOf` (1,7 %).

Por qué crece: para `m` grupos candidatos el constructor hace `m(m-1)/2` comparaciones de máscaras para llenar `conflicts[m][words]`
(con 7 cursos de 50 grupos, `m` = 350, son ~61.000 comparaciones por solicitud), aunque la búsqueda solo consulta la fila de los
~10 grupos que prueba. Además ordena cada curso por inserción (`O(g^2)` con g hasta 100) y calcula la penalización de cada uno de
los `m` grupos con `streams` (dos veces en `/alternatives`: una para `W` y otra dentro del solver).

## 4. Esfuerzo de búsqueda medido directamente

### 4.1 En el motor durante el pico (`pico_r1_t8000_prom_engine1.txt`, métricas `sched_search_*`)

| | Sintético | Real |
|---|---:|---:|
| Nodos por búsqueda, `/combinations` (media) | 11,8 | 10,3 |
| Nodos por búsqueda, `/alternatives` (media) | 19,2 | 20,0 |
| Nodos, máximo `/combinations` / `/alternatives` | 269 / 407 | 54 / 1.528 |
| Duración media de la búsqueda `/combinations` | 22,5 us | **105 us** |
| Búsquedas incompletas (`complete=false`) | 0 | 0 |

Mismos nodos y 5 veces más tiempo por búsqueda: lo que cuesta no es explorar, es armar.

### 4.2 Sin red, con el mismo solver y configuración (150 ms, 5 resultados; ~34.500 solicitudes por escenario)

Una JVM, un hilo, ya caliente (`esfuerzo-busqueda-150ms.txt`). "us solver" es el tiempo que mide `searchFinished` (armado + búsqueda).

| Grupo de solicitudes | n | candidatos medios | nodos medio / p99 / máx | us solver medio / p99 / máx | incompletas |
|---|---:|---:|---|---|---:|
| Sintético, todas | 34.635 | 20 | 13 / 42 / 341 | 14 / 37 / 249 | 0 |
| **Real, todas** | 34.349 | **112** | 12 / 32 / 13.325 | **86 / 449 / 3.571** | 0 |
| Real, `/combinations` sin `avoid` | 19.058 | 110 | 10 / 15 / 25 | 73 / 392 / 3.571 | 0 |
| Real, `/combinations` con `avoid` | 10.351 | 115 | 11 / 26 / 50 | 101 / 488 / 3.383 | 0 |
| Real, `/alternatives` | 4.940 | 113 | 21 / 102 / 13.325 | 101 / 518 / 3.516 | 0 |

Con un tiempo máximo de 5 s no cambia nada: 0 incompletas en los dos escenarios. El `avoid` no alarga la búsqueda (11 nodos frente a
10); solo suma ~28 us en el real por calcular más penalizaciones. `/alternatives` explora el doble de nodos, pero siguen siendo pocos.

El tiempo depende de **los grupos candidatos**, no de los nodos (real, todas las solicitudes):

| Grupos candidatos | n | us solver medio | p99 | nodos medio | % del tiempo del solver |
|---|---:|---:|---:|---:|---:|
| 0-24 | 8.729 | 11 | 24 | 12 | 3,2 |
| 25-49 | 3.254 | 25 | 44 | 10 | 2,8 |
| 50-99 | 7.808 | 44 | 82 | 11 | 11,7 |
| 100-199 | 8.576 | 97 | 174 | 11 | 28,2 |
| 200-299 | 3.341 | 195 | 312 | 13 | 22,1 |
| 300-399 | 2.229 | 331 | 480 | 20 | 25,1 |
| 400-599 | 412 | 492 | 745 | 22 | 6,9 |

Por el curso con más grupos entre los pedidos: con **65 o más grupos** son 15.270 solicitudes (44 %) y el **80 % del tiempo del solver**;
con 33-64, el 14 %; con 32 o menos, el 6 % (con 8 o menos, 11 us, como el sintético). Los 5 casos más lentos del real (2,7-3,6 ms)
son solicitudes de 4-6 cursos y 100-385 candidatos; cuatro de ellas con solo **9-11 nodos**: pura preparación.

Por candidato, el costo es de ~0,6-0,7 us entre 50 y 200 candidatos y sube a ~1 us con 350-450: crece más que linealmente
(el término de pares pesa más cuanto mayor es `m`), pero no es un cuadrado puro porque las máscaras son cortas (1-2 palabras).

### 4.3 El árbol sí puede crecer (cola, no promedio)

En el escenario real la solicitud con más nodos fue un `/alternatives` de 5 cursos con 382 candidatos: **13.325 nodos, 1,3-1,5 ms**.
Para ver cuánto varía con la oferta se regeneró el catálogo con el tope de grupos en 40 y 25 (en `/tmp`, sin tocar el generador):
con tope 25 apareció un `/alternatives` de **293.379 nodos (27 ms, ~92 ns por nodo)**, que terminó sin cortarse. A ese ritmo, el tiempo máximo de
150 ms (ADR 0009) permite ~1,6 millones de nodos. La cola de `/alternatives` (costo lexicográfico con muchos empates) es real pero rara
(1 de ~5.000) y está acotada por el tiempo máximo; no explica la degradación promedio.

## 5. ¿Es realista que un curso tenga hasta 100 grupos?

Distribución del catálogo real generado (`scenario-stats.py`, `escenario-*.txt`), 29.607 estudiantes y 143.807 inscripciones:

| Grupos por asignatura | Real | Sintético |
|---|---:|---:|
| Mediana / p90 / p95 / p99 / máximo | 2 / 6 / 9 / 59 / 100 | 3 / 6 / 6 / 8 / 8 |
| Asignaturas con más de 8 / 20 / 50 grupos | 48 / 21 / 12 | 0 / 0 / 0 |
| Grupos que están en asignaturas de más de 20 grupos | 1.222 de 4.012 (30 %) | 0 |

Las asignaturas más grandes (grupos, demanda): Introducción a la informática (100, 3.762), Habilidades comunicativas (99, 3.717),
Introducción a la formación (85, 3.204), Matemáticas básicas (82, 3.092), Inglés I (81, 3.071), Cálculo diferencial (75, 2.837).
Los estudiantes por grupo salen en mediana 36,5 (p90 43,5; capacidad 30-45), **pero eso es por construcción**: el generador pone
`grupos = max(2, min(100, round(demanda/38)))`, así que cada grupo queda con ~38 por definición; no valida que la oferta real
tenga esos grupos. Solo el curso de 100 grupos toca el tope (3.762/38 = 99), de modo que el tope de 100 casi no actúa; lo que manda es la fórmula.

Juicio (no se contrastó con la oferta real del ITM; son estimaciones):

- **El orden de magnitud es creíble para una materia transversal.** Con ~3.700 estudiantes en un curso y 35-45 por grupo hacen falta
  ~90-100 grupos en la institución en total. Un 12,7 % de todos los estudiantes (3.762 de 29.607) cursando la misma asignatura en
  el mismo periodo es alto pero posible si es de primer semestre de casi todos los programas.
- **Lo poco realista es que un solicitante vea todos esos grupos como candidatos.** En una oferta real, esos ~100 grupos suelen estar
  repartidos por programa o facultad, jornada (diurna/nocturna) y sede, y un estudiante solo puede tomar una parte (la API ya tiene
  los filtros `shifts`, `campuses` y `allowed`, ADR 0013). El generador no asigna jornada ni sede (`shift` y `campus` quedan vacíos) y los
  horarios son al azar y sin agrupar, así que un estudiante de Ingeniería compite con los 100 grupos. Lo esperable es ver 10-30 por curso.
- **Los horarios son distintos casi siempre**: en los cursos de más de 20 grupos hay 42 franjas distintas por 58 grupos en promedio
  (los de 72-100 grupos tienen 39-82 patrones distintos). En la realidad habría más repetidos (pocos bloques horarios), así que la
  clasificación por franjas idénticas ayudaría más allá de lo medido aquí.

**Sensibilidad** (regenerando el catálogo real con otros topes; el resto igual; `esfuerzo-busqueda-tope-40-y-25.txt`):

| Tope de grupos por asignatura | Candidatos medios | us solver medio | us solver p99 |
|---|---:|---:|---:|
| 100 (el actual) | 112 | 82-86 | 424-449 |
| 40 | 69 | 43 | 157 |
| 25 | 50 | 33 | 107 |
| Sintético (máx. 8) | 20 | 13-14 | 36-37 |

**Propuesta para el generador (aplicada después, ver [§8](#8-escenario-realista-con-jornada-y-sede)):** (1) bajar `MAX_REAL_GROUPS` a ~40, o mejor (2) repartir los grupos de una asignatura
grande en bloques (por ejemplo, jornada diurna/nocturna y 2-3 sedes), poner `shift` y `campus` a cada grupo, y hacer que cada solicitud
lleve `shifts`/`campuses` como lo haría un cliente real, de modo que cada estudiante vea 10-30 grupos por curso. (3) Agrupar los horarios
en pocos bloques. Mientras tanto conviene **conservar** el escenario actual como prueba de estrés del solver: es el peor caso verosímil
si el cliente no filtra.

## 6. Propuestas ordenadas

Ordenadas por ganancia esperada con riesgo bajo. Los porcentajes son del total de CPU del motor en el escenario real (320 us), tomados de
la participación en el perfil; **no se midieron después de cambiar nada**. Todas mantienen el resultado exacto salvo donde se indica.

| # | Propuesta | Ganancia esperada | Riesgo | ¿Exacta? |
|---|---|---|---|---|
| 1 | **Matriz de cruces perezosa**: en `Search`, calcular la fila `conflicts[g]` solo cuando se prueba `g` (en `filter`), con las máscaras de franjas. Hoy se calculan los `m(m-1)/2` pares y la búsqueda toca ~10 filas. | -9 a -11 % de CPU (`clash` 5,2 % + la mayor parte del `<init>` propio 8,1 %) y menos asignación (`long[m][words]`) | Bajo: cambio local en `ForwardCheckingSolver`; ya hay pruebas contra `BacktrackingSolver` | Sí |
| 2 | **`penaltyOf` sin `streams` ni lambdas** (bucles sobre las franjas y las ventanas) y, en `/alternatives`, calcular la penalización una vez por grupo (hoy `lexicographicCost` la calcula para `W` y otra vez el solver) | -4 a -5 % de CPU y **-35 a -40 % de la memoria asignada** (33,5 KB por solicitud): menos GC | Muy bajo | Sí |
| 3 | **Calcular las máscaras de franjas una vez por catálogo** (al ingerir o cambiar la oferta, no en cada solicitud) y que `Problem`/`Search` las reutilicen por grupo. Hoy `SlotBitmaps.of` ordena y busca fronteras en cada solicitud. Con el catálogo real, la tabla completa de cruces entre grupos ocupa ~2 MB (4.012^2 bits) si se quisiera. | -6 a -7 % de CPU y -4 % de memoria | Medio: toca la interfaz entre el catálogo, el caso de uso y el solver; hay que invalidar al reemplazar el catálogo | Sí |
| 4 | **Rangos de `SectionId` y orden de los grupos sin `String.compareTo`**: `compareIds` solo compara grupos del mismo curso, y `openSectionsOf` ya entrega los grupos de cada curso ordenados por id, así que el rango es la posición en el curso (con un respaldo si la lista no viene ordenada). Ordenar cada curso con una clave `long` (costo, rango) en vez de inserción. | -3 a -4 % de CPU (`ranks` 2,4 % + parte de `<init>`) | Bajo | Sí (con cuidado en los empates, que hoy dependen del orden de búsqueda) |
| 5 | **Menos candidatos de entrada**: usar los filtros que la API ya tiene (`shifts`, `campuses`, `allowed`) en los clientes y el SDK, y documentar su efecto en el costo; en el generador, la propuesta de §5. | Proporcional a `m`: de 112 a ~50 candidatos baja el solver de 86 a ~33 us | Bajo (no toca el motor) | Sí: cambia el problema, no el resultado de cada problema |
| 6 | **Clases de equivalencia**: grupos de un curso con las mismas franjas y el mismo costo (y la misma jornada y sede) son intercambiables para los cruces; el solver los trataría como una clase y los expandiría al final para completar el top-k. | Bajo con los datos actuales (42 patrones distintos de 58 grupos: ~-28 % de `m` en los cursos grandes); mayor con horarios realistas más repetidos | Medio-alto: el top-k debe devolver grupos distintos y respetar los empates y el orden por ids | Sí, si se expande bien; difícil de probar |
| 7 | **Cota mejor para `/alternatives`** (costo lexicográfico: contar la distancia mínima restante) para la cola de 13.000-290.000 nodos | Solo la cola (1 de ~5.000 solicitudes); hasta 27 ms de 1 solicitud | Medio | Sí |
| 8 | **Tiempo máximo (ADR 0009) también para el armado**: hoy el reloj solo se mira cada `Budget.CHECK_EVERY` nodos, no en `Search.<init>` | Ninguna con estos datos: el armado más lento fue 3,6 ms | Bajo | **No** (devolvería resultados parciales; no vale la pena) |

Estimado conjunto de 1 a 4: -22 a -27 % de CPU y ~-45 % de memoria asignada por solicitud en el escenario real, es decir ~235-250 us
por solicitud (el sintético hoy: 254 us). Con 2 núcleos, la capacidad teórica pasaría de ~6.200/s (2.000.000 us / 320 us) a ~8.000/s.

Lo que **no** se ataca con estas propuestas: Tomcat y E/S (27-35 % de la CPU, igual en los dos escenarios), Spring MVC y JSON.

## 7. Lo que no se verificó

- **La caída a 8.000/s con 1 réplica (3.348/s, p99 24 s) no se reprodujo ni se perfiló**: el perfil es a 3.000/s. En esa corrida el motor
  usó solo el 118 % de sus 200 % de CPU y su memoria llegó a 960 MiB (sintético: 189 % y 493 MiB), con Traefik al 305 %. Eso sugiere que
  la saturación no es solo de CPU del solver: hay presión de memoria (más asignación por solicitud, con cola de solicitudes en vuelo y
  `SerialGC` en el contenedor) y quizá del camino Traefik/k6. Es una hipótesis. Lo que sí está medido es que cada solicitud cuesta +26 % de CPU y
  +84 % de memoria, y que el 137 % de CPU a 4.000/s (frente a 104 %) deja menos margen.
- El perfil se tomó en el host con G1 y sin Traefik; la prueba de pico usa contenedor con `SerialGC` y Traefik. Una corrida por escenario, sin repeticiones;
  la variación entre ventanas del mismo escenario fue de ±7 % (`profile-server.md`).
- El juicio de realismo del §5 es una estimación: no se comparó con la oferta real de grupos del ITM.
- Las ganancias de §6 son estimaciones a partir de la participación en el perfil, no mediciones tras el cambio.
- `SearchEffort` mide la solicitud completa del caso de uso (sin HTTP) con un solo hilo; no reproduce la contención de 2 núcleos ni el GC bajo carga.

## 8. Escenario realista con jornada y sede

La propuesta (2) del §5 ya está en el generador como opción: `--plans ... --jornada-sede` (reglas en
[`bench/README.md`](../README.md#escenario-realista---plans----jornada-sede)). El escenario «de estrés» de §1 a §7
**no cambió** (la salida de `--plans` sigue siendo byte a byte la de antes) y sigue siendo la referencia de las cifras
de este documento. El nuevo es otro escenario: los grupos llevan jornada y sede, los horarios caen dentro de la jornada
y cada estudiante pide con filtros (≈ 75 % con `shifts`/`allowed` + `campuses`; el resto, sin filtro).

Medido con `SearchEffort` (sin red, un hilo, 150 ms, 5 resultados, 3 pasadas; ~34.500 solicitudes por escenario, semilla 2026,
29.755 estudiantes), corrida única en un equipo con otras cargas posibles; los tiempos sirven para comparar entre filas, no como cifra oficial:

| Escenario | Candidatos por solicitud (media / p50 / p99) | Solver us (media / p50 / p99 / máx) | Nodos (media / p99 / máx) |
|---|---|---|---|
| Sintético (por defecto) | 20 / 19 / 47 | 8 / 7 / 21 / 65 | 13 / 42 / 341 |
| Real, de estrés (`--plans`) | 112 / 83 / 410 | 18 / 13 / 71 / 4.912 | 12 / 32 / 13.325 |
| Real, realista (`--plans --jornada-sede`) | 44 / 20 / 335 | 12 / 8 / 59 / 7.450 | 24 / 47 / 78.494 |

Lectura:

- Los filtros bajan los candidatos de 112 a 44 de media y la mediana de 83 a 20 (parecida a la del sintético), y el tiempo
  medio del solver, de 18 a 12 us. El p99 de candidatos (335) lo siguen poniendo los estudiantes sin filtro y los perfiles peor caso
  7x8, que piden materias compartidas con ~100 grupos.
- **No todo mejora**: al concentrar los horarios de un estudiante en una sola jornada hay más cruces entre sus materias, y unas pocas
  solicitudes de 7-8 materias con `avoid` exploran muchos más nodos (máximo 78.494 frente a 13.325, todas completas dentro de los
  150 ms). Con el promedio no se ve; con la cola sí. Es un riesgo de la medición realista que el escenario de estrés no mostraba.
- Candidatos medidos por el generador (grupos con cupo que pasan los filtros, sin simular el servidor): media 44,3, p50 20 y
  p99 335, iguales a los de `SearchEffort` (la columna `candidatos` de `SearchEffort` ahora aplica los filtros del estudiante).

No se verificó: la prueba de pico con k6 contra el servidor (no se corrió `run-pico.sh`), ni que los porcentajes de jornada,
sede y filtros se parezcan a los del ITM (son supuestos configurables, no datos).
