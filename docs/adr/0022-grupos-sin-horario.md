# 0022. Aceptar grupos sin horario fijo, marcados de forma explícita por la universidad

- **Estado:** Aceptado
- **Fecha:** 2026-12-27
- **Relacionado con:** [0013](0013-filtros-estrictos-del-estudiante.md) (filtros estrictos del estudiante),
  [0006](0006-mejores-combinaciones-con-ramificacion-y-poda.md) (criterios de orden), [0016](0016-sdk-para-cualquier-base-sql.md) (el SDK y sus vistas)

## Contexto

- Hay grupos sin franjas semanales, como los **virtuales asincrónicos**: el estudiante los cursa cuando quiere.
- El motor ya aceptaba por [gRPC](../conceptos-base.md#grpc-y-protocol-buffers) un grupo con `slots` vacío, pero sin pruebas. Además, los filtros eran
  incoherentes con él: pasaba las franjas permitidas, los días libres y el tope diario (no tiene clases que revisar), y en cambio los filtros de jornada y
  sede lo descartaban si no declaraba ese dato.
- El SDK descartaba estos grupos: en una base de datos, "no tiene franjas" puede querer decir "es virtual" o "todavía no se cargó el horario",
  y solo la universidad sabe cuál.

## Decisión

- La universidad marca el grupo de forma explícita con la columna `no_schedule` (`0` o `1`) de la vista de grupos que lee el SDK. La columna es
  opcional: si la vista no la tiene, vale `0`.
  - Sin marca y sin franjas, el grupo se descarta con un aviso, como antes.
  - Con marca y sin franjas, se envía al motor con `slots` vacío.
  - Con marca **y** con franjas, los datos se contradicen: se descarta con un aviso.
- El contrato gRPC no cambia: `slots` vacío significa "sin horario fijo".
- En los filtros del estudiante, un grupo sin franjas:
  - pasa las franjas permitidas, los días libres y el tope diario (no ocupa tiempo);
  - pasa el filtro de jornada si no declara jornada, y el de sede si no declara sede; si los declara (por ejemplo, la sede "Virtual"), deben estar en
    la lista pedida.
- Los grupos con franjas se filtran igual que antes.

## Consecuencias

- Un grupo sin horario no se cruza con ningún otro. Aporta 0 días y 0 huecos, no cuenta en los cambios de sede ni en el tope diario, y ninguna de sus
  franjas cae en las que el estudiante quiere evitar. Por eso, con `days` como primer criterio, las combinaciones que lo usan quedan arriba.
- El cupo sigue contando igual que en cualquier grupo.
- El estudiante todavía no tiene un filtro propio para pedir o evitar los virtuales. Puede lograrlo en parte si la universidad les pone la sede
  "Virtual": al filtrar por las sedes que acepta, incluye o deja fuera "Virtual". Sin sede, el filtro de sede no los afecta.
- Un cliente propio que hable gRPC debe mandar `slots` vacío solo a propósito: el motor no puede saber si el horario faltó.
- La página de demostración dice "sin horario fijo" y avisa que ese grupo no se pinta en el calendario.

## Alternativas consideradas

- **Tratar toda ausencia de franjas como virtual:** no pide cambios a la universidad, pero un horario sin cargar se ofrecería como si no ocupara tiempo y
  el estudiante podría matricular un grupo que luego se cruza.
- **Inventar una franja ficticia** (por ejemplo, el domingo de madrugada): crea cruces falsos entre virtuales, suma días y minutos, y se vería en el
  calendario.
- **Agregar un campo de modalidad al contrato gRPC:** permitiría un filtro propio, pero cambia el contrato, el SDK y la API para un dato que hoy no
  cambia ningún cálculo. Se puede agregar después sin romper lo que hay.
