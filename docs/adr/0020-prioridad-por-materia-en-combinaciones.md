# 0020. Quitar las materias menos importantes cuando no caben todas (prioridad por materia en /combinations)

- **Estado:** Aceptado
- **Fecha:** 2026-12-13
- **Relacionado con:** [0006](0006-mejores-combinaciones-con-ramificacion-y-poda.md#nota-2026-12-13-prioridad-por-materia-en-combinations) (la prioridad por materia estaba pendiente), [0013](0013-filtros-estrictos-del-estudiante.md) (los filtros y `min_credits`)

## Contexto

Hoy todas las `eligible_courses` son obligatorias: si no existe ninguna combinación con todas, `POST /combinations` responde `schedules: []` y el estudiante no aprende nada más. En la práctica es una situación frecuente (dos materias que solo se ofrecen a la misma hora, una materia con un solo grupo ya lleno de gente), y lo que el estudiante quiere en ese caso casi nunca es "nada": quiere el mejor horario **sin la materia que menos le importa**.

El [ADR 0006](0006-mejores-combinaciones-con-ramificacion-y-poda.md) ya lo anotaba como pendiente ("prioridad por materia: orden en que se sacrifican materias si no hay solución con todas"), pensado para las alternativas. Esta decisión lo resuelve para `/combinations`.

Un hecho que lo hace barato: **la factibilidad es monótona**. Si un conjunto de materias cabe sin cruces, cualquier subconjunto suyo también cabe (basta no usar los grupos sobrantes). Al revés, si un conjunto no cabe, ningún conjunto que lo contenga cabe.

## Decisión

1. **Campo nuevo, opcional, de la solicitud:** `drop_order` (en Java `dropOrder`), una lista de ids de `eligible_courses` que **se pueden quitar**, **de la que se sacrifica primero (la menos importante) a la que se sacrifica al final**. Las materias que no están en la lista son obligatorias. Ausente, `null` o `[]` = comportamiento de siempre, byte a byte.
2. **Validación** (`400 invalid_request`, como el resto): cada id con las reglas de siempre de los ids, sin repetidos, todos deben estar entre las materias de la solicitud (las de `eligible_courses` o, con token, las del token), y a lo sumo tantos como materias.
3. **Respuesta:** campo nuevo `dropped_courses` (ids quitados, en el orden de `drop_order`) que **solo aparece cuando no está vacío** (`@JsonInclude(NON_EMPTY)`, igual que `scores` o `empty_reason`). `total_credits` cuenta las materias que quedaron y las combinaciones solo traen grupos de ellas. `courses_without_options` conserva su significado, sobre la solicitud completa.
4. **Algoritmo** (en `application`, sin tocar el solver): se busca el conjunto conservado **lexicográficamente máximo por importancia** (primero lo más importante posible; a igualdad, lo siguiente). Como la factibilidad es monótona, basta una pasada voraz de **n + 1 búsquedas**:
   1. Se busca con todas las materias, exactamente como hoy. Si hay combinaciones, o no hay materias quitables, esa es la respuesta (sin `dropped_courses`). Si la búsqueda se cortó por tiempo y salió vacía, también se devuelve tal cual: no se puede probar que no quepan, así que no se quita nada.
   2. Si salió vacía y completa: se parte de las **obligatorias** y se comprueba que quepan (una búsqueda de existencia: `maxResults = 1`, sin costo ni ranking). Si ni ellas caben, la respuesta es vacía y no se quita nada, como hoy.
   3. Se recorre `drop_order` **de la más importante (el final de la lista) a la menos importante**: cada materia se agrega a las conservadas si el conjunto resultante todavía cabe; si no, se quita. Una comprobación que se corta por tiempo cuenta como "no se pudo probar": no se agrega la materia y la respuesta final sale con `complete = false`.
   4. Búsqueda final con lo conservado, con el mismo costo, ranking, criterios, filtros y `maxResults` de la solicitud.
5. **Créditos:** el tope `max_credits` (422) se verifica sobre la solicitud completa, como hoy, antes de buscar. El mínimo `min_credits` se evalúa sobre lo **conservado**: si no llega, la respuesta es vacía con `empty_reason: "min_credits_not_met"` y `dropped_courses` informado (el cliente ve qué se quitó para llegar ahí). Si ni con todas las materias se llega al mínimo, tampoco con menos: no se quita nada, como hoy.
6. **Tiempo:** todo el proceso comparte **un único** presupuesto `SCHED_SEARCH_TIMEOUT_MS`: se crea el plazo una vez y cada búsqueda recibe el tiempo que queda. Si se agota, lo que falta por probar queda como "no se pudo probar" y `complete = false`. Todo se lee de la misma réplica (el mismo `catalog_seq`).
7. **`/alternatives` no cambia** en esta decisión (queda pendiente; se resolvió después, ver la [nota del 2026-12-13](#nota-2026-12-13-prioridad-por-materia-también-en-alternatives)).

El plan voraz vive en una clase pequeña, `PriorityDrop`, que no sabe qué es "caber": le pregunta a una función. Así se prueba sola, sin solver, y `GenerateCombinations` solo traduce la pregunta a una búsqueda.

## Consecuencias

- Un estudiante con dos materias que se cruzan ya no recibe una lista vacía: recibe el mejor horario con la materia menos importante fuera, y una frase que dice cuál se quitó. El cliente web de demostración tiene el campo "Materias que podrías quitar".
- **Compatible hacia atrás:** el campo es opcional y aditivo. Sin `drop_order` el camino es el mismo de siempre (los volcados con sha256 de todos los escenarios son idénticos a los de antes: ver [bench/results/prioridad-por-materia.md](../../bench/results/prioridad-por-materia.md)).
- **Costo:** solo se paga cuando hay `drop_order` **y** no existe horario con todas las materias. En el peor caso son n + 1 búsquedas de existencia más la final, todas dentro del mismo tope de tiempo; el peor caso medido está en el documento de resultados.
- **Optimalidad probada:** una prueba de propiedad compara el conjunto conservado con la enumeración exhaustiva de todos los subconjuntos en catálogos pequeños aleatorios.
- **Límite conocido:** la prioridad es un orden estricto de importancia, no una suma de pesos. "Conservar la materia más importante" siempre le gana a "conservar las dos siguientes juntas". Es lo que el estudiante expresa al ordenarlas; si hiciera falta algo distinto, habría que cambiar el contrato.
- **Pendiente:** ~~la prioridad por materia en `POST /alternatives`~~ (resuelto, ver la nota del final). Tampoco se informa aún, en la respuesta, el motivo por el que una materia quitada no cabía (con cuál se cruza).

## Alternativas consideradas

- **Quitar de a una, empezando por la menos importante, hasta que quepa:** no es óptimo. Con las materias P, Q y R, donde solo Q y R se cruzan, y el orden `[P, Q, R]` (P es la que se sacrifica primero), este método quita P (no ayuda, porque P no estorba), luego Q, y termina conservando solo R: quitó dos materias cuando bastaba una. El método voraz por inserción conserva P y R y quita solo Q. Hay una prueba con ese contraejemplo.
- **Probar todos los subconjuntos (exhaustivo):** correcto pero exponencial, 2^n búsquedas (con 12 materias, 4.096). La monotonía permite lo mismo con n + 1.
- **Meter "no elegida" como un valor más dentro del solver:** habría que cambiar el dominio de cada materia, el ranking y las podas (`Equivalence`, cotas de días y huecos), todo lo que hoy asume que cada curso aporta exactamente un grupo. Es mucho más invasivo, arriesga los volcados idénticos de siempre y no aporta más que la pasada voraz, que usa el solver tal como está.

## Nota (2026-12-13): prioridad por materia también en /alternatives

El punto pendiente de arriba ("quitar una materia de la selección actual cambia qué significa distancia a la selección") se resolvió **sin cambiar ninguna decisión de este documento**: es la misma decisión aplicada a otro endpoint, por eso es una nota aquí y no un ADR nuevo. Lo que se dijo antes sobre `/alternatives` ("no cambia, queda pendiente") ya no vale; todo lo demás sigue igual.

**Qué se decidió**

1. **Mismo campo y misma respuesta.** `POST /alternatives` acepta `drop_order` (con la misma validación que en `/combinations`) y responde `dropped_courses` solo si no está vacío. Sin `drop_order` (ausente, `null` o `[]`) la respuesta es idéntica, byte a byte, a la de antes.
2. **Mismo algoritmo, sin copiarlo.** Se busca primero con todas las materias (alternativas de siempre). Solo si no hay ninguna y la búsqueda terminó, se decide qué quitar con el mismo plan voraz (`PriorityDrop`) y se vuelve a buscar con las que quedan. La parte de "¿caben estos cursos?" (una búsqueda de existencia de una sola combinación) y el presupuesto de tiempo compartido se movieron de `GenerateCombinations` a clases pequeñas de `application` (`DropSearch`, `Deadline`, `Effort`) que usan los dos casos de uso. El solver no se tocó. Después, los pasos que aún estaban repetidos (la búsqueda con todas las materias y la búsqueda con las que quedan) pasaron también a `DropSearch`; cada caso de uso arma su costo, su respuesta y sus métricas.
3. **Las materias inscritas no se quitan.** Un curso cuyo grupo de `selection` está en `enrolled` ya tiene su cupo: quitarlo no tiene sentido. Si aparece en `drop_order`, es un `400 invalid_request`. Para el algoritmo son materias obligatorias.
4. **Qué pasa con la selección.** Un curso quitado que estaba en `selection` simplemente no aparece en las alternativas ni en sus `changes`. `distance` solo cuenta los cursos que se conservan. Como la distancia sigue siendo "cuántos grupos de los que dejó en la selección cambian", no cambia su significado: solo se mide sobre menos cursos. `selection_valid` y `conflicts` siguen describiendo la selección original completa (es la que el estudiante tiene hoy), así que una respuesta con `dropped_courses` casi siempre trae `selection_valid: false`.
5. **Créditos y tiempo**, igual que en `/combinations`: el 422 de `max_credits` sobre la solicitud completa, `min_credits` sobre lo conservado (con `empty_reason` y `dropped_courses` informados), un único presupuesto de tiempo y una sola lectura de la réplica, y una búsqueda vacía que se cortó por tiempo no quita nada.

**Alternativas descartadas.** (a) Un ADR 0021: no hay decisión nueva que registrar, solo una extensión; un ADR aparte obligaría a leer dos documentos para entender una sola idea. (b) Dejar quitar también materias inscritas: el estudiante perdería un cupo que ya tiene sin haberlo pedido. (c) Copiar el algoritmo dentro de `SuggestAlternatives`: dos copias que mantener y que podrían dividirse con el tiempo.

**Cómo se probó.** Pruebas unitarias en `PriorityAlternativesTest` (camino rápido idéntico, quitar, inscritos nunca quitados, búsqueda incompleta, `min_credits`, presupuesto compartido), HTTP en `PriorityAlternativesHttpTest`, y una propiedad jqwik (`PriorityAlternativesPropertiesTest`) que compara el conjunto conservado y la distancia mínima de la primera alternativa con la enumeración exhaustiva. Las mediciones están en [bench/results/prioridad-por-materia.md](../../bench/results/prioridad-por-materia.md#5-prioridad-por-materia-en-alternatives-2026-12-13).
