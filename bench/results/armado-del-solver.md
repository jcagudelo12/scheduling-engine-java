# Armado del solver: cuatro optimizaciones exactas

Fecha: 2026-12-05. Rama `perf/armado-del-solver` (sobre `feat/sdk-incremental`). Continúa el diagnóstico de
[perfil-materias-reales.md](perfil-materias-reales.md): con las materias reales del ITM (hasta 100 grupos por curso) la búsqueda
explora ~10 nodos igual que con el escenario sintético, pero **armar el problema en cada solicitud** costaba 4 veces más. Aquí
se arregla eso **sin cambiar ningún resultado**.

**Resumen corto**

- El tiempo del solver por solicitud (real, 112 candidatos) baja de **78 a 18 us** (p99: 405 a 70 us) y la memoria asignada por
  solicitud en el caso de uso de **46 a 14,5 KB**. En el sintético, de 13,3 a 6,6 us.
- En el motor completo con 3.000 solicitudes/s: CPU por solicitud en el real **320 a 264 us** y memoria **85,6 a 43,7 KB**;
  el solver pasa de 99,8 a 29,0 us por solicitud.
- A 4.000/s con 1 réplica (real) el p99 baja de **30 ms a 17 ms**. A 8.000/s sigue sin aguantar con Traefik (ver
  [§5](#5-picos-de-4000-y-8000-con-materias-reales)), pero ya no por el solver.
- Los resultados son **idénticos byte a byte** (sha256 de ~34.755 respuestas por escenario) y todas las pruebas pasan.

## 1. Qué cambió y por qué es exacto

El solver recibe grupos candidatos y devuelve las mejores combinaciones. Antes de buscar, en cada solicitud, armaba una matriz
con *todos* los pares de grupos que se cruzan, recalculaba las máscaras de franjas, ordenaba los ids de texto y calculaba la
penalización de cada grupo con `streams`. La búsqueda después solo mira ~10 grupos. Las cuatro mejoras evitan trabajo que la
búsqueda no usa o que ya se podía tener hecho.

### 1.1 Matriz de cruces perezosa
`ForwardCheckingSolver`: la fila de cruces de un grupo (con qué grupos de *otros* cursos se cruza) se calcula la primera vez que la
búsqueda prueba ese grupo (`conflictsOf(g)` desde `filter`), no los m(m-1)/2 pares de entrada. **Exacta** porque la fila tiene
exactamente los mismos bits que tenía la matriz (misma regla de cruce, mismos grupos excluidos) y el forward checking solo lee la
fila del grupo que prueba. La prueba `LazyClashAndRankTest` verifica que en un problema de 400 grupos se arman menos de 40 filas.

### 1.2 `penaltyOf` sin streams y penalización calculada una vez
`Preferences.penaltyOf` usa bucles simples (mismo conteo: franjas del grupo que se solapan con alguna ventana, cada franja una
vez). En `SuggestAlternatives`, la clase interna `Penalties` calcula la penalización de cada candidato **una vez por solicitud** y
la reutilizan el costo lexicográfico (para W y para el solver) y `describe`. Es el mismo valor, solo que sin recalcularlo.

### 1.3 Máscaras de franjas una vez por grupo (dominio)
Opciones consideradas: (a) caché por identidad de `Section` en la aplicación (hay que invalidarla al reemplazar el catálogo y
bajo lecturas concurrentes); (b) pasar las máscaras en `Problem`; (c) **guardarlas en el propio `Section`**. Se eligió (c):
`Section` es inmutable y un upsert que cambia las franjas crea un `Section` nuevo, así que la máscara **no puede quedar vieja ni
necesita sincronización**; es segura para lecturas concurrentes y para reemplazar catálogos, y el dominio no depende del solver
(ArchUnit sigue pasando).

- Nueva clase `domain/.../WeekSpans`: las franjas como intervalos `[inicio, fin)` en minutos absolutos de la semana, ordenados y
  fusionados, más un **resumen de 64 bits** (un bit por bloque de 160 minutos) para descartar rápido: si los resúmenes no
  comparten ningún bit, los grupos no pueden cruzarse; si comparten alguno, se decide con los intervalos. Es exacto: dos
  intervalos que se solapan siempre comparten algún bloque.
- Se reemplazó `SlotBitmaps` (máscaras por solicitud, con fronteras ordenadas en cada llamada). Mismas reglas: las franjas vacías
  o invertidas no cuentan y las que se pasan de medianoche se miden en minutos absolutos de la semana.
- `Section` pasó de `record` a clase final inmutable con la misma API (`id()`, `slots()`, ..., `equals`, `hashCode`, `toString`);
  un record no puede guardar un campo derivado sin exponerlo como componente. `WeekSpans` no entra en `equals`.

La primera versión (solo intervalos) resultó entre 3 % y 15 % **más lenta** que las máscaras de bits en los casos con costo de
JMH, porque comparar intervalos cuesta más que un AND de 1-2 palabras en búsquedas largas. El resumen de 64 bits lo corrige
(§4.3).

### 1.4 Rangos sin comparar textos
Solo se comparan rangos de grupos **del mismo curso**, y el catálogo ya entrega los grupos de cada curso ordenados por id
(`Catalog.openSectionsOf`, un `TreeSet` por curso que se mantiene en cada upsert y baja). `Problem` tiene ahora el campo
`idOrdered`: una promesa de que los candidatos de cada curso vienen en orden estrictamente creciente de id. Con ella el rango de
un grupo es su posición en su curso y no hay que ordenar textos ni buscar en un arreglo. `GenerateCombinations` y
`SuggestAlternatives` la declaran (en este último, también tras agregar un grupo ya inscrito: se reordena por curso e id).

**La promesa se verifica siempre**: el solver hace una pasada (una comparación de ids por candidato) y, si no se cumple, ignora
la promesa y usa la ordenación general de antes (`Stats.idOrderFallbacks`, solo para pruebas). Un `true` equivocado no puede
cambiar el resultado. Además, en cursos de más de 16 grupos el orden por (costo, posición) se hace con una clave `long` y
`Arrays.sort` en lugar de inserción (el orden es total porque las posiciones son únicas). Los empates siguen resolviéndose
exactamente igual (menor costo y luego menor id).

## 2. Prueba de exactitud

### 2.1 Comparación diferencial (misma salida, byte a byte)
`SearchEffort` (`simulation/`) ahora acepta un séptimo argumento que escribe una forma canónica de **cada respuesta** (ids de
grupo, penalización, `complete`, créditos, conflictos, distancia y cambios de las alternativas) y la columna `bytes` (memoria
asignada por el hilo en esa solicitud). Se construyó el jar del commit base (`37d92ca`) en un `git worktree` aparte y se corrieron
las mismas solicitudes (`students.json` y `alternatives.json`, ~34.700 por escenario) con un tiempo máximo de 5 s:

| Escenario | Respuestas | `complete=false` | sha256 del volcado (base = nuevo) |
|---|---:|---:|---|
| Sintético (`bench/`) | 34.755 | 0 | `d65a7c6b9c66789486c02e71fd52165ff3ed4cb88befc7dbe2084a15e6da9514` |
| Real (`bench/lab-runs/pico-1205/real-esc`) | 34.755 | 0 | `4a44b28fadd5e826ee4d2d2756f3b5f64086ca8d7892dd49e4b5b480b64f9dd9` |

Los volcados se repitieron **después del resumen de 64 bits y de la verificación de `idOrdered`** (versión final): idénticos.
También son idénticas las columnas de nodos explorados por solicitud (mismo árbol de búsqueda). Con 150 ms tampoco se corta
ninguna búsqueda (0 en las dos corridas), así que el volcado no depende del reloj.

```sh
java -cp simulation/target/sched-simulation.jar sched.simulation.SearchEffort <carpeta> salida.tsv 5000 3 5 5 volcado.txt
sha256sum volcado.txt
```

### 2.2 Pruebas
`./mvnw -B verify` completo (todo el reactor, incluidas las pruebas de propiedades y ArchUnit) pasa. Pruebas nuevas:

- `WeekSpansTest`: casos de borde, fronteras de los bloques del resumen, fusión de franjas, recálculo al cambiar de franja y 400
  rondas aleatorias contra `Section.clashesWith`.
- `CatalogTest`: un upsert que cambia la franja actualiza las franjas precalculadas (el grupo anterior no cambia) y el orden por
  id se mantiene tras insertar y borrar (orden de texto: `MAT-10` va antes que `MAT-9`).
- `LazyClashAndRankTest`: `idOrdered` da los mismos resultados y los mismos nodos que la ruta general (150 rondas, con costos muy
  empatados y cursos de menos y de más de 16 grupos); el respaldo cuando la promesa es falsa; coincidencia con
  `BacktrackingSolver` en problemas aleatorios; la matriz solo arma filas de los grupos probados.
- Ya existían las propiedades contra `BacktrackingSolver` (`ForwardCheckingSolverPropertiesTest`), que siguen pasando.

## 3. Esfuerzo de búsqueda sin red (`SearchEffort`, 150 ms, 5 pasadas, una JVM y un hilo)

Dos repeticiones por versión (las dos coinciden). "Antes" es el commit base; "después" es la versión final. Tiempos en us;
memoria en KB asignados por el hilo durante toda la solicitud del caso de uso.

| | Antes | Después |
|---|---:|---:|
| **Real** (112 candidatos): solver media / p99 | 78,3 / 405-409 | **17,7 / 69-70** |
| Real: solicitud completa media / p99 | 90,5-90,8 / 447-448 | 28,4-28,5 / 107-109 |
| Real: memoria por solicitud media / p99 | 46 / 277-281 | **14,5 / 41,8** |
| **Sintético** (20 candidatos): solver media / p99 | 13,3-13,4 / 36 | **6,6 / 18-19** |
| Sintético: solicitud completa media / p99 | 18,0 / 49 | 10,9-11,2 / 32-34 |
| Sintético: memoria por solicitud media / p99 | 14,2 / 51,5 | 7,6 / 15,3 |

No se separó "armado" y "búsqueda": el solver no los mide por separado. En el perfil del motor, `Search.<init>` ya es el 0,9 % de
la CPU (antes 26,6 %).

## 4. Motor completo y microbenchmarks

### 4.1 Perfil a 3.000 solicitudes/s (`bench/profile-server.sh`, 1 réplica, mismos parámetros que el diagnóstico)

| | Sintético antes | Sintético después | Real antes | Real después |
|---|---:|---:|---:|---:|
| CPU por solicitud, ventana `cpu` | 254 us | 254 us | 320 us | **264 us** (-18 %) |
| CPU por solicitud, ventana sin profiler | 274 us | 262 us | 344 us | **274 us** (-20 %) |
| Asignación por solicitud | 46,6 KB | 40,9 KB | 85,6 KB | **43,7 KB** (-49 %) |
| CPU del solver por solicitud | 28,1 us | 13,6 us | 99,8 us | **29,0 us** |
| Asignación del solver por solicitud | 7,9 KB | 4,2 KB | 38,3 KB | **8,5 KB** |

La CPU total del sintético queda igual (254 us) aunque su solver baja a la mitad: ese escenario varía ±7 % entre ventanas por el
resto del motor (en esta corrida Tomcat costó 104 us frente a 89 us antes) y el solver es solo el 11 % de su CPU. Con una sola
corrida por escenario no se puede afirmar una mejora del total en el sintético; el real sí cambia mucho más que ese margen.
Resúmenes en [`armado-del-solver/`](armado-del-solver/) (ventanas y desgloses de CPU y asignación).

### 4.2 Qué queda en el solver (real, 29 us)
`WeekSpans.overlaps` 1,4 % de la CPU, `ForwardCheckingSolver.search` 1,3 %, `Search.<init>` 0,9 %, `conflictsOf` 0,7 % y
`String.compareTo` 0,7 % (la verificación de `idOrdered`). El 80 % restante del motor es Tomcat, Spring, JSON y los DTO, que no
dependen del número de grupos.

### 4.3 JMH (`SolverComparisonBenchmark`, solo `forward-checking`; `-wi 2 -w 1 -i 4 -r 2 -f 1`, us por operación)

| Caso | Antes | Después (con resumen 64 bits) | Primera versión (solo intervalos) |
|---|---:|---:|---:|
| regular6x5 | 74,5 ± 12,8 | 71,4 ± 4,2 | 75,0 |
| noSolution7x8 | 21,1 ± 1,1 | **10,0 ± 0,5** | 9,4 |
| enrollment5 | 16,7 ± 2,8 | **8,4 ± 1,0** | 11,9 |
| enrollment50 | 27,1 ± 4,1 | **18,3 ± 2,2** | 24,8 |
| enrollment500 | 150 ± 11 | 145 ± 25 | 155 |
| enrollmentCost5 | 26,3 ± 2,1 | **21,7 ± 2,0** | 30,2 (regresión) |
| enrollmentCost50 | 64,7 ± 7,5 | 62,2 ± 4,0 | 72,9 (regresión) |
| enrollmentCost500 | 542 ± 48 | 547 ± 17 | 558 (regresión) |

Con el resumen de 64 bits ningún caso es más lento fuera del ruido (`enrollmentCost500` y `enrollment500`: diferencias menores que
el intervalo de confianza). Son corridas cortas de una sola bifurcación; sirven para comparar en esta máquina, no como cifras
oficiales. Salidas en `armado-del-solver/jmh-*.txt`.

## 5. Picos de 4.000 y 8.000 con materias reales

`STEPS="1:4000 1:8000" SCENARIO_DIR=bench/lab-runs/pico-1205/real-esc OUT=bench/lab-runs/pico-1205/real-despues bench/run-pico.sh`
(1 réplica, 2 núcleos, 1 GB, SerialGC, Traefik; sin repeticiones). Antes: `bench/lab-runs/pico-1205/real/`.

| Paso | | Logradas | p50 / p95 / p99 | Errores | CPU del motor | CPU Traefik | Memoria máx. del motor |
|---|---|---:|---|---:|---:|---:|---:|
| 1 x 4.000 | antes | 4.000/s | 0,65 / 5,4 / 30 ms | 0 | 137 % | 128 % | 239 MiB |
| 1 x 4.000 | **después** | 4.000/s | 0,65 / 4,0 / **17 ms** | 0 | **140 %** | 133 % | 235 MiB |
| 1 x 8.000 | antes | 3.348/s | 903 ms / 13,4 s / 24,8 s | 0,39 % | 118 % | 305 % | 960 MiB |
| 1 x 8.000 | **después** | 3.894/s | 919 ms / 4,8 s / 31,9 s | 0,52 % | 135 % | 282 % | 955 MiB |

(El p99 de 4.000/s mejora, pero el p95 y el resto de la cola de ese paso varían entre corridas; es una sola corrida.)

**1 x 8.000 sigue sin aguantar**, y mejora poco (3.348 a 3.894/s). Investigación breve, con las métricas del motor
(`pico_r1_t8000_prom_engine1.txt`) y una corrida adicional sin Traefik:

- **No es el GC.** En todo el paso hubo 4.104 recolecciones menores (6,9 s en total, ~4 % del tiempo) y una mayor de 0,17 s; los
  datos vivos son 183 MB de 512 MB de la generación vieja. Antes eran 3.852 y 6,4 s.
- **El motor no está saturado en CPU** (135 % de 200 %) mientras **Traefik está al 282 % de sus 400 %** y k6 al 331 %: el tramo
  que se satura es el proxy con la carga. La memoria de 955 MiB es la cola de solicitudes en vuelo (hilos virtuales con sus
  cuerpos) cuando el proxy y el motor se atrasan; es consecuencia de la sobrecarga más que causa.
- Con `DIRECT=1` (k6 directo al motor, sin Traefik; `PREFIX=directo`) el motor sí llega a saturar sus 2 núcleos (190 %) y logra
  **6.357/s** con p99 de 1,3 s, 740 MiB. No hay una corrida directa "antes" con materias reales para comparar. La capacidad teórica
  con 264 us por solicitud es ~7.600/s (2.000.000 us / 264 us), antes ~6.200/s.

No se arregló nada de memoria en esta tarea (solo se documenta). Pendiente natural: probar 8.000/s con 2 réplicas o con más
núcleos para Traefik.

## 6. Qué no se verificó

- Una sola corrida por escenario en el perfil y en los pasos de pico (el sintético varía ±7 % entre ventanas); la máquina tenía
  abiertos el IDE y herramientas de fondo (no pesadas).
- JMH con parámetros cortos (4 iteraciones, 1 bifurcación): vale como comparación, no como cifra oficial.
- No se separaron armado y búsqueda dentro del solver (se infieren del perfil).
- La conversión de `Section` de `record` a clase se validó con compilación de todo el reactor, `verify` y la comparación
  diferencial; no se revisó código externo al repositorio que dependa de que sea un record.
- Pruebas con tiempo máximo cortando búsquedas: el volcado se hizo con 0 búsquedas cortadas; los casos cortados dependen del
  reloj y no son comparables byte a byte.
