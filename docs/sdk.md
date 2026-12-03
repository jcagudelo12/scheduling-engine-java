# SDK de integración

> **Términos técnicos.** Si alguno de estos términos es nuevo, cada enlace lo explica desde cero en [conceptos-base.md](conceptos-base.md), y el [glosario](glosario.md) traduce el vocabulario del dominio: [SDK](conceptos-base.md#piezas-del-sdk-propuesto-sql-jdbc-postgresql-yaml-y-cdc) (agente que cada universidad instala para enviar su catálogo); [gRPC](conceptos-base.md#grpc-y-protocol-buffers) (llamadas remotas entre programas con mensajes binarios); [TLS/mTLS](conceptos-base.md#tls-mtls-certificados-ca-y-openssl) (conexión cifrada; en mTLS el servidor también exige certificado al cliente); [PEM/PKCS#8/SAN](conceptos-base.md#tls-mtls-certificados-ca-y-openssl) (formato de texto de llaves y certificados, tipo de llave privada y lista de nombres válidos de un certificado); [ADR](conceptos-base.md#adr-decisiones-de-arquitectura) (registro de una decisión de arquitectura); [Testcontainers](conceptos-base.md#testcontainers) (levanta contenedores reales desde las pruebas); [JDBC/PostgreSQL/SQL](conceptos-base.md#piezas-del-sdk-propuesto-sql-jdbc-postgresql-yaml-y-cdc) (acceso a bases de datos).

> **Estado: implementado** (fases 1 y 2 del plan del [ADR 0007](adr/0007-sdk-de-integracion-propio.md), 2026-12-03). El código
> está en [`sdk/`](../sdk/README.md); ese README explica cómo instalarlo y ejecutarlo. Este documento explica **cómo está
> diseñado y por qué**. Lo que sigue como propuesta se indica al final (métricas, CDC, otras bases).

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

    AG -- "SQL de solo lectura<br/>cada 2 s" --> BD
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
6. **Ser observable:** un registro por ciclo con lo enviado y el `seq`, avisos claros y sin secretos. *(Métricas
   —último `seq`, retraso, errores— siguen como propuesta.)*

## Arquitectura hexagonal del SDK

El SDK es un **hexágono propio**: no depende de los módulos del motor, solo de `proto/` (el módulo excluye
incluso `sched-domain`, que `proto/` trae por sus conversiones). Una regla de ArchUnit en `quality/` lo vigila.

```mermaid
flowchart TB
    subgraph AD["Adaptadores"]
        PG["postgres<br/>JDBC, consultas configurables"]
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
  aplicacion/    Sincronizador (el ciclo) y los puertos FuenteAcademica, Motor, CanalDeCambios, EstadoLocal, Reloj
  adaptadores/   postgres/, grpc/, archivo/
  Configuracion, Main
```

### Puertos

```java
interface FuenteAcademica { FotoCatalogo leer() throws FuenteNoDisponible; }   // lo que la universidad tiene ahora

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
    motor.cargar(seq, fuente.leer())            # SIEMPRE carga completa al arrancar; reintenta con espera creciente
    anterior ← foto; guardar(seq)
    abrir UN stream SyncChanges y mantenerlo

repetir cada intervalo (2 s):
    actual ← fuente.leer()                      # si falla: avisar y esperar al próximo ciclo
    si Diferencias.entre(anterior, actual) es RecargaCompleta:  carga completa
    si no, para cada cambio, en orden:
        seq ← ultimoSeq + 1
        según canal.enviar(seq, cambio) (esperando la respuesta antes del siguiente):
            Ack             → ultimoSeq ← seq; anterior ← anterior + cambio; guardar
            ResyncRequerido → carga completa (con seq = ultimoSeq + 1) y terminar el ciclo
            Rechazado       → avisar el motivo y carga completa (el seq rechazado NO se consumió)
            CanalCaido      → reconectar (1, 2, 4... 30 s) y reenviar el MISMO seq

apagar (SIGTERM):
    dejar de leer, terminar el cambio en curso, cerrar el stream, guardar el estado
```

Decisiones, y por qué:

- **Carga completa al arrancar, siempre.** El motor la acepta con cualquier `seq` (reemplaza todo y reinicia su
  secuencia), así que el agente no necesita recordar nada para empezar bien.
- **`anterior` avanza con cada `Ack`**, no al final del ciclo. Si el ciclo se interrumpe, el siguiente compara contra lo
  que el motor **sí** aceptó: no se pierde ni se duplica nada.
- **Un solo stream `SyncChanges`, y se espera cada respuesta.** Cerrar un stream marca las réplicas como
  desactualizadas (`stale`) hasta el siguiente cambio aplicado, así que no se abre uno por evento. Esperar la respuesta
  mantiene el orden y permite reaccionar al instante a un `resync_required` o `rejected`.
- **Tras `Rejected`, carga completa.** El `seq` rechazado **no se consumió**: la carga usa `ultimoSeq + 1`, que reinicia
  la secuencia del motor. (La primera versión de esta propuesta sumaba uno al `seq` aunque hubiera rechazo, lo que dejaba
  un hueco.) Reenviar el mismo evento no sirve: volvería a ser rechazado.
- **Tras una caída del stream, reenviar el último cambio sin confirmar con el mismo `seq`**; si el motor responde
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
-- sdk_grupos: una fila POR FRANJA de cada grupo (shift y campus pueden ser NULL)
SELECT section_id, course_id, capacity, available_seats, shift, campus, day, start_minute, end_minute FROM sdk_grupos;
-- sdk_asignaturas: créditos por asignatura con grupos
SELECT course_id, credits FROM sdk_asignaturas;
-- sdk_reglas: una fila con el tope de créditos del periodo (0 = sin tope)
SELECT max_credits FROM sdk_reglas;
```

Una universidad real reemplaza estas tres consultas (`SDK_SQL_GRUPOS`, `SDK_SQL_ASIGNATURAS`, `SDK_SQL_REGLAS`)
por las suyas, manteniendo los **nombres de las columnas**; el día es 1 (lunes) a 7 (domingo) y las horas son minutos desde
la medianoche (no `HH:MM`).

## Cómo se prueba

| Nivel | Qué se prueba | Cómo |
|---|---|---|
| Dominio | `Diferencias` (cada fila de la tabla, créditos y reglas, orden) y agrupación de filas | Pruebas unitarias puras |
| Aplicación | Arranque, `seq` consecutivos, `Ack`, resincronización, rechazo, reconexión con el mismo `seq`, ciclo interrumpido | `Sincronizador` con puertos falsos en memoria |
| `grpc` | Bloques (mismo `seq`, reglas solo en el primero, 200 por bloque), un solo stream a lo largo de varios ciclos | Servidor gRPC falso en el mismo proceso |
| `postgres` | Lectura y mapeo de columnas, rol de solo lectura | PostgreSQL real con Testcontainers (crea las vistas con los SQL de `university/db/`) |
| `archivo` | Ida y vuelta del estado y escritura atómica | Carpeta temporal |
| Extremo a extremo | SDK real contra el motor real y la universidad simulada | `lab/run-demo.sh` (con `SIN_CATALOGO_DEMO=1`), `university/start.sh`, `sdk/start.sh` y `POST /combinations` con el token de la universidad |

## Pendiente (propuesta)

1. **Métricas** (último `seq` confirmado, retraso, errores), además del registro.
2. **Más bases de datos** y un archivo de configuración propio si hace falta.
3. **Detección de menor latencia** (CDC, triggers o eventos de la universidad) como otros adaptadores de
   `FuenteAcademica`: es la decisión abierta del [ADR 0010](adr/0010-deteccion-de-cambios-en-el-sdk.md).
4. **Distribución para universidades reales:** guía de instalación, secretos de Docker para la clave de la base y la
   rotación de certificados.
