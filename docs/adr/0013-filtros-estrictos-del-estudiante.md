# 0013. Aplicar filtros estrictos del estudiante (jornada, sede y franjas) antes de buscar

- **Estado:** Aceptado
- **Fecha:** 2026-12-03
- **Relacionado con:** [0006](0006-mejores-combinaciones-con-ramificacion-y-poda.md) (esta decisión implementa
  una parte de su lista de pendientes), [0003](0003-replica-del-catalogo.md) (el catálogo en memoria),
  [0004](0004-contexto-del-estudiante-en-token-firmado.md) (el contexto del estudiante)

## Contexto

El [ADR 0006](0006-mejores-combinaciones-con-ramificacion-y-poda.md) decidió que el estudiante pueda
acotar la búsqueda con **filtros estrictos** (que descartan grupos) además de las preferencias suaves
(`avoid`, que solo ordenan). Dejó pendientes la jornada, las franjas y la sede, y anotó dos problemas:

- Su tabla suponía **jornadas fijas** ("mañana, tarde o noche"). Pero cada institución nombra y
  reparte sus jornadas a su manera (diurna, nocturna, sabatina, dominical…), y no se pueden deducir
  con seguridad solo desde las horas de un grupo.
- El catálogo todavía **no traía la sede** de cada grupo.

Además, el motor devolvía hasta 200 combinaciones por defecto. Un estudiante solo necesita ver unas
pocas, y con 200 resultados el portal tenía que quedarse con las 5 primeras.

Cuando un filtro dejaba a un curso sin ningún grupo, la respuesta era un `200` con `schedules`
vacío y sin ninguna pista de cuál curso o filtro tenía la culpa.

## Decisión

1. **Jornada y sede las informa la institución, por grupo, como texto libre y opcional.** Se agregan
   los campos `shift` (jornada) y `campus` (sede) al `Section` del contrato gRPC. El motor no calcula
   la jornada desde las horas ni conoce una lista fija de nombres. El estudiante (o el portal) envía
   los mismos textos que usa la institución. Ausente se guarda como texto vacío.
2. **Jornada y franjas permitidas son excluyentes ("una a la vez").** Enviar `shifts` y `allowed`
   no vacíos en la misma solicitud es un `400 invalid_request`. La **sede se puede combinar** con cualquiera
   de las dos.
3. **Regla de las franjas permitidas.** `allowed` son las ventanas en que el estudiante *sí* puede
   asistir (mismo formato que `avoid`). Un grupo se acepta solo si **cada una** de sus clases queda
   **entera dentro** de las ventanas. Antes de comparar, las ventanas del mismo día que se tocan o se
   solapan se **unen** (06:00–07:00 y 07:00–08:00 aceptan una clase de 06:00 a 08:00). Un solape
   parcial no basta.
4. **Los textos se comparan sin distinguir mayúsculas ni espacios en los extremos.** Un grupo **sin**
   jornada (o sin sede) **queda fuera** cuando el estudiante filtra por jornada (o por sede): si el
   estudiante pide algo concreto, un grupo que no lo declara no lo cumple.
5. **Los filtros son estrictos y se aplican antes de la búsqueda.** Se descartan los grupos que no los
   cumplen (junto con los que no tienen cupo) y el solver arma, como siempre, solo combinaciones sin
   cruces con los grupos que quedan. `avoid` no cambia: sigue ordenando, y se puede usar junto con
   cualquier filtro.
6. **En `/alternatives`, los grupos ya inscritos (`enrolled`) quedan exentos de los filtros.** El
   estudiante ya los tiene, así que siguen siendo candidatos aunque no cumplan la jornada, la sede o las
   franjas. Un grupo elegido, con cupo pero que no está inscrito y no pasa los filtros, no es candidato:
   el cambio se explica con la razón nueva `filtered`.
7. **La respuesta dice qué cursos se quedaron sin opciones.** Ambos endpoints devuelven
   `courses_without_options`: los cursos pedidos que terminaron sin ningún grupo candidato (por cupo,
   catálogo o filtros). Es un campo nuevo que no rompe a los clientes que ya existen. Cada grupo de la
   respuesta trae también `shift` y `campus` (nulos si no se informaron).
8. **El valor por defecto de `SCHED_MAX_COMBINATIONS` pasa de 200 a 5.** Antes no era razonable porque
   el estudiante no podía acotar nada; ahora puede estrechar el espacio con filtros estrictos y 5
   resultados bastan. Los criterios ordenados del ADR 0006 (huecos, días con clase, cupo) siguen
   pendientes, pero eso no impide el cambio: hoy el criterio de orden es la penalización de `avoid`.
9. **Compatibilidad del contrato.** Los campos nuevos son `optional string shift = 6` y
   `optional string campus = 7` en el mensaje `Section` de protobuf. Son aditivos: una institución que
   no los envía sigue funcionando, y los mensajes viejos que ya están en el historial de NATS se leen
   igual, con jornada y sede vacías. El motor recorta los espacios y rechaza textos de más de 64
   caracteres o con caracteres de control.

## Consecuencias

- El portal puede ofrecer "solo diurna", "solo Sede Norte" o "solo puedo asistir de 6 a 8 y de 18 a
  20" y recibir solo combinaciones que lo cumplen.
- La institución (o el SDK, [ADR 0007](0007-sdk-de-integracion-propio.md)) debe informar jornada y
  sede por grupo para que esos filtros devuelvan algo. Sin ellos los filtros por jornada o sede dejan
  fuera todos los grupos, por la regla 4.
- Cambiar la jornada o la sede de un grupo es un cambio del grupo (`section_upserted`), no solo de cupo.
- Como el filtro de jornada depende de los nombres que usa cada institución, el cliente tiene que
  conocerlos. El cliente web de demostración los pide como texto separado por comas.
- Un filtro muy estricto puede dejar un curso sin grupos: eso no es un error, y
  `courses_without_options` dice cuáles.
- Quedan pendientes los demás filtros del ADR 0006 (mínimo de créditos, días libres, máximo de horas por
  día) y los criterios ordenados.

## Alternativas consideradas

- **Calcular la jornada desde las horas del grupo** (mañana antes de las 12:00, etc.): no coincide con
  cómo cada institución define sus jornadas, y sería una regla escondida dentro del motor.
- **Una lista fija de jornadas en el motor:** obliga a cambiar el motor cuando una institución usa otro
  nombre.
- **Aceptar jornada y franjas a la vez:** la combinación es difícil de explicar al estudiante ("¿y si la
  jornada nocturna no cabe en mis franjas?") y de decidir cuál manda. Se prefirió pedir una a la vez y
  dar un error claro.
- **Aceptar una clase si se solapa con una franja permitida:** dejaría pasar clases que el estudiante no
  puede atender completas. Se exige que quepa entera.
- **Tratar el grupo sin jornada o sin sede como "pasa cualquier filtro":** devolvería grupos que el
  estudiante pidió excluir de forma explícita. Se prefirió la regla estricta.
- **No exentar los grupos inscritos en `/alternatives`:** el motor propondría cambiar un grupo que el
  estudiante ya tiene inscrito solo porque no cumple un filtro que eligió después.

## Nota (2026-12-08): días libres, máximo de minutos por día y mínimo de créditos

Se implementan los tres filtros estrictos que quedaban pendientes en "Consecuencias". Detalle de la API en
[api-http.md](../api-http.md#filtros-del-estudiante); medición en
[bench/results/filtros-estrictos.md](../../bench/results/filtros-estrictos.md).

1. **`free_days`: filtro por grupo.** Un grupo con alguna clase en un día libre no pasa. Se decide en
   `StudentFilters.admits`, antes de buscar, igual que la sede. Usa los mismos nombres de día que las ventanas
   (`monday` ... `sunday`), no abreviaturas.
2. **`max_daily_minutes`: restricción entre cursos, comprobada por el solver.** Se pide en **minutos** (como
   `start_minute`), de 1 a 1440. Cada clase cuenta en el día en que empieza (la misma regla de los criterios).
   Un grupo que él solo ya pasa el tope se descarta antes de buscar (`admits`). El resto lo hacen
   `ForwardCheckingSolver` y `RankedSearch` de forma incremental (`DailyLimit`): al elegir un grupo se suman sus
   minutos por día en arreglos reservados por nivel (sin asignar memoria en el bucle), se rechaza el que pasa el
   tope y, como *forward checking*, se quitan de los dominios de los cursos que faltan los grupos que ya no caben;
   además se falla si lo **menos** que aportarán entre todos los cursos restantes ya pasa el tope en algún día. El
   oráculo `BacktrackingSolver` lo comprueba con la definición directa (suma por día de cada combinación).
   `Problem` recibe el tope en `maxDayMinutes` (0 = sin tope). Sin el filtro no se crea nada de esto y la búsqueda
   es la de antes, nodo por nodo. Aplica también a los grupos inscritos de `/alternatives`: es una propiedad de la
   combinación, no de un grupo.
3. **`min_credits`: se decide una vez, no en la búsqueda.** Toda combinación incluye **todos** los cursos pedidos
   (si a uno no le queda ningún grupo, no hay combinaciones; el solver nunca omite cursos), así que sus créditos
   son siempre los de `total_credits`. Por eso el filtro compara esa suma con el mínimo antes de buscar y, si no
   se alcanza, responde `200` vacío con `"empty_reason": "min_credits_not_met"`, sin leer grupos ni buscar. El
   campo `empty_reason` solo aparece en ese caso (el JSON sin los filtros nuevos es idéntico al de antes); se
   prefirió a mezclarlo con `courses_without_options`, que significa "este curso no tiene grupos". Si el total
   también supera el tope del periodo, manda el `422` de siempre. Si algún día la combinación pudiera omitir
   cursos, el mínimo pasaría a ser una restricción con cota en la búsqueda.
4. **Compatibilidad.** Sin los filtros nuevos la respuesta es idéntica byte a byte (volcado sha256 de ~34.755
   respuestas por escenario, sin cambios) y el costo es el mismo.

Alternativas descartadas: pedir `max_daily_hours` (las horas decimales invitan a errores de redondeo y el resto
de la API habla en minutos; el cliente web sí pregunta en horas y convierte); filtrar el máximo por día solo por
grupo (dejaría pasar combinaciones que juntas lo superan).

## Nota de revisión (2026-12-30)

Con grupos que duran solo parte del periodo ([ADR 0025](0025-grupos-con-fechas.md)), el máximo de minutos por día se cumple en cada tramo:
dos grupos que no coinciden en fechas no se suman.
