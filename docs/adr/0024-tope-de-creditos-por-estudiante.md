# 0024. Firmar en el token un tope de créditos por estudiante

- **Estado:** Aceptado
- **Fecha:** 2026-12-28

## Contexto

- El tope de créditos era uno solo por periodo (`max_credits` de las reglas que carga la institución; `0` = sin tope) y
  valía igual para todos.
- En muchas universidades el tope depende del estudiante: programa, promedio, periodo de prueba o una autorización
  especial.
- El motor no guarda datos de estudiantes. Lo que sabe de cada uno llega en el [token firmado](0004-contexto-del-estudiante-en-token-firmado.md).

## Decisión

El token puede llevar un claim **opcional** `max_credits`: un entero de 1 a 500 que **reemplaza** el tope del periodo
para ese estudiante.

- Puede ser mayor o menor que el del periodo, y también aplica si el periodo no tiene tope.
- Ausente o `null`: vale el del periodo, como hasta ahora. Los tokens que ya se emiten siguen sirviendo.
- Cualquier otro valor (0, negativo, mayor que 500, decimal, texto o booleano) rechaza el token con el `401` de
  siempre y el motivo `max_credits_invalido` en el log. Se **falla cerrado**: un error de la institución no deja a
  nadie sin tope. `18.0` y `1e1` también se rechazan, aunque su valor sea entero: es la misma regla que el motor aplica
  a los números enteros del cuerpo.
- Para dejar "sin tope" a un estudiante, la institución manda un número alto (por ejemplo, 500).
- El cuerpo no puede cambiarlo. Con `SCHED_AUTH=jwt`, un `max_credits` en el cuerpo que no coincida con el del token
  (también si el token no lo trae) es un `400`. Con `SCHED_AUTH=none` (solo desarrollo) sale del cuerpo.
- La respuesta mantiene su forma: `max_credits` informa el tope **aplicado**, también en el `422`.
- Nada más cambia: el `422` se sigue verificando sobre la solicitud completa, antes de buscar y aunque haya
  `drop_order`; `min_credits` es independiente.

La regla "el propio o el del periodo" está en un solo lugar del dominio (`EnrollmentRules.maxCreditsFor`).

## Consecuencias

- Los topes distintos por estudiante no requieren cargar datos de estudiantes en el motor ni tocar el contrato gRPC.
- Un cambio de tope se nota cuando la institución emite un token nuevo: el anterior sigue valiendo hasta vencer
  (15 minutos como máximo por defecto, `SCHED_JWT_MAX_TTL_S`).
- El motor solo **sugiere** horarios. Quien decide de verdad si el estudiante puede matricular esos créditos es la
  universidad al inscribir, así que su sistema debe seguir comprobando el tope.
- Se mantienen los créditos como números enteros: no hay medios créditos.

## Alternativas consideradas

- **Cargar el tope de cada estudiante con el catálogo:** metería datos de estudiantes en el motor, que hoy no guarda
  ninguno, y obligaría a sincronizarlos.
- **Un tope por programa en las reglas del periodo:** el motor no conoce el programa del estudiante, y no cubre
  promedios ni autorizaciones individuales.
- **Recibirlo en el cuerpo de la solicitud:** el estudiante podría subirse el tope.
