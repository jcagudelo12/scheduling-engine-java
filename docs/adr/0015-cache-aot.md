# 0015. Arrancar cada réplica con una caché AOT de la JVM entrenada al construir la imagen

- **Estado:** Aceptado
- **Fecha:** 2026-12-05
- **Relacionado con:** [0005](0005-varias-instancias-con-historial-compartido.md) (las réplicas y su `/ready`),
  [0009](0009-tiempo-maximo-de-la-busqueda.md) (el pico de matrícula que las carga)

## Contexto

Una réplica del motor recién arrancada tarda en servir bien por dos motivos, y cada uno cuesta tiempo justo cuando el balanceador necesita más réplicas (al
escalar durante el pico de matrícula):

1. **Arranque de Spring Boot**, ~4,7 s: la JVM carga, verifica y enlaza miles de clases (JDK, Spring, Tomcat, gRPC, Jackson, las nuestras).
2. **Calentamiento del JIT**, 25-40 s con 2 núcleos ([`Warmup`](../inicio-rapido.md#calentamiento-de-la-jvm)): hasta que el compilador se calma, `/ready` responde `503`.
   Además, el calentamiento por defecto llama a los casos de uso **en proceso**, sin pasar por HTTP: las clases de Tomcat, Spring MVC y los filtros se cargan en las
   **primeras solicitudes reales** ([`bench/results/warmup.md`](../../bench/results/warmup.md)); a 1.200/s esas solicitudes salen con p50 de 160 ms.

El JDK 25 (proyecto Leyden) permite guardar ese trabajo en un archivo, la **caché AOT** ([explicación para principiantes](../conceptos-base.md#caché-aot-de-la-jvm)):
clases ya cargadas y enlazadas ([JEP 483](https://openjdk.org/jeps/483)), perfiles de los métodos calientes ([JEP 515](https://openjdk.org/jeps/515)) y un solo comando para
entrenarla y crearla ([JEP 514](https://openjdk.org/jeps/514), `-XX:AOTCacheOutput`).

## Decisión

La imagen del motor trae una caché AOT entrenada **al construir la imagen** (`Dockerfile`), y cada réplica arranca con `-XX:AOTCache=/app/app.aot`.

- **Jar extraído.** La caché exige el mismo classpath al entrenar y al ejecutar, y el jar "anidado" de Spring Boot no lo da estable: la imagen extrae el jar
  (`java -Djarmode=tools -jar ... extract`) a `/app/sched-server-exec.jar` + `/app/lib/*.jar`. Es lo que recomienda Spring Boot.
- **Entrenamiento con el calentamiento real.** Un `RUN` del `Dockerfile` arranca el motor con `SCHED_AOT_TRAINING=on` ([`AotTraining`](../../server/src/main/java/sched/server/AotTraining.java)):
  sin NATS ni gRPC (no existen al construir la imagen), con un **catálogo inventado en memoria**, ejecuta el calentamiento de siempre (`Warmup`), después pide a `localhost` las rutas HTTP
  (`/combinations`, `/alternatives`, errores, `/health`, `/ready`, métricas; con `SCHED_AUTH=jwt` y una **llave desechable** creada en una etapa aparte del build, montada solo durante ese `RUN`) y sale con código 0.
  La JVM escribe `app.aot` al salir. Así quedan cargadas y perfiladas también las clases que hoy se cargan en las primeras solicitudes de los estudiantes.
- **Mismas opciones de la JVM al entrenar y al ejecutar** (`-XX:+UseSerialGC`, tamaño del heap, `--enable-native-access`) y **la misma JVM exacta**: el entrenamiento corre dentro de la imagen final
  (`eclipse-temurin:25-jre`), no en la del compilador. Si el entrenamiento falla, el build falla.
- **Se puede apagar sin reconstruir:** `JAVA_TOOL_OPTIONS=-XX:AOTMode=off`. Si el archivo falta o no corresponde, la JVM lo ignora y arranca normal (lo comprobamos: cache ausente, `AOTMode=off`, y G1 en vez de Serial arrancan sin caché).
- **Tope del calentamiento más corto con caché.** `SCHED_WARMUP_MAX_S` pasa a tener un valor automático (`0`, por defecto): **60 s sin caché** (como antes) y **25 s** si la JVM está usando la caché
  ([`AotCache`](../../server/src/main/java/sched/server/AotCache.java) lo detecta mirando que el archivo `app.aot` esté mapeado en `/proc/self/maps`, porque el JDK no dice si la aceptó; si la JVM la descartó, vale 60 y el log lo dice: `tope automático de 60 s (caché AOT no usada)`). Un valor explícito sigue mandando.
- **Sin cambios de correctitud:** `/ready` sigue exigiendo catálogo al día y calentamiento terminado; solo cambia cuánto se espera como máximo.

## Medidas

Una réplica de 2 núcleos, 1 GB, recolector Serial, catálogo `itm`, corridas alternadas (n=5), con otras cargas en el equipo; método, rangos y amenazas en
[`bench/results/aot.md`](../../bench/results/aot.md).

| | Antes (master) | Con caché AOT |
|---|--:|--:|
| Hasta `Started SchedServer` | 4,7 s | **2,4 s** |
| Hasta `/ready` (calentamiento completo, tope 60 s) | 31,7 s | 36,7 s (rangos solapados) |
| Hasta `/ready` con el tope automático de 25 s | | **27,8 s** |
| RSS de la JVM al estar lista | 193-197 MB | 214 MB |
| Primeras 500 solicitudes a 400/s: p99 | 63-75 ms | **30-33 ms** |
| Primeras 2.000 solicitudes a 1.200/s: p50 / p99 | 160 ms / 578 ms | **0,9 ms / 42 ms** (con tope de 25 s: 0,9 / 54 ms) |
| Imagen (comprimida) | 171 MB | 191 MB |
| Construcción de la imagen | | +~38 s (una sola vez) |

Resultado honesto: la caché **acelera el arranque a la mitad y mejora mucho las primeras solicitudes**, pero **no acorta el calentamiento por sí sola** (con el mismo criterio de parada el JIT trabaja más, porque ya tiene
perfiles, y `/ready` tarda lo mismo o algo más). El tiempo hasta `/ready` baja (~6 s) solo al acortar el tope, y eso se justifica porque con la caché las primeras solicitudes siguen igual de bien con 25 s;
con 15 s ya no (p99 de las primeras 2.000 a 1.200/s: 202 ms contra 42 ms). No bajó el uso de memoria: sube ~20 MB.

## Consecuencias

- **Más rápido:** arranque de la aplicación (-2,3 s), primeras solicitudes de cada réplica nueva (clave al escalar durante el pico) y `/ready` ~6 s antes.
- **Más lento / más grande:** el `docker build` tarda ~38 s más y la imagen pesa ~20 MB más (81 MB de caché); RSS +~20 MB.
- **Riesgos y cómo se cubren:**
  - La caché **solo vale para esta JVM exacta, este classpath y estas opciones**. Cualquier cambio de código, de dependencias, de la imagen base o de las opciones del `ENTRYPOINT` exige reconstruir
    la imagen (el `RUN` de entrenamiento lo hace solo, porque se invalida con la capa anterior). Las opciones del entrenamiento y del `ENTRYPOINT` están duplicadas en el `Dockerfile`: hay que cambiarlas a la vez
    (un comentario lo recuerda). Si no coinciden, la JVM ignora la caché con una advertencia y la réplica arranca como antes, pero con el tope de 60 s.
  - Las opciones de módulos deben coincidir: arrancar sin `--enable-native-access=ALL-UNNAMED` hace que la JVM **descarte** la caché (lo comprobamos; avisa con `[error][aot]` y arranca igual). Un recolector distinto
    la acepta, pero ya no es con el que se entrenó: para cambiarlo, redefina el `ENTRYPOINT` **y** el paso de entrenamiento.
  - El entrenamiento es un camino de código más (`SCHED_AOT_TRAINING=on`): no abre NATS ni gRPC, solo HTTP en `localhost`, y no se activa sin esa variable; lo prueba `AotTrainingTest` (sin Docker). Nunca debe usarse en una réplica real
    (arranca, se entrena y sale).
  - Construir para otra arquitectura con emulación (QEMU) puede no escribir la caché: construir en la arquitectura de destino.
  - La llave del entrenamiento es desechable y no queda en ninguna capa de la imagen (se monta solo en ese `RUN`).
- **Sin verificar:** con `SCHED_AUTH=jwt` y ~3.500/s (el pico real) no se repitió la comparación (a 3.000/s sin token la réplica de 2 núcleos de este equipo se satura en todas las variantes); y la caché no se probó en otra arquitectura
  ni con otra versión de `eclipse-temurin:25-jre` distinta de la usada en el build (siempre se entrena en la misma imagen base).

## Alternativas consideradas

- **Solo `-XX:SharedArchiveFile` (CDS clásico de clases del JDK y de la aplicación):** menos ganancia (no guarda perfiles ni enlaza clases); la caché AOT incluye lo mismo y más con un solo archivo.
- **CRaC (Coordinated Restore at Checkpoint):** restaura un proceso ya caliente en milisegundos, pero necesita un JDK con soporte (no está en `eclipse-temurin`), un checkpoint por réplica o imagen con privilegios de Linux
  (`CAP_SYS_ADMIN`/CRIU), y cierra las conexiones (NATS, gRPC) antes del checkpoint. Demasiada operación para una imagen de desarrollo y demostración; se reconsidera si el arranque pasa a ser un problema de verdad.
- **GraalVM *native image*:** arranque en milisegundos y poca memoria, pero compilación larga y frágil con Spring, gRPC y Netty (reflexión y recursos que hay que declarar), y **el pico se sirve peor**: sin el JIT de la JVM el rendimiento
  máximo es menor (el motor es CPU puro). Se descarta por ahora.
- **`jlink` (JRE mínima en la imagen):** no se evaluó a fondo. Reduciría la imagen en ~50-70 MB, pero la caché AOT debe entrenarse con exactamente ese runtime y el módulo set de Spring/gRPC/Tomcat es amplio; el RSS depende casi
  todo del heap y de Metaspace, no del JRE. El riesgo de romper la compatibilidad de la caché supera el beneficio; se puede retomar si el tamaño de la imagen importa.
- **Acortar el calentamiento fijando `SCHED_WARMUP_MAX_S` más bajo siempre:** sin caché, el JIT sin terminar sí se nota (véase `warmup.md`). Por eso el tope corto solo aplica cuando la JVM usa la caché.
- **Activar `SCHED_WARMUP_HTTP=on` en producción para cargar las clases de Tomcat y Spring MVC antes de `/ready`:** alarga ~25 s el arranque de cada réplica (`warmup.md`); el entrenamiento HTTP al construir la imagen lo consigue una sola vez.
