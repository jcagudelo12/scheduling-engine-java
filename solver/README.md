# solver

**El algoritmo que busca las combinaciones de grupos sin cruces de horario.** Recibe un problema ya
filtrado por cupo (cursos a cubrir y grupos candidatos) y devuelve las mejores combinaciones. No sabe de
frameworks ni de dónde vienen los datos.

## Qué hay dentro

Paquete `sched.solver` (`src/main/java/sched/solver/`):

| Clase | Qué hace |
|---|---|
| `Solver` | La interfaz común de los dos algoritmos |
| `SolverKind` | **La única fábrica de solvers**: traduce el nombre de `SCHED_SOLVER` (`forward-checking` o `backtracking`) al algoritmo y crea una instancia nueva. Un nombre desconocido se **rechaza** con un error claro en vez de caer en uno por defecto |
| `ForwardCheckingSolver` | **El solver por defecto** (`SCHED_SOLVER=forward-checking`). Búsqueda con retroceso, *forward checking* y MRV; con costo, ramificación y poda para las *k* mejores. Calcula los cruces entre grupos de forma perezosa (solo los de los grupos que prueba), con las franjas precalculadas de cada `Section` |
| `BacktrackingSolver` | La **línea base** (`SCHED_SOLVER=backtracking`): enumeración con retroceso y poda por cruce par a par. Sirve para comparar y para validar al otro. El comando `simulate` del simulador usa siempre este |
| `Ranking`, `RankedSearch`, `Metrics` | **Criterios ordenados del estudiante** (días con clase, huecos, `avoid`, cupo, cambios de sede; `Problem.ranking`). `RankedSearch` es la ramificación y poda con un **vector de costos** comparado en orden lexicográfico (una cota por criterio, estado incremental por nivel y desempate exacto por ids de grupo): contiene el recorrido del árbol y se apoya en las clases de las filas siguientes; `Metrics` es la definición directa de cada criterio, que usa `BacktrackingSolver` como oráculo en las pruebas. Sin `ranking` nada de esto se usa y el camino es el de siempre. Ver el [ADR 0006](../docs/adr/0006-mejores-combinaciones-con-ramificacion-y-poda.md#nota-2026-12-08-criterios-ordenados-del-estudiante) |
| `RankingTables` | Parte de `RankedSearch`: convierte, una vez por solicitud, los criterios en tablas por grupo (qué aporta cada grupo a cada criterio y en qué orden se prueban) |
| `UnassignedCourses` | Parte de `RankedSearch`: lo que aún pueden aportar los cursos sin elegir (con eso se calculan las **cotas**, lo mejor que todavía podría salir de una rama) |
| `RankedTop` | Parte de `RankedSearch`: guarda las *k* mejores combinaciones, desempata por ids y arma la respuesta |
| `ViableSupport`, `DayProof`, `DaySets` | Parte de `RankedSearch`, solo para las búsquedas largas: la poda por soporte, la prueba de que una rama no puede usar menos días ([ADR 0017](../docs/adr/0017-probar-que-no-hay-menos-dias-para-podar-los-criterios.md)) y el mínimo de días de todo el problema con sus conjuntos de días ([ADR 0021](../docs/adr/0021-probar-el-minimo-de-dias-y-buscar-por-conjuntos-de-dias.md)) |
| `DailyLimit` | **Tope de minutos de clase por día** (`Problem.maxDayMinutes`, 0 = sin tope; filtro `max_daily_minutes` del estudiante). Lo usan `ForwardCheckingSolver` y `RankedSearch`: suma por día los minutos de lo elegido en arreglos reservados al armar la búsqueda (sin memoria en el bucle), rechaza el grupo que pasa del tope y, como *forward checking*, quita de los cursos que faltan los grupos que ya no caben. `BacktrackingSolver` lo comprueba con la definición directa. Sin tope no se crea y el camino es el de siempre. Ver el [ADR 0013](../docs/adr/0013-filtros-estrictos-del-estudiante.md#nota-2026-12-08-días-libres-máximo-de-minutos-por-día-y-mínimo-de-créditos) |
| `Segments`, `SegmentDays`, `SegmentDailyLimit` | **Grupos que duran solo parte del periodo** ([ADR 0025](../docs/adr/0025-grupos-con-fechas.md)). `Segments` parte el periodo en tramos (una vez por solicitud), `SegmentDays` lleva los huecos y los cambios de sede por tramo y `SegmentDailyLimit` junta un `DailyLimit` por cada conjunto de grupos que coinciden. Sin grupos con fechas no se crea ninguno y el camino es el de siempre |
| `Equivalence` | **Grupos equivalentes de un curso** (mismas franjas y fechas y, en la búsqueda con criterios, misma sede, cupo y costos). Las dos búsquedas lo calculan **solo cuando llevan 200 nodos seguidos sin guardar ninguna combinación** (el caso común explora unos 12 nodos, y una búsqueda que avanza, tampoco; no pagan nada): si un grupo se exploró sin dejar ninguna combinación, sus equivalentes se saltan. Junto con la **poda por soporte** (un grupo solo cuenta si tiene un compatible en cada otro curso restante; con la lista llena, además, si su costo aún puede mejorar a la peor) y la **cota semanal** del tope diario, recorta la cola larga de la búsqueda sin cambiar ni el resultado ni el orden de exploración. Ver [`bench/results/cola-de-busqueda.md`](../bench/results/cola-de-busqueda.md). Con criterios, `RankedSearch` además prueba (con la misma poda de la cola) que ningún nodo puede usar menos días que la peor combinación, para que las cotas de huecos y costo puedan cortar; ver el [ADR 0017](../docs/adr/0017-probar-que-no-hay-menos-dias-para-podar-los-criterios.md) |
| `Problem`, `SectionCost` | La entrada: cursos, grupos candidatos, cuántos resultados, un costo opcional por grupo, un tiempo máximo y `idOrdered` (promesa de que los candidatos de cada curso vienen ordenados por id, como los entrega `Catalog.openSectionsOf`; evita comparar textos al desempatar) |
| `SearchResult`, `Scored` | La salida: las combinaciones (con su costo) y si la búsqueda **terminó** o se cortó por el tiempo |
| `CourseGroups` | Lo que las dos búsquedas arman igual al empezar: los grupos de cada curso, sus franjas, su rango por id y los dominios iniciales |
| `ConflictRows` | Ayuda que comparten `ForwardCheckingSolver` y `RankedSearch`: la **fila de cruces** de cada grupo (con qué grupos de otros cursos se solapan sus franjas), el *forward checking* y la comprobación de soporte. `RankedSearch` conserva su propia copia del bucle de *forward checking*: es el que más recorre y compartirlo la hacía cerca de un 2 % más lenta |
| `SupportPayoff` | Ayuda de las dos búsquedas: cuenta si revisar el soporte está recortando algo y, si casi nunca, se deja de hacer |
| `Budget` | Ayuda: el reloj de la búsqueda. (Las franjas como intervalos ya no se arman aquí: viven en `sched.domain.WeekSpans` y se calculan una vez por grupo) |

Los algoritmos están explicados con un ejemplo pequeño en
[conceptos-base](../docs/conceptos-base.md#el-problema-del-horario-y-el-solver) y en
[arquitectura](../docs/arquitectura.md#qué-clase-hace-qué).

## De qué depende y quién lo usa

- **Depende de:** `domain`. ArchUnit exige que no use nada más (ni Spring, ni gRPC, ni Jackson).
- **Lo usan:** `application` (los casos de uso lo llaman a través de la interfaz), `benchmarks`, `simulation` y
  `server` (elige el solver según `SCHED_SOLVER`).

## Compilar y probar solo este módulo

```sh
./mvnw -q -pl solver -am test                                     # -am también compila domain
./mvnw -q -pl solver -am test -Dtest=ForwardCheckingSolverPropertiesTest -Dsurefire.failIfNoSpecifiedTests=false
```

`RankingTest` compara, con criterios aleatorios (orden, empates, sedes y cupos), el top-K de `ForwardCheckingSolver` con la enumeración
exhaustiva de `BacktrackingSolver`: mismas combinaciones, mismo orden y mismos puntajes. `DailyLimitTest` hace lo mismo con el tope de minutos por día activo (con y sin criterios, con y sin costo). `DatedSectionsPropertiesTest` compara los dos solvers con grupos con y sin fechas, y `DatedSectionsTest` tiene casos calculados a mano.

Incluye [pruebas basadas en propiedades (jqwik)](../docs/conceptos-base.md#pruebas-basadas-en-propiedades-jqwik)
que comparan los dos solvers con una enumeración exhaustiva. Umbral de cobertura: 93 % de líneas y 90 % de ramas.

Para medir los solvers: `java -jar benchmarks/target/benchmarks.jar SolverComparisonBenchmark`
([benchmarks](../benchmarks/README.md)).

## Para entender más

[CSP, backtracking, forward checking, MRV y ramificación y poda](../docs/conceptos-base.md#el-problema-del-horario-y-el-solver) ·
[ADR 0006](../docs/adr/0006-mejores-combinaciones-con-ramificacion-y-poda.md) ·
[ADR 0009: tiempo máximo de búsqueda](../docs/adr/0009-tiempo-maximo-de-la-busqueda.md)
