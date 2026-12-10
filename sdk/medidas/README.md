# Mediciones del SDK sobre la base de la universidad

Cuánto le cuesta al SDK la base de datos de la universidad simulada, en sus dos modos de detección de cambios
(`completa` e `incremental`, ver [sdk/README.md](../README.md#detección-de-cambios-modo-incremental-y-modo-completa) y el
[ADR 0010](../../docs/adr/0010-deteccion-de-cambios-en-el-sdk.md)). Fecha: **2026-12-05**. Son datos de una máquina de
desarrollo con una base **simulada**: sirven para comparar los modos entre sí, no para prometer cifras de una base real
(eso sigue dependiendo del supuesto S3 del ADR 0010).

> **2026-12-09:** la mejora que queda anotada en la conclusión 2 (pedir la huella cada N ciclos) ya está hecha
> (`SDK_HUELLA_CADA`). Su medición, con `medir.py --huella-cada N`, está en
> [`bench/results/2026-12-09-huella-cada-n.md`](../../bench/results/2026-12-09-huella-cada-n.md) y sus datos en
> `2026-12-09-huella-cada/`. Las tablas de abajo son del 2026-12-05 y corresponden a `N = 1` (la huella en todos los ciclos).

> **2026-12-10:** el intervalo de lectura ahora es adaptable (`SDK_INTERVALO_MIN_MS` / `SDK_INTERVALO_MAX_MS`) y la huella se calcula por
> tiempo (`SDK_HUELLA_CADA_MS`). Comparación fijo 2 s / fijo 500 ms / adaptable, en reposo y con tráfico:
> [`bench/results/sdk-intervalo-adaptable.md`](../../bench/results/sdk-intervalo-adaptable.md), datos en `2026-12-10-intervalo-adaptable/`
> (`medir.py --intervalo-ms 2000`, `--intervalo-ms 500`, sin opciones = adaptable; `--intervalo-min-ms`, `--intervalo-max-ms`,
> `--huella-cada-ms`, `--pausa-sonda` y `--etiqueta`; el resumen trae también el p99 del retraso). Las tablas de abajo son de 2026-12-05
> (intervalo fijo de 2 s, huella en todos los ciclos).

## Qué se midió y cómo

Cada corrida dura **3 minutos** (el modo `ninguno` es la referencia sin SDK, 1 minuto) y se repite en dos escenarios:

- **reposo**: nadie matricula; es el costo constante del SDK.
- **tráfico**: [`university/tools/trafico.py`](../../university/tools/trafico.py) hace **5 inscripciones o cancelaciones por segundo**
  por la API (300 estudiantes, 30 % de cancelaciones, semilla 1; unas 845 operaciones por corrida, de las que ~750 cambian un cupo).

Antes de cada corrida se recargan los datos de la universidad (misma semilla: mismo punto de partida), se reinicia el SDK en
el modo pedido y se pone en cero `pg_stat_statements`. Durante la corrida:

| Medida | De dónde sale |
|---|---|
| **Tiempo de las consultas del SDK** (ms por minuto) y **filas leídas** | `pg_stat_statements`, solo las consultas del rol `sdk_lector`. Es tiempo de ejecución dentro de la base (no incluye conectar ni planificar). Dividido entre la duración da el "% de 1 CPU" |
| **CPU de la base** (media, %) | `docker stats` del contenedor `universidad-db-1`, una muestra cada ~2 s. **Es ruidosa**: incluye las escrituras de la API y a este tamaño las diferencias entre modos están cerca del ruido (la base sin SDK marcó 1,2 a 1,9 %) |
| **Retraso** | [`sonda_retraso.py`](../../university/tools/sonda_retraso.py): 20 cambios de cupo (10 a 0 y 10 de vuelta) por la API de administración; desde que la API responde, consulta `POST /combinations` al motor cada 150 ms hasta ver el cambio. "1.ª réplica" = la primera vez que lo ve alguna réplica; "3 seguidas" = tres respuestas seguidas (con el balanceador repartiendo en rotación entre las 3 réplicas, ya lo ven todas). Incluye el tiempo de las propias consultas de la sonda (~300 ms para las 3 seguidas) |
| **Sin pérdidas ni cambios fantasma** | [`verificar_motor.py`](../../university/tools/verificar_motor.py) al terminar (con 6 s de espera): para unas 250 a 290 asignaturas, ninguna oferta del motor tiene cupo 0 en la base, y una asignatura aparece "sin opciones" **si y solo si** todos sus grupos están llenos. Si el SDK hubiera perdido un cambio, una de las dos condiciones fallaría |

Reproducir (necesita el motor con `SIN_CATALOGO_DEMO=1`, `university/start.sh` y Docker; recarga los datos de la universidad):

```sh
python3 sdk/medidas/medir.py --modo incremental --escenario trafico --duracion 180 --tamano 1871-grupos --salida sdk/medidas/mi-corrida
python3 sdk/medidas/medir.py --modo incremental --escenario reposo --huella-cada 1 --duracion 120 --salida sdk/medidas/mi-corrida-n1   # SDK_HUELLA_CADA
python3 sdk/medidas/medir.py --modo completa    --escenario reposo  --duracion 180 --salida sdk/medidas/mi-corrida-2
python3 sdk/medidas/medir.py --modo incremental --escenario trafico --estudiantes 30000 ...   # universidad grande (4 400 grupos)
python3 sdk/medidas/resumir.py sdk/medidas/mi-corrida                                           # tabla Markdown
```

Cada carpeta de corrida trae `resumen.csv`, `consultas.csv` (una fila por consulta del SDK), `cpu.csv` (muestras), `retraso.csv`/`retraso.txt`,
`trafico.csv`/`trafico.txt`, `verificacion.txt` y `sdk.log` (el registro del SDK durante la corrida).

## Resultados: universidad simulada de tamaño por defecto (1 871 grupos, 2 000 estudiantes)

| Modo | Escenario | Consultas del SDK (ms/min) | % de 1 CPU | Filas leídas/min | Lecturas completas / incrementales | CPU de la base (media) | Retraso 1.ª réplica (mediana / p95 / máx, ms) | 3 respuestas seguidas (máx, ms) | Verificación |
|---|---|---|---|---|---|---|---|---|---|
| completa | reposo | 563 | 0,94 % | 113 652 | 89 / 0 | 2,2 % | 1 076 / 1 995 / 2 151 | 2 458 | coincide |
| **incremental** | reposo | **117** | **0,20 %** | **3 915** | 3 / 87 | 1,4 % | 996 / 1 991 / 1 995 | 2 300 | coincide |
| completa | tráfico (5/s) | 570 | 0,95 % | 112 368 | 88 / 0 | 6,5 % | 996 / 1 988 / 2 144 | 2 449 | coincide |
| **incremental** | tráfico (5/s) | **156** | **0,26 %** | **6 043** | 3 / 86 | 5,3 % | 1 300 / 2 133 / 2 138 | 2 445 | coincide |

## Resultados: universidad grande (`--estudiantes 30000`: unos 4 440 grupos y 6 988 franjas horarias)

| Modo | Escenario | Consultas del SDK (ms/min) | % de 1 CPU | Filas leídas/min | Lecturas completas / incrementales | CPU de la base (media) | Retraso 1.ª réplica (mediana / p95 / máx, ms) | 3 respuestas seguidas (máx, ms) | Verificación |
|---|---|---|---|---|---|---|---|---|---|
| completa | reposo | 1 212 | 2,02 % | 227 781 | 87 / 0 | 3,7 % | 1 299 / 2 136 / 2 141 | 2 446 | coincide |
| **incremental** | reposo | **241** | **0,40 %** | **7 912** | 3 / 87 | 2,1 % | 1 072 / 2 134 / 2 142 | 2 447 | coincide |
| completa | tráfico (5/s) | 1 266 | 2,11 % | 225 192 | 86 / 0 | 7,3 % | 1 149 / 1 991 / 2 144 | 2 449 | coincide |
| **incremental** | tráfico (5/s) | **281** | **0,47 %** | **10 081** | 3 / 85 | 5,6 % | 1 222 / 2 135 / 2 139 | 2 443 | coincide |

(Todas con 20 muestras de retraso y **0** muestras sin ver. Las tablas completas, con más columnas, están en
`2026-12-05-1871-grupos/resumen.md` y `2026-12-05-4400-grupos/resumen.md`.)

## Qué se concluye

1. **El modo incremental gasta de 3,7 a 5 veces menos tiempo de base y lee de 19 a 29 veces menos filas** que el modo completo,
   tanto en reposo como con 5 matrículas por segundo, y la ventaja se mantiene (incluso crece un poco) al duplicar el catálogo.
   Los dos modos quedan muy por debajo del tope de TI del ADR 0010 (5 % de CPU): el completo usa del 0,9 % (1 871 grupos) al
   2,1 % (4 400 grupos) de **un** núcleo en consultas.
2. **Lo que queda del costo incremental es casi todo la huella** (`sdk_huellas`): ~85 % del tiempo de las consultas del SDK
   (por ejemplo, a tamaño grande: 609 ms de 3 minutos en huellas contra 95 ms en 3 lecturas completas de respaldo y 9 ms en las
   87 lecturas de cambios). La huella recorre `grupos`, `horarios` y `asignaturas` (es O(grupos), 1,7 a 2,5 ms con 1 871 grupos,
   6,8 ms con ~4 400), mientras que leer los cambios cuesta ~0,1 ms. Una mejora posible, **no implementada**: pedir la huella cada
   N ciclos y no en todos (a costa de ver tarde un borrado o un cambio de créditos); la lectura de cambios no la necesita
   para tener la marca.
3. **El retraso no cambió entre modos**: lo domina el intervalo de lectura (2 s) y el tiempo que el motor tarda en propagar a las
   réplicas. Con 20 muestras por corrida, el máximo fue 2,15 s hasta la primera réplica y 2,46 s hasta tres respuestas seguidas, bajo
   el objetivo de 4 s (con 20 muestras, el p99 no se distingue del máximo).
4. **No se perdió ni se inventó ningún cambio** en las 8 corridas con SDK: la verificación contra la base coincidió siempre. Los
   eventos enviados son **menos** que las operaciones que cambian un cupo (por ejemplo, 770 eventos para ~775 cambios), porque varios
   cambios del mismo grupo dentro de un ciclo se juntan en uno; nunca más.
5. **El costo de escritura del índice nuevo** (`grupos(actualizado_en)`) no se midió por separado; la columna "CPU de la base" con
   tráfico no distingue una diferencia entre modos que se pueda atribuir a él.

## Límites de estas mediciones

- Base simulada pequeña (miles de filas, caben en memoria) en la misma máquina que el motor y la carga. En una base real, con otros
  usuarios y tablas más grandes, el costo de la huella (que recorre tablas completas) podría pesar más: confirmarlo con TI es parte
  de la decisión abierta del ADR 0010.
- `pg_stat_statements` mide el tiempo de ejecución, no el de planificar ni el de abrir conexiones. En las dos modalidades medidas
  el SDK ya reutiliza una sola conexión; la v1 abría una nueva en cada ciclo (esa diferencia no se midió).
- 5 operaciones por segundo es mucho menos que los 30 cambios por segundo del escenario E3 del ADR 0010. Con más tráfico el modo
  incremental lee más filas de cambios (crecen con las matrículas de los últimos `solape` segundos), el completo no cambia.
