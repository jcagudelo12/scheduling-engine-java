# Criterios de orden del estudiante: exactitud y costo

Fecha: 2026-12-08. Rama `feat/criterios-de-orden` (sobre `master`, `1fb5574`). Implementa la parte pendiente del
[ADR 0006](../../docs/adr/0006-mejores-combinaciones-con-ramificacion-y-poda.md#nota-2026-12-08-criterios-ordenados-del-estudiante):
el estudiante elige y ordena `criteria` (`days`, `gaps`, `avoid`, `seats`, `campus_changes`) en `POST /combinations` y
`POST /alternatives`, y las combinaciones se comparan en orden lexicográfico. La API está en
[api-http.md](../../docs/api-http.md#criterios-de-orden).

> **Nota (2026-12-13).** Desde el [ADR 0019](../../docs/adr/0019-orden-por-defecto-mas-cupo-primero.md), una solicitud sin `criteria` se ordena por defecto con `seats` ("más cupo primero"). Todo lo que esta página llama "sin criterios" es el orden **anterior** (solo `avoid`): en el servidor se obtiene con `SCHED_DEFAULT_CRITERIA` vacío o `"criteria": []`, y en `SearchEffort` es lo que hace sin `DEFAULT_CRITERIA` (los sha256 de abajo se reproducen así). El costo de `seats` en el catálogo real (§2) es el costo por solicitud del orden por defecto.

**Resumen corto**

- **Sin `criteria` nada cambia, byte a byte**: el volcado de ~34.755 respuestas por escenario tiene el mismo sha256 que `master` en los
  tres escenarios (§1), y también los nodos explorados por solicitud. El rendimiento sin criterios es el mismo (§2.1, §4).
- **Con `criteria` la búsqueda sigue siendo exacta** (top-K y orden idénticos a la enumeración exhaustiva con 3.000 casos aleatorios
  con empates, §3), pero **explora más nodos**: con materias reales, de 4 a 23 veces los nodos medios de la ruta sin criterios y de 5 a 80
  veces su tiempo medio de solver (de 17 us a 90-1.350 us); con el escenario de jornada y sede, de 1,5 a 4 veces los nodos. Es el precio de devolver los k mejores exactos y con desempate
  por ids: la ruta de un solo costo descarta los empates y, sin preferencias, para en las primeras k.
- **Los huecos (`gaps`) son el criterio caro**: su cota es la más débil porque una clase nueva puede llenar un hueco. Con materias
  reales, p99 de 16-21 ms y 0,03-0,08 % de solicitudes cortadas a 150 ms (`complete=false`); los demás criterios, p99 de 0,6-1,2 ms
  y una sola solicitud cortada por criterio en 34.349.

## 1. Evidencia de que sin `criteria` es idéntico

Se construyó `master` (`1fb5574`) en un `git worktree` aparte y se corrió `SearchEffort` (los mismos casos de uso y solver que el
servidor, `students.json` y `alternatives.json`, tiempo máximo 5 s para que el reloj no intervenga) con la rama y con la base:

| Escenario | Respuestas | sha256 del volcado (base = rama) |
|---|---:|---|
| Sintético (`bench/`) | 34.755 | `d65a7c6b9c66789486c02e71fd52165ff3ed4cb88befc7dbe2084a15e6da9514` |
| Real (`bench/lab-runs/pico-1205/real-esc`) | 34.755 | `4a44b28fadd5e826ee4d2d2756f3b5f64086ca8d7892dd49e4b5b480b64f9dd9` |
| Realista jornada y sede (`--plans --jornada-sede`) | 34.755 | `a14f90d8f059f6cdaed88cadf78414d1f0ac3fad7338dfd7c3b03a76dd28065d` |

Los dos primeros son además los mismos que ya publicó [armado-del-solver.md](armado-del-solver.md#21-comparación-diferencial-misma-salida-byte-a-byte).
Las columnas de nodos por solicitud también coinciden (mismo árbol). Se repitió con el jar final, después de los últimos cambios.

```sh
java -cp simulation/target/sched-simulation.jar sched.simulation.SearchEffort <carpeta> salida.tsv 5000 2 5 5 volcado.txt
sha256sum volcado.txt
# el escenario realista con jornada y sede (ignorado por git, como todo bench/lab-runs):
python3 bench/generate_scenario.py --profile itm --plans bench/itm/planes.json --jornada-sede --out-dir bench/lab-runs/criterios/jornada-sede
```

El HTTP también: sin `criteria` la respuesta no trae el campo `scores` (`@JsonInclude(NON_EMPTY)`), así que el JSON es el de siempre
(`CriteriaHttpTest.withoutCriteriaThereIsNoScoresFieldAndEmptyListIsTheSame`).

## 2. Costo con criterios (`SearchEffort`, 150 ms, 3 pasadas, una JVM y un hilo)

`SearchEffort` acepta ahora la variable de entorno `CRITERIA=days,gaps,avoid`: se agrega esa lista a **todas** las solicitudes
(`/combinations` y `/alternatives`; 34.349 con resultados por escenario, las demás son errores de créditos). Sin la variable, ninguna.
Tiempos en us del solver (reloj del caso de uso); `incompletas` son las búsquedas con `complete=false` a 150 ms.

```sh
CRITERIA=days,gaps,avoid java -cp simulation/target/sched-simulation.jar sched.simulation.SearchEffort <carpeta> salida.tsv 150 3 5 5
```

#### Real (`bench/lab-runs/pico-1205/real-esc`, materias reales del ITM, 112 candidatos por solicitud en media)

| | nodos medio | nodos p99 | nodos max | solver us medio | p50 | p99 | max (ms) | incompletas (150 ms) |
|---|---|---|---|---|---|---|---|---|
| sin criterios, antes (master) | 11.9 | 32 | 13325 | 17.1 | 12 | 65 | 1.4 | 0 |
| sin criterios, después | 11.9 | 32 | 13325 | 17.0 | 12 | 65 | 1.9 | 0 |
| `avoid` | 55.5 | 198 | 173314 | 92.0 | 38 | 571 | 150.1 | 1 |
| `days` | 163.3 | 1012 | 284036 | 175.9 | 49 | 1245 | 150.0 | 1 |
| `gaps` | 254.8 | 3270 | 167963 | 959.9 | 100 | 16096 | 151.1 | 21 |
| `seats` | 134.6 | 1225 | 239108 | 121.7 | 41 | 917 | 150.0 | 1 |
| `campus_changes` | 48.1 | 176 | 184323 | 123.9 | 55 | 666 | 150.1 | 1 |
| `days,gaps,avoid` | 226.4 | 2901 | 90242 | 1162.7 | 131 | 18208 | 151.2 | 27 |
| `gaps,days` | 271.8 | 3769 | 102275 | 1350.2 | 151 | 20971 | 151.1 | 25 |
| `seats,days` | 102.3 | 894 | 206723 | 120.7 | 43 | 938 | 150.1 | 1 |
| `campus_changes,days,gaps` | 234.0 | 3101 | 92016 | 1153.6 | 128 | 18702 | 151.0 | 22 |
| `days,gaps,seats,campus_changes,avoid` | 220.0 | 2383 | 92931 | 1189.3 | 152 | 18148 | 151.1 | 11 |

#### Realista con jornada y sede (`--plans --jornada-sede`, 44 candidatos en media)

| | nodos medio | nodos p99 | nodos max | solver us medio | p50 | p99 | max (ms) | incompletas (150 ms) |
|---|---|---|---|---|---|---|---|---|
| sin criterios, antes (master) | 23.7 | 47 | 78494 | 11.7 | 7 | 57 | 7.1 | 0 |
| sin criterios, después | 23.7 | 47 | 78494 | 11.6 | 7 | 55 | 7.2 | 0 |
| `avoid` | 36.0 | 147 | 78575 | 41.4 | 15 | 318 | 46.6 | 0 |
| `days` | 80.9 | 434 | 416516 | 70.4 | 19 | 740 | 150.0 | 1 |
| `gaps` | 69.8 | 648 | 129666 | 245.7 | 21 | 3351 | 150.9 | 6 |
| `seats` | 40.7 | 290 | 42858 | 38.3 | 16 | 317 | 76.5 | 0 |
| `campus_changes` | 53.6 | 255 | 99459 | 105.6 | 19 | 1186 | 150.1 | 5 |
| `days,gaps,avoid` | 89.7 | 964 | 46758 | 324.0 | 29 | 4719 | 150.9 | 5 |
| `gaps,days` | 101.8 | 1137 | 122114 | 396.1 | 29 | 6194 | 150.6 | 7 |
| `seats,days` | 47.7 | 271 | 395140 | 44.9 | 17 | 335 | 150.0 | 1 |
| `campus_changes,days,gaps` | 81.7 | 885 | 70146 | 270.1 | 29 | 4464 | 150.9 | 2 |
| `days,gaps,seats,campus_changes,avoid` | 84.2 | 934 | 33695 | 339.0 | 32 | 8387 | 150.8 | 3 |


### 2.1 Qué dicen

- **Sin criterios, antes y después, es lo mismo**: mismos nodos (media, p99 y máximo) y mismo tiempo dentro del ruido.
- La ruta de un solo costo con `avoid` real (el 35 % de las solicitudes del real lo traen) explora ~11 nodos de media porque descarta los
  empates (`>=`) y, sin preferencias, para en las primeras k. Con `criteria` el empate se rompe exactamente por ids de grupo (el resultado
  no depende del orden de búsqueda y se puede comparar con la enumeración exhaustiva), y eso obliga a explorar los empates.
  Por eso `avoid` solo sube de ~11 a 55 nodos (real) y los demás, a 48-272.
- **`gaps` y todo orden que lo incluya** son los más caros (real: p99 16-21 ms; 0,03-0,08 % de solicitudes cortadas). `days`, `seats` y
  `campus_changes` por sí solos o combinados entre ellos (`seats,days`) quedan en p99 de 0,6-1,3 ms.
- Las solicitudes cortadas son siempre de las más grandes (7-8 cursos, 400-520 candidatos, hasta 91 grupos por curso): con la
  ruta antigua esas mismas solicitudes necesitaban 12-600 nodos. Con `complete=false` las combinaciones son válidas pero pueden no
  ser las k mejores (igual que antes, [ADR 0009](../../docs/adr/0009-tiempo-maximo-de-la-busqueda.md)).
- El escenario con jornada y sede es más fácil que el real (menos candidatos por solicitud gracias a los filtros): 2 a 4 veces menos
  tiempo.
- El tiempo por nodo va de ~1 us (`days`, `seats`) a ~4 us (`gaps`), contra 1,4 us sin criterios: solo los huecos y los cambios de
  sede mantienen las clases de cada día, y los huecos recorren los 7 días en cada cota.

## 2.2 Qué se hizo para acotar el costo, y qué no sirvió

Medido sobre una muestra de 2.000 solicitudes del real (barajadas con semilla fija), nodos medios / us de solver medios:

| Criterios | Solo MRV | Con el desempate por ids ("regimen de empate") |
|---|---|---|
| `avoid` | 312 / 543 | **78 / 145** |
| `days` | 242 / 465 | **137 / 232** |
| `gaps` | 264 / 1.657 | **242 / 814** |
| `seats` | 783 / 1.196 | **123 / 188** |
| `campus_changes` | 155 / 306 | **111 / 217** |
| `days,gaps,avoid` | 210 / 1.177 | **193 / 909** |

- **Adoptado: asignar los cursos en orden de solicitud cuando el nodo ya solo se puede decidir por ids.** Mientras el heap no está lleno
  se usa MRV. Cuando está lleno y la cota del nodo empata con la peor en todos los criterios, el curso siguiente es el primero sin
  asignar y la cota por ids es exacta (menor id posible de cada curso restante), con lo que poda mucho. También se evita recorrer
  dos veces los dominios (una pasada por nodo y agregación por curso).
- **Descartado: cota de días más ajustada** (cada curso restante aporta al menos los días de su mejor grupo *sumados* a los usados).
  Baja los nodos de `days` de 137 a 84, pero el tiempo medio queda igual (230 a 240 us): recorrer los dominios por cada hijo cuesta
  lo que ahorra.
- **Descartado: cota de huecos que solo cuenta los minutos que caben dentro del rango del día.** Baja los nodos de `gaps` de 242 a
  183 pero sube el tiempo de 814 a 1.109 us por la misma razón.
- **Descartado: orden estático de cursos siempre.** Mejora `avoid` y `campus_changes` pero empeora mucho `days` (2.301 nodos medios)
  y `gaps`.
- Pendiente (no se hizo): una cota de huecos que no recorra dominios, o una cota de días con un cubrimiento de conjuntos precalculado,
  para acercar `gaps` al resto.

## 3. Exactitud con criterios

- `RankingTest` (`solver/`): 3.000 casos aleatorios (1 a 5 cursos de 1 a 6 grupos, 4 días, horas de 7 a 15, sedes `""`, `Norte`, `Sur`,
  cupos 0 a 5, `avoid` 0 a 3, hasta 5 criterios en orden aleatorio, criterio previo opcional como el de las alternativas, `k` de 1 a 8,
  con y sin `idOrdered`, muchos empates) donde `ForwardCheckingSolver` devuelve **las mismas combinaciones, en el mismo orden, con el
  mismo costo y los mismos puntajes** que `BacktrackingSolver` (enumeración exhaustiva con `Metrics`, la definición directa y
  distinta del cálculo incremental). Más 300 casos con tiempo máximo holgado y 300 de validez. Se verificó con mutaciones que la prueba
  detecta una cota inadmisible (huecos sin restar lo rellenable, sumar 1 a las cotas de días y aditivas, sumar 1 al cupo, cambios de sede
  sin restar el cruce).
- Casos a mano: cada criterio, el orden entre criterios, empates por ids, problema vacío, tiempo cero.
- `CriteriaUseCasesTest` (`application/`, 6) y `CriteriaHttpTest` (`gateway-http/`, 4): orden, puntajes, cupo desde el catálogo,
  `penalty` sin `avoid` entre los criterios, `/alternatives` (distancia primero) y 400 por criterios inválidos.
- Cliente web: `node --test adapters/gateway-http/src/test/js/` (26 pruebas, 4 nuevas).
- `./mvnw -B verify` completo: **531 pruebas**, 0 fallos, con ArchUnit y el umbral de cobertura de `solver`.

## 4. JMH (`SolverComparisonBenchmark`, solo `forward-checking`; `-wi 2 -w 1 -i 4 -r 2 -f 1`, us por operación)

Casos sin criterios, base (`master`) contra la rama, dos corridas alternadas (base, rama, base, rama):

| Caso | antes (corrida 1) | después (1) | antes (2) | después (2) | diferencia media |
|---|---|---|---|---|---|
| regular6x5 | 69.4 ± 1.8 | 69.6 ± 11.5 | 69.2 ± 1.6 | 69.0 ± 2.3 | -0.0 % |
| noSolution7x8 | 8.7 ± 0.1 | 8.4 ± 0.2 | 8.7 ± 0.1 | 8.8 ± 1.1 | -0.4 % |
| enrollment5 | 8.0 ± 0.1 | 7.9 ± 0.3 | 7.6 ± 0.1 | 7.7 ± 0.1 | +0.0 % |
| enrollment50 | 18.1 ± 0.7 | 18.3 ± 2.1 | 17.7 ± 0.4 | 17.6 ± 0.5 | +0.3 % |
| enrollment500 | 142.8 ± 6.2 | 138.1 ± 3.9 | 138.2 ± 1.1 | 140.2 ± 3.8 | -0.9 % |
| enrollmentCost5 | 19.3 ± 0.1 | 19.3 ± 0.4 | 19.8 ± 1.2 | 19.2 ± 0.4 | -1.4 % |
| enrollmentCost50 | 59.8 ± 1.7 | 60.3 ± 1.0 | 60.0 ± 1.0 | 59.5 ± 0.6 | +0.1 % |
| enrollmentCost500 | 530.4 ± 1.1 | 540.0 ± 2.5 | 538.5 ± 22.2 | 543.0 ± 6.2 | +1.3 % |

Ningún caso es más lento fuera del ruido (la mayor diferencia media es +1,3 % en `enrollmentCost500`, dentro de su intervalo).
Durante el desarrollo apareció una regresión real de ~6 % en `enrollment50` al agregar `scores` a `Scored` (un campo más por resultado,
50 por operación): por eso los puntajes viajan en `SearchResult` (uno por búsqueda) y `Scored` quedó igual que en `master`.

## 5. Qué no se verificó

- Una sola JVM y una sola máquina; sin la carga de k6 ni el servidor HTTP (sin red). Las cifras sirven para comparar entre criterios
  y contra la ruta anterior, no como capacidad del motor.
- Las tablas de §2 se midieron con un jar anterior a la última refactorización (puntajes en `SearchResult`); el camino de búsqueda es el mismo.
  Las filas "sin criterios" y los volcados de §1 sí se repitieron con el jar final.
- No se hicieron pruebas de carga HTTP con `criteria` (`bench/load.js` no los envía; sin ellos, el motor no cambia).
- No se probó el cliente web en un navegador (solo la lógica pura con `node --test`); la sección nueva sigue las mismas
  reglas CSP (sin scripts en línea) pero no se vio renderizada.
- La prioridad por materia de `/alternatives` sigue pendiente.
