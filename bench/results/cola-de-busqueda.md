# Recortar la cola larga de la búsqueda

Fecha: 2026-12-08. Rama `perf/cola-de-busqueda` (sobre `master`, `3dc02b3`). Continúa
[criterios-de-orden.md](criterios-de-orden.md), [filtros-estrictos.md](filtros-estrictos.md) y
[armado-del-solver.md](armado-del-solver.md): el motor responde casi todo en microsegundos, pero una **cola** de solicitudes
explora miles o decenas de miles de nodos. Aquí se mide por qué y se recorta **sin cambiar ninguna respuesta**.

**Palabras que se usan.** *Nodo*: un paso de la búsqueda (elegir un grupo para un curso). *Cola larga*: las pocas solicitudes
(menos del 1 %) que necesitan muchísimos más nodos que el resto. *Cota*: una cuenta rápida que dice "por este camino ya no se puede
mejorar", y permite no seguir. *Poda exacta*: una cota que solo descarta caminos donde no hay nada que encontrar, así que el
resultado es el mismo. *Incompleta*: la búsqueda llegó al tiempo máximo (150 ms) y respondió con lo que tenía (`complete=false`).

## Resumen corto

- **Por qué explota la cola** (§1): no es una sola causa. (a) Con `MAX_DAILY_MINUTES` estrecho son sobre todo **pruebas de que no
  hay solución** con una cota semanal que no existía. (b) Sin criterios, la cola es de solicitudes con `avoid` (costo): la búsqueda
  debe **demostrar** que no hay nada mejor y la cota por curso es floja (cota 4, óptimo 9). (c) Con criterios, el vector de costos
  **empata** en casi todo (la peor combinación vale, por ejemplo, 6 días, 0 huecos, 0 penalización) y hay que decidir por ids entre
  millones de empates. (d) Los **grupos con el mismo horario** repiten el trabajo (hasta 99 grupos de un curso, solo 42 horarios distintos).
  No era un mal orden de variables ni de valores: ese orden **no se tocó** porque en la ruta de un solo costo decide qué empates
  quedan (cambiarlo cambia la respuesta).
- **Tres podas exactas** (§2), que solo se activan cuando una búsqueda lleva 200 nodos seguidos sin guardar ninguna combinación (el
  caso común no las toca): cota semanal del tope diario, poda por soporte de los grupos "viables" y grupos equivalentes.
- **Resultado** (§4): con `MAX_DAILY_MINUTES=240` en el real, de 1.532 a 101 us de media, p99 de 53,6 ms a 0,2 ms e incompletas de 281 a 7;
  con `CRITERIA=gaps` en el real, 1.011 a 698 us, p99 de 16,6 a 10,2 ms e incompletas de 25 a 1; con `days,gaps,avoid`,
  de 27 incompletas a 0. Sin criterios ni filtros, **mismo tiempo** (dentro del ruido) y máximo de nodos de 13.325 a 313 (real)
  y de 78.494 a 15.766 (jornada y sede).
- **Las respuestas son idénticas byte a byte** (§3): los tres volcados sin filtros dan el mismo sha256 que `master`, y 1.144.418 respuestas de
  11 variantes con criterios y filtros coinciden, con 0 diferencias.
- **Lo que no se resolvió**: criterios + tope diario estrecho siguen cortando por tiempo (real: de 1.461 a 819 incompletas con 4 h; de
  801 a 549 con 6 h) y los huecos en jornada y sede casi no mejoran (§5).

## 1. Diagnóstico

`SearchEffort` con `master` (`3dc02b3`), 150 ms, una pasada, `students.json` y `alternatives.json` (34.349 búsquedas por escenario).
"Cola" = el 0,5 % de búsquedas con más nodos (171). "Con `avoid`" = la solicitud trae ventanas a evitar (costo): son el 35 % de
todas las solicitudes. "Sin resultados" = la búsqueda recorrió todo el espacio y no halló ninguna combinación.

| escenario | variante | nodos del 1 % peor / total | cola con `avoid` | cola sin resultados | incompletas |
|---|---|---|---|---|---|
| real | sin nada | 9 % | 84/171 | 0 | 0 |
| real | `gaps` | 50 % | 70/171 | 0 | 28 |
| real | `days,gaps,avoid` | 34 % | 57/171 | 0 | 28 |
| real | tope 4 h | 93 % | 106/171 | 111 | 274 |
| real | `days,gaps,avoid` + 4 h | 22 % | 98/171 | 15 | 1.460 |
| jornada y sede | sin nada | 56 % | 145/171 | 1 | 0 |
| jornada y sede | `gaps` | 51 % | 85/171 | 0 | 7 |
| jornada y sede | tope 4 h | 95 % | 115/171 | 100 | 62 |
| jornada y sede | `days,gaps,avoid` + 4 h | 60 % | 121/171 | 19 | 370 |
| sintético | sin nada | 5 % | 120/173 | 0 | 0 |
| sintético | tope 4 h | 23 % | 108/173 | 160 | 0 |

**Qué dice cada caso** (con un contador de nodos por nivel de profundidad y la cota de la raíz, solo para el diagnóstico):

1. **Sin criterios ni filtros** (jornada y sede: hasta 78.494 nodos; real: 13.325). Las 12 peores del escenario de jornada y sede
   son todas con `avoid`: la búsqueda es de un solo costo y debe probar que no hay 5 combinaciones mejores. La cota de la raíz era 4 y el
   mejor costo hallado, 9 (los nodos se concentraban en los dos últimos niveles: `[1, 4, 13, 99, 694, 5.237, 30.417, 42.024, 5]`). **No es
   inexistencia** (siempre hay 5 resultados) **ni orden**: es una cota floja.
2. **Tope diario** (`MAX_DAILY_MINUTES=240`, el peor caso de `filtros-estrictos.md`). Dos grupos de causas. La mitad de la cola (111 de 171 en el real)
   son **pruebas de inexistencia**: no hay ninguna combinación y para decirlo la búsqueda revisa todo (`[1, 1, 6, 71, 778, 8.776, 90.210, 0, 0]`).
   Faltaba una cota por semana: lo menos que aportan los cursos restantes ya no cabía en lo que queda de los días, y nadie lo
   comprobaba. Tras esa cota, lo que queda de la cola es de nuevo el caso 1 (con `avoid`).
3. **Criterios** (`gaps`, `days,gaps,avoid`). Al terminar, la peor de las 5 combinaciones vale `[6, 0, 0]`: seis días, ningún hueco, ninguna
   penalización. Con ese empate total, el resultado se decide por ids y hay muchísimas combinaciones iguales que revisar. La cota de
   huecos es débil (una clase nueva puede llenar un hueco), pero las que se cortan por tiempo son sobre todo búsquedas largas de empates.
4. **Simetrías**. En el real, 3.549 horarios distintos entre 4.012 grupos (11,5 % repetidos); los cursos grandes: 99 grupos con 42 horarios,
   85 con 44, 81 con 39. En el sintético solo el 1,6 %. Con grupos idénticos, un camino sin salida se repite una vez por cada gemelo.

## 2. Qué se hizo

Todas las podas son **exactas y conservan el orden de exploración**: solo cortan nodos donde no hay nada que encontrar (ninguna
combinación completa, o ninguna que mejore a la peor de las `k`), así que el resultado, incluso en los empates, es el de siempre.
Las dos últimas solo se activan cuando la búsqueda lleva 200 nodos seguidos sin guardar ninguna combinación (`Equivalence.AFTER_NODES`):
una búsqueda que avanza, o el caso común (unos 12 nodos), no pagan nada. Y solo con 64 candidatos o más (`MIN_SECTIONS`).

### 2.1 Cota semanal del tope diario (`DailyLimit`)

Además de la comprobación por día, ahora el forward checking suma, por curso restante, los minutos totales del grupo que menos
clase tiene en la semana, y exige que esa suma quepa en lo que queda de los días: `tope - lo ya elegido` en cada día en que algún
curso restante puede tener clase. Es admisible: cada curso restante aporta al menos su mínimo y nadie puede pasar del tope en un día.
Cuesta un `OR` y una comparación más por grupo revisado. Con `MAX_DAILY_MINUTES=240`, sola: real de 753 a 322 nodos medios
y de 274 a 43 incompletas.

### 2.2 Poda por soporte de los grupos viables (`improvable`)

Con la lista de `k` mejores llena, una combinación que mejora a la peor gasta como mucho `holgura` más que la suma de los mínimos
de cada curso; así que solo cuentan los grupos **viables** (su costo no pasa del mínimo de su curso más la holgura). Cada
grupo viable necesita, además, un grupo viable compatible en **cada otro** curso restante (una pasada de consistencia de arco entre
cursos). Si algún curso se queda sin viables, o los mínimos nuevos ya no mejoran a la peor, el nodo se corta. Con tope diario, el
chequeo del tope se repite **solo con los viables** (sus mínimos son más altos que los de todo el dominio). Los dominios de la búsqueda
no se tocan, así que MRV y el orden de grupos son los de siempre. En la ruta con criterios, la "viabilidad" mira el primer criterio (costo
aditivo, días o cupo). Si revisar corta menos de 1 de cada 4 veces (después de 256 revisiones), se apaga solo.
Sin tope y sin cota de costo no se hace (medido: mismos nodos).

### 2.3 Grupos equivalentes (`Equivalence`)

Dos grupos de un curso con las mismas franjas (y, con criterios, misma sede, cupo y costos) son intercambiables. Si un grupo
se exploró **sin dejar ninguna combinación** en el nodo, sus equivalentes (que vienen después en el orden de grupos) se saltan: serían
idénticos o peores (un grupo más caro, o con id mayor, que el que ya no consiguió nada). En la ruta de un solo costo basta con las franjas,
porque dentro de un curso los grupos van por costo creciente y el primero en explorarse es el más barato.

### 2.4 Memoria

Nada se asigna en el bucle interno. Las podas 2.2 y 2.3 reservan **una vez** por búsqueda difícil (al activarse) sus arreglos (`n x palabras`
bits, una clase por grupo). Sin activarse, la memoria por solicitud es la de siempre (real: 15.213 → 15.262 bytes por solicitud; jornada y sede:
12.978 → 12.910; son los campos nuevos).

## 3. Evidencia de que no cambia ninguna respuesta

Se construyó `3dc02b3` en un `git worktree` aparte (se eliminó al terminar) y se corrió `SearchEffort` (mismos casos de uso y solver que el servidor)
con la base y con la rama.

**Sin criterios ni filtros** (tiempo máximo 5 s para que el reloj no intervenga, 2 pasadas): los tres volcados (34.755 respuestas) son
idénticos a los de `master`:

| Escenario | sha256 del volcado (base = rama) |
|---|---|
| Sintético | `d65a7c6b9c66789486c02e71fd52165ff3ed4cb88befc7dbe2084a15e6da9514` |
| Real | `4a44b28fadd5e826ee4d2d2756f3b5f64086ca8d7892dd49e4b5b480b64f9dd9` |
| Jornada y sede | `a14f90d8f059f6cdaed88cadf78414d1f0ac3fad7338dfd7c3b03a76dd28065d` |

**Con criterios y filtros** (11 variantes x 3 escenarios x 34.755 respuestas): `CRITERIA=gaps`, `days,gaps,avoid`, `gaps,days`, `seats,days`,
`avoid`, `campus_changes,days`; `MAX_DAILY_MINUTES=240` y `=360`; criterios + 4 h y + 6 h; y `FREE_DAYS=saturday MAX_DAILY_MINUTES=360 MIN_CREDITS=12`.
Con tiempo máximo de 400 ms (más tiempo haría tardar horas a la base), se comparó línea a línea y **solo las solicitudes que la base terminó**
(`complete=true`): 1.144.418 respuestas iguales, **0 distintas**, 0 donde la rama se cortó y la base no. La base no terminó 2.497
respuestas (casi todas con tope de 4 h): esas no se pueden comparar byte a byte (la propia base devuelve un resultado parcial); las cubren las pruebas
de la sección siguiente.

```sh
java -cp simulation/target/sched-simulation.jar sched.simulation.SearchEffort <carpeta> salida.tsv 5000 2 5 5 volcado.txt
sha256sum volcado.txt
# con variantes, por ejemplo: CRITERIA=days,gaps,avoid MAX_DAILY_MINUTES=240 java ... SearchEffort <carpeta> salida.tsv 400 1 5 5 volcado.txt
```

**Pruebas** (`TailPruningTest`, `solver/`; jqwik, problemas aleatorios de 2 a 6 cursos con 1 a 7 grupos de 8 horarios posibles, o sea muchos grupos
equivalentes, empates, sedes, cupos, topes de 0 a 8 horas, con y sin costo, con y sin criterios):

- 4.000 casos: la búsqueda con las podas activas desde el primer nodo devuelve **exactamente lo mismo** (combinaciones, orden, costos, puntajes)
  que la misma búsqueda sin ellas, incluso en la ruta de un solo costo donde los empates dependen del orden de exploración.
- 3.000 casos con criterios: iguales a la enumeración exhaustiva de `BacktrackingSolver` (resultado único).
- 3.000 casos sin criterios: mismos costos o misma cantidad que `BacktrackingSolver`.
- Un caso a mano donde los grupos equivalentes bajan los nodos.
- **Mutaciones** (se rompió la poda a propósito y se comprobó que la prueba falla): cota semanal con 60 minutos de más, días usables sin el lunes,
  viabilidad con `>=` en vez de `>`, soporte invertido (en las dos búsquedas), días del primer criterio con `<` en vez de `<=`, costo aditivo
  con `<`, equivalentes sin la sede (criterios), equivalentes que ignoran las franjas, y marcar un grupo como "sin resultado" aunque haya dejado
  combinaciones (en las dos búsquedas). Las 10 las detectó la prueba.
- Siguen pasando `RankingTest`, `DailyLimitTest`, `LazyClashAndRankTest` y el resto.

## 4. Antes y después

`SearchEffort`, tiempo máximo 150 ms, solver y un solo hilo; **base `3dc02b3` -> rama**. 3 pasadas (las variantes con criterios y tope, 1
pasada), con 6 JVM a la vez en esta máquina de 16 núcleos: los **nodos y las incompletas son fiables; los tiempos tienen un ruido de +-10-15 %** (por eso
§4.1 repite los importantes en silencio). Los nodos de las búsquedas cortadas por tiempo no son comparables (cada lado alcanza distinto trabajo en 150 ms):
mandan las columnas de tiempo e incompletas.

#### Real (ITM)

| variante | nodos medio | nodos p99 | nodos p99,9 | nodos máx | us medio | us p99 | us p99,9 | incompletas (150 ms) |
|---|---|---|---|---|---|---|---|---|
| sin criterios ni filtros | 11,9 → 11,4 | 32 → 32 | 117 → 117 | 13.325 → 313 | 21,9 → 22,1 | 95 → 92 | 247 → 199 | 0 → 0 |
| `CRITERIA=gaps` | 253,1 → 179,5 | 3.270 → 2.234 | 22.391 → 10.692 | 167.963 → 86.290 | 1011,2 → 698,0 | 16.615 → 10.170 | 126.761 → 35.767 | 25 → 1 |
| `CRITERIA=days,gaps,avoid` | 226,1 → 176,2 | 2.901 → 1.866 | 15.475 → 6.481 | 90.626 → 55.401 | 1262,3 → 831,6 | 20.370 → 11.564 | 119.046 → 32.775 | 27 → 0 |
| `MAX_DAILY_MINUTES=240` | 700,2 → 52,9 | 12.953 → 72 | 197.123 → 2.949 | 253.060 → 200.195 | 1532,0 → 101,0 | 53.588 → 200 | 150.856 → 6.350 | 281 → 7 |
| `MAX_DAILY_MINUTES=360` | 13,4 → 11,9 | 36 → 36 | 162 → 162 | 27.194 → 6.989 | 32,7 → 34,1 | 119 → 139 | 539 → 604 | 0 → 0 |
| sábado libre + 6 h + 12 créditos | 20,2 → 12,6 | 40 → 39 | 308 → 225 | 70.147 → 7.246 | 39,2 → 33,0 | 97 → 115 | 555 → 555 | 1 → 0 |
| criterios `days,gaps,avoid` + 6 h | 1137,7 → 1017,4 | 23.811 → 30.211 | 37.379 → 44.420 | 78.979 → 75.010 | 7408,6 → 5341,2 | 150.477 → 150.255 | 150.932 → 150.727 | 801 → 549 |
| criterios `days,gaps,avoid` + 4 h | 2929,6 → 2440,9 | 53.635 → 62.722 | 77.955 → 84.995 | 107.253 → 103.043 | 12233,0 → 7974,9 | 150.444 → 150.215 | 151.061 → 150.483 | 1.461 → 819 |

#### Jornada y sede

| variante | nodos medio | nodos p99 | nodos p99,9 | nodos máx | us medio | us p99 | us p99,9 | incompletas (150 ms) |
|---|---|---|---|---|---|---|---|---|
| sin criterios ni filtros | 23,7 → 14,0 | 47 → 47 | 1.125 → 563 | 78.494 → 15.766 | 15,7 → 14,1 | 82 → 70 | 280 → 263 | 0 → 0 |
| `CRITERIA=gaps` | 69,7 → 64,2 | 648 → 634 | 6.045 → 4.716 | 125.698 → 124.546 | 249,6 → 224,0 | 3.371 → 3.557 | 30.356 → 22.524 | 6 → 4 |
| `CRITERIA=days,gaps,avoid` | 89,7 → 79,8 | 964 → 842 | 6.699 → 4.333 | 46.758 → 34.122 | 328,7 → 339,2 | 4.853 → 5.858 | 38.428 → 32.784 | 5 → 1 |
| `MAX_DAILY_MINUTES=240` | 234,3 → 35,5 | 313 → 66 | 65.026 → 1.331 | 253.059 → 123.523 | 399,8 → 63,9 | 364 → 116 | 150.108 → 1.914 | 63 → 6 |
| `MAX_DAILY_MINUTES=360` | 23,7 → 13,5 | 48 → 48 | 1.125 → 343 | 78.494 → 12.214 | 21,3 → 23,1 | 93 → 119 | 715 → 688 | 0 → 0 |
| sábado libre + 6 h + 12 créditos | 11,3 → 10,4 | 43 → 43 | 184 → 182 | 5.020 → 591 | 16,1 → 19,2 | 71 → 95 | 224 → 287 | 0 → 0 |
| criterios `days,gaps,avoid` + 6 h | 313,9 → 295,5 | 6.943 → 5.211 | 30.979 → 31.492 | 75.139 → 72.835 | 1807,9 → 1643,4 | 49.729 → 39.495 | 150.687 → 150.620 | 209 → 184 |
| criterios `days,gaps,avoid` + 4 h | 819,5 → 719,8 | 29.186 → 24.962 | 69.635 → 70.915 | 129.284 → 140.163 | 2972,4 → 2427,9 | 150.050 → 96.635 | 150.571 → 150.456 | 370 → 291 |

#### Sintético

| variante | nodos medio | nodos p99 | nodos p99,9 | nodos máx | us medio | us p99 | us p99,9 | incompletas (150 ms) |
|---|---|---|---|---|---|---|---|---|
| sin criterios ni filtros | 13,1 → 13,1 | 42 → 42 | 85 → 85 | 341 → 341 | 11,1 → 8,0 | 31 → 23 | 54 → 37 | 0 → 0 |
| `CRITERIA=gaps` | 105,4 → 105,4 | 1.134 → 1.134 | 2.862 → 2.862 | 6.257 → 6.257 | 119,9 → 115,3 | 1.457 → 1.412 | 3.716 → 3.511 | 0 → 0 |
| `CRITERIA=days,gaps,avoid` | 95,4 → 95,4 | 736 → 736 | 1.330 → 1.330 | 2.555 → 2.555 | 105,9 → 111,9 | 978 → 1.027 | 1.870 → 2.080 | 0 → 0 |
| `MAX_DAILY_MINUTES=240` | 22,3 → 15,0 | 223 → 66 | 976 → 185 | 2.206 → 2.188 | 17,3 → 12,6 | 201 → 52 | 744 → 145 | 0 → 0 |
| `MAX_DAILY_MINUTES=360` | 13,9 → 13,9 | 54 → 54 | 139 → 139 | 671 → 671 | 10,4 → 11,2 | 37 → 41 | 92 → 99 | 0 → 0 |
| sábado libre + 6 h + 12 créditos | 13,7 → 13,6 | 55 → 54 | 122 → 116 | 261 → 239 | 12,0 → 10,8 | 46 → 41 | 103 → 94 | 0 → 0 |
| criterios `days,gaps,avoid` + 6 h | 139,4 → 139,4 | 1.868 → 1.867 | 4.187 → 4.187 | 8.009 → 8.009 | 186,6 → 214,0 | 2.623 → 3.048 | 5.862 → 7.768 | 0 → 0 |
| criterios `days,gaps,avoid` + 4 h | 104,8 → 97,1 | 845 → 783 | 3.666 → 3.622 | 7.901 → 7.901 | 123,5 → 120,5 | 972 → 936 | 4.098 → 4.338 | 0 → 0 |

Cómo leerlas: en el real, con `MAX_DAILY_MINUTES=240`, el tiempo medio baja 15 veces, el p99 de 53,6 ms a 0,2 ms y las incompletas de 281 a 7. Con
`gaps`, la cola real baja a la mitad en nodos y casi a un tercio en tiempo (p99,9: de 127 a 36 ms), y solo queda 1 incompleta de 25. En jornada y
sede, sin nada, el máximo baja de 78.494 a 15.766 nodos (p99,9 de 1.125 a 563). En criterios + tope, las incompletas bajan entre 10 y 44 %, pero siguen
siendo cientos (§5).

### 4.1 Tiempo en silencio (una JVM a la vez, 3 pasadas, alternando base y rama)

| Caso | antes (us medio / p99) | después |
|---|---|---|
| real, sin nada | 16,7-17,4 / 64-67 | 17,3-18,2 / 67-72 |
| jornada y sede, sin nada | 11,5-11,7 / 56-57 | 11,6-11,9 / 56-59 |
| sintético, sin nada | 6,8-7,3 / 19-20 | 7,0-7,2 / 19-20 |
| real, `gaps` | 954 / 15.806 | 684 / 10.009 |
| real, tope 4 h | 1.518 / 50.054 | 98 / 184 |
| sintético, criterios + 6 h | 179 / 2.608 | 177 / 2.564 |

Sin nada, la diferencia queda dentro de la variación entre corridas de un mismo jar (la misma rama dio 17,3 y 17,8 us; el jar con las podas apagadas, 17,1): se
buscó a propósito y no hay costo medible en el caso común.

### 4.2 JMH (`SolverComparisonBenchmark`, `forward-checking`; `-wi 2 -w 1 -i 4 -r 2 -f 1`, us por operación)

| Caso | antes (1) | después (1) | antes (2) | después (2) | diferencia media |
|---|---|---|---|---|---|
| enrollment5 | 7.6 ± 0.1 | 8.0 ± 0.4 | 7.8 ± 0.8 | 7.7 ± 0.1 | +1.7 % |
| enrollment50 | 17.9 ± 0.6 | 18.3 ± 0.2 | 18.0 ± 0.6 | 17.8 ± 0.3 | +0.3 % |
| enrollment500 | 139.1 ± 2.7 | 140.5 ± 2.0 | 141.1 ± 18.9 | 138.6 ± 2.2 | -0.4 % |
| enrollmentCost5 | 19.8 ± 2.1 | 19.3 ± 0.1 | 19.2 ± 0.6 | 19.6 ± 0.1 | -0.3 % |
| enrollmentCost50 | 60.1 ± 0.8 | 61.6 ± 0.9 | 60.8 ± 0.9 | 60.0 ± 1.5 | +0.6 % |
| enrollmentCost500 | 529.3 ± 2.3 | 534.6 ± 1.5 | 526.1 ± 10.9 | 540.0 ± 3.7 | +1.8 % |
| noSolution7x8 | 8.7 ± 0.8 | 8.7 ± 0.5 | 8.9 ± 0.6 | 8.7 ± 0.1 | -1.3 % |
| regular6x5 | 70.2 ± 5.7 | 71.2 ± 6.2 | 71.1 ± 9.5 | 70.5 ± 0.8 | +0.3 % |

Ningún caso es más lento fuera del ruido (la mayor diferencia media es de +1,8 % en `enrollmentCost500`, dentro del intervalo). Durante el desarrollo aparecieron dos
regresiones reales que se corrigieron: activar las podas por **cantidad de nodos** (en vez de nodos seguidos sin guardar nada) hacía `enrollmentCost50` y
`enrollmentCost500` un 37-40 % más lentos, porque esas búsquedas avanzan guardando combinaciones; y la comprobación de soporte sola, sin apagarse cuando no corta,
dejaba `enrollmentCost50` en +7 %.

## 5. Qué se probó y se descartó, y qué queda

| Idea | Resultado | Decisión |
|---|---|---|
| Soporte por pares (un pase de consistencia de arco) **sin** la holgura de costo, sobre todo el dominio | mismos nodos que sin ella (jornada y sede: 78.494 y 78.494; real con 4 h: 322 y 316) | descartada; solo sirve restringida a los viables |
| Cota semanal con el máximo por día que pueden dictar los cursos restantes (`min(tope - carga, suma de máximos)`) | mismos nodos que la versión con solo los días usables (real 4 h: 51,1 contra 51,4; jornada y sede: 35,6 y 36,5) y más cara por grupo | se adoptó la de días usables (un `OR` por grupo) |
| Con el criterio de días primero, limitar la capacidad semanal a los `D` días de la peor | 1.898 -> 1.889 nodos medios en el real con `days,gaps,avoid` + 4 h (0,5 %) | descartada (se quitó el código) |
| Activar las podas por **nodos totales** (200 o 1.000) | con 1.000, real `gaps` 737 us y `days,gaps,avoid` 849 us contra 670 y 701 con 200; con nodos totales JMH sube 37-40 % | se activa por **200 nodos seguidos sin guardar nada** |
| Podas también con menos de 64 candidatos | en el sintético (34-49 candidatos en la cola) +8 % a +16 % de tiempo con criterios y 6 h, sin bajar nodos | se exige `MIN_SECTIONS = 64` |
| Cambiar el orden de variables o valores en la ruta de un solo costo | **no se intentó**: en esa ruta decide qué empates quedan; cambiaría la respuesta | fuera de alcance |
| Cota de huecos más fuerte, nogoods/backjumping | **no se intentaron**: la cola con criterios es de empates por ids (peor combinación `[6, 0, 0]`), no de una cota de huecos floja, y las podas de arriba ya bajan 40 % del tiempo de `gaps` en el real | pendiente |
| Revisar el hijo antes de crearlo (cota posterior al filtro) | no se hizo: ahorra el costo de entrar al nodo, no cambia la forma del árbol | pendiente |

**Lo que queda.** (1) Criterios + tope diario estrecho: el real conserva 819 incompletas con 4 h y 549 con 6 h de 34.349 (2,4 % y 1,6 %; antes 4,3 % y 2,3 %);
la búsqueda debe distinguir entre millones de combinaciones que empatan en todos los criterios y las podas de aquí no ven ese empate. (2) Con `gaps` en
jornada y sede casi no hay mejora (6 -> 4 incompletas): sus tails no tienen simetrías ni tope. (3) La cola sin criterios con `avoid` en jornada y sede
sigue siendo de 15.766 nodos como máximo (antes 78.494); el tiempo máximo por solicitud no baja (7 ms) porque cada nodo cuesta más al activarse la poda.

## 6. Qué no se verificó

- Una sola máquina y una sola JVM por corrida; sin carga de k6 ni HTTP. Las cifras sirven para comparar antes y después, no como capacidad del motor.
- Las 2.497 respuestas que la base no terminó en 400 ms (§3) no se comparan byte a byte; las cubren las pruebas aleatorias, no los datos reales.
- Las tablas de §4 y varias filas de §4.1 se midieron con un jar anterior a la última refactorización (extraer la comprobación de soporte a un
  método, sin cambiar el camino de búsqueda). Los volcados de §3 y JMH (§4.2) sí se repitieron con el jar final; las filas "sin nada" de §4.1 también se repitieron con él.
