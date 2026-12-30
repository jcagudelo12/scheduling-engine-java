# 0006. Devolver las 5 mejores combinaciones con ramificación y poda y filtros del estudiante

- **Estado:** Aceptado (implementación parcial: ver las notas del [2026-11-23](#nota-de-implementación-2026-11-23) y del [2026-12-08](#nota-2026-12-08-criterios-ordenados-del-estudiante); [cola larga](#nota-2026-12-08-recorte-de-la-cola-larga-de-la-búsqueda))
- **Fecha:** 2026-09-29

## Contexto

El estudiante solo necesita ver unas pocas combinaciones: las **5 mejores**, no las primeras
que encuentre el solver ni decenas de ellas. Además quiere acotar la búsqueda con sus propias
condiciones (jornada, disponibilidad, créditos, sede, días libres) y decidir qué significa
"mejor" para él.

El informe técnico descartó las metaheurísticas porque no garantizan encontrar la solución
válida; la solución debe seguir siendo **exacta**.

## Decisión

### Filtros que envía el estudiante

| Filtro | Tipo | Regla |
|---|---|---|
| Materias que quiere ver | Obligatorio | **Todas** deben estar en cada combinación. Deben ser un subconjunto de sus cursos habilitados (token, ADR 0004) |
| Jornada **o** franjas horarias | Estricto, **uno a la vez** | Jornada: mañana, tarde o noche. Franjas: bloques de la semana en que puede asistir. Los grupos fuera de ellos no se consideran |
| Mínimo y máximo de créditos | Estricto | Valida la selección; el máximo no puede superar el tope institucional del token |
| Días libres | Estricto | Días sin ninguna clase |
| Máximo de horas por día | Estricto | Tope de horas de clase en un mismo día |
| Sede | Estricto | Solo grupos de las sedes elegidas |
| Prioridad por materia | Para alternativas | Orden en que se sacrifican materias si no hay solución con todas (hecho en `/combinations` y en `/alternatives`, ADR 0020) |

Los filtros estrictos se aplican **antes** de la búsqueda, descartando grupos, lo que reduce el
árbol de búsqueda.

### Qué es "mejor": criterios ordenados por el estudiante

El estudiante elige y **ordena por importancia** los criterios. Las combinaciones se comparan
en orden lexicográfico: gana la mejor en el primer criterio; si empatan, decide el segundo, y así.

- Menos huecos entre clases del mismo día.
- Menos días con clase.
- Más cupo disponible (menor riesgo de que un grupo se agote antes de matricular).
- Menos cambios de sede en un mismo día.

Si no elige, se usa un orden por defecto. "Más créditos" no aplica: con todas las materias
obligatorias, todas las combinaciones suman los mismos créditos.

### Algoritmo: ramificación y poda para los k mejores (k = 5)

1. **Orden de los cursos (MRV):** primero el curso con menos grupos disponibles.
2. **Orden de los grupos:** dentro de cada curso, primero los más prometedores según los
   criterios del estudiante, para encontrar pronto combinaciones buenas.
3. **Las k mejores encontradas** se mantienen en un *heap*.
4. **Poda por cota:** para cada rama se calcula el mejor puntaje que podría alcanzar en el caso
   más optimista; si no supera a la k-ésima mejor, la rama se descarta sin explorarla.
   Días usados, cupo y cambios de sede tienen cotas directas porque solo empeoran al agregar
   grupos; los huecos usan una cota relajada, porque una clase nueva puede llenar un hueco.

El resultado es **exacto**: son las k mejores combinaciones posibles, no una aproximación.

### Alternativas cuando no hay solución

Si no existe ninguna combinación con todas las materias (por choques, filtros o falta de
cupo), el motor busca alternativas **quitando primero las materias de menor prioridad**,
siempre respetando el mínimo de créditos. La respuesta indica qué materia se quitó y por qué.

## Consecuencias

- El catálogo necesita **créditos por curso** y **sede por grupo**: cambia el contrato
  `proto/src/main/proto/institution/v1/` y el SDK de la institución.
- Los filtros viajan en el cuerpo de la solicitud; los límites institucionales (cursos
  habilitados, tope de créditos) en el token firmado. El motor valida los primeros contra los
  segundos.
- El costo por solicitud depende del orden de criterios que elija el estudiante; se medirá con
  `bench/` para cada orden por defecto.

## Alternativas consideradas

- **Enumerar todas, puntuar y ordenar:** exacta pero explora todo el árbol; se usará solo como
  referencia en pruebas para validar que la poda no pierde soluciones.
- **Beam search:** muy rápida, pero no garantiza las 5 mejores.
- **Pesos numéricos por criterio:** más flexible, pero difícil de entender en pantalla y de
  explicar; el orden por importancia cubre el caso de uso.
- **Elegir un subconjunto de materias según el rango de créditos:** descartado por decisión
  del producto; el estudiante elige exactamente qué materias quiere ver.

## Nota de implementación (2026-11-23)

La decisión no se cambia; esto solo dice qué parte ya existe en el código.

**Ya implementado**

- **Ramificación y poda exacta con costo.** `ForwardCheckingSolver` (el solver por defecto) mantiene
  en un *heap* las mejores combinaciones y poda con la cota "costo parcial + menor costo posible de
  cada curso pendiente". Sin costo se detiene al reunir las primeras. El resultado con costo es
  exacto, salvo que venza el [tiempo máximo](0009-tiempo-maximo-de-la-busqueda.md) (`complete=false`).
- **Un criterio de "mejor":** la penalización por las ventanas `avoid` del estudiante (restricción
  suave). Las alternativas usan un costo distinto: primero cuántos grupos cambian y luego la
  penalización.
- **El valor de k es configurable:** `SCHED_MAX_COMBINATIONS`. **Por defecto era 200**, no 5; desde el
  2026-12-03 es 5 (ver la [nota de abajo](#nota-2026-12-03-filtros-estrictos-y-valor-por-defecto-5)).
  Las pruebas de carga de `bench/` ya usaban 5. Las alternativas usan `SCHED_MAX_ALTERNATIVES`
  (por defecto 5).
- Créditos por curso en el catálogo y tope de créditos del periodo: si los cursos pedidos lo superan, no
  se busca y la API responde `422`.

**Pendiente**

- Los filtros estrictos que faltan: mínimo de créditos, días libres y máximo de horas por día
  (jornada, franjas y sede ya están: [ADR 0013](0013-filtros-estrictos-del-estudiante.md)).
- Los criterios ordenados por el estudiante (huecos, días con clase, cupo, cambios de sede) y la
  prioridad por materia.

## Nota (2026-12-03): filtros estrictos y valor por defecto 5

La decisión no se cambia. El [ADR 0013](0013-filtros-estrictos-del-estudiante.md) implementa la jornada,
las franjas permitidas y la sede como filtros estrictos, con **dos diferencias respecto de lo que
suponía la tabla de este ADR**: la jornada no es una lista fija (mañana, tarde, noche) sino un texto
libre que la institución informa por grupo, y el catálogo ya trae la sede de cada grupo. Además el
valor por defecto de `SCHED_MAX_COMBINATIONS` pasó a **5**, porque con filtros estrictos el estudiante
puede acotar el espacio; los criterios ordenados siguen pendientes.


## Nota (2026-12-08): criterios ordenados del estudiante

La decisión no se cambia. Se implementa la parte pendiente "qué es mejor": el estudiante envía `criteria` en
`POST /combinations` y `POST /alternatives` ([API](../api-http.md#criterios-de-orden)). Mediciones en
[`bench/results/criterios-de-orden.md`](../../bench/results/criterios-de-orden.md).

**Qué se decidió donde el ADR dejaba libertad**

- **Huecos** = minutos libres entre clases consecutivas de un mismo día, sumados en la semana (no la cantidad de huecos: un
  hueco de 15 minutos y uno de 4 horas no pesan igual).
- **Más cupo** = maximizar el **menor** cupo disponible entre los grupos elegidos (el riesgo lo marca el grupo más escaso). El costo
  es el cupo negado, que es monótono: agregar grupos solo puede bajar el mínimo.
- **Cambios de sede** = pares de clases consecutivas de un mismo día con sede distinta. Un grupo sin sede cuenta como una sede propia
  ("sin sede"). Alternativa descartada: ignorar los grupos sin sede (como si fueran comodines): rompe la monotonía (A-Norte, ?, B-Sur
  cuenta 0 cambios y sin el comodín contaría 1) y con ella la cota.
- Si `criteria` falta, la ruta es **la de antes, byte a byte**; con `criteria`, además de la lista ordenada, el empate total se rompe por
  ids de grupo en el orden de los cursos, así que el resultado es único (la ruta de un solo costo deja ese empate a la búsqueda).
- En `/alternatives` el orden es: distancia, **criterios del estudiante** (en lugar de solo la penalización), ids.

**Cómo funciona** (`solver/.../RankedSearch.java`). Cada combinación tiene un vector de costos (menor es mejor) que se compara
lexicográficamente. La búsqueda es la misma (MRV, forward checking, heap con la peor arriba) pero poda cuando la **cota inferior
del vector** del nodo es mayor o igual que la peor de las k mejores: se compara componente a componente y cada cota solo se calcula
si los anteriores empatan. Cotas, todas admisibles (nunca superan el valor final de ninguna combinación del nodo):

| Criterio | Valor parcial | Cota inferior | Por qué es admisible |
|---|---|---|---|
| `avoid` (y la distancia de `/alternatives`) | suma de lo elegido | parcial + menor costo del dominio de cada curso restante | cada curso restante aporta al menos su menor costo |
| `days` | días ya usados | mayor entre los usados y el mayor "mínimo de días de un grupo" de un curso restante | un día con clase no se pierde al agregar grupos; el total es al menos los días del grupo que elija cada curso restante |
| `seats` | menos el menor cupo elegido | menos el menor entre ese cupo y el mayor cupo del dominio de cada curso restante | el mínimo solo baja al agregar grupos; el de cada curso restante es a lo sumo el mayor de su dominio |
| `campus_changes` | pares consecutivos de sede distinta | el valor parcial | es monótono (ver abajo) |
| `gaps` | minutos libres actuales | para cada día, `max(0, hueco actual - minutos que los cursos restantes pueden aportar ese día)`, sumado | una clase nueva de L minutos no encoge el rango del día y suma L de clase, así que baja el hueco a lo sumo L; cada curso restante aporta a lo sumo los minutos de su grupo con más clase ese día |

*Monotonía de los cambios de sede.* Con la métrica discreta `c(X, Y) = 0` si la sede es igual y `1` si no, insertar una clase X
entre dos clases consecutivas A y B del día cambia el conteo en `c(A,X) + c(X,B) - c(A,B) >= 0`, por la desigualdad triangular de
esa métrica; insertar antes de la primera o después de la última solo suma. Por eso el valor parcial nunca baja y es cota.
Por eso también "sin sede" tiene que ser una sede más y no un comodín.

**Orden de los grupos de cada curso:** por el valor propio de cada grupo en cada criterio, en el orden del estudiante (días del grupo,
huecos internos, penalización, menos cupo), y luego por id. Si el primer criterio es aditivo o el cupo, esa cota solo crece a lo
largo de la lista y se corta el recorrido del curso en cuanto supera a la peor.

**Desempate exacto por ids.** Con el vector empatado en todo, la cota usa los ids: el id elegido en cada curso asignado y el menor id
del dominio en cada curso restante, comparados en el orden de los cursos. Mientras el heap no está lleno se usa MRV; cuando ya
está lleno y la mejor cota del nodo empata con la peor, el resto es decidir por ids y se asigna el curso de menor posición de la
solicitud, con lo que esa cota es exacta y poda mucho (sin esto la búsqueda exploraba entre 1,1 y 6 veces más nodos, según el criterio).

**Costo.** Con criterios la búsqueda explora más nodos que la de un solo costo (con materias reales, de 4 a 23 veces los nodos medios y
de 90 a 1.350 us de solver contra 17 us; ver [`bench/results/criterios-de-orden.md`](../../bench/results/criterios-de-orden.md)), porque la ruta anterior descartaba los empates y paraba en las primeras k cuando no había
preferencias, y esta debe devolver las k mejores exactas con desempate por ids. Sin `criteria` no cambia nada: el volcado diferencial
(sha256) es idéntico al de la versión anterior. Los huecos son el criterio más caro, porque su cota es la más débil: con materias reales, p99 de 16-21 ms y 0,03-0,08 % de solicitudes
cortadas a 150 ms (`complete=false`).

**Pendiente**

- Los filtros estrictos de mínimo de créditos, días libres y máximo de horas por día (ver la nota del 2026-11-23).
- La **prioridad por materia** en `/alternatives` (qué materia sacrificar primero cuando no hay solución con todas): no se hizo; las
  alternativas siguen exigiendo todos los cursos y ordenando por distancia, criterios e ids.
- Un orden por defecto cuando el estudiante no elige (hoy es solo la penalización de `avoid`, para no cambiar a los clientes
  existentes).

## Nota (2026-12-08): filtros de días libres, máximo por día y mínimo de créditos

Los tres filtros que esta tabla dejaba pendientes ya están: ver la
[nota del ADR 0013](0013-filtros-estrictos-del-estudiante.md#nota-2026-12-08-días-libres-máximo-de-minutos-por-día-y-mínimo-de-créditos).
El máximo por día es la única restricción entre cursos nueva y la comprueba el solver (con *forward checking*)
en las dos búsquedas.

## Nota (2026-12-08): recorte de la cola larga de la búsqueda

Casi todas las solicitudes se resuelven en unas decenas de nodos, pero unas pocas exploran decenas de miles (y, con
criterios o con el máximo de minutos por día, algunas llegan al tiempo máximo con `complete=false`). Se midió dónde y
por qué, y se agregaron **podas exactas que no cambian el resultado ni el orden de exploración** (en la ruta de un solo costo
el orden decide qué empates quedan, así que no se cambió ni el orden de variables ni el de valores). Las dos búsquedas
las activan solo tras 200 nodos seguidos sin guardar ninguna combinación (una búsqueda que sigue avanzando, y el caso común, no las tocan):

- **Cota semanal del tope diario** (`DailyLimit`): lo menos que los cursos restantes aportarán en toda la semana debe caber en lo
  que queda de los días (lo que falta hasta el tope en cada día en que algún curso restante puede tener clase).
- **Poda por soporte de los grupos viables** (`improvable`): una combinación que mejora a la peor solo usa grupos "viables"
  (su costo no pasa del mínimo de su curso más lo que le sobra a la peor) y cada uno necesita un grupo viable compatible en cada
  otro curso; también se revisa el tope diario con solo esos grupos. Sin soporte, el nodo se corta.
- **Grupos equivalentes** (`Equivalence`): si un grupo se exploró sin dejar ninguna combinación, los de su curso con las mismas franjas
  se saltan.

Medidas, evidencia byte a byte y lo descartado: [`bench/results/cola-de-busqueda.md`](../../bench/results/cola-de-busqueda.md).

Con criterios de orden y tope diario estrecho quedaba una cola de búsquedas que llegaban al tiempo máximo. La causa no eran los empates por ids sino que la
comparación lexicográfica se detenía en el primer criterio con cota floja (días); se corrigió con una prueba de "ninguna combinación usa menos días"
([ADR 0017](0017-probar-que-no-hay-menos-dias-para-podar-los-criterios.md), medidas en [`bench/results/busquedas-completas.md`](../../bench/results/busquedas-completas.md)).

## Nota (2026-12-13): orden por defecto "más cupo primero"

Una solicitud **sin `criteria`** ya no se ordena solo por la penalización de `avoid`: usa `seats` ("más cupo primero"), con `avoid` antes si el estudiante lo pidió.
Es configurable (`SCHED_DEFAULT_CRITERIA`; vacío = el orden anterior) y `"criteria": []` pide "ninguno". Esto manda esas solicitudes por la búsqueda con criterios
descrita arriba (el solver no cambia), que cuesta más que la de un solo costo. Decisión, medidas y consecuencias: [ADR 0019](0019-orden-por-defecto-mas-cupo-primero.md).

## Nota (2026-12-13): prioridad por materia en /combinations

La prioridad por materia (qué materia sacrificar primero cuando no hay solución con todas) quedó **hecha para `POST /combinations`**: el estudiante manda `drop_order` y el motor devuelve el mejor horario con el conjunto de materias más valioso que sí quepa, informando `dropped_courses`. Se resuelve en la capa de aplicación, con n + 1 búsquedas y sin tocar el solver; ver el [ADR 0020](0020-prioridad-por-materia-en-combinaciones.md). También quedó hecha para `/alternatives` (ver la [nota del ADR 0020](0020-prioridad-por-materia-en-combinaciones.md#nota-2026-12-13-prioridad-por-materia-también-en-alternatives)).

## Nota de revisión (2026-12-30)

Con grupos que duran solo parte del periodo ([ADR 0025](0025-grupos-con-fechas.md)), `gaps` y `campus_changes` valen lo del peor tramo y
`days` es la unión de los días de todo el periodo. Sin grupos con fechas no cambia nada.
