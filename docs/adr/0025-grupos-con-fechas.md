# 0025. Aceptar grupos que duran solo parte del periodo, con fecha de inicio y de fin

- **Estado:** Aceptado
- **Fecha:** 2026-12-30
- **Relacionado con:** [0022](0022-grupos-sin-horario.md) (grupos sin horario), [0006](0006-mejores-combinaciones-con-ramificacion-y-poda.md)
  (criterios de orden), [0013](0013-filtros-estrictos-del-estudiante.md) (filtros estrictos y tope diario)

## Contexto

- Hasta ahora el motor suponía que todo grupo dura todo el periodo (el semestre).
- Hay asignaturas de medio semestre y módulos seguidos de cinco semanas. Dos de ellas pueden usar el mismo salón y la misma hora, una
  después de la otra, y un estudiante puede matricular las dos. El motor las veía como un cruce y no las ofrecía juntas.

## Decisión

Un grupo puede traer **fecha de inicio y de fin**, las dos incluidas (`start_date` y `end_date`, formato `AAAA-MM-DD`). Van las dos o
ninguna, y el inicio no puede ser posterior al fin. **Sin fechas, el grupo dura todo el periodo**, como siempre.

Las reglas:

1. **Cruce.** Dos grupos se cruzan solo si dos de sus [franjas](../glosario.md#dominio) se solapan en día y hora **y** hay una fecha común
   a los dos que cae en ese día de la semana. Si una mitad termina el mismo lunes en que empieza la otra, solo chocan las clases de lunes.
   Un grupo sin fechas está vigente todos los días: contra uno con fechas, cuentan los días de la semana que hay en las fechas del
   segundo. Una franja en un día de la semana que las fechas de su grupo no tienen nunca ocurre: no cruza ni cuenta en nada.
2. **Tramos.** Las fechas parten el periodo en tramos en los que no cambia qué grupos están vigentes. En cada tramo cuentan solo los días
   de la semana que de verdad contiene (un tramo que es un único domingo no tiene lunes).
3. **Tope diario** (`max_daily_minutes`): se cumple en todos los tramos. Dos grupos que no coinciden en fechas no se suman.
4. **Huecos y cambios de sede** (`gaps`, `campus_changes`): vale el **peor tramo**, es decir, el máximo entre los tramos de la suma
   semanal del tramo. Con un solo tramo es exactamente lo de antes.
5. **Días** (`days`): los días distintos de la semana con clase en todo el periodo.
6. Créditos, `avoid`, `allowed`, `free_days`, jornada, sede y cupo no cambian: son semanales y para todo el periodo.
7. **Hasta dónde llega el periodo** (solo para huecos y cambios de sede): del menor inicio al mayor fin de los grupos con fechas de **todo
   el catálogo**, no solo de los que pidió el estudiante. Así el valor de una combinación no depende de qué otras materias pidió. Fuera
   de ese rango no se inventan tramos.
   Si **ningún grupo candidato de la solicitud tiene fechas**, no hay tramos: se resuelve con la semana completa, sin mirar el periodo del
   catálogo (un taller de tres días que nadie pide no cambia nada).

Cómo está hecho:

- `domain`: `DateRange` (el rango) y `Section.dates()`. `Catalog.datedPeriod()` guarda el periodo y solo se recalcula cuando entra o sale
  un grupo con fechas, no con los cambios de cupo.
- `solver`: `Problem.period` lo recibe de los casos de uso. Los tramos (`Segments`) se calculan una vez por solicitud. Si no hay nada que
  distinguir (ningún candidato con fechas), no se crean y la búsqueda hace exactamente lo de antes.
- `BacktrackingSolver`, la [línea de referencia](0013-filtros-estrictos-del-estudiante.md), aplica las reglas recorriendo el periodo fecha
  por fecha, sin ninguno de los atajos del buscador rápido; las pruebas comparan los dos.

### Por qué las cotas siguen sirviendo

El buscador rápido descarta una rama cuando ni en el mejor caso puede superar lo que ya tiene. Ese "mejor caso" (la cota) nunca puede ser
peor que la realidad:

- **Huecos y cambios de sede.** Cada tramo de la solicitud (los de todos los grupos candidatos) cabe dentro de un tramo de cualquier
  combinación, con los mismos grupos de ella y los mismos días o menos. Por eso el peor tramo de la solicitud es una cota inferior, y
  dentro de cada tramo valen las cotas de una semana. En una combinación completa se calcula el valor exacto, uniendo los tramos seguidos en
  que sus grupos no cambian. Para acotar no se puede descartar un tramo por ser "parte" de otro: quitar una clase del medio agranda el hueco.
- **Tope diario.** Se lleva un tope por cada conjunto de grupos vigentes (`SegmentDailyLimit`), cada uno con las cotas de siempre sobre sus
  grupos. Aquí sí se descartan los conjuntos contenidos en otro: en el grande se suma al menos lo mismo.
- **Grupos equivalentes.** Ahora además deben tener las mismas fechas.
- **Días, `avoid` y cupo** no dependen de las fechas; las pruebas de días mínimos siguen igual.

No hubo que desactivar ningún atajo.

## Consecuencias

- El caso sin fechas, el normal, recorre lo mismo que antes y responde lo mismo.
- Con grupos de fechas distintas hay menos cruces, así que hay más combinaciones posibles. Cada nodo de la búsqueda cuesta algo más cuando
  se ordena por huecos o cambios de sede, o se pide tope diario, porque se lleva la cuenta por tramo.
- La API añade `start_date` y `end_date` solo a los grupos que las tienen; sin ellas, la respuesta es idéntica.
- **Límite: las semanas alternas** (una clase cada quince días) no se pueden expresar. Un grupo así hay que enviarlo como semanal, y el
  motor puede ver un cruce donde no lo hay.
- **Límite: periodo según los grupos con fechas.** Solo cuando la solicitud tiene algún candidato con fechas: si todos los grupos con fechas
  del catálogo caen en una parte del semestre (por ejemplo, una sola semana intensiva), los huecos y los cambios de sede se miden dentro de
  esa parte. Lo que pasa fuera no se cuenta, y si esa parte no tiene algún día de la semana (un sábado), ese día no suma. Cruces y tope
  diario no tienen este límite.
- **Límite: festivos y recesos** no se tienen en cuenta: un rango se entiende como fechas seguidas.
- La página de demostración no tiene filtro de fechas; muestra las fechas de cada grupo y pinta lado a lado los que comparten hora.

## Alternativas consideradas

- **Marcar "primera mitad" o "segunda mitad":** simple, pero no sirve para módulos de cinco semanas ni para periodos que no se parten en dos.
- **Una máscara de semanas** (un bit por semana del periodo): permitiría semanas alternas, pero obliga a ponerse de acuerdo en qué es la
  semana 1 y una universidad normalmente guarda fechas, no números de semana.
- **Fechas en cada franja** en lugar de en el grupo: cubriría grupos que cambian de horario a mitad del periodo, a cambio de un contrato y un
  cálculo de tramos más complicados. Hoy ese caso se puede expresar poco, y no se pidió.
- **Sumar los tramos o promediarlos** en huecos y cambios de sede: cambiaría las cifras de hoy según la duración de cada tramo. El peor tramo
  se explica en una frase y con un solo tramo no cambia nada.
