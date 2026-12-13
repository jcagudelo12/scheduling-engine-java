# 0019. Ordenar por "más cupo primero" cuando el estudiante no elige criterios, y marcar los grupos casi llenos

- **Estado:** Aceptado
- **Fecha:** 2026-12-13
- **Relacionado con:** [0006](0006-mejores-combinaciones-con-ramificacion-y-poda.md#nota-2026-12-08-criterios-ordenados-del-estudiante) (los criterios de orden y `seats`), [0014](0014-universidad-simulada-y-sdk.md) (el SDK; ver su nota del 2026-12-13), [0011](0011-repartir-la-demanda-entre-grupos.md) (el temor de que todos corran al mismo grupo)

## Contexto

En la prueba de día de matrícula con 8.000 estudiantes ([bench/results/dia-de-matricula.md](../../bench/results/dia-de-matricula.md), sección "Sugerencias viejas", 2026-12-13) una cuarta parte de los `sin_cupo` (24 %, con el SDK en su intervalo adaptable) eran **sugerencias viejas**: el motor ofrecía un grupo que la universidad ya había llenado, porque el cambio de cupo todavía iba de camino. Casi todas eran combinaciones cuyo grupo más escaso tenía **2 cupos o menos** según el motor (73 % con 2 o menos, 97 % con 5 o menos).

Sin `criteria`, el motor ordenaba solo por la penalización de `avoid` y, entre empates, por el orden interno de búsqueda: en la práctica por ids de grupo. Eso empuja a todos los estudiantes al mismo grupo "de menor id", que es justo el que primero se llena.

El criterio `seats` ("más cupo": gana la combinación cuyo grupo más escaso tiene más cupo) ya existía y el motor lo soporta; solo había que decidir si usarlo cuando el estudiante no elige nada. El experimento `DM_FORZAR_CRITERIOS=seats` (los estudiantes sin criterios piden `["seats"]`) lo respondió, comparado con el mismo SDK:

| | sin cambio | con "más cupo primero" |
|---|---:|---:|
| Sugerencias viejas | 1.798 | 458 (**−75 %**) |
| `sin_cupo` | 7.463 | 2.533 (**−66 %**) |
| Intentos por estudiante | 1,99 | 1,34 (**−33 %**) |
| CPU de PostgreSQL / API (media) | 57 / 69 % | 39 / 50 % (**−31 / −27 %**) |
| Éxito de los estudiantes | 54,5 % | 54,0 % (sin pérdida) |

## Decisión

1. **Sin `criteria` en la solicitud, `/combinations` y `/alternatives` ordenan por `seats`** ("más cupo primero"). En `/alternatives` va después de la distancia a la selección, que siempre manda.
2. **Es configurable:** `SCHED_DEFAULT_CRITERIA` (nombres de criterio separados por coma; por defecto `seats`). **Vacío restaura el orden anterior** (solo la penalización de `avoid`). Un nombre desconocido o repetido impide arrancar. Así los volcados de respuestas anteriores siguen siendo reproducibles y cada institución puede apagarlo.
3. **Un `criteria` explícito siempre gana.** Ausente o `null` = el valor por defecto; `[]` = "ninguno" explícito (el orden anterior).
4. **Lo que el estudiante dijo expresamente pesa más que el valor por defecto:** si la solicitud trae `avoid` y no trae `criteria`, el orden es `avoid` y luego `seats`. Sin esto, "más cupo primero" ignoraría la penalización de `avoid`, que antes sí ordenaba (el criterio `seats` solo, sin `avoid`, no la cuenta).
5. **No se agrega `scores` cuando el orden viene del valor por defecto:** el cliente no pidió criterios, así que el cuerpo mantiene su forma de siempre.
6. **Se marca cada grupo de la respuesta con su cupo:** `seats_left` (el cupo que el motor sabía que le quedaba) y `almost_full` (`true` si es `SCHED_ALMOST_FULL_SEATS` o menos; por defecto **2**, de la medición: el 88 % de las sugerencias viejas eran de combinaciones con 2 cupos o menos). Se calcula **después** de la búsqueda, de los grupos devueltos y con el mismo catálogo con que se buscó; no toca el solver. Se omite en los grupos que el estudiante ya tiene inscritos (el cupo que falta es el suyo). Es aditivo: los clientes que no los conocen no cambian.
7. **El calentamiento de la JVM usa los mismos valores por defecto** que las solicitudes: calienta la ruta de búsqueda que de verdad se usa. `SearchEffort` acepta `DEFAULT_CRITERIA` (igual que `SCHED_DEFAULT_CRITERIA`; sin definir, el orden anterior) para medir y volcar ambos órdenes.
8. **El cliente web** dice cuál es el orden por defecto y muestra "quedan N cupos" y "casi lleno".

## Consecuencias

- **Costo por solicitud** (`SearchEffort`, catálogo real del ITM, 150 ms, 3 pasadas, una JVM a la vez; ver la sección del 2026-12-13 de [dia-de-matricula.md](../../bench/results/dia-de-matricula.md)): el solver pasa de ~17,7 µs a ~133 µs de media (p99 de 69 a 985 µs) y la solicitud completa de ~28 µs a ~150 µs (p99 de 114 µs a 1,03 ms), porque `seats` usa la búsqueda con criterios (`RankedSearch`): ~11 veces los nodos medios. Sigue **bajo el milisegundo en la media**; en la prueba de punta a punta casi no se ve. Una solicitud de 34.349 llega al tope de 150 ms (`complete=false`), como ya pasaba con `seats` pedido a mano. Leer los cupos para marcar los grupos suma ~5 µs por solicitud cuando no se ordena por cupo.
- El orden por defecto **cambia las respuestas** de las solicitudes sin `criteria`: las mismas combinaciones posibles, otro orden (y puede cambiar cuáles entran en las 5). Quien necesite el orden anterior pone `SCHED_DEFAULT_CRITERIA=` o envía `"criteria": []`. Los tres volcados de referencia sin criterios (sintético, real, jornada y sede) dan los mismos sha256 de siempre con el valor vacío; con `seats` se registran sha256 nuevos (ver la sección del 2026-12-13).
- Pruebas que codificaban el orden anterior en el servidor, el gateway y las integrales **no cambiaron**: los constructores de los controladores sin `QueryDefaults` conservan el orden anterior (ninguna prueba del gateway lo daba por supuesto del motor completo); el orden nuevo tiene sus pruebas propias (`DefaultCriteriaHttpTest`).
- **Efecto medido de punta a punta** (8.000 estudiantes, todos los valores por defecto, con el piso de 200 ms y el envío en ventana del SDK; una corrida por columna): sugerencias viejas de 1.798 (24,1 %) a 121 (6,9 %), `sin_cupo` de 7.463 a 1.755, intentos por estudiante de 1,99 a 1,22, CPU de PostgreSQL de 57 a 41 % y de la API de 69 a 49 %, con el mismo éxito (54,5 % y 53,9 %). Solo el orden por defecto (con el SDK en 200 ms de piso) ya daba 248 viejas y 2.036 `sin_cupo`: el resto es del envío en ventana. Latencia de `/combinations` en el servidor: 0,87 a 0,96 ms de media; el cliente ve lo mismo (2 / 3 / 5 ms). Tabla completa en [dia-de-matricula.md](../../bench/results/dia-de-matricula.md#orden-por-defecto-más-cupo-primero-piso-de-200-ms-y-envío-en-ventana-2026-12-13).
- El éxito no sube con 8.000 (el límite son los cupos de las asignaturas populares): lo que baja es el trabajo inútil (intentos, `sin_cupo`, CPU de la base). Con 5.000 sube de 75,4 a 79,2 %.
- `almost_full` es solo una señal para el cliente: no reordena ni descarta.

## Alternativas consideradas

- **Penalizar solo las combinaciones con cupo ≤ N o apartar los grupos casi llenos antes de buscar** (achicaría el espacio de búsqueda en lugar de agrandar su costo). No se midió; `seats` completo sí, con el resultado de arriba y un costo por debajo del milisegundo. Queda como optimización posible si el costo de `RankedSearch` llegara a importar.
- **Reordenar solo las 5 combinaciones que ya se devuelven:** no basta. En la medición, en el 27 % de las listas la primera tenía 2 cupos o menos, pero casi nunca había otra combinación con más cupo entre las 5 (comparten el mismo grupo agotándose).
- **Que el cliente avise qué grupos ya vio llenos:** cubre otro tipo de sugerencia vieja (los reintentos con un grupo ya visto lleno) y con esto y el piso de 200 ms del SDK pesa poco; se deja anotado.
- **Un valor por defecto fijo en el código:** descartado; la configuración permite reproducir los volcados anteriores y desactivarlo sin recompilar.
