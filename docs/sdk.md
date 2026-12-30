# SDK de integración

> **Términos técnicos.** Si alguno de estos términos es nuevo, cada enlace lo explica desde cero en [conceptos-base.md](conceptos-base.md), y el [glosario](glosario.md) traduce el vocabulario del dominio: [SDK](conceptos-base.md#piezas-del-sdk-sql-jdbc-postgresql-yaml-y-cdc) (agente que cada universidad instala para enviar su catálogo); [gRPC](conceptos-base.md#grpc-y-protocol-buffers) (llamadas remotas entre programas con mensajes binarios); [TLS/mTLS](conceptos-base.md#tls-mtls-certificados-ca-y-openssl) (conexión cifrada; en mTLS el servidor también exige certificado al cliente); [PEM/PKCS#8/SAN](conceptos-base.md#tls-mtls-certificados-ca-y-openssl) (formato de texto de llaves y certificados, tipo de llave privada y lista de nombres válidos de un certificado); [ADR](conceptos-base.md#adr-decisiones-de-arquitectura) (registro de una decisión de arquitectura); [Testcontainers](conceptos-base.md#testcontainers) (levanta contenedores reales desde las pruebas); [JDBC/PostgreSQL/SQL](conceptos-base.md#piezas-del-sdk-sql-jdbc-postgresql-yaml-y-cdc) (acceso a bases de datos).

> **Estado: implementado** (fases 1 y 2 del plan del [ADR 0007](adr/0007-sdk-de-integracion-propio.md), 2026-12-03). El código
> está en [`sdk/`](../sdk/README.md); ese README explica cómo instalarlo y ejecutarlo. Este documento explica **cómo está
> diseñado y por qué**. Lo que sigue pendiente se indica al final (por ejemplo, CDC).
>
> **Bases de datos:** el SDK lee **cinco**: PostgreSQL, MySQL, MariaDB, SQL Server y Oracle. No es cualquier base SQL: para
> otra hay que escribir código nuevo. Antes de instalarlo en otra universidad, revise las
> [limitaciones conocidas](contrato-institucion.md#limitaciones-conocidas-para-otras-universidades).

## Qué es

Un **agente** que cada universidad instala en su infraestructura. Lee el sistema académico, detecta los
cambios de grupos y cupos, y los envía al motor casi en tiempo real por el
[contrato gRPC](contrato-institucion.md). La universidad lo **configura**; no escribe código.

```mermaid
flowchart LR
    subgraph U["Infraestructura de la universidad"]
        BD[("Base de datos<br/>académica")]
        AG["Agente SDK"]
        ST[("estado.json<br/>último seq")]
    end
    MOTOR["Motor<br/>ingest :50051"]

    AG -- "SQL de solo lectura<br/>cada 0,5 a 2 s" --> BD
    AG <--> ST
    AG -- "LoadCatalog<br/>SyncChanges (abierto)" --> MOTOR
```

Para probarlo hay una universidad simulada ([`university/`](../university/README.md), ADR 0014) con las tres vistas del
contrato de lectura. Antes del SDK, el simulador
([`FakeInstitution`](../simulation/src/main/java/sched/simulation/FakeInstitution.java)) cumplía un papel mínimo:
cargaba catálogos y mandaba ráfagas de cupos; el SDK usa el mismo patrón de gRPC pero con un stream persistente.

## Responsabilidades

1. **Carga inicial.** Al arrancar, leer el catálogo completo y enviarlo con `LoadCatalog`.
2. **Detectar cambios.** Cada pocos segundos, volver a leer y comparar con la foto anterior.
3. **Traducir diferencias a eventos**, numerándolos con `seq` consecutivos.
4. **Enviarlos** por un `SyncChanges` que se mantiene abierto, y procesar cada respuesta.
5. **Recuperarse:** reconectarse si se cae el canal y hacer una carga completa cuando el motor
   lo pida.
6. **Ser observable:** un registro por ciclo con lo enviado y el `seq`, avisos claros y sin secretos, y métricas
   para Prometheus (último `seq`, retraso, errores; ver [sdk/README.md](../sdk/README.md#métricas-para-prometheus)).

## Arquitectura hexagonal del SDK

El SDK es un **hexágono propio**: no depende de los módulos del motor, solo de `proto/` (el módulo excluye
incluso `sched-domain`, que `proto/` trae por sus conversiones). Una regla de ArchUnit en `quality/` lo vigila.

```mermaid
flowchart TB
    subgraph AD["Adaptadores"]
        PG["jdbc<br/>FuenteJdbc + Dialecto<br/>PostgreSQL, MySQL/MariaDB, SQL Server, Oracle"]
        CDC["cdc<br/>(futuro)"]
        GRPC["grpc<br/>MotorGrpc"]
        FILE["archivo<br/>EstadoArchivo"]
    end
    subgraph CORE["Núcleo del SDK"]
        APP["aplicacion<br/>Sincronizador y puertos"]
        DOM["dominio<br/>Grupo, FotoCatalogo, Diferencias"]
    end
    MAIN["Main<br/>composición y configuración"]
    PROTO["proto/ (compartido con el motor)"]

    PG --> APP
    CDC --> APP
    GRPC --> APP
    GRPC --> PROTO
    FILE --> APP
    APP --> DOM
    MAIN --> PG
    MAIN --> GRPC
    MAIN --> FILE
```

```
sdk/src/main/java/sched/sdk/
  dominio/       Grupo, Franja, FotoCatalogo, Cambio, Diferencias, ConstructorDeFoto (puro, solo java.*)
  aplicacion/    Sincronizador (el ciclo), GestorDeCanal (el stream de cambios: lo abre, reabre y descarta), LectorIncremental y los puertos FuenteAcademica, OrigenIncremental, Motor, CanalDeCambios, EstadoLocal, Reloj
  adaptadores/   jdbc/ (FuenteJdbc, Dialecto, Huella), grpc/, archivo/, metricas/
  Configuracion, Main
```

### Puertos

```java
interface FuenteAcademica {                                                    // lo que la universidad tiene ahora
    FotoCatalogo leer() throws FuenteNoDisponible;                             // en cada ciclo (puede ser incremental por dentro)
    default FotoCatalogo leerCompleto() throws FuenteNoDisponible { ... }      // fuerza leer todo (para las cargas completas)
}

interface OrigenIncremental {                                                  // lo que hace falta de la base para leer solo lo nuevo
    LecturaCompleta leerCompleta() throws FuenteNoDisponible;                  // foto + marca de la base + huellas
    LecturaCambios leerCambios(Instant desde) throws FuenteNoDisponible;       // huellas + grupos modificados después de "desde"
    LecturaCambios leerCambios(Instant desde, boolean conHuellas) ...          // con false: sin huellas (huellas = null), solo la marca
}

interface Motor {                                                              // el motor, visto desde el SDK
    void cargar(long seq, FotoCatalogo foto) throws MotorNoDisponible, CargaRechazada;   // LoadCatalog
    CanalDeCambios abrirCambios() throws MotorNoDisponible;                              // SyncChanges
}

interface CanalDeCambios extends AutoCloseable {
    RespuestaMotor enviar(long seq, Cambio cambio, Duration espera) throws CanalCaido;   // Ack | ResyncRequerido | Rechazado
    boolean vivo();
}

interface EstadoLocal { OptionalLong ultimoSeq(); void guardar(long ultimoSeq); }        // sobrevive a reinicios
interface Reloj { Instant ahora(); void dormir(Duration d); }                            // para probar sin esperar
```

`EstadoLocal` guarda **solo el último `seq`**, no la foto: como el arranque siempre hace una carga completa, la foto
anterior no hace falta, y así el archivo es diminuto.

### Dominio: de dos fotos a eventos

`Diferencias.entre(anterior, actual)` compara por `section_id`:

| Situación | Evento |
|---|---|
| Está en `actual` y no en `anterior` | `section_upserted` |
| Está en `anterior` y no en `actual` | `section_removed` |
| Solo cambió el cupo disponible | `seats_changed` |
| Cambió el horario, la asignatura, el cupo total, la jornada o la sede | `section_upserted` |
| Igual | nada |
| **Cambió el máximo de créditos, o los créditos de una asignatura (o apareció una con créditos)** | **no hay evento: carga completa** |

El orden es **determinista**: primero los borrados, luego los nuevos y modificados, al final los cupos; dentro de cada
grupo, por identificador. (Una asignatura que desaparece de la lista no obliga a nada: al motor solo le sobra un
crédito inofensivo.) Es lógica pura y sin dependencias: la parte más fácil de probar y la más importante de tener bien probada.

## Ciclo de sincronización

```
arrancar:
    seq ← (estado.ultimoSeq o 0) + 1
    motor.cargar(seq, fuente.leerCompleto())    # SIEMPRE carga completa al arrancar; reintenta con espera creciente
    anterior ← foto; guardar(seq)
    abrir UN stream SyncChanges y mantenerlo

repetir cada intervalo (adaptable: 0,2 a 2 s; ver "El intervalo de lectura"):
    actual ← fuente.leer()                      # incremental o completa, ver "Cómo detecta los cambios"; si falla: avisar y esperar
    si Diferencias.entre(anterior, actual) es RecargaCompleta:  carga completa
    si no, enviar los cambios, en orden, con una ventana de hasta SDK_ENVIOS_EN_VUELO (32) sin confirmar:
        escribir (seq = ultimoSeq + 1 + en vuelo, cambio) mientras haya lugar en la ventana
        esperar la respuesta del MÁS ANTIGUO en vuelo (el motor responde una por evento y en orden):
            Ack             → ultimoSeq ← seq; anterior ← anterior + cambio; guardar     # solo avanza sobre lo contiguo
            ResyncRequerido → descartar las respuestas de lo que seguía en vuelo; carga completa (seq = ultimoSeq + 1); terminar el ciclo
            Rechazado       → avisar el motivo; igual (el seq rechazado NO se consumió)
            CanalCaido      → reconectar (1, 2, 4... 30 s) y reenviar TODO lo sin confirmar, en orden y con los MISMOS seq
        # con SDK_ENVIOS_EN_VUELO=1 es el envío de uno en uno de antes: escribir y esperar su respuesta

apagar (SIGTERM):
    dejar de leer, terminar el cambio en curso, cerrar el stream, guardar el estado
```

### Cómo detecta los cambios (lectura incremental, [ADR 0010](adr/0010-deteccion-de-cambios-en-el-sdk.md) opción B)

El SDK es lo único del proyecto que **trabaja siempre** (la lectura se repite cada 2 s como mucho aunque nadie matricule), así
que su costo constante sobre la base de la universidad importa. En el modo `completa` (la v1) cada ciclo lee todos los
grupos, créditos y reglas. En el modo `incremental` (el predeterminado) `LectorIncremental` conserva la última foto leída y,
en **una sola transacción de solo lectura**, hace esto:

```
leer():
    si es la primera vez, o pasó SDK_LECTURA_COMPLETA_CADA_MS desde la última lectura completa:   → lectura completa
    en UNA transacción:
        huellas ← SELECT ... FROM sdk_huellas              # solo si pasaron SDK_HUELLA_CADA_MS desde la última; ahí mismo trae now() = la nueva marca
                  (en los demás ciclos: SELECT now(), sin huellas)
        cambiados ← SELECT ... FROM sdk_grupos_cambios WHERE updated_at > (marca - SOLAPE)
    si hay huellas nuevas y cambiaron las de créditos o del tope:        → lectura completa (y el ciclo hará carga completa)
    si hay huellas nuevas y cambió el conjunto de grupos (conteo o huella de ids): → lectura completa (un borrado no deja fila que leer)
    foto ← foto anterior, con los grupos cambiados reemplazados   # los grupos leídos y ya inválidos se quitan
    marca ← la hora de la base de esta transacción
```

La foto resultante es la misma que habría dado una lectura completa, así que `Diferencias` y el resto del ciclo no
cambian ni saben qué modo se usó. Tres detalles que lo hacen seguro:

- **El solape.** `updated_at` es la hora en que *empezó* la transacción que cambió el grupo, no la de su confirmación.
  Una matrícula lenta (por ejemplo, esperando el candado de un grupo muy pedido) puede confirmarse **después** de que el
  SDK tomó su marca, con una hora anterior a ella: pedir solo `updated_at > marca` la perdería para siempre. Por eso se
  piden los cambios desde `marca - 10 s` (`SDK_SOLAPE_MS`): un grupo se relee unas cuantas veces seguidas, pero
  como `Diferencias` compara contra lo que el motor ya confirmó, un grupo sin cambios **no produce evento**.
  El solape debe ser mayor que la transacción de escritura más larga que se espere.
- **La marca sale de la base** (`now()`, la hora de inicio de la transacción de lectura), no del reloj del SDK: así
  no importa si los relojes de las dos máquinas no coinciden. Es siempre igual o anterior al instante de la foto leída.
- **Dos redes de seguridad.** (1) Las **huellas** (`sdk_huellas`): detectan lo que la marca no ve: borrados, y créditos
  y reglas, que no tienen marca. Cualquier diferencia → lectura completa. (2) Una **lectura completa periódica** (60 s):
  si algo cambió sin actualizar la marca (un script que toca la tabla directamente, un reloj atrasado...), se encuentra
  en el minuto siguiente. Esa lectura solo compara; el motor solo recibe lo que de verdad cambió.

**La huella cada cierto tiempo (`SDK_HUELLA_CADA_MS`).** La huella es la parte más cara del ciclo (recorre las tablas completas), pero solo
sirve para lo que la marca no ve (borrados y créditos o tope). Por eso se calcula solo si pasaron al menos `SDK_HUELLA_CADA_MS` (10 s por
defecto; 0 = en todos los ciclos) desde la última. Hasta el 2026-12-09 era "1 de cada 5 ciclos"; se cambió a **tiempo** porque con el
intervalo adaptable (ver abajo) los ciclos duran entre 0,5 y 2 s, y contar ciclos habría puesto cuatro veces más huellas en pleno día de
matrícula. Los cambios de cupo y los grupos nuevos tienen marca y se ven en **cada** ciclo; un borrado o un cambio de créditos se ve a lo sumo
`SDK_HUELLA_CADA_MS` más un intervalo después (~12 s en reposo, ~10,2 s con actividad desde que el piso del intervalo es 200 ms), y nunca más tarde que la lectura completa de
respaldo (60 s, también por tiempo). La tabla del peor caso está en
[sdk/README.md](../sdk/README.md#retraso-de-lo-que-solo-ve-la-huella). `SDK_HUELLA_CADA` (en ciclos) se sigue aceptando y se convierte a tiempo.

**El intervalo de lectura (adaptable, 2026-12-10).** `Sincronizador` no usa un `sleep` fijo: tras cada ciclo le pregunta a
`IntervaloAdaptable` cuánto esperar. Es una clase pura (sin reloj ni base de datos) que recibe "¿hubo cambios?" y "¿cuánto tardó la
lectura?":

```
siguiente(huboCambios, duracionLectura):
    si huboCambios:                      base ← MIN (200 ms);  vacios ← 0         # baja de golpe
    si no: vacios++; si vacios ≥ K (3):  base ← min(MAX (2 s), base × 1,5); vacios ← 0   # sube despacio
    piso ← duracionLectura × 5                                                    # protección de la base
    devolver max(base, piso)                                                      # puede superar a MAX si la base va lenta
```

Con `MIN = MAX` es un intervalo fijo. Como depende solo de "hubo cambios" y de cuánto tardó la lectura, funciona igual con las **cinco bases soportadas**
(nada de `LISTEN/NOTIFY` ni de funciones de un motor concreto) y se prueba con un reloj simulado, sin esperas reales. Las métricas
`sdk_intervalo_actual_seconds`, `sdk_intervalo_cambios_total{sentido}` y `sdk_intervalo_protegido_total` lo hacen visible
(panel "Intervalo de lectura y huella" del tablero "SDK de integración"). Por qué esta política y con qué números:
[sdk/README.md](../sdk/README.md#intervalo-de-lectura-adaptable) y
[bench/results/sdk-intervalo-adaptable.md](../bench/results/sdk-intervalo-adaptable.md).

Qué cuesta: la base necesita la vista `sdk_grupos_cambios`, la vista `sdk_huellas` y un índice sobre `grupos(actualizado_en)`
([university/db/004_lectura_incremental.sql](../university/db/004_lectura_incremental.sql)), y que **toda escritura
de la aplicación académica actualice esa marca**. No hay disparadores ni tablas nuevas.

El SDK mantiene **una sola conexión** a la base entre ciclos (solo lectura, con tiempo máximo por consulta y
`ApplicationName=sched-sdk` para que el DBA la identifique); si se cae, la reabre y reintenta en el acto.

Decisiones, y por qué:

- **Carga completa al arrancar, siempre.** El motor la acepta con cualquier `seq` (reemplaza todo y reinicia su
  secuencia), así que el agente no necesita recordar nada para empezar bien.
- **`anterior` avanza con cada `Ack`**, no al final del ciclo. Si el ciclo se interrumpe, el siguiente compara contra lo
  que el motor **sí** aceptó: no se pierde ni se duplica nada.
- **Un solo stream `SyncChanges`; las respuestas se leen en orden.** Cerrar un stream marca las réplicas como
  desactualizadas (`stale`) hasta el siguiente cambio aplicado, así que no se abre uno por evento. Hasta el 2026-12-13 se
  esperaba cada respuesta antes de enviar el siguiente evento; ahora puede haber hasta `SDK_ENVIOS_EN_VUELO` sin confirmar
  (la ingesta es idempotente por `seq` y responde una vez por evento y en orden), y la primera respuesta que llega es
  siempre la del más antiguo. Se sigue reaccionando a un `resync_required` o `rejected` en cuanto llega su respuesta.
  Detalle y reglas en [sdk/README.md](../sdk/README.md#envío-en-ventana-varios-cambios-sin-esperar-cada-confirmación).
- **Tras `Rejected`, carga completa.** El `seq` rechazado **no se consumió**: la carga usa `ultimoSeq + 1`, que reinicia
  la secuencia del motor. (La primera versión de esta propuesta sumaba uno al `seq` aunque hubiera rechazo, lo que dejaba
  un hueco.) Reenviar el mismo evento no sirve: volvería a ser rechazado.
- **Tras una caída del stream, reenviar todo lo sin confirmar, en orden y con los mismos `seq`** (con envío de uno en uno, el último cambio); si el motor responde
  `resync_required`, carga completa. El [diagrama del contrato](contrato-institucion.md) dice carga completa ante la
  duda; ambas opciones son seguras, y reenviar evita retransmitir todo el catálogo por un corte breve.
- **Validar antes de enviar.** El motor descarta una carga completa entera si un solo grupo es inválido. El SDK aplica las
  mismas reglas al leer, deja fuera los grupos inválidos y los reporta (una vez, no cada ciclo).
- **Créditos y reglas, solo por carga completa.** Los eventos no los transportan.

## Configuración

Por variables de entorno (la lista completa, con valores por defecto, está en [`sdk/README.md`](../sdk/README.md#configuración)).
Lo único que adapta cada universidad es la consulta: cómo se llaman sus tablas y columnas. Por defecto el SDK lee tres
vistas ([university/db/002_vistas_sdk.sql](../university/db/002_vistas_sdk.sql)):

```sql
-- sdk_grupos: una fila POR FRANJA de cada grupo (shift y campus pueden ser NULL). Columnas: section_id, course_id,
-- capacity, available_seats, shift, campus, day, start_minute, end_minute y, opcionales, no_schedule, start_date, end_date
SELECT * FROM sdk_grupos;
-- sdk_asignaturas: créditos por asignatura con grupos
SELECT course_id, credits FROM sdk_asignaturas;
-- sdk_reglas: una fila con el tope de créditos del periodo (0 = sin tope)
SELECT max_credits FROM sdk_reglas;
```

La columna opcional `no_schedule` (0 o 1) marca los **grupos sin horario** (virtuales asincrónicos,
[ADR 0022](adr/0022-grupos-sin-horario.md)): con `1`, el grupo llega en una sola fila con `day`, `start_minute` y
`end_minute` en `NULL` y el SDK lo envía al motor con `slots` vacío. Sin la columna (o con `0` o `NULL`) todo es como
siempre, y una fila sin franja se descarta con un aviso. La tabla completa de casos está en
[`sdk/README.md`](../sdk/README.md#grupos-sin-horario-virtuales).

Las columnas opcionales `start_date` y `end_date` (`DATE`) marcan los **grupos que duran solo parte del periodo**
([ADR 0025](adr/0025-grupos-con-fechas.md)): primer y último día de clases, ambos incluidos, las dos o ninguna. El SDK las envía
al motor como `AAAA-MM-DD` y, sin las columnas, todo es como siempre. Los detalles están en
[`sdk/README.md`](../sdk/README.md#grupos-con-fechas-parte-del-periodo).

Esto es igual en **PostgreSQL, MySQL/MariaDB, SQL Server y Oracle** ([ADR 0016](adr/0016-sdk-para-cualquier-base-sql.md)): el SDK tiene un
adaptador JDBC genérico (`FuenteJdbc`) y un `Dialecto` por base que solo encapsula lo que cambia (la hora del servidor, los tipos de fecha, el aislamiento
de la transacción, el tiempo máximo por consulta y qué errores significan "se cayó la conexión"); se elige con `SDK_DB_DIALECTO` o por la URL JDBC.
La huella de la lectura incremental la calcula el SDK en Java (suma de hashes de 64 bits, sin depender de funciones de la base) salvo en PostgreSQL, donde sigue siendo
la vista `sdk_huellas`. Guía por base, esquemas de referencia y diferencias: [`sdk/README.md`](../sdk/README.md#usar-otra-base-de-datos).

**Controladores JDBC: qué viene dentro del jar y qué no** ([ADR 0018](adr/0018-controladores-jdbc-aparte.md)). Para hablar con cada base el SDK necesita su *controlador JDBC*
(el programa que conoce el protocolo de esa base). Los de **PostgreSQL** (BSD-2) y **SQL Server** (MIT) vienen dentro de `sched-sdk.jar`, igual que gRPC y el resto de lo que usa el SDK:
todo con licencias permisivas, así que el jar se puede usar en producción sin condiciones. Los de **MySQL** (GPL-2.0 con excepción FOSS), **MariaDB** (LGPL-2.1) y **Oracle**
(licencia propia, FUTC) van **aparte**, en una carpeta `drivers/` con los jar originales sin modificar y el texto de cada licencia: sus licencias no son permisivas y por eso no se
mezclan con nuestro código. La universidad solo usa el de su base: para **agregarlo**, pone su jar en `drivers/` y arranca con
`java --enable-native-access=ALL-UNNAMED -cp "sched-sdk.jar:drivers/*" sched.sdk.Main` en lugar de `java -jar sched-sdk.jar`; para **quitar** uno, borra su jar (la imagen Docker del SDK trae los tres,
y se pueden quitar con una imagen derivada). **El comportamiento del SDK no cambia**: mismas variables, mismas consultas, mismo dialecto elegido por la URL. Pasos y comandos en
[`sdk/README.md`](../sdk/README.md#el-jar-y-los-controladores).

Una universidad real reemplaza estas tres consultas (`SDK_SQL_GRUPOS`, `SDK_SQL_ASIGNATURAS`, `SDK_SQL_REGLAS`)
por las suyas, manteniendo los **nombres de las columnas**; para la lectura incremental, además `SDK_SQL_CAMBIOS`
(las mismas columnas de grupos más `updated_at`, filtrando `updated_at > ?`) y `SDK_SQL_HUELLAS`
(`group_count, group_id_hash, credits_hash, max_credits, db_now`). Con consultas propias de grupos y sin las dos nuevas, el SDK
usa la lectura completa y lo avisa; el día es 1 (lunes) a 7 (domingo) y las horas son minutos desde
la medianoche (no `HH:MM`).

## Cómo se prueba

| Nivel | Qué se prueba | Cómo |
|---|---|---|
| Dominio | `Diferencias` (cada fila de la tabla, créditos y reglas, orden) y agrupación de filas | Pruebas unitarias puras |
| Aplicación | Arranque, `seq` consecutivos, `Ack`, resincronización, rechazo, reconexión con el mismo `seq`, ciclo interrumpido | `Sincronizador` con puertos falsos en memoria |
| `grpc` | Bloques (mismo `seq`, reglas solo en el primero, 200 por bloque), un solo stream a lo largo de varios ciclos | Servidor gRPC falso en el mismo proceso |
| Aplicación (intervalo) | Bajar al mínimo con un cambio, subir ×1,5 cada 3 ciclos vacíos hasta el máximo, intervalo fijo, protección por lectura lenta, ráfagas con pausas, lectura que falla | `IntervaloAdaptable` puro, y `Sincronizador` con un reloj simulado que avanza en milisegundos (sin `sleep`) |
| Aplicación (lectura incremental) | Fundir los cambios en la foto, solape sin eventos duplicados, huella por tiempo (no por ciclos), huellas distintas → lectura completa, créditos/tope → carga completa, lectura completa periódica | `LectorIncremental` con una base falsa en memoria |
| `jdbc` (contrato) | Lectura y mapeo de columnas, rol de solo lectura, consulta de cambios, huellas (que detectan alta, baja, créditos y tope), marcas de tiempo y zona, conexión reutilizada y reabierta tras matarla, tiempo máximo por consulta, y que el catálogo leído sea idéntico | Las mismas pruebas (`FuenteJdbcContratoTest`) contra una base real con Testcontainers: PostgreSQL siempre (crea las vistas con los SQL de `university/db/`); MySQL, MariaDB, SQL Server y Oracle con `-Psdk-multibase` (con los SQL de `sdk/esquemas/`) |
| `jdbc` (unitarias) | Elección del dialecto, códigos de error de conexión de cada base, huella (orden, cambios), configuración | `DialectoTest`, `ConfiguracionTest` |
| `archivo` | Ida y vuelta del estado y escritura atómica | Carpeta temporal |
| Extremo a extremo | SDK real contra el motor real y la universidad simulada | `lab/run-demo.sh` (con `SIN_CATALOGO_DEMO=1`), `university/start.sh`, `sdk/start.sh` y `POST /combinations` con el token de la universidad |

## Pendiente (propuesta)

1. Un archivo de configuración propio si hace falta (hoy todo se configura con variables de entorno).
2. **Detección de menor latencia** (CDC o eventos de la universidad) como otros adaptadores de
   `FuenteAcademica`: sigue abierta para producción en el [ADR 0010](adr/0010-deteccion-de-cambios-en-el-sdk.md)
   (la lectura incremental ya está implementada y medida en la universidad simulada).
3. **Distribución para universidades reales:** guía de instalación y rotación de certificados. La clave de la base ya se puede entregar
   como archivo (`SDK_DB_CLAVE_ARCHIVO`, un secreto de Docker en `sdk/docker-compose.yml`); se recomienda sobre la variable `SDK_DB_CLAVE`,
   que deja la contraseña a la vista en `docker inspect`.
