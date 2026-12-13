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
- Limitación conocida: una sola clave de demostración compartida; no es un modelo de seguridad de producción. El inicio de sesión
  sí frena los intentos fallidos por código de estudiante (5 fallos, `429` con `Retry-After` y bloqueo creciente; ver
  [university/README.md](../../university/README.md)), pero eso no la convierte en una API para exponer.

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

## Nota (2026-12-09): flujo del estudiante, métricas del SDK y prueba de punta a punta

Tres cosas que cierran el ciclo universidad, SDK y motor.

**Flujo del estudiante en `/app/` (decisión de autenticación).** El estudiante entra desde la página con su código y su clave de la
universidad, el motor le arma combinaciones y la página inscribe la elegida. Se evaluó cómo relacionar el token de la universidad con el
JWT EdDSA del motor y se eligió **no cambiar nada del motor**: la universidad **ya emite** el JWT EdDSA, con la llave privada cuya pública
el motor ya confía (`SCHED_JWT_PUBLIC_KEYS`) y con el emisor, la audiencia y el `courses` que el motor exige
([ADR 0004](0004-contexto-del-estudiante-en-token-firmado.md)). La página usa ese mismo token (10 minutos) para el motor y para la
universidad. Descartado: que el gateway del motor intercambie tokens (el motor tendría que conocer la universidad y guardar o validar
credenciales, contra el [ADR 0002](0002-roles-de-la-institucion.md)) y una llave o emisor nuevos (más secretos sin ganar nada).

- **Qué guarda cada uno.** El motor no guarda tokens ni claves en ningún caché: solo verifica la firma de cada solicitud. La página no
  guarda la clave (se borra del campo al enviarla) y deja el token **solo en memoria** (si se recarga, se entra de nuevo; no usa
  `sessionStorage` para este token). Al vencer (10 minutos) la página lo detecta y pide entrar otra vez.
- **Mismo origen, sin CORS.** Traefik publica la API de la universidad bajo `/universidad` (complemento
  `university/docker-compose.motor.yml`, que `university/start.sh` aplica si el motor ya está encendido) junto a `/app/`. La CSP de
  `/app/` sigue siendo `connect-src 'self'`. Se publican **solo** `/salud`, `/auth/login` (con un límite propio de 5 por segundo por IP),
  `/estudiantes/me*` y `/inscripciones*`: nunca `/admin`, `/docs` ni el catálogo. Si la universidad no está publicada en ese origen, la
  página lo detecta (`GET /universidad/salud`) y conserva el token pegado a mano de siempre.
- **La inscripción la hace la universidad.** Nuevo `POST /inscripciones/lote` (todo o nada: si un grupo falla, no se inscribe ninguno): un
  error trae `codigo` (`sin_cupo`, `choque_de_horario`, `tope_de_creditos`...) y `grupo`. Si el cupo se agotó entre la sugerencia y la
  inscripción, la página lo explica y le pide alternativas al motor. El motor solo sugiere. Sin cambios en sus rutas ni respuestas.
- **Conservador y pendiente (decisión del usuario).** Todo esto es **solo desarrollo**: HTTP sin cifrar, una clave de demostración común
  y un token que no se puede revocar antes de vencer (10 minutos). Para una universidad real quedan por decidir: que su sistema de
  identidad emita el token (SSO), el TLS en su ingress, la revocación y el límite de intentos por usuario, no solo por IP.

**Métricas del SDK.** El SDK expone `GET /metrics` (`SDK_METRICAS_PUERTO`, 9464) con el cliente oficial de Prometheus y el servidor HTTP del
JDK (sin Micrometer ni dependencias de servidor): ciclos y duración de lectura por tipo, filas leídas, cambios publicados, retraso entre
el cambio en la base y su publicación, errores, reconexiones JDBC y estado de la última sincronización. Todo se crea al arrancar y medir
no asigna por fila. Prometheus lo raspa (`deploy/prometheus`) y Grafana trae el tablero «SDK de integración». Ver
[sdk/README.md](../../sdk/README.md#métricas-para-prometheus).

**Prueba de punta a punta.** `scripts/e2e-universidad.sh` levanta con Docker Compose la universidad, el SDK y el motor (proyectos `e2e-*`,
secretos al vuelo, sin tocar la demo) y comprueba: el catálogo llega al motor; un cambio de cupo y uno de horario hechos en la base se
reflejan en segundos; el flujo login, combinaciones e inscripción deja el cupo en cero a la vista del motor, y un segundo estudiante recibe
`sin_cupo` sin quedar a medias. Es un trabajo (`e2e`) de la integración continua. Ver el
[README de la raíz](../../README.md#prueba-de-punta-a-punta-universidad--sdk--motor).

## Nota (2026-12-09): el día de matrícula, medido

[`bench/dia-de-matricula.sh`](../../bench/dia-de-matricula.sh) simula miles de estudiantes con el flujo de `/app/` sobre la pila completa
([resultados](../../bench/results/dia-de-matricula.md)). Encontró y corrigió dos defectos **de la universidad simulada** (el motor y el SDK no
cambiaron): el pool de conexiones se bloqueaba con más de 40 solicitudes simultáneas (`PoolTimeout`, error 500, con la base casi ociosa; el inicio de sesión
mantenía una conexión durante bcrypt) y el proceso se quedaba sin descriptores de archivo (límite de 1.024 de Docker). Con eso, el cuello de botella
es el inicio de sesión (bcrypt, ~5 por segundo por núcleo) y, sin él, la CPU de PostgreSQL por la cola de los grupos populares. La consistencia
(sin sobreinscripción, sin inscripciones a medias, catálogo del motor igual a la base) se cumplió en todos los niveles.

## Nota (2026-12-09): la huella del SDK cada N ciclos

La conclusión 2 de las [medidas del SDK](../../sdk/medidas/README.md) anotaba una mejora pendiente: la huella (`sdk_huellas`) era ~85 % del tiempo de
consultas del modo incremental. Ahora el SDK la calcula solo en 1 de cada N ciclos (`SDK_HUELLA_CADA`, **5 por defecto**; 1 = en todos, el
comportamiento anterior). En los demás ciclos pide solo la hora de la base (`SELECT now()`, la marca del ciclo siguiente) y los grupos
modificados. La lectura completa de seguridad cada 60 s no cambia.

- **Qué se pierde, y qué no.** Los cambios de cupo, horario o sede, y los grupos nuevos, tienen marca (`updated_at`) y se ven en **todos** los ciclos:
  su retraso no depende de N. Lo único que solo ve la huella es un **borrado** de grupo y un cambio de **créditos o tope de créditos**.
- **Peor caso.** Ese cambio se ve a lo sumo **N ciclos** después: `N × (intervalo + lo que tarda la lectura)`, ~10 s con N = 5 y 2 s de intervalo,
  y nunca más que `SDK_LECTURA_COMPLETA_CADA_MS` (60 s), porque la lectura completa de respaldo también compara todo. Es un orden de magnitud
  mayor que el retraso de un cupo (~2 s) pero estos cambios son raros (el catálogo no se borra durante la matrícula; los créditos se fijan
  antes del periodo) y no afectan a una matrícula en curso: un grupo borrado sigue ofrecido unos segundos más, y quien lo elija recibe el
  error de la universidad, que es la que inscribe.
- **Por qué 5.** Medido (1 871 grupos, [resultados](../../bench/results/2026-12-09-huella-cada-n.md)): con N = 5 el tiempo de consultas del SDK baja
  un 68 % en reposo y un 51 % con 5 matrículas por segundo; N = 10 o 30 ganan 3 a 11 puntos más y llevan el peor caso a 20 s o 60 s.
- **Observable.** `sdk_huellas_total{estado="calculada"|"omitida"}` en las métricas del SDK.
- **Sigue abierto** lo de siempre para producción (supuesto S3, marca de modificación confiable en la base real): el valor de N debe revisarse con
  el tamaño y el costo reales de la huella en esa base; quien no acepte el retraso adicional fija `SDK_HUELLA_CADA=1`.

## Nota (2026-12-10): intervalo de lectura adaptable y huella por tiempo

El día de matrícula ([resultados](../../bench/results/dia-de-matricula.md)) mostró que el intervalo fijo de 2 s del SDK dejaba al motor ofreciendo
cupos viejos: leer cada 500 ms bajó las "sugerencias viejas" del 41 % al 16 %. Pero leer cada 500 ms **siempre** cuadruplica las lecturas
también en reposo, cuando nadie matricula. El SDK ahora **adapta el intervalo** (`SDK_INTERVALO_MIN_MS` = 500, `SDK_INTERVALO_MAX_MS` = 2000 por
defecto), con una política en la capa de aplicación (`IntervaloAdaptable`), por lo que funciona con cualquier base SQL:

- **Baja al mínimo en cuanto un ciclo trae un cambio; sube ×1,5 tras 3 ciclos seguidos sin cambios**, hasta el máximo. Asimétrica a propósito: los
  cambios llegan en ráfagas, y un ciclo vacío no dice que la ráfaga terminó. Desde el último cambio tarda unos 14 s en volver a 2 s.
- **Protección de la base:** el intervalo no baja de 5 veces lo que tardó la última lectura (`SDK_INTERVALO_FACTOR_LECTURA`; 0 la desactiva), de modo que
  el SDK ocupa a la base como máximo 1/6 del tiempo aunque esté lenta. Se cuenta en `sdk_intervalo_protegido_total`.
- **Compatibilidad:** `SDK_INTERVALO_MS` sigue siendo un intervalo fijo con el mismo significado (y `MIN = MAX` también). Lo único que cambia sin que
  nadie toque nada es el valor por defecto: antes fijo de 2 s, ahora adaptable de 0,5 a 2 s.
- **Medido** (1 871 grupos; [resultados](../../bench/results/sdk-intervalo-adaptable.md)): con 5 matrículas por segundo el adaptable da el mismo retraso
  que el fijo de 500 ms (mediana 0,31 s frente a 1,15 s del fijo de 2 s) y en reposo cuesta casi lo mismo que el fijo de 2 s.

**La huella pasa de "cada N ciclos" a "cada cierto tiempo"** (`SDK_HUELLA_CADA_MS`, 10 s por defecto; la nota del 2026-12-09 decía "5 ciclos de 2 s",
que era lo mismo con intervalo fijo). Con ciclos de duración variable, contar ciclos habría hecho que el costo de la huella y el retraso de un
borrado dependieran de la actividad: en plena matrícula (ciclos de 0,5 s) "cada 5 ciclos" son 2,5 s, cuatro veces más huellas justo cuando la
base está más cargada. Por tiempo el costo es constante (unas 6 huellas por minuto). **Peor caso** para lo que solo ve la huella (un borrado de
grupo, créditos o tope de créditos): `SDK_HUELLA_CADA_MS` más un intervalo más lo que tarda la lectura, es decir ~12 s en reposo (antes ~10 s) y
~10,5 s con actividad; y nunca más que la lectura completa de respaldo (60 s, que ya era por tiempo). `SDK_HUELLA_CADA` (en ciclos) se sigue
aceptando y se convierte a tiempo (N ciclos del intervalo más largo). Lo abierto para producción (supuesto S3) no cambia.

## Nota (2026-12-13): piso del intervalo en 200 ms y envío en ventana

La prueba de día de matrícula con 8.000 estudiantes ([bench/results/dia-de-matricula.md](../../bench/results/dia-de-matricula.md), "Sugerencias viejas" y la sección del 2026-12-13) mostró que, con el intervalo ya adaptable, lo que quedaba del retraso del SDK era sobre todo (a) esperar a la próxima lectura y (b) enviar los cambios **de uno en uno esperando cada confirmación**. Dos cambios en el SDK:

- **El piso del intervalo adaptable baja de 500 a 200 ms** (`SDK_INTERVALO_MIN_MS`; el máximo sigue siendo 2 s). Con 8.000 estudiantes bajó otro 43 % las sugerencias viejas (1.798 a 1.023) con 2,1 veces más lecturas, ~3 % de un hilo de la base, y sin cambiar la CPU de PostgreSQL ni el éxito. En reposo no cuesta nada: el intervalo vuelve a subir a 2 s en unos 12 s de silencio (0,2; 0,3; 0,45; 0,68; 1,01; 1,52; 2 s). Dónde estaba escrito 500 ms por defecto (`Configuracion`, `sdk/README.md`, `docs/sdk.md`) se actualizó; la nota del 2026-12-10 de arriba describe lo que se midió entonces.
- **Envío en ventana** (`SDK_ENVIOS_EN_VUELO`, 32 por defecto; 1 = de uno en uno, como antes). Hasta 32 cambios pueden estar enviados sin confirmar por el mismo stream, con los `seq` en orden. Es seguro porque la ingesta del motor ya era **idempotente por `seq`** (`IngestState.admit`: un `seq` menor al esperado se confirma como repetido sin efecto; uno mayor pide resincronizar y queda así hasta una carga completa) y responde **una vez por evento y en orden** (`CatalogEventsGrpcService`). Reglas que se mantienen: los `Ack` confirman en orden y el último `seq` guardado solo avanza sobre confirmaciones contiguas; si cae el stream se reenvía todo lo no confirmado, en orden y con los mismos `seq`; ante `resync_required` o `rejected` se leen y descartan las respuestas de lo que iba en vuelo y se hace la carga completa; al apagar no se escribe nada nuevo y se espera lo que ya iba en vuelo. Sin cambios en el protocolo ni en el motor.
- **Métrica nueva** `sdk_envio_duracion_seconds` (y `sdk_envio_cambios_por_ciclo`): cuánto tarda el envío de cada ciclo con cambios. Antes el tiempo de envío se deducía por resta.

**Lo medido:** el retraso del SDK (p50 / p95 / p99) bajó de 0,71 / 1,86 / 2,41 s (adaptable de 0,5 a 2 s) a 0,29 / 0,87 / 1,57 s con todo junto (con el orden por defecto del [ADR 0019](0019-orden-por-defecto-mas-cupo-primero.md)); el envío tarda 0,82 ms por cambio con ventana frente a 1,62 ms de uno en uno, y la CPU del SDK baja de 26,7 a 14,5 %. La ganancia está en pasar de 1 a 8 envíos en vuelo; 8, 32 y 64 no se distinguen del ruido. **Un detalle que costó medirlo:** confirmar cada `Ack` copiando la foto de ~2.000 grupos y reescribiendo el archivo de estado (lo que se hacía por cambio) dejaba el envío en 1,20 ms por cambio; con la ventana, esas dos cosas se hacen por lotes (cada `SDK_ENVIOS_EN_VUELO` confirmaciones, al vaciarse la ventana, al caer el stream y al terminar).

**Reinicios.** Si el SDK se reinicia con cambios en vuelo no hay riesgo de que el motor quede distinto de la base: el arranque siempre hace una carga completa (con `seq = último guardado + 1`), que reemplaza todo el catálogo del motor. Dentro de un mismo proceso, el reenvío tras una caída usa el mismo cambio con el mismo `seq`, así que lo que el motor ya aplicó se confirma como repetido y nada se aplica dos veces.
