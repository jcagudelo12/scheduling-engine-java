# 0021. Probar el mínimo de días desde la raíz y buscar conjunto de días por conjunto de días

- **Estado:** Aceptado
- **Fecha:** 2026-12-13
- **Relacionado con:** [0006](0006-mejores-combinaciones-con-ramificacion-y-poda.md) (ramificación y poda y criterios de orden),
  [0009](0009-tiempo-maximo-de-la-busqueda.md) (tiempo máximo de la búsqueda), [0013](0013-filtros-estrictos-del-estudiante.md) (tope de minutos por día),
  [0017](0017-probar-que-no-hay-menos-dias-para-podar-los-criterios.md) (la prueba de "menos días" dentro de cada nodo),
  [0019](0019-orden-por-defecto-mas-cupo-primero.md) (orden por defecto)

## Contexto

- Después del [ADR 0017](0017-probar-que-no-hay-menos-dias-para-podar-los-criterios.md) quedaban búsquedas que llegaban al tiempo máximo (150 ms) con `complete=false`.
  Se midieron de nuevo (catálogo real, 34.755 solicitudes por escenario; detalle en [`busquedas-completas.md`](../../bench/results/busquedas-completas.md), sección del 2026-12-13):
  - **Con el orden por defecto (`seats`, ADR 0019) casi no hay**: 1 en el real, 0 en jornada y sede, 0 en el sintético. El caso real de producción ya está resuelto.
  - Las que quedan son de estudiantes que **eligen criterios con `days` primero y un tope de minutos por día**: con `days,gaps,avoid` + 4 h, 217 en el real (0,6 %) y 88 en jornada y sede; con 6 h, 49 y 18.
- Todas esas búsquedas ya tienen las 5 combinaciones en los primeros ~12 nodos; el tiempo se va en **demostrar que no hay nada mejor**. Mirando la forma de la respuesta (por ejemplo `[6, 0, 0]`: seis días, ningún hueco, ninguna
  penalización) lo que cuesta es probar que **ninguna combinación usa cinco días o menos**. La prueba del ADR 0017 se hace en cada nodo, con una sola pasada de soporte, y en estos casos no alcanza: se exploran cientos de miles de nodos
  de los niveles intermedios para llegar a una conclusión que es **global** (el mínimo de días del problema entero).
- Cuando terminan (con 5 s o 60 s), la respuesta con tiempo de 150 ms era **igual a la completa en el 72 %** de los casos (157 de 217): en el 28 % restante lo que se devolvía era peor.

## Decisión

Con los días como **primer criterio**, con la poda de la cola activa (la de siempre: 200 nodos seguidos sin guardar nada y 64 candidatos o más) y con la lista de 5 llena, `RankedSearch`:

1. **Prueba, desde la raíz, que ninguna combinación usa menos días que la peor guardada** (`proveDaysFloor`). Sea `w` los días de la peor. Para cada conjunto de `w - 1` días de los que alguna clase usa se deja, en cada curso, solo
   los grupos que caben dentro del conjunto y se busca (verificación hacia adelante, con el tope diario) una combinación completa. Si ninguno de los conjuntos tiene una, todo el problema usa al menos `w` días. Es una búsqueda aparte: no toca el estado de la principal.
2. **Si lo prueba, sigue por conjuntos de días** (`searchByDaySets`): conserva las 5 que ya tenía y recorre, uno por uno, los conjuntos de `w` días, con los dominios de cada curso reducidos a los grupos que caben en el conjunto
   (los de más grupos primero), con el criterio de días ya empatado con la peor. Una combinación con `w` días cae en un solo conjunto; las de más días no pueden mejorar a la peor; las de menos no existen. Si una combinación
   ya estaba entre las 5, se descarta al volver a hallarla (y cuenta como "guardada" para la poda de grupos equivalentes: ver el comentario en `RankedSearch.record`).
3. Si no lo prueba (existe un conjunto de `w - 1` días con solución), no cambia nada: la búsqueda sigue como antes y la prueba se vuelve a intentar solo si la peor mejora (cambia `w`).

No cambia el conjunto ni el orden de las respuestas: la búsqueda por conjuntos recorre exactamente las combinaciones que podían entrar, y el desempate es el mismo (vector de criterios y luego ids).
Con otro primer criterio (`seats`, `gaps`, `avoid`, `campus_changes`) esta ruta nunca se activa.

## Consecuencias

- **Real, 150 ms, `days,gaps,avoid`:** incompletas con 4 h de 217 a 3 (0,6 % a 0,01 %); con 6 h de 49 a 14. Jornada y sede: de 88 a 4 y de 18 a 4. Tiempo medio por solicitud de 3,2 a 1,1 ms
  (4 h) y p99 de 95,8 a 10,0 ms; con 6 h, de 1,5 a 1,1 ms y p99 de 16,9 a 8,8 ms. Con `days,avoid` + 5 h (otra configuración difícil): de 673 a 525.
- **Sin cambio** donde la ruta no se activa: el orden por defecto (`seats`), `gaps`, sin criterios y el sintético (nodos idénticos, tiempos dentro del ruido). Los sha256 de los volcados de siempre se mantienen.
- **Verificación de exactitud:** la búsqueda por conjuntos de días es igual a la enumeración exhaustiva (`BacktrackingSolver`) en 4.000 casos aleatorios con días primero y a la búsqueda sin podas en 3.000 más; una prueba comprueba que la ruta
  se usa en una parte apreciable de esos casos. Se rompió a propósito y las pruebas lo detectaron: conjuntos de `w - 2` días en la prueba, conjuntos de `w - 1` días en la búsqueda, y descartar la combinación repetida sin contarla como guardada (esto último lo vio primero la comparación contra la base). En el catálogo real, 13 variantes de criterios y filtros (días primero, días con `avoid`, con `seats`, con huecos, con sábado libre, con créditos mínimos, con prioridad por materia) dieron **0 respuestas distintas** a las de antes
  en todas las solicitudes que ambas terminan (451.364), y las que antes no terminaban y ahora sí coinciden con la base dejada correr más tiempo (ver `busquedas-completas.md`).
- **Se vuelve más difícil:** `RankedSearch` tiene otra ruta (una búsqueda aparte y un reinicio por conjuntos de días); la búsqueda de la prueba no cuenta en los nodos que se reportan (en esas búsquedas el campo de nodos es menor que el trabajo real).
- **Pendiente:** donde el estudiante pide `days` primero y la respuesta óptima exige demostrar muchas combinaciones de huecos o `avoid` (por ejemplo `[5, 120, 0]` con 6 h), aún hacen falta entre 0,15 s y 2,2 s; quedan 25 búsquedas de 138.780 (0,02 %) con `days,gaps,avoid` y tope diario. La prueba por
  conjunto es una búsqueda con verificación hacia adelante; con `days,avoid` y tope de 5 h su costo es parecido al de la búsqueda de antes.

## Alternativas consideradas

- **Filtrar los dominios por el primer criterio mientras se busca** (quitar los grupos que ya no pueden entrar con los días o el cupo de la peor): exacto, pero sin efecto medible (mismos nodos) porque la prueba del ADR 0017 ya los descartaba.
- **Una cota de huecos "por curso"** (un curso solo aporta un grupo, que reduce el hueco de cada día a lo sumo `min(hueco, minutos del grupo)`), en el nodo y antes de crear el hijo: exacta, sin efecto (mismos nodos): lo que queda no es un problema de la cota de huecos
  sino de combinaciones que solo se descartan al final.
- **Dejar de lado los ids** (sin desempatar, solo para medir): los nodos no cambian; las búsquedas que no terminan no son un problema de empates.
- **Reiniciar con la lista vacía en la búsqueda por conjuntos** (primera versión): con `days,avoid` + 5 h, 3 búsquedas pasaron de 0,1 s a más de 1 s porque el primer conjunto recorrido no daba buenas respuestas y no había con qué podar; por eso se conservan las 5 ya halladas.
- **Pasada de soporte en la prueba de la raíz:** mismos nodos que la verificación hacia adelante sola, más tiempo por nodo.
