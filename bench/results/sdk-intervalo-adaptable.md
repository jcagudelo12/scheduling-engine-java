# Intervalo de lectura adaptable del SDK (2026-12-10)

Qué se midió: qué pasa cuando el SDK (modo `incremental`) deja de leer la base de la universidad cada intervalo **fijo** y lo **adapta**: lee
rápido (cada 500 ms) mientras haya cambios y despacio (hasta cada 2 s) cuando no pasa nada. La idea viene del día de matrícula
([`dia-de-matricula.md`](dia-de-matricula.md)): con el SDK leyendo cada 500 ms las "sugerencias viejas" bajaron del 41 % al 16 %, pero leer
cada 500 ms todo el día cuadruplica las lecturas también cuando nadie matricula. Cómo funciona y cómo se configura:
[`sdk/README.md`](../../sdk/README.md#intervalo-de-lectura-adaptable).

Tres configuraciones, comparadas siempre en las mismas condiciones:

| Nombre | Configuración | Qué es |
|---|---|---|
| **fijo 2 s** | `SDK_INTERVALO_MS=2000` | Como estaba hasta ayer (la base de comparación) |
| **fijo 500 ms** | `SDK_INTERVALO_MS=500` | Rápido siempre |
| **adaptable** | sin variables de intervalo (por defecto: mínimo 500 ms, máximo 2 s, sube ×1,5 tras 3 ciclos sin cambios) | Lo nuevo |

En todas, la huella del catálogo se calcula cada 10 s (`SDK_HUELLA_CADA_MS`, por defecto) y la lectura completa de respaldo cada 60 s: lo único
que cambia entre ellas es el intervalo. (Las medidas del 2026-12-09 usaban "5 ciclos"; con intervalo fijo de 2 s es lo mismo que 10 s, pero con
500 ms serían 2,5 s: por eso la huella pasó a ser por tiempo.)

## 1. El SDK solo: reposo y con tráfico

Herramienta: [`sdk/medidas/medir.py`](../../sdk/medidas/medir.py) (ver [`sdk/medidas/README.md`](../../sdk/medidas/README.md)); datos de cada corrida en
[`sdk/medidas/2026-12-10-intervalo-adaptable/`](../../sdk/medidas/2026-12-10-intervalo-adaptable/). Universidad simulada de 1 871 grupos y 2 000
estudiantes, una máquina de desarrollo.

- **Reposo:** 5 minutos, sin matrículas. Para medir el retraso hay que cambiar algo, así que se hacen **14 cambios de cupo**, uno cada ~20 s
  (`--pausa-sonda 20`), lo bastante espaciados para que el intervalo adaptable vuelva a su máximo entre uno y otro.
- **Tráfico:** 3 minutos con 5 matrículas por segundo (844 operaciones) y 20 mediciones de retraso.

"Consultas" = lo que registra `pg_stat_statements` para el usuario del SDK (tiempo de ejecución dentro de la base, no incluye conectar). "Retraso" =
tiempo desde que la API de la universidad cambia el cupo hasta que **una réplica** del motor lo muestra (la sonda lo mira cada 150 ms, así que los
valores salen en escalones de ~150 ms).

| Escenario | Configuración | Consultas a la base (nº/min) | Consultas (ms/min) | Filas leídas/min | CPU de la base (media) | Retraso p50 / p95 / p99 (ms) | Verificación |
|---|---|---:|---:|---:|---:|---|---|
| reposo | fijo 2 s | 91 | 54,9 | 3 918 | 1,59 % | 863 / 1 723 / 1 872 | todo coincide |
| reposo | fijo 500 ms | 356 | 64,2 | 4 099 | 1,94 % | 313 / 619 / 622 | todo coincide |
| reposo | **adaptable** | 147 | 49,9 | 3 973 | 1,64 % | 1 080 / 1 536 / 1 845 | todo coincide |
| tráfico 5/s | fijo 2 s | 90 | 86,6 | 6 056 | 6,23 % | 1 153 / 1 999 / 2 152 | todo coincide |
| tráfico 5/s | fijo 500 ms | 350 | 172,8 | 11 822 | 6,21 % | 310 / 617 / 618 | todo coincide |
| tráfico 5/s | **adaptable** | 342 | 170,1 | 11 785 | 6,36 % | 310 / 616 / 616 | todo coincide |

Cómo leerlo:

- **Con tráfico**, el adaptable se comporta como el fijo de 500 ms: como hay cambios en casi cada ciclo, se queda en el mínimo. El retraso mediano baja
  de **1,15 s a 0,31 s** (3,7 veces menos) y el p99 de 2,15 s a 0,62 s. El costo para la base se duplica (de 87 a 170 ms de consultas por minuto, 0,14 % →
  0,28 % de **un** núcleo) y las filas leídas también; la CPU de la base no se mueve (la dominan las escrituras de la API, ~6 %).
- **En reposo**, el adaptable cuesta casi lo mismo que el fijo de 2 s (50 contra 55 ms/min; 147 contra 91 consultas por minuto) y menos de la mitad de
  consultas que el fijo de 500 ms (356). Las 147 consultas incluyen los ciclos rápidos que dispara cada uno de los 14 cambios de la prueba: en un
  catálogo de verdad quieto serían ~91, igual que el fijo de 2 s.
- **El retraso en reposo no mejora, y es lo esperado:** el primer cambio después de un rato en silencio espera hasta 2 s (mediana ~1 s), igual que con el
  fijo de 2 s (863 contra 1 080 ms: con solo 14 muestras la diferencia es ruido). Lo que gana el adaptable es el **segundo cambio y los siguientes** de
  una ráfaga, que ya se ven en 0,5 s. Para un día de matrícula (ráfagas largas) es lo que importa; para un cambio aislado nadie pierde nada frente al fijo de 2 s.
- La CPU del propio proceso del SDK (JVM) en reposo: 0,12 % (fijo 2 s), 1,92 % (fijo 500 ms) y 1,28 % el adaptable en esta prueba (que le provoca
  ciclos rápidos con cada cambio).

### Por qué mínimo 500 ms y máximo 2 s

Dos corridas más, con otros valores, con las mismas condiciones:

| Escenario | Configuración | Consultas (nº/min) | Consultas (ms/min) | Retraso p50 / p95 / p99 (ms) |
|---|---|---:|---:|---|
| tráfico 5/s | mínimo **250** ms, máximo 2 s | 661 | 286,9 | 309 / 310 / 769 |
| tráfico 5/s | mínimo **500** ms, máximo 2 s (por defecto) | 342 | 170,1 | 310 / 616 / 616 |
| reposo | mínimo 500 ms, máximo **5 s** | 137 | 52,5 | 924 / 2 758 / 3 224 |
| reposo | mínimo 500 ms, máximo **2 s** (por defecto) | 147 | 49,9 | 1 080 / 1 536 / 1 845 |

- **Mínimo:** bajar a 250 ms casi duplica el costo (287 contra 170 ms/min) y apenas cambia la mediana (la sonda mira cada 150 ms, así que no distingue bien
  por debajo de eso); mejora el p95. No compensa: 500 ms ya es el 80 % de la mejora. Se puede ajustar con `SDK_INTERVALO_MIN_MS`.
- **Máximo:** subirlo a 5 s no ahorra casi nada en esta prueba (el costo en reposo ya es el de la huella y las lecturas completas) y empeora el peor caso del
  primer cambio (de 2 s a 5 s, p99 3,2 s). 2 s deja el peor caso igual que antes de este cambio.
- **Subir ×1,5 tras 3 ciclos vacíos:** desde el último cambio, el intervalo recorre 0,5 → 0,75 → 1,13 → 1,69 → 2 s en unos 14 s. Una pausa de varios segundos dentro de una
  matrícula no lo manda al máximo. Estos dos parámetros (`SDK_INTERVALO_CICLOS_VACIOS`, `SDK_INTERVALO_FACTOR_SUBIDA`) **no se barrieron**: son una elección razonada, no un
  óptimo medido.

## 2. Día de matrícula completo

[`bench/dia-de-matricula.sh`](../../bench/dia-de-matricula.sh) con la configuración `sesion` del informe del día de matrícula (`DM_LOGIN=omitir`: los estudiantes
llegan con la sesión ya abierta), niveles de **2 500 y 5 000** estudiantes en la misma pila (universidad de 5 000 estudiantes, 2 014 grupos con cupos al
50 %, 100 s de ventana de llegadas). Un solo intento por configuración. Resultados completos en
[`dia-de-matricula/`](dia-de-matricula/) (`nivel-sdkint-<config>-<nivel>.json` y `tablas-sdkint-<config>.md`).

Comandos (la etiqueta separa los resultados; `DM_SDK_INTERVALO_MS` fija el intervalo y, sin ella, el SDK usa el adaptable):

```sh
DM_LOGIN=omitir DM_NIVELES="2500 5000" DM_ETIQUETA=sdkint-fijo2000  DM_SDK_INTERVALO_MS=2000 bench/dia-de-matricula.sh
DM_LOGIN=omitir DM_NIVELES="2500 5000" DM_ETIQUETA=sdkint-fijo500   DM_SDK_INTERVALO_MS=500  bench/dia-de-matricula.sh
DM_LOGIN=omitir DM_NIVELES="2500 5000" DM_ETIQUETA=sdkint-adaptable                          bench/dia-de-matricula.sh
```

### 2.500 estudiantes

| Configuración | Éxito de inscripción | `sin_cupo` | Sugerencias viejas | Edad de la vieja p50 / p95 (ms) | Retraso del SDK p50 / p95 / p99 (s) | Lecturas del SDK | Filas leídas | CPU de PostgreSQL (media / p95) | CPU del SDK |
|---|---:|---:|---:|---|---|---:|---:|---|---:|
| fijo 2 s | 88,6 % | 1 611 | 686 (**42,6 %**) | 872 / 2 199 | 1,50 / 2,93 / 4,36 | 54 | 71 010 | 78 / 122 % | 14 % |
| fijo 500 ms | 90,4 % | 1 149 | 187 (**16,3 %**) | 195 / 641 | 0,53 / 1,77 / 2,95 | 196 | 208 147 | 72 / 119 % | 17 % |
| **adaptable** | 90,4 % | 1 171 | 202 (**17,3 %**) | 234 / 657 | 0,53 / 1,27 / 2,36 | 184 | 202 368 | 74 / 123 % | 18 % |

### 5.000 estudiantes

| Configuración | Éxito de inscripción | `sin_cupo` | Sugerencias viejas | Edad de la vieja p50 / p95 (ms) | Retraso del SDK p50 / p95 / p99 (s) | Lecturas del SDK | Filas leídas | CPU de PostgreSQL (media / p95) | CPU del SDK |
|---|---:|---:|---:|---|---|---:|---:|---|---:|
| fijo 2 s | 60,5 % | 5 107 | 1 540 (**30,2 %**) | 838 / 2 239 | 1,56 / 2,92 / 4,22 | 54 | 75 635 | 138 / 198 % | 11 % |
| fijo 500 ms | 60,0 % | 4 204 | 518 (**12,3 %**) | 287 / 714 | 0,67 / 1,91 / 2,75 | 208 | 220 459 | 124 / 196 % | 15 % |
| **adaptable** | 59,8 % | 4 084 | 492 (**12,0 %**) | 267 / 721 | 0,68 / 2,03 / 2,81 | 183 | 198 694 | 122 / 196 % | 15 % |

- **El adaptable da lo mismo que el fijo de 500 ms durante la matrícula**: sugerencias viejas 17 % (contra 43 % con 2 s y 16 % con 500 ms) a 2 500 estudiantes,
  retraso mediano del SDK 0,53 s contra 1,50 s, y el motor casi deja de ofrecer cupos ya llenos al pedir alternativas (28 de 1 068 casos contra 352 de 1 425 con 2 s).
  En 2 500 estudiantes el éxito sube de 88,6 % a 90,4 %.
- **A 5 000 estudiantes el éxito no cambia (60 %)**: ahí manda la capacidad (PostgreSQL llega a 198 % de sus 200 %, la inscripción tiene p95 de 2,7 a 3,7 s) y la competencia
  por los cupos, no la frescura de las sugerencias. Lo que sí cambia es la calidad de lo que se ofrece: sugerencias viejas del 30 % al 12 %.
- **No le cuesta más a PostgreSQL**: la CPU de la base es igual entre configuraciones (las diferencias de 78 a 72 % y de 138 a 122 % son ruido de una sola corrida;
  el SDK lee ~200 000 filas contra ~72 000, pero es un porcentaje mínimo del trabajo de la base, que lo dominan las inscripciones).
- **El adaptable lee casi como el fijo de 500 ms (184 contra 196 lecturas)**: durante los ~100 s de matrícula nunca llegó a esperar los 2 s completos.
- **La consistencia siguió perfecta en los 6 niveles**: 0 grupos sobreinscritos, 0 inscripciones a medias, 0 choques de horario, 0 sobre el tope de créditos, 0 deadlocks y el
  catálogo del motor igual al de la base ("0 de 2 014 grupos distintos"), 0 errores del SDK.

Los números de este informe **no son comparables** con la tabla `sesion` del informe del día de matrícula (otra población, 5 000 en vez de 8 000, otra corrida,
otros ajustes del SDK como la huella por tiempo): comparar siempre dentro de este informe.

## Qué NO se midió, y límites

- **Una sola corrida por configuración**, y pocas muestras de retraso (14 en reposo, 20 con tráfico): los p95 y p99 de las pruebas del SDK solo son
  los valores más altos de unas pocas muestras. Las diferencias grandes (0,31 contra 1,15 s) son claras; las pequeñas (1 080 contra 863 ms en reposo,
  72 contra 78 % de CPU) son ruido.
- **La protección contra una base lenta** (el intervalo no baja de 5 veces la duración de la última lectura) se probó con pruebas unitarias con reloj simulado
  (`IntervaloAdaptableTest`, `SincronizadorIntervaloTest`), **no** con una base realmente lenta o cargada. En estas medidas la lectura tardó ~40 ms (p95 0,04 s),
  así que el piso (5 × 0,04 = 0,2 s) quedó por debajo del mínimo de 500 ms; solo una lectura completa de respaldo (más lenta) podría haberlo superado un ciclo. No se
  leyó `sdk_intervalo_protegido_total` en estas corridas.
- **Una base real** puede tener lecturas mucho más caras que esta simulada (1 871 a 2 014 grupos); `SDK_INTERVALO_MIN_MS` y el factor de protección se ajustan allí.
- No se midió la **huella** por separado en esta ocasión: su costo no depende del intervalo (cada 10 s, unas 6 por minuto, en las tres configuraciones). Su retraso máximo
  y por qué ahora es por tiempo están en [`sdk/README.md`](../../sdk/README.md#retraso-de-lo-que-solo-ve-la-huella).
- La CPU de la base en la prueba del SDK solo es ruidosa (incluye las escrituras de la API); el costo propio del SDK se lee mejor en "consultas (ms/min)".
