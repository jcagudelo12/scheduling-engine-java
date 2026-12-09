# La huella del SDK cada N ciclos (2026-12-09)

Qué se midió: cuánto le ahorra a la base de la universidad que el SDK (modo `incremental`) calcule la **huella** del catálogo
(`sdk_huellas`) solo en 1 de cada N ciclos (`SDK_HUELLA_CADA`) y no en todos, y qué se pierde a cambio. Método, herramienta y
límites: [`sdk/medidas/README.md`](../../sdk/medidas/README.md) (`medir.py --huella-cada N`). Datos de cada corrida:
[`sdk/medidas/2026-12-09-huella-cada/`](../../sdk/medidas/2026-12-09-huella-cada/).

Condiciones: universidad simulada de **1 871 grupos**, 2 000 estudiantes, una sola máquina de desarrollo, intervalo de 2 s,
lectura completa de respaldo cada 60 s. Cada corrida dura **2 minutos** (no 3 como las del 2026-12-05) y se repite en reposo y con
**5 matrículas por segundo** (~550 operaciones). 20 muestras de retraso por corrida. `N = 1` es el comportamiento anterior.

## Resultados

| Escenario | N | Consultas del SDK (ms/min) | % de 1 CPU | Retraso 1.ª réplica (mediana / p95 / máx, ms) | Verificación |
|---|---|---|---|---|---|
| reposo | 1 | 148,6 | 0,248 % | 1 485 / 2 012 / 2 034 | todo coincide |
| reposo | **5** | **47,1** (-68 %) | 0,078 % | 1 539 / 1 991 / 2 003 | todo coincide |
| reposo | 10 | 42,4 (-71 %) | 0,071 % | 1 539 / 1 991 / 2 002 | todo coincide |
| reposo | 30 | 37,6 (-75 %) | 0,063 % | 1 307 / 1 840 / 1 842 | todo coincide |
| tráfico (5/s) | 1 | 171,8 | 0,286 % | 1 688 / 2 144 / 2 149 | todo coincide |
| tráfico (5/s) | **5** | **83,4** (-51 %) | 0,139 % | 1 381 / 1 991 / 2 143 | todo coincide |
| tráfico (5/s) | 10 | 64,7 (-62 %) | 0,108 % | 1 612 / 1 990 / 1 998 | todo coincide |

Todas con **0** muestras de retraso sin ver y sin pérdidas ni cambios inventados (verificación contra la base al terminar).

Por consulta, en la corrida en reposo (2 minutos, tiempo de ejecución dentro de la base según `pg_stat_statements`):

| Consulta | N = 1 | N = 5 |
|---|---|---|
| Huella (`sdk_huellas`) | 60 llamadas, 240,3 ms | 13 llamadas, 50,1 ms (-79 %) |
| Solo la hora (`SELECT now()`), en los ciclos sin huella | no existe | 47 llamadas, 0,33 ms en total |
| Lectura de cambios | 58 llamadas, 7,8 ms | 58 llamadas, 8,5 ms |
| Lecturas completas (arranque y respaldo) | 2, 41,5 ms | 2, 30,3 ms |

## Qué se concluye

1. **La huella era ~80 % del tiempo de consulta del SDK y con N = 5 baja ~79 %**: el total del SDK pasa de 149 a 47 ms por minuto en
   reposo (-68 %) y de 172 a 83 con tráfico (-51 %; con tráfico pesan más las lecturas de cambios, que no se tocan). La hora de la base
   que se sigue necesitando en cada ciclo (la marca) sale de un `SELECT now()` que cuesta ~0,007 ms.
2. **Pasar de N = 5 a N = 10 o 30 gana poco** (3 a 7 puntos porcentuales en reposo, 11 con tráfico) y alarga el peor retraso de un
   borrado de 10 s a 20 s o 60 s. Por eso el valor por defecto es **N = 5**: el codo de la curva.
3. **Las filas leídas no cambian** (la huella devuelve una sola fila, la consulta nueva también): el ahorro está en lo que la base
   recorre por dentro, no en lo que devuelve.
4. **El retraso de los cambios de cupo no cambia** (lo domina el intervalo de 2 s; las diferencias entre corridas son ruido de 20
   muestras): esos cambios los ve la lectura de cambios en cada ciclo, sin depender de la huella.
5. **Lo que sí empeora, a propósito:** un grupo **borrado** o un cambio de **créditos o tope** (lo único que solo ve la huella) se ve hasta
   N ciclos después: ~10 s con N = 5, y nunca más que la lectura completa de respaldo (60 s). La sonda de retraso solo mide cambios de
   cupo, así que esto **no** se midió con la base real sino que se demuestra con pruebas
   (`LectorIncrementalTest`, `FuentePostgresTest`) y por construcción. Detalle en
   [`sdk/README.md`](../../sdk/README.md#retraso-de-lo-que-solo-ve-la-huella).

## Límites

- Base pequeña en la misma máquina que el motor y la carga: el ahorro absoluto (~100 ms por minuto, 0,17 % de un núcleo) es
  pequeño. La huella es O(grupos): en una base más grande el ahorro crece con ella (a 4 400 grupos la huella cuesta ~3 veces
  más, ver [las medidas del 2026-12-05](../../sdk/medidas/README.md)); no se repitió esta serie con ese tamaño.
- 2 minutos por corrida y 20 muestras de retraso: la mediana y el máximo del retraso se distinguen mal del ruido.
- Una sola corrida por configuración.
