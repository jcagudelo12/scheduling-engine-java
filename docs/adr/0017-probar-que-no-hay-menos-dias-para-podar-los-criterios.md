# 0017. Podar la cola de los criterios probando que ninguna combinación usa menos días

- **Estado:** Aceptado
- **Fecha:** 2026-12-10
- **Relacionado con:** [0006](0006-mejores-combinaciones-con-ramificacion-y-poda.md) (ramificación y poda y criterios de orden),
  [0009](0009-tiempo-maximo-de-la-busqueda.md) (tiempo máximo de la búsqueda), [0013](0013-filtros-estrictos-del-estudiante.md) (tope de minutos por día)

## Contexto

- Con criterios de orden (`days`, `gaps`, `avoid`...) el motor compara las combinaciones con un **vector** (un número por criterio) en orden lexicográfico:
  primero manda el primer criterio, y solo si empatan, el segundo, y así. Un nodo de la búsqueda se descarta cuando **su mejor vector posible** (una cota por
  criterio) no mejora a la peor de las 5 combinaciones guardadas.
- El diagnóstico anterior ([`cola-de-busqueda.md`](../../bench/results/cola-de-busqueda.md)) decía que la cola larga de `days,gaps,avoid` con tope diario estrecho
  era de **empates por ids** entre millones de combinaciones. Medido de nuevo, no es eso: los nodos que empatan en todo y se deciden por ids son alrededor del 1 %
  (y esa poda ya existía). El problema es otro: **la comparación lexicográfica se detiene en el primer criterio donde la cota queda por debajo de la peor**. La cota
  de días (la de siempre: "el curso con menos días") casi nunca llega al valor de la peor (por ejemplo 6), porque ignora los cruces entre cursos y el tope diario.
  Mientras no llegue, la cota de huecos o de `avoid` **no se mira**, aunque diga que ninguna combinación del nodo puede ser mejor. Medido: si se ignora ese primer paso (a propósito,
  dando respuestas incorrectas, solo para medir), los nodos bajan unas 100 veces.
- Con `days,gaps,avoid` y un tope de 4 h, 821 de 34.349 búsquedas del catálogo real (2,4 %) llegaban al tiempo máximo de 150 ms con `complete=false`; con 6 h, 557 (1,6 %).

## Decisión

Con la poda de la cola activa (ya existente: tras 200 nodos seguidos sin guardar nada y con 64 candidatos o más), cuando la cota de días de un nodo queda por debajo de la de la peor:

1. Se prueba que **ninguna combinación del nodo usa menos días** que la peor (`RankedSearch.noDaysBelow`): por curso restante, los grupos que caben en un día menos con los ya elegidos y en el tope diario
   (con lo menos que aportan los demás cursos), y cada uno con un grupo compatible en cada otro curso (una pasada de soporte). Si algún curso se queda sin grupos, la prueba tiene éxito.
2. Con esa prueba, los días **empatan** con la peor, y entonces las cotas de lo que sigue (huecos, `avoid`, ids) deciden la poda como siempre. El nodo se corta solo si, además, ninguna de
   esas cotas deja empatar o mejorar.
3. Lo mismo se hace **antes de crear cada hijo** (`childNoDaysBelow`), partiendo de los conjuntos que dejó la prueba del padre (contienen a los del hijo), para no pagar el hijo entero (filtrar dominios, recorrerlos).
4. La cota de huecos no cuenta más minutos por día de los que caben en lo que queda del tope diario (`fillAt`).

No cambia el orden de exploración ni la decisión de ramificar por ids (`nodeTied` sigue usando la cota sin la prueba), así que las respuestas de toda búsqueda que termina son las mismas.

## Consecuencias

- **Real, 150 ms:** incompletas con `days,gaps,avoid` + 4 h de 821 a 221 (2,4 % a 0,6 %); con 6 h de 557 a 54 (1,6 % a 0,16 %); jornada y sede de 297 a 89 y de 184 a 19. Sin criterios, o con criterios sin tope diario,
  los nodos y los tiempos no cambian (la poda solo se activa en la cola). Medidas y evidencia byte a byte: [`busquedas-completas.md`](../../bench/results/busquedas-completas.md).
- **Se vuelve más difícil:** `RankedSearch` tiene más piezas que razonar (dos conjuntos por nivel, una prueba por nodo y otra por hijo). Es correcta porque cada paso solo descarta lo que ninguna
  combinación del nodo puede usar; las pruebas aleatorias lo comparan con la enumeración completa y con la misma búsqueda sin podas.
- **Pendiente:** aún quedan 221 búsquedas (0,6 %) que llegan a 150 ms con 4 h; la prueba de "menos días" es de una pasada de soporte, y el costo por hijo (~5 us) es ahora lo que domina.
  Los criterios que no son días (huecos o `avoid` como primer criterio) no tienen una prueba equivalente.

## Alternativas consideradas

- **Podar por ids con `>=` en vez de `>` (empates):** ya existía (`prunable` compara con el menor id posible de cada curso, y los nodos con todo empatado se ramifican por ids). Los nodos con todo empatado son alrededor del 1 %.
- **Cambiar el orden de los valores para hallar buenas soluciones antes:** no se probó. La lista de 5 se llena en unos 12 nodos y el diagnóstico no apunta a la peor, sino a la cota; además cambiar el orden
  obliga a reprobar el desempate por ids.
- **Una cota de huecos más justa** (solo los minutos dentro del rango del día, o los mínimos del dominio actual): los nodos no cambiaron o bajaron 13 % con más tiempo por nodo; descartadas.
- **Una cota de días por conjuntos alcanzables, sin mirar cruces:** nunca llegó al valor de la peor en 280.000 comprobaciones; no ayuda. Hacen falta los cruces y el tope diario.

## Nota (2026-12-13)

Lo que quedaba pendiente (la prueba por nodo es de una sola pasada) se resolvió en el [ADR 0021](0021-probar-el-minimo-de-dias-y-buscar-por-conjuntos-de-dias.md): con `days` primero se prueba una vez, desde la raíz, que
ninguna combinación usa menos días que la peor, y se busca conjunto de días por conjunto de días. Las incompletas con `days,gaps,avoid` + 4 h bajaron de 217 a 3 en el real.
