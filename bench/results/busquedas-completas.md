# Que las búsquedas con criterios terminen: menos incompletas con criterios y tope diario

Fecha: 2026-12-10. Rama `feat/busquedas-completas` (sobre `main`, `aa7fb13`). Continúa [cola-de-busqueda.md](cola-de-busqueda.md), que dejó pendiente
una cola de búsquedas con **criterios de orden + tope de minutos por día** que llegaban al tiempo máximo (150 ms) y respondían con lo que tenían
(`complete=false`). Aquí se mide **por qué** y se recorta **sin cambiar ninguna respuesta**. Decisión: [ADR 0017](../../docs/adr/0017-probar-que-no-hay-menos-dias-para-podar-los-criterios.md).

**Palabras que se usan.** *Criterio de orden*: lo que el estudiante pide ordenar (`days` = pocos días con clase, `gaps` = pocos huecos, `avoid` = evitar ciertas horas).
*Vector*: la lista de números de una combinación, uno por criterio (por ejemplo `[6, 0, 0]` = seis días, cero minutos de huecos, cero penalización); gana el menor
**comparando de izquierda a derecha**: primero los días, y solo si empatan, los huecos, y así. *Nodo*: un paso de la búsqueda. *Cota*: una cuenta rápida del mejor vector que aún podría salir de un
nodo. *Poda*: no seguir por un nodo porque su cota ya no mejora a la peor de las 5 combinaciones guardadas. *Incompleta*: la búsqueda llegó al tiempo máximo y respondió con lo que tenía.

## Resumen corto

- **El diagnóstico anterior no era el correcto.** Se decía que la cola era de "millones de combinaciones que empatan y se deciden por ids". Medido de nuevo: los nodos con todo empatado son alrededor del 1 % y esa poda ya existía
  (la idea de podar con `>=` en lugar de `>` ya estaba hecha). Lo que pasaba es otra cosa (§1): la comparación se **detenía en el primer criterio** y las cotas de los siguientes no se miraban.
- **Qué se cambió** (§2): con la poda de la cola ya activa, si la cota de días queda por debajo de la peor, se **prueba** (cruces entre cursos y tope diario incluidos) que ninguna combinación del nodo usa menos días. Con esa
  prueba los días empatan y las cotas de huecos y costo vuelven a poder cortar. Se hace en el nodo y también **antes de crear cada hijo**. Además la cota de huecos ya no suma más minutos por día de los que caben en el tope.
- **Resultado en el catálogo real, 150 ms** (§5): con `days,gaps,avoid` + 4 h, incompletas de **821 a 221** (2,4 % a 0,6 %); con 6 h, de **557 a 54** (1,6 % a 0,16 %). El tiempo medio baja de 8,0 a 3,3 ms y de 5,5 a 1,6 ms.
  En jornada y sede, de 297 a 89 y de 184 a 19. Sin criterios, o con criterios sin tope, los nodos son **idénticos** y el tiempo, el mismo (§5.2 y §5.3).
- **Las respuestas son idénticas** (§3): los tres volcados sin criterios dan los mismos sha256 de siempre; 1.249.885 respuestas de 12 variantes (sin criterios y 11 con criterios o filtros) coinciden con la base, **0 distintas**; y 96 respuestas más
  que la base no terminaba en 400 ms (la dejamos hasta 60 s) también coinciden. Dos pruebas aleatorias nuevas (6.000 casos) y 6 mutaciones que la prueba detecta.
- **Lo que no se resolvió** (§7): quedan 221 búsquedas (0,6 %) con 4 h; la prueba es de una sola pasada y cada hijo cuesta unos 5 us.

## 1. Qué pasaba (explicado simple)

Imagina que ordenas candidatos por (1) menos días, (2) menos huecos, (3) menos penalización, y ya tienes 5 candidatos; el peor de ellos es `[6, 0, 0]`. Cada vez que armas una
combinación a medias preguntas: "¿puede salir algo mejor que `[6, 0, 0]` por aquí?". Para responder, calculas para cada criterio **lo mejor que podría salir** (la cota) y comparas de izquierda a derecha.

El problema: la cota de **días** es floja. Dice "este nodo podría terminar en 5 días", porque ignora los cruces de horario entre los cursos que faltan y el tope de minutos por día.
Como `5 < 6`, la comparación **para ahí**: "podría ser mejor en días, sigamos". Nunca llega a mirar los huecos, aunque la cota de huecos diga que es imposible tener 0 huecos. Resultado: se exploran
todas las combinaciones a medias hasta el último curso y recién ahí, con la combinación completa, se ve que tienen 6 días pero huecos.

Evidencia (catálogo real, `days,gaps,avoid` + 4 h, 30 búsquedas elegidas al azar entre las que la base no terminaba):

- Casi todos los nodos están en los dos últimos niveles del árbol (en una búsqueda del real, `[1, 1, 3, 24, 622, 8275, 20417, 100]` nodos por nivel con solo 100 combinaciones completas), y la peor combinación guardada era `[6, 0, 0]`, `[5, 0, 0]` o `[6, 0, 1]`.
- **Prueba de dónde estaba el cuello:** se hizo una corrida de diagnóstico que **ignoraba** la comparación de días (da respuestas incorrectas, solo sirve para medir). Los nodos bajaron unas **100 veces**
  (por ejemplo, de 4,3 millones a 2.429 en una de la muestra, o de 3,7 millones a 1.910 en otra). O sea: si se pudiera demostrar que los días no pueden mejorar, las demás cotas ya podan casi todo.
- Esas 30 búsquedas necesitaban entre 28 mil y 4,3 millones de nodos con la base (tardaban de 0,14 s a más de 8 s): no era cuestión de microoptimizar.

## 2. Qué se hizo

Todo ocurre solo con la poda de la cola activa (tras 200 nodos seguidos sin guardar nada y con 64 candidatos o más, como en [cola-de-busqueda.md](cola-de-busqueda.md)); el caso común no la toca.

### 2.1 Probar que ninguna combinación usa menos días (`noDaysBelow`)

Sea `w` los días de la peor combinación guardada. Para un nodo se arma, por curso que falta, el conjunto de grupos que caben en `w - 1` días con los ya elegidos y que respetan el tope diario
(como `DailyLimit`: con lo menos que aportan los demás cursos). Luego se quitan los grupos sin un compatible (que no se cruce) en cada otro curso (una pasada de soporte). Si algún curso se queda sin grupos, ninguna combinación
del nodo baja de `w` días, y los días **empatan** con la peor. Entonces las cotas de huecos, `avoid` y ids deciden la poda, como siempre. El nodo se corta solo si no hay forma de empatar y mejorar.

### 2.2 Lo mismo antes de crear cada hijo (`childNoDaysBelow`)

La prueba se guarda por nivel (`daysSets`). Antes de crear un hijo (elegir un grupo `g` para un curso), se parte de esos conjuntos —que contienen a los del hijo—, se quitan los grupos que chocan con `g`, y se vuelve a
exigir `w - 1` días con los de `g`. Si el hijo no puede mejorar en días y las demás cotas dicen que tampoco empata, no se crea (no se filtran dominios ni se recorren). Bajó los nodos unas 10 veces y el tiempo un 25 % más.

### 2.3 La cota de huecos con el tope diario (`fillAt`)

La cota de huecos supone que los cursos que faltan pueden agregar tantos minutos a un día como el grupo que más dicte. Con un tope de 4 h, un día no puede pasar de lo que le queda del tope. Se
limita lo que "llena" un día a `tope - lo ya elegido`. Sin esa cota, los nodos de la muestra subían de 2.422 a 7.033 en la primera búsqueda (3 veces más).

### 2.4 Qué no cambia

El **orden** de exploración y la decisión de ramificar por ids (`nodeTied`) son los de siempre: esa decisión sigue usando la cota de días **sin** la prueba. (Una primera versión la usaba con la prueba y
en `gaps,days` pasó de 12.598 a 248.953 nodos, porque se activaba el modo "por ids", que explora peor; se corrigió y está cubierto por la comparación con la base de §3.)

## 3. Evidencia de que no cambia ninguna respuesta

**Argumento.** Un nodo solo se corta si su mejor vector posible no mejora a la peor guardada ni la iguala con ids menores. (a) La prueba de "menos días" solo
**quita grupos que ninguna combinación del nodo puede usar** (no caben en `w - 1` días, no caben en el tope diario con los mínimos de los demás, o no tienen un compatible en cada otro curso; las tres razones valen para cualquier
combinación completa), así que si un curso se queda sin grupos, todas las combinaciones del nodo tienen al menos `w` días. (b) Con días `>= w`, una combinación solo puede ser mejor que la peor si sus criterios siguientes lo son (o empata y gana por ids);
las cotas de esos criterios son cotas inferiores válidas, y la de ids usa el menor id posible de cada curso. (c) Los conjuntos del padre contienen los del hijo: los dominios, la carga del tope y los días solo se
achican o crecen en el sentido que hace más estricta la condición, y el soporte de un grupo que está en una combinación completa nunca se pierde. (d) La cota de huecos con tope sigue siendo cota: una clase que se agrega a un día no puede
hacer pasar el día del tope. Como lo único que cambia es qué nodos se cortan (todos sin nada que encontrar) y no el orden, la respuesta de toda búsqueda que termina es la de siempre.

**Volcados contra la base** (con la rama del 2026-12-13 en adelante, estos sha256 se reproducen con `DEFAULT_CRITERIA` vacío o sin definir en `SearchEffort`; el orden por defecto nuevo, `seats`, tiene los suyos: ver [dia-de-matricula.md](dia-de-matricula.md#orden-por-defecto-más-cupo-primero-piso-de-200-ms-y-envío-en-ventana-2026-12-13)) (`aa7fb13`, construida aparte con `git archive`): los tres volcados sin criterios (34.755 respuestas cada uno, 5 s, 2 pasadas) tienen el mismo sha256:

| Escenario | sha256 del volcado (base = rama) |
|---|---|
| Sintético | `d65a7c6b9c66789486c02e71fd52165ff3ed4cb88befc7dbe2084a15e6da9514` |
| Real | `4a44b28fadd5e826ee4d2d2756f3b5f64086ca8d7892dd49e4b5b480b64f9dd9` |
| Jornada y sede | `a14f90d8f059f6cdaed88cadf78414d1f0ac3fad7338dfd7c3b03a76dd28065d` |

**Con criterios y filtros:** 11 variantes x 3 escenarios (`gaps`, `days,gaps,avoid`, `gaps,days`, `seats,days`, `avoid`, `campus_changes,days`; `MAX_DAILY_MINUTES=240` y `=360`; criterios + 4 h y + 6 h;
sábado libre + 6 h + 12 créditos), 400 ms de tiempo máximo, comparación línea a línea de las solicitudes que la base terminó (`complete=true`):
**1.249.885 respuestas iguales, 0 distintas** (incluyen las 34.755 de cada variante sin criterios); la base no terminó 1.294 (las compara la prueba de abajo) y en 1 solicitud la rama se cortó donde la base terminó: es `MAX_DAILY_MINUTES=240` sin
criterios (no usa `RankedSearch`), donde la base tardó 372 ms de 400 y la rama 400 con los mismos nodos (142.467 y 143.381), o sea el reloj con 8 JVM a la vez. Incluye real `days,gaps,avoid` + 4 h (34.178 iguales, 577 que la base no terminó) y + 6 h (34.384 iguales, 371 que no terminó).

**Las que la base no terminaba.** De las que la base no terminó en 400 ms y la rama sí (442 con 4 h y 336 con 6 h) se tomaron 48 de cada grupo al azar y se corrió la **base con 60 s**: **las 96 terminaron y las 96 son byte a byte iguales** a la de la rama.

**Pruebas** (`TailPruningTest`, `solver/`, jqwik). Se agregaron dos propiedades con 3 a 6 cursos, 2 a 6 grupos por curso y **seis días de la semana**, topes de 0, 2, 3, 4 y 6 h, de 1 a 4 criterios (a veces con días primero), con y sin ids ordenados, k de 1 a 5:
- 3.000 casos: la búsqueda con las podas desde el primer nodo es **igual a la enumeración exhaustiva** de `BacktrackingSolver` (combinaciones, orden y puntajes).
- 3.000 casos: **igual a la misma búsqueda sin podas**.
- Las dos propiedades de siempre (4.000 + 3.000 + 3.000 casos con 8 horarios posibles) siguen pasando.
- **Mutaciones** (se rompió a propósito y se comprobó que la prueba falla): `w - 2` en lugar de `w - 1` en el nodo y en el hijo, soporte invertido, cortar el nodo sin mirar si puede empatar (en el nodo y en el hijo),
  y la cota de huecos con 60 minutos de menos. Las 6 las detectó la prueba. (Las mutaciones que solo debilitan la poda, como `w` en lugar de `w - 1`, no cambian la respuesta y no se detectan, como corresponde.)

**`./mvnw -B -o verify`** (incluye ArchUnit y los tres sha256 de arriba): `BUILD SUCCESS`, 0 fallos, 0 errores (641 pruebas en 13 módulos; las del solver, 65).

## 4. Cómo reproducirlo

```sh
# base en un directorio aparte, sin tocar el árbol de trabajo
git archive aa7fb13 | tar -x -C /tmp/base && (cd /tmp/base && ./mvnw -B -o -q -DskipTests package)
# por solicitud, igual que cola-de-busqueda.md (CRITERIA y MAX_DAILY_MINUTES como variables de entorno)
CRITERIA=days,gaps,avoid MAX_DAILY_MINUTES=240 java -cp simulation/target/sched-simulation.jar sched.simulation.SearchEffort \
    bench/lab-runs/pico-1205/real-esc salida.tsv 150 1 5 5 volcado.txt
```

## 5. Antes y después

`SearchEffort`, tiempo máximo 150 ms, solver y un solo hilo; **base `aa7fb13` -> rama**; 3 pasadas (las variantes con criterios y tope, 1 pasada), con 6 JVM a la vez en una máquina de 16 núcleos:
**los nodos y las incompletas son fiables; los tiempos tienen un ruido de +-10-15 %** (por eso §5.2 repite los importantes en silencio). El denominador son las 34.349 búsquedas de cada escenario.
Las incompletas dependen del reloj: la misma base dio 819/549 en [cola-de-busqueda.md](cola-de-busqueda.md) y 821/557 aquí.

### 5.1 Tablas

#### Real (ITM)

| variante | nodos medio | nodos p99 | nodos p99,9 | nodos máx | us medio | us p99 | us p99,9 | incompletas (150 ms) |
|---|---|---|---|---|---|---|---|---|
| sin criterios ni filtros | 11,4 → 11,4 | 32 → 32 | 117 → 117 | 313 → 313 | 25,0 → 24,0 | 102 → 99 | 247 → 264 | 0 → 0 |
| `CRITERIA=gaps` | 179,5 → 179,5 | 2.234 → 2.234 | 10.692 → 10.692 | 86.290 → 86.290 | 709,5 → 723,7 | 10.235 → 10.536 | 36.449 → 35.521 | 1 → 1 |
| `CRITERIA=days,gaps,avoid` | 176,2 → 176,1 | 1.866 → 1.864 | 6.481 → 6.479 | 55.401 → 53.251 | 1053,8 → 1043,4 | 15.161 → 14.959 | 43.579 → 42.716 | 0 → 1 |
| `MAX_DAILY_MINUTES=240` | 51,3 → 50,9 | 72 → 72 | 2.949 → 2.949 | 196.483 → 148.355 | 105,1 → 104,4 | 224 → 206 | 7.797 → 5.814 | 8 → 7 |
| `MAX_DAILY_MINUTES=360` | 11,9 → 11,9 | 36 → 36 | 162 → 162 | 6.989 → 6.989 | 29,6 → 30,2 | 122 → 123 | 651 → 553 | 0 → 0 |
| sábado libre + 6 h + 12 créditos | 12,6 → 12,6 | 39 → 39 | 225 → 225 | 7.246 → 7.246 | 38,0 → 34,9 | 137 → 119 | 754 → 518 | 0 → 0 |
| criterios `days,gaps,avoid` + 6 h | 992,8 → 198,3 | 28.803 → 1.595 | 42.628 → 7.009 | 75.523 → 30.467 | 5454,7 → 1607,2 | 150.256 → 19.075 | 150.713 → 150.952 | **557 → 54** |
| criterios `days,gaps,avoid` + 4 h | 2425,0 → 289,5 | 61.187 → 4.276 | 84.355 → 9.602 | 100.483 → 20.686 | 8009,5 → 3332,3 | 150.217 → 98.093 | 150.479 → 153.789 | **821 → 221** |

El `0 → 1` de `days,gaps,avoid` sin tope es el reloj: los nodos máximos son los mismos (55.401 → 53.251) y una búsqueda de 53 mil nodos cae al borde de los 150 ms con 6 JVM compitiendo.

#### Jornada y sede

| variante | nodos medio | nodos p99 | nodos p99,9 | nodos máx | us medio | us p99 | us p99,9 | incompletas (150 ms) |
|---|---|---|---|---|---|---|---|---|
| sin criterios ni filtros | 14,0 → 14,0 | 47 → 47 | 563 → 563 | 15.766 → 15.766 | 16,8 → 15,7 | 87 → 85 | 363 → 415 | 0 → 0 |
| `CRITERIA=gaps` | 64,2 → 63,8 | 634 → 634 | 4.716 → 4.716 | 122.242 → 117.122 | 217,2 → 228,9 | 3.346 → 3.482 | 21.718 → 22.549 | 4 → 4 |
| `CRITERIA=days,gaps,avoid` | 80,0 → 79,3 | 842 → 820 | 4.333 → 4.297 | 34.122 → 34.122 | 276,4 → 300,6 | 4.631 → 4.832 | 24.383 → 26.528 | 1 → 1 |
| `MAX_DAILY_MINUTES=240` | 37,6 → 36,7 | 66 → 66 | 1.331 → 1.331 | 137.859 → 139.779 | 59,6 → 61,5 | 105 → 112 | 1.356 → 1.639 | 4 → 5 |
| `MAX_DAILY_MINUTES=360` | 13,5 → 13,5 | 48 → 48 | 343 → 343 | 12.214 → 12.214 | 17,9 → 22,3 | 89 → 124 | 488 → 723 | 0 → 0 |
| sábado libre + 6 h + 12 créditos | 10,4 → 10,4 | 43 → 43 | 182 → 182 | 591 → 591 | 21,8 → 19,8 | 106 → 96 | 393 → 304 | 0 → 0 |
| criterios `days,gaps,avoid` + 6 h | 296,3 → 85,4 | 5.236 → 831 | 32.003 → 5.049 | 73.475 → 35.202 | 1655,7 → 524,5 | 40.502 → 8.186 | 150.612 → 72.589 | **184 → 19** |
| criterios `days,gaps,avoid` + 4 h | 709,8 → 121,0 | 24.534 → 1.381 | 68.227 → 8.962 | 142.596 → 36.482 | 2459,1 → 1101,2 | 98.870 → 13.909 | 150.514 → 151.878 | **297 → 89** |

#### Sintético

| variante | nodos medio | nodos p99 | nodos p99,9 | nodos máx | us medio | us p99 | us p99,9 | incompletas (150 ms) |
|---|---|---|---|---|---|---|---|---|
| sin criterios ni filtros | 13,1 → 13,1 | 42 → 42 | 85 → 85 | 341 → 341 | 9,5 → 9,6 | 31 → 30 | 48 → 49 | 0 → 0 |
| `CRITERIA=gaps` | 105,4 → 105,4 | 1.134 → 1.134 | 2.862 → 2.862 | 6.257 → 6.257 | 115,8 → 119,0 | 1.416 → 1.445 | 3.576 → 3.646 | 0 → 0 |
| `CRITERIA=days,gaps,avoid` | 95,4 → 95,4 | 736 → 736 | 1.330 → 1.330 | 2.555 → 2.555 | 109,5 → 127,1 | 1.023 → 1.145 | 1.882 → 2.353 | 0 → 0 |
| `MAX_DAILY_MINUTES=240` | 15,0 → 15,0 | 66 → 66 | 185 → 185 | 2.188 → 2.188 | 14,7 → 20,1 | 61 → 76 | 190 → 1.158 | 0 → 0 |
| `MAX_DAILY_MINUTES=360` | 13,9 → 13,9 | 54 → 54 | 139 → 139 | 671 → 671 | 16,8 → 12,3 | 58 → 47 | 140 → 124 | 0 → 0 |
| sábado libre + 6 h + 12 créditos | 13,6 → 13,6 | 54 → 54 | 116 → 116 | 239 → 239 | 13,3 → 15,2 | 49 → 57 | 107 → 138 | 0 → 0 |
| criterios `days,gaps,avoid` + 6 h | 139,4 → 115,6 | 1.867 → 1.188 | 4.187 → 2.695 | 8.009 → 5.216 | 197,3 → 169,5 | 2.860 → 1.889 | 6.913 → 4.266 | 0 → 0 |
| criterios `days,gaps,avoid` + 4 h | 97,1 → 87,0 | 783 → 641 | 3.622 → 2.939 | 7.901 → 5.908 | 116,0 → 108,9 | 920 → 796 | 4.309 → 3.603 | 0 → 0 |

Cómo leerlas: las filas **sin criterios** y **solo con tope** no usan `RankedSearch` (usan `ForwardCheckingSolver`, sin tocar): sus nodos son idénticos y las diferencias de tiempo son ruido. Con `gaps` y `days,gaps,avoid` sin tope los nodos son
casi iguales (la prueba sin tope diario casi nunca corta). En criterios + tope, el tiempo medio baja 2,4 veces (4 h) y 3,4 veces (6 h) en el real, y los nodos del p99 bajan 14 y 18 veces.

### 5.2 Tiempo en silencio (una JVM a la vez, 3 corridas alternando base y rama, 3 pasadas cada una; medio en us / p99 en us)

| Caso | antes | después |
|---|---|---|
| real, sin nada | 17,5-18,1-17,8 / 68-72-70 | 17,8-17,7-18,1 / 70-70-71 |
| jornada y sede, sin nada | 11,9-11,6-11,6 / 59-56-56 | 11,9-12,1-11,7 / 58-59-57 |
| sintético, sin nada | 7,1-7,1-7,1 / 20-20-20 | 7,2-7,3-7,1 / 20-20-20 |
| real, `gaps` | 676-676-685 / 9.895-9.750-10.002 | 692-695-683 / 10.017-10.098-9.861 |
| real, tope 4 h | 98,8-97,7-98,4 / 184-184-183 | 99,0-99,0-98,5 / 185-186-185 |
| sintético, criterios + 6 h | 180,0-178,3-177,4 / 2.631-2.597-2.582 | 151,2-152,4-151,8 / 1.768-1.793-1.763 |

Sin criterios: **mismo tiempo** (dentro de la variación entre corridas de un mismo jar).

### 5.3 JMH (`SolverComparisonBenchmark`, `forward-checking`; `-wi 2 -w 1 -i 4 -r 2 -f 1`, us por operación; base construida con `git archive` aparte)

| Caso | antes (1) | después (1) | antes (2) | después (2) | diferencia media |
|---|---|---|---|---|---|
| enrollment5 | 7.8 ± 0.6 | 8.1 ± 0.5 | 8.0 ± 0.2 | 7.9 ± 0.1 | +0.9 % |
| enrollment50 | 17.7 ± 0.2 | 17.8 ± 1.0 | 18.0 ± 0.3 | 17.7 ± 0.4 | -0.6 % |
| enrollment500 | 140.9 ± 2.2 | 138.9 ± 2.2 | 153.9 ± 2.9 | 143.6 ± 19.5 | -4.2 % |
| enrollmentCost5 | 19.5 ± 0.1 | 19.1 ± 0.1 | 19.7 ± 0.4 | 19.2 ± 0.2 | -2.3 % |
| enrollmentCost50 | 61.1 ± 1.1 | 61.4 ± 1.2 | 61.2 ± 0.7 | 61.1 ± 0.4 | +0.3 % |
| enrollmentCost500 | 525.1 ± 8.8 | 546.3 ± 3.7 | 536.5 ± 11.4 | 546.3 ± 5.1 | +2.9 % |
| noSolution7x8 | 8.6 ± 0.1 | 8.6 ± 0.4 | 8.7 ± 0.1 | 8.6 ± 0.2 | -1.0 % |
| regular6x5 | 71.0 ± 5.7 | 70.5 ± 0.6 | 70.7 ± 4.2 | 70.8 ± 3.8 | -0.3 % |

`enrollmentCost500` salió +2,9 %; se repitió solo ese caso con 3 forks y 5 iteraciones, dos veces cada lado: base 536,1 y 546,3; rama 548,8 y 542,8 (la variación entre forks de un mismo jar, 526-567, es mayor que la
diferencia). Ninguno de estos casos pasa por `RankedSearch` (no hay criterios): el código de `ForwardCheckingSolver` es el mismo. No hay lentitud fuera del ruido.

### 5.4 Qué pasa con las que no terminaban (muestra)

Las 30 búsquedas elegidas al azar entre las que la base no terminaba (real, `days,gaps,avoid` + 4 h), con 8 s de tiempo máximo: **base** 26 terminan (nodos medio 880.794, tiempo medio 1,94 s, la más larga más de 8 s);
**rama** 30 terminan (nodos medio 14.181, tiempo medio 0,35 s, la más larga 5,0 s).

## 6. Qué se probó y se descartó

| Idea | Resultado | Decisión |
|---|---|---|
| **Podar con `>=` en vez de `>` en los empates por ids** (idea 1 del encargo) | ya existía: `prunable` compara con el menor id posible de cada curso, y los nodos con todo empatado se ramifican por ids (`nodeTied`); esos nodos son ~1 % | nada que hacer |
| **Ordenar los valores por su aporte a los criterios** para llenar la lista antes (idea 2) | **no se intentó**: la lista de 5 se llena en unos 12 nodos, y el cuello no es la calidad de la peor sino la cota de días | no hacer |
| Cota de huecos con el máximo de minutos del **dominio actual** (en lugar del máximo de todo el curso), antes de la prueba de días | nodos medios -13 %, pero más tiempo por nodo: 895 incompletas contra 856 | descartada |
| Ya con la prueba de días: esa misma cota y otra con solo los **minutos dentro del rango** del día (una clase fuera no achica el hueco) | mismos nodos en las 12 búsquedas de la muestra y 35 % más lentas | descartadas (se quitó el código) |
| Cota de días con **unión con los días ya usados** (`min(popcount(usados | dias_g))`) | mismos nodos | descartada (se quitó) |
| Cota de días por **conjuntos de días alcanzables**, ignorando cruces (programación dinámica) | 0 aciertos en 280.895 comprobaciones: siempre quedaba por debajo de la peor | descartada |
| Heredar los conjuntos de un ancestro más lejano, y heredar "ya se probó" a los hijos | mismos nodos y mismo tiempo | descartada (se quitó) |
| Saltar en el padre los grupos fuera del soporte antes de crear el hijo | casi no saltaba y era más lento | descartada |
| La prueba **sin el tope diario** | los nodos vuelven a los de la base (36.007 contra 2.422 en la primera búsqueda de la muestra): el tope es lo que la hace efectiva | se mantiene el tope |
| Comparar con la cota de días **ya probada** también en `nodeTied` | en `gaps,days` pasó de 12.598 a 248.953 nodos (el modo por ids explora peor) | corregido: `nodeTied` usa la cota sin la prueba |
| Hacer la prueba solo cuando la cota barata de lo demás ya corta | es la primera versión (36.118 nodos en la primera búsqueda de la muestra); hacerla siempre deja los conjuntos listos para probar los hijos antes de crearlos (2.422) y casi no cuesta más, porque casi todos los nodos de la cola se cortan | se hace siempre |

## 7. Qué no se verificó (y qué falta)

- **Quedan 221 incompletas con 4 h** (0,6 %) y 54 con 6 h (0,16 %). Se midió dónde van: en la primera versión (sin la prueba por hijo) ~93 % de los nodos de la cola se cortaban justo al entrar, y el costo por hijo (unos 5 us: filtrar el soporte y el tope diario)
  es lo que domina. Falta una prueba más fuerte (mas de una pasada, o con el tope en minutos exactos), o evitar repetirla por cada hermano.
- Solo se probó la prueba para el criterio de **días** (en cualquier posición del orden). Con `gaps` solo (real: 1 incompleta; jornada y sede: 4) o `avoid` como primer criterio no hay equivalente.
- Una sola máquina y una sola JVM por corrida; sin carga de k6 ni HTTP. Las cifras sirven para comparar antes y después, no como capacidad del motor. Las incompletas dependen del reloj (la base dio 819/549 en la ronda anterior y 821/557 aquí).
- Las comparaciones byte a byte cubren las solicitudes que la base termina (400 ms, o 60 s en una muestra de 96); de las 1.294 que la base no termina en 400 ms no se compararon las 1.198 restantes (las cubren las pruebas aleatorias).
- No se corrió el banco con carga real de usuarios (k6): solo `SearchEffort` y JMH.
