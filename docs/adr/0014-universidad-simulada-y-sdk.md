# 0014. Construir una universidad simulada y desarrollar el SDK contra ella

- **Estado:** Aceptado
- **Fecha:** 2026-12-03
- **Complementa:** [0007](0007-sdk-de-integracion-propio.md) (el SDK; aquí se decide su lenguaje y contra qué se prueba), [0002](0002-roles-de-la-institucion.md)

## Contexto

- No tenemos acceso a la base de datos académica de una universidad real. El [SDK del ADR 0007](0007-sdk-de-integracion-propio.md)
  **lee esa base periódicamente** y empuja al motor la carga completa y los cambios; sin una base que
  leer no se puede construir ni probar.
- Hoy la demo y el [laboratorio](0012-laboratorio-de-pruebas.md) cargan **un JSON estático una sola
  vez**: nunca cambia un cupo, no hay inscripciones que lo hagan cambiar ni tokens firmados "por una
  institución" que se parezcan a los reales. No ejercita la parte difícil del SDK (detectar cambios).
- El motor no debe saber nada de la universidad ([ADR 0002](0002-roles-de-la-institucion.md)): recibe
  datos por gRPC y verifica tokens ([ADR 0004](0004-contexto-del-estudiante-en-token-firmado.md)). La
  universidad simulada debe comportarse igual: **no sabe que el motor existe**.
- El [ADR 0010](0010-deteccion-de-cambios-en-el-sdk.md) (cómo detectar cambios) sigue abierto.

## Decisión

Se hace en dos fases.

**Fase 1: universidad simulada** (`university/`, ya construida con este ADR). Una base **PostgreSQL**
con un esquema académico en español y una API **Python con FastAPI**, con tres funciones:

1. **Inscripción simulada:** inscribirse y cancelar en un grupo, con las reglas reales (habilitación
   por programa y semestre, choques de horario, tope de créditos del periodo y cupo, todo en una
   transacción con bloqueo del grupo).
2. **Ingreso y token:** `POST /auth/login` devuelve un token con el formato exacto que acepta el motor
   (Ed25519, 600 s), firmado con la llave de desarrollo `deploy/keys/private/dev-1.key`.
3. **Administración del catálogo:** crear, cambiar y borrar grupos, cambiar créditos y el tope del
   periodo. Son exactamente los tipos de cambio que el SDK debe propagar.

Los datos son **reales** en lo académico (programas, asignaturas y créditos de
`bench/itm/planes.json`, información pública del ITM; los mismos identificadores que usa la prueba
de carga) e **inventados** en lo demás (grupos, horarios, jornada, sede, cupos y estudiantes).
Python va aquí porque esta pieza es herramienta de desarrollo **fuera del motor**: se escribe rápido y
no pasa por el build de Maven.

**Fase 2: SDK en Java** (`sdk/`, otra tarea), como recomendó el ADR 0007: módulo(s) Maven que
dependen solo de `proto/` (clases Java generadas), con el mismo build y la misma integración
continua que el motor. Lee PostgreSQL por **JDBC** y sigue el ciclo de `docs/sdk.md`, con estas
correcciones: tras un `Rejected` se reenvía el mismo `seq` o se hace una carga completa; un cambio
de créditos o de reglas fuerza una **carga completa**; se usa un único flujo `SyncChanges` persistente;
y el intervalo de lectura es configurable (por defecto 2 a 3 s; el mecanismo exacto de detección
sigue en el ADR 0010).

**Contrato entre la base y el SDK.** El SDK **no lee las tablas**: lee tres **vistas SQL**
(`sdk_grupos`, `sdk_asignaturas`, `sdk_reglas`, solo del periodo activo, con tipos simples `text` e
`integer`, minutos como enteros) con un rol de base de datos **de solo lectura**, `sdk_lector`, que
tiene `SELECT` únicamente sobre esas vistas (no ve estudiantes ni claves). Las vistas son el contrato:
si el esquema interno cambia, solo se reescriben las vistas. Es lo mismo que haría una universidad
real con su DBA.

**Seguridad (solo desarrollo).** PostgreSQL (`127.0.0.1:5433`) y la API (`127.0.0.1:8070`) escuchan solo
en la máquina local. Las claves de la base, del rol del SDK, de administración (`X-Admin-Clave`) y la
clave de demostración **compartida por todos los estudiantes** se generan al azar en
`university/.env` (fuera de git). La llave de firma es la de desarrollo, montada de solo lectura. Nada
de esto debe exponerse a una red ni usarse con datos reales.

## Consecuencias

- Hay por fin una "institución" viva: se puede ver al SDK detectar inscripciones, cambios de cupo, altas
  y bajas de grupos y cambios de créditos, y probar la demo con alumnos que entran con un token real.
- Aparece un componente más para mantener (`university/`), pero es solo herramienta de desarrollo y no
  toca los módulos Java del motor.
- Las vistas congelan un contrato que el SDK de la fase 2 puede verificar con pruebas.
- Queda pendiente: decidir el ADR 0010 para producción (la fase 2 ya implementó la opción A; ver la nota al final).
- Limitación conocida: una sola clave de demostración y una API sin límite de intentos; no es un modelo
  de seguridad de producción.

## Alternativas consideradas

- **SDK en Python:** se consideró (más barato de escribir) y se descartó: el SDK debe compartir el
  lenguaje, el build y las clases generadas de `proto/` con el motor, y pasar por la misma integración continua.
- **Universidad simulada en Java/Spring:** más pesada para algo que solo sirve para pruebas y no
  aporta nada al motor; Python y FastAPI dan documentación interactiva y pruebas con muy poco código.
- **Seguir con el JSON estático del simulador:** no cambia nunca, así que no permite probar la
  detección de cambios ni el ciclo del SDK.
- **Que la API de la universidad empuje al motor directamente, sin SDK:** la universidad pasaría a
  conocer al motor (contradice la premisa de esta simulación y el ADR 0002) y no se probaría el SDK.

## Nota (2026-12-03): fase 2 hecha

El SDK en Java existe (`sdk/`, ver [sdk/README.md](../../sdk/README.md) y [sdk.md](../sdk.md)): módulo Maven que depende solo
de `proto/`, lee las tres vistas con `sdk_lector` y sigue el ciclo descrito arriba. Para el `Rejected` se eligió **carga
completa** (no reenviar el mismo `seq`: sería rechazado de nuevo). `lab/run-demo.sh` acepta `SIN_CATALOGO_DEMO=1` para que
el catálogo del motor lo ponga el SDK. Se probó de extremo a extremo con inscripciones, cambios de cupo, altas y bajas de
grupos y cambios de créditos.

## Nota (2026-12-05): la universidad simulada ahora sirve para medir

Para probar la lectura incremental del SDK ([ADR 0010](0010-deteccion-de-cambios-en-el-sdk.md), opción B) la universidad
simulada ganó, sin tocar sus tablas: la migración `004_lectura_incremental.sql` (dos vistas, `sdk_grupos_cambios` y
`sdk_huellas`, y un índice sobre `grupos(actualizado_en)`), la extensión `pg_stat_statements` precargada en su PostgreSQL y las
herramientas `university/tools/` (generador de tráfico de matrícula, sonda de retraso y verificador contra el motor). Una
prueba comprueba que **cada** camino de escritura de la API actualiza `actualizado_en`: la lectura incremental es tan
confiable como esa marca, y una universidad real tendría que ofrecer la misma garantía.
