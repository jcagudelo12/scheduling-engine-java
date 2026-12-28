# Comparación con otros buscadores: CP-SAT y Choco

Fecha: 2026-12-28. Módulo [`comparison/`](../../comparison/README.md), sobre `main` en `80d1d2d` (el código del motor no se
tocó). Pregunta: ¿el buscador propio (`ForwardCheckingSolver` y su `RankedSearch`) **da las mismas respuestas** que
buscadores externos reconocidos, y **cuánto tarda** frente a ellos?

**Palabras que se usan.** *Buscador* o *solver*: la parte que encuentra las combinaciones de horario. *Mediana*: el valor
del medio (la mitad de las mediciones tarda menos). *p95*: el 95 % tarda menos que eso. *Cortada*: llegó al tiempo máximo
y respondió con lo que tenía (`complete=false`). *Armado*: traducir el problema al formato de la librería. *Presolve*: la
simplificación que CP-SAT hace al modelo antes de buscar.

## Resumen corto

1. **Mismas respuestas.** 1.750 problemas al azar en las pruebas y 18.056 comparaciones durante la medición:
   **ninguna diferencia** entre el motor y CP-SAT o Choco con la configuración usada.
2. **Se halló un fallo en CP-SAT, no en el motor** (§3): con presolve y un objetivo con pesos muy grandes, dio por
   óptima una combinación que no lo era.
3. **En el caso común el motor es mucho más rápido.** En los 58 casos medidos su mediana fue menor que la de los tres
   externos; en los sintéticos, entre 89 y 1.198 veces menor que CP-SAT con un hilo y entre 13 y 2.200 veces menor que
   Choco.
4. **En la cola difícil no siempre gana el motor** (§5). En 4 de los 58 casos algún externo tuvo mejor p95 y máximo, y
   hubo **una solicitud que el motor no terminó en 5 s y CP-SAT sí** (0,7 s con un hilo; 0,36 s con ocho).

## 1. Qué se midió y cómo

| | |
|---|---|
| Equipo | AMD Ryzen 7 2700 (8 núcleos, 16 hilos), 31 GiB; CachyOS, Linux 7.4.0; regulador de frecuencia `schedutil`, sin *boost* |
| Java | OpenJDK 25.0.5.1, opciones de fábrica (G1, memoria máxima 8 GB) |
| Versiones | OR-Tools 9.15.6755, Choco 6.0.5, motor en `80d1d2d` |
| Solicitud | del problema a las 5 mejores combinaciones (como en producción), **incluido armar el modelo**; el filtrado del catálogo es común y no se cuenta |
| Tiempo máximo | 5 s para todos; aparte, 150 ms (el límite por defecto del motor, `SCHED_SEARCH_TIMEOUT_MS`) |
| Hilos | uno para todos, más una fila de CP-SAT con ocho |
| Método | calentamiento de la JVM (8 s por buscador), orden de los buscadores rotado, rondas repetidas; la corrida duró 29 minutos |

```sh
./mvnw -Pcomparacion -pl comparison -am package -DskipTests
python3 bench/generate_scenario.py --profile itm --plans bench/itm/planes.json --out-dir comparison/target/itm
python3 bench/generate_scenario.py --profile itm --plans bench/itm/planes.json --jornada-sede --out-dir comparison/target/itm-jornada-sede
java -jar comparison/target/sched-comparison-0.1.0.jar --completa --reales comparison/target/itm --jornada-sede comparison/target/itm-jornada-sede
```

**Casos.** (a) Los del estudio de solvers que ya existía
([`SolverComparisonBenchmark`](../../benchmarks/src/main/java/sched/benchmarks/SolverComparisonBenchmark.java)): matrícula
con costo y sin solución. (b) Sintéticos de 4 a 12 cursos (12 es el tope del motor) y de 8 o 16 grupos, con la semilla en
el nombre (`10x8` = 10 cursos de 8 grupos), ordenados por cupo, por días, por días+huecos+franjas y por cambios de sede.
(c) Materias reales del ITM con [`generate_scenario.py`](../generate_scenario.py): la oferta normal y la de jornadas y
sedes. De cada variante, 20 solicitudes **típicas** (al azar) y 10 **difíciles** (aquellas en que el **motor** explora más
nodos; elegirlas así juega en contra suya). Las variantes son las de la cola documentada en
[`cola-de-busqueda.md`](cola-de-busqueda.md): criterios, tope diario de 4 h y ambos.

El modelo que reciben los externos y la configuración elegida están en
[`comparison/README.md`](../../comparison/README.md#cómo-se-les-planteó-el-problema-a-los-externos).

## 2. ¿Dan las mismas respuestas?

- [`CorrectnessTest`](../../comparison/src/test/java/sched/comparison/CorrectnessTest.java): 1.750 problemas de semilla
  fija (1 a 7 cursos, hasta 8 grupos; con y sin solución; cada criterio, pares, todos juntos, criterio previo, solo
  costo, sin orden; tope diario en un tercio). Motor, CP-SAT, Choco y la enumeración exhaustiva coinciden en los
  puntajes y en los grupos (con criterios), en los costos (con costo) o en la cantidad, y cada horario pasa una revisión
  independiente.
- Medición: 18.056 respuestas completas de los externos comparadas con la del motor, 0 diferencias. Las cortadas no se
  comparan: no son definitivas.

## 3. Fallo hallado en CP-SAT

Al principio CP-SAT usaba su presolve de fábrica y un solo objetivo ponderado (los cinco criterios y los ids en un número
de hasta 2^40). En la semilla 42 de "todos los criterios" (5 cursos, 15 grupos, orden `avoid`, `campus_changes`, `seats`,
`days`, `gaps`, sin tope), la tercera combinación la declaró `OPTIMAL` con valor 212.600.545.380; **el mismo modelo sin
presolve halla una de 211.995.488.625**, que es la del motor y la de la enumeración exhaustiva.

| Posición | Motor y enumeración: `avoid`, sede, cupo, días, huecos | CP-SAT con presolve |
|---|---|---|
| 3.ª | 40, **0**, 0, 5, 300 | 40, **2**, 7, 4, 300 |

**¿Y si el error estuviera en nuestra traducción?** Se comprobó aparte que no: a ese **mismo modelo**, con presolve, se le
fijó la solución de 211.995.488.625 y la aceptó como válida. Es decir, CP-SAT admite una solución mejor que la que declaró
óptima. El resultado equivocado se repitió con 5 semillas y con uno y ocho hilos, y `CpModel.validate()` no reporta errores.

Para reproducirlo, quite `@Disabled` de `cpSatWithPresolveAndLargeWeights` en `CorrectnessTest`. Sin presolve, o con un
criterio a la vez, o sin la cota "la siguiente no puede ser mejor que la anterior", las respuestas fueron correctas. No se
investigó la causa dentro de OR-Tools ni se redujo a un modelo mínimo. Por eso se mide **sin presolve** (además, fue más
rápido en los casos del piloto). Lo práctico: con un externo también hay que probar la corrección.

## 4. Tiempos

Cada celda es **mediana / p95 / máximo, en milisegundos**, con tiempo máximo de 5 s. Las tablas con la cantidad de
mediciones y el armado aparte están en [`resumen-completa.md`](comparacion-con-otros-buscadores/resumen-completa.md), y
cada medición en [`mediciones-completa.csv.gz`](comparacion-con-otros-buscadores/mediciones-completa.csv.gz). Donde una ronda es
muy lenta hay pocas mediciones (hasta 3): ahí p95 y máximo coinciden y dicen poco.

### Casos del estudio de solvers que ya existía

| caso | motor | cp-sat (1 hilo) | choco (1 hilo) | cp-sat (8 hilos) |
|---|---|---|---|---|
| matrícula 7x6 con costo (semilla 42) | 0.053 / 0.114 / 0.134 | 16.1 / 19.8 / 22.8 | 0.910 / 1.04 / 2.14 | 21.1 / 27.5 / 36.2 |
| sin solución 7x8 | 0.040 / 0.109 / 0.222 | 0.826 / 1.06 / 1.24 | 0.347 / 0.449 / 0.494 | 2.76 / 3.42 / 3.79 |

### Tamaños crecientes (sintéticos)

| caso | motor | cp-sat (1 hilo) | choco (1 hilo) | cp-sat (8 hilos) |
|---|---|---|---|---|
| 4x8 seats (semilla 1408) | 0.036 / 0.072 / 0.076 | 8.17 / 10.9 / 17.0 | 0.642 / 0.796 / 1.20 | 19.4 / 21.2 / 21.7 |
| 6x8 seats (semilla 1608) | 0.041 / 0.084 / 0.092 | 18.6 / 26.3 / 38.3 | 1.54 / 1.88 / 4.05 | 24.1 / 42.6 / 146.2 |
| 8x8 seats (semilla 1808) | 0.059 / 0.136 / 0.164 | 29.3 / 39.2 / 45.8 | 1.38 / 1.85 / 3.75 | 29.5 / 43.0 / 243.2 |
| 8x16 seats (semilla 1816) | 0.072 / 0.093 / 0.167 | 33.5 / 41.0 / 44.9 | 3.30 / 4.39 / 8.94 | 61.1 / 91.3 / 202.7 |
| 10x8 seats (semilla 2008) | 0.110 / 0.136 / 0.272 | 32.0 / 35.2 / 43.4 | 4.30 / 5.10 / 5.82 | 31.0 / 38.8 / 56.3 |
| 12x8 seats (semilla 2208) | 0.233 / 0.289 / 0.584 | 52.7 / 58.8 / 64.3 | 6.01 / 6.97 / 13.6 | 37.4 / 49.3 / 129.4 |
| 12x16 seats (semilla 2216) | 0.244 / 0.265 / 0.325 | 90.7 / 103.9 / 149.2 | 6.31 / 8.57 / 15.5 | 111.3 / 120.9 / 273.1 |
| 4x8 days (semilla 1408) | 0.058 / 0.071 / 0.107 | 23.3 / 26.6 / 27.3 | 0.908 / 1.08 / 1.20 | 20.5 / 22.8 / 42.5 |
| 6x8 days (semilla 1608) | 0.098 / 0.217 / 0.240 | 24.0 / 31.2 / 41.6 | 1.65 / 2.15 / 4.43 | 24.8 / 50.5 / 147.8 |
| 8x8 days (semilla 1808) | 0.274 / 0.466 / 0.687 | 60.5 / 66.7 / 73.3 | 3.53 / 4.63 / 9.27 | 31.3 / 38.8 / 84.6 |
| 8x16 days (semilla 1816) | 0.569 / 0.728 / 1.02 | 50.9 / 52.6 / 56.9 | 9.72 / 10.7 / 10.9 | 43.3 / 50.2 / 101.7 |
| 10x8 days (semilla 2008) | 0.695 / 0.866 / 1.65 | 101.1 / 111.1 / 118.6 | 9.46 / 11.9 / 17.0 | 40.3 / 64.7 / 160.1 |
| 12x8 days (semilla 2208) | 0.683 / 1.22 / 1.62 | 127.8 / 141.1 / 179.8 | 13.7 / 17.3 / 20.9 | 46.8 / 146.4 / 178.6 |
| 12x16 days (semilla 2216) | 1.47 / 2.54 / 3.71 | 608.4 / 644.4 / 644.4 | 194.8 / 217.5 / 217.5 | 561.1 / 642.5 / 642.5 |
| 4x8 days+gaps+avoid (semilla 1408) | 0.197 / 0.268 / 0.428 | 55.3 / 58.0 / 58.8 | 4.87 / 5.67 / 7.23 | 35.7 / 39.0 / 49.5 |
| 6x8 days+gaps+avoid (semilla 1608) | 0.407 / 0.523 / 0.953 | 84.2 / 88.0 / 88.6 | 12.5 / 15.6 / 25.9 | 48.5 / 59.0 / 63.0 |
| 8x8 days+gaps+avoid (semilla 1808) | 2.62 / 3.50 / 6.96 | 257.0 / 273.4 / 273.4 | 53.6 / 63.1 / 78.8 | 63.1 / 76.8 / 77.7 |
| 8x16 days+gaps+avoid (semilla 1816) | 2.81 / 3.43 / 4.18 | 259.8 / 271.4 / 271.4 | 586.8 / 659.0 / 659.0 | 70.7 / 75.5 / 77.7 |
| 10x8 days+gaps+avoid (semilla 2008) | 17.5 / 25.6 / 27.7 | 1594.1 / 1631.7 / 1631.7 | 1387.2 / 1408.1 / 1408.1 | 429.4 / 495.6 / 495.6 |
| 12x8 days+gaps+avoid (semilla 2208) | 16.6 / 19.8 / 26.2 | 1787.2 / 1807.5 / 1807.5 | 482.7 / 511.2 / 511.2 | 288.5 / 319.0 / 319.0 |
| 12x16 days+gaps+avoid (semilla 2216) | 41.6 / 51.1 / 52.1 | 3981.0 / 4064.3 / 4064.3 | 4987.7 / 5000.2 / 5000.2 (1 de 3 cortadas) | 700.0 / 708.8 / 708.8 |
| 4x8 campus_changes (semilla 1408) | 0.076 / 0.159 / 0.178 | 20.6 / 27.5 / 52.0 | 6.03 / 7.26 / 10.5 | 40.7 / 56.8 / 184.7 |
| 6x8 campus_changes (semilla 1608) | 0.066 / 0.078 / 0.084 | 28.3 / 30.5 / 34.0 | 6.96 / 8.00 / 8.28 | 50.1 / 54.1 / 56.2 |
| 8x8 campus_changes (semilla 1808) | 0.154 / 0.204 / 0.369 | 183.2 / 187.4 / 187.4 | 18.9 / 21.3 / 28.3 | 86.0 / 114.4 / 127.3 |
| 8x16 campus_changes (semilla 1816) | 0.379 / 0.444 / 0.513 | 107.3 / 112.7 / 136.5 | 834.7 / 873.8 / 873.8 | 140.8 / 152.5 / 152.5 |
| 10x8 campus_changes (semilla 2008) | 0.670 / 0.776 / 1.74 | 196.2 / 212.8 / 212.8 | 396.6 / 403.0 / 403.0 | 121.6 / 159.8 / 200.2 |
| 12x8 campus_changes (semilla 2208) | 2.28 / 3.45 / 5.70 | 1529.7 / 1554.0 / 1554.0 | 4999.9 / 5000.1 / 5000.1 (3 de 3 cortadas) | 153.4 / 268.8 / 268.8 |
| 12x16 campus_changes (semilla 2216) | 4.82 / 8.84 / 12.0 | 449.9 / 455.1 / 455.1 | 5000.4 / 5000.4 / 5000.4 (3 de 3 cortadas) | 360.3 / 482.2 / 482.2 |

### Materias reales del ITM

| caso | motor | cp-sat (1 hilo) | choco (1 hilo) | cp-sat (8 hilos) |
|---|---|---|---|---|
| ITM por defecto, típicas | 0.045 / 0.443 / 1.13 | 16.3 / 132.9 / 179.2 | 2.16 / 38.3 / 630.3 | 28.8 / 201.9 / 246.3 |
| ITM por defecto, difíciles | 2.80 / 8.29 / 13.3 | 185.2 / 251.2 / 257.7 | 47.9 / 4999.6 / 5000.0 (3 de 30 cortadas) | 160.7 / 283.6 / 453.3 |
| ITM days, típicas | 0.045 / 1.40 / 1.80 | 20.1 / 147.0 / 159.1 | 2.38 / 25.5 / 34.3 | 27.8 / 130.9 / 146.7 |
| ITM days, difíciles | 2.21 / 3.08 / 7.77 | 132.6 / 227.2 / 237.9 | 67.3 / 92.0 / 97.8 | 125.0 / 236.0 / 379.7 |
| ITM gaps, típicas | 0.152 / 41.6 / 149.2 | 52.2 / 1018.7 / 1258.1 | 13.1 / 4999.9 / 4999.9 (4 de 20 cortadas) | 40.3 / 547.7 / 712.5 |
| ITM gaps, difíciles | 32.5 / 1395.3 / 1409.4 | 541.8 / 1405.0 / 1414.6 | 4999.5 / 5000.1 / 5000.1 (9 de 10 cortadas) | 289.0 / 690.9 / 754.4 |
| ITM days+gaps+avoid, típicas | 0.156 / 34.8 / 107.0 | 75.3 / 904.1 / 1383.9 | 11.7 / 4999.4 / 4999.7 (4 de 20 cortadas) | 57.6 / 378.8 / 941.1 |
| ITM days+gaps+avoid, difíciles | 51.0 / 260.7 / 284.1 | 759.5 / 1999.8 / 2024.6 | 4999.5 / 5000.0 / 5000.0 (10 de 10 cortadas) | 451.4 / 868.5 / 1082.4 |
| ITM por defecto, tope 4 h, típicas | 0.047 / 0.197 / 0.409 | 15.2 / 88.4 / 115.5 | 2.10 / 4999.4 / 4999.9 (4 de 40 cortadas) | 28.1 / 138.5 / 203.6 |
| ITM por defecto, tope 4 h, difíciles | 36.5 / 5000.1 / 5000.1 (2 de 20 cortadas) | 413.5 / 845.0 / 868.9 | 4999.2 / 4999.8 / 4999.8 (6 de 10 cortadas) | 291.0 / 368.7 / 395.7 |
| ITM days+gaps+avoid, tope 4 h, típicas | 0.107 / 1.76 / 4.02 | 66.5 / 1222.8 / 1735.6 | 8.29 / 4999.5 / 4999.8 (3 de 20 cortadas) | 48.2 / 261.7 / 635.8 |
| ITM days+gaps+avoid, tope 4 h, difíciles | 50.7 / 124.6 / 136.2 | 5000.7 / 5006.9 / 5006.9 (7 de 10 cortadas) | 4999.6 / 5000.2 / 5000.2 (10 de 10 cortadas) | 2189.9 / 5022.5 / 5022.5 (4 de 10 cortadas) |
| ITM campus_changes, típicas | 0.062 / 0.706 / 0.812 | 9.58 / 52.7 / 68.7 | 0.855 / 5.41 / 13.1 | 24.7 / 79.6 / 150.1 |
| ITM campus_changes, difíciles | 0.742 / 1.45 / 1.91 | 52.1 / 86.6 / 94.0 | 4.65 / 7.77 / 18.9 | 70.4 / 143.5 / 147.5 |
| ITM jornada y sede por defecto, típicas | 0.029 / 0.118 / 0.287 | 8.49 / 59.7 / 73.6 | 0.536 / 7.97 / 14.8 | 17.9 / 58.7 / 169.8 |
| ITM jornada y sede por defecto, difíciles | 1.71 / 566.8 / 599.8 | 151.6 / 315.3 / 318.7 | 124.2 / 4999.8 / 4999.8 (2 de 20 cortadas) | 102.3 / 649.6 / 655.2 |
| ITM jornada y sede days, típicas | 0.029 / 0.536 / 0.910 | 9.35 / 72.3 / 191.3 | 0.560 / 18.9 / 24.7 | 18.9 / 58.8 / 139.9 |
| ITM jornada y sede days, difíciles | 0.935 / 2.23 / 2.44 | 114.0 / 290.3 / 291.8 | 35.7 / 140.3 / 147.1 | 60.9 / 130.2 / 154.8 |
| ITM jornada y sede gaps, típicas | 0.029 / 0.833 / 4.61 | 10.4 / 93.6 / 218.0 | 1.08 / 31.7 / 5000.1 (3 de 60 cortadas) | 22.3 / 79.3 / 115.7 |
| ITM jornada y sede gaps, difíciles | 15.0 / 25.3 / 31.4 | 307.5 / 895.1 / 916.5 | 4999.6 / 5000.2 / 5000.2 (8 de 10 cortadas) | 157.8 / 381.1 / 391.2 |
| ITM jornada y sede days+gaps+avoid, típicas | 0.061 / 1.71 / 7.15 | 20.0 / 234.6 / 643.3 | 2.37 / 26.1 / 1078.8 | 26.8 / 144.5 / 424.9 |
| ITM jornada y sede days+gaps+avoid, difíciles | 20.5 / 56.7 / 68.4 | 581.7 / 2364.4 / 2399.0 | 4999.2 / 4999.8 / 4999.8 (6 de 10 cortadas) | 329.3 / 930.9 / 960.3 |
| ITM jornada y sede por defecto, tope 4 h, típicas | 0.030 / 0.180 / 0.243 | 7.13 / 52.1 / 115.0 | 0.711 / 16.5 / 33.3 | 15.5 / 108.9 / 154.5 |
| ITM jornada y sede por defecto, tope 4 h, difíciles | 6.18 / 3945.3 / 3964.7 | 86.1 / 1209.3 / 1233.8 | 1561.6 / 5000.0 / 5000.0 (3 de 10 cortadas) | 100.4 / 390.2 / 409.1 |
| ITM jornada y sede days+gaps+avoid, tope 4 h, típicas | 0.042 / 0.825 / 5.69 | 12.4 / 372.4 / 3279.9 | 2.01 / 39.0 / 4999.9 (3 de 60 cortadas) | 21.2 / 101.5 / 829.7 |
| ITM jornada y sede days+gaps+avoid, tope 4 h, difíciles | 32.6 / 222.5 / 228.8 | 4343.7 / 5005.5 / 5005.5 (5 de 10 cortadas) | 4999.5 / 5000.1 / 5000.1 (10 de 10 cortadas) | 1621.0 / 5015.7 / 5015.7 (4 de 10 cortadas) |
| ITM jornada y sede campus_changes, típicas | 0.025 / 0.398 / 1.10 | 5.11 / 96.9 / 133.9 | 0.330 / 28.8 / 92.1 | 16.9 / 124.6 / 197.4 |
| ITM jornada y sede campus_changes, difíciles | 2.63 / 28.3 / 38.5 | 219.2 / 2190.8 / 2233.8 | 2958.1 / 5000.7 / 5000.7 (5 de 10 cortadas) | 233.2 / 338.4 / 686.7 |

### Respuestas completas con el límite real del motor (150 ms)

Cada celda es completas / medidas (las cantidades difieren porque a los lentos se les hacen menos rondas; los problemas
son los mismos). En ningún caso el motor completó una fracción menor que la de un externo.

| caso | motor | cp-sat (1 hilo) | choco (1 hilo) | cp-sat (8 hilos) |
|---|---|---|---|---|
| a: matrícula 7x6 con costo (semilla 42) | 5/5 | 5/5 | 5/5 | 5/5 |
| a: sin solución 7x8 | 5/5 | 5/5 | 5/5 | 5/5 |
| b: 4x8 seats (semilla 1408) | 5/5 | 5/5 | 5/5 | 5/5 |
| b: 6x8 seats (semilla 1608) | 5/5 | 5/5 | 5/5 | 5/5 |
| b: 8x8 seats (semilla 1808) | 5/5 | 5/5 | 5/5 | 5/5 |
| b: 8x16 seats (semilla 1816) | 5/5 | 5/5 | 5/5 | 5/5 |
| b: 10x8 seats (semilla 2008) | 5/5 | 5/5 | 5/5 | 5/5 |
| b: 12x8 seats (semilla 2208) | 5/5 | 5/5 | 5/5 | 5/5 |
| b: 12x16 seats (semilla 2216) | 5/5 | 5/5 | 5/5 | 5/5 |
| b: 4x8 days (semilla 1408) | 5/5 | 5/5 | 5/5 | 5/5 |
| b: 6x8 days (semilla 1608) | 5/5 | 5/5 | 5/5 | 5/5 |
| b: 8x8 days (semilla 1808) | 5/5 | 5/5 | 5/5 | 5/5 |
| b: 8x16 days (semilla 1816) | 5/5 | 5/5 | 5/5 | 5/5 |
| b: 10x8 days (semilla 2008) | 5/5 | 5/5 | 5/5 | 5/5 |
| b: 12x8 days (semilla 2208) | 5/5 | 5/5 | 5/5 | 5/5 |
| b: 12x16 days (semilla 2216) | 5/5 | 0/4 | 0/5 | 0/3 |
| b: 4x8 days+gaps+avoid (semilla 1408) | 5/5 | 5/5 | 5/5 | 5/5 |
| b: 6x8 days+gaps+avoid (semilla 1608) | 5/5 | 5/5 | 5/5 | 5/5 |
| b: 8x8 days+gaps+avoid (semilla 1808) | 5/5 | 0/4 | 5/5 | 5/5 |
| b: 8x16 days+gaps+avoid (semilla 1816) | 5/5 | 0/4 | 0/5 | 5/5 |
| b: 10x8 days+gaps+avoid (semilla 2008) | 5/5 | 0/4 | 0/5 | 0/4 |
| b: 12x8 days+gaps+avoid (semilla 2208) | 5/5 | 0/4 | 0/5 | 0/4 |
| b: 12x16 days+gaps+avoid (semilla 2216) | 5/5 | 0/4 | 0/5 | 0/4 |
| b: 4x8 campus_changes (semilla 1408) | 5/5 | 5/5 | 5/5 | 5/5 |
| b: 6x8 campus_changes (semilla 1608) | 5/5 | 5/5 | 5/5 | 5/5 |
| b: 8x8 campus_changes (semilla 1808) | 5/5 | 0/4 | 5/5 | 5/5 |
| b: 8x16 campus_changes (semilla 1816) | 5/5 | 5/5 | 0/5 | 3/4 |
| b: 10x8 campus_changes (semilla 2008) | 5/5 | 0/4 | 0/5 | 4/5 |
| b: 12x8 campus_changes (semilla 2208) | 5/5 | 0/4 | 0/4 | 3/5 |
| b: 12x16 campus_changes (semilla 2216) | 5/5 | 0/4 | 0/4 | 0/4 |
| c: ITM por defecto, típicas | 100/100 | 57/60 | 57/60 | 56/60 |
| c: ITM por defecto, difíciles | 50/50 | 8/20 | 24/30 | 7/20 |
| c: ITM days, típicas | 100/100 | 58/60 | 100/100 | 59/60 |
| c: ITM days, difíciles | 50/50 | 12/20 | 30/30 | 24/30 |
| c: ITM gaps, típicas | 80/80 | 32/40 | 45/60 | 32/40 |
| c: ITM gaps, difíciles | 24/30 | 0/20 | 0/20 | 4/20 |
| c: ITM days+gaps+avoid, típicas | 100/100 | 26/40 | 48/60 | 32/40 |
| c: ITM days+gaps+avoid, difíciles | 27/30 | 0/20 | 0/20 | 0/20 |
| c: ITM por defecto, tope 4 h, típicas | 100/100 | 60/60 | 54/60 | 59/60 |
| c: ITM por defecto, tope 4 h, difíciles | 18/30 | 2/20 | 4/20 | 3/20 |
| c: ITM days+gaps+avoid, tope 4 h, típicas | 100/100 | 24/40 | 51/60 | 35/40 |
| c: ITM days+gaps+avoid, tope 4 h, difíciles | 30/30 | 0/20 | 0/20 | 0/20 |
| c: ITM campus_changes, típicas | 100/100 | 60/60 | 100/100 | 57/60 |
| c: ITM campus_changes, difíciles | 50/50 | 30/30 | 50/50 | 28/30 |
| c: ITM jornada y sede por defecto, típicas | 100/100 | 60/60 | 100/100 | 59/60 |
| c: ITM jornada y sede por defecto, difíciles | 36/40 | 9/20 | 21/30 | 24/30 |
| c: ITM jornada y sede days, típicas | 100/100 | 57/60 | 100/100 | 60/60 |
| c: ITM jornada y sede days, difíciles | 50/50 | 24/30 | 30/30 | 29/30 |
| c: ITM jornada y sede gaps, típicas | 100/100 | 57/60 | 57/60 | 59/60 |
| c: ITM jornada y sede gaps, difíciles | 40/40 | 2/20 | 0/20 | 9/20 |
| c: ITM jornada y sede days+gaps+avoid, típicas | 100/100 | 53/60 | 57/60 | 57/60 |
| c: ITM jornada y sede days+gaps+avoid, difíciles | 30/30 | 0/20 | 0/20 | 1/20 |
| c: ITM jornada y sede por defecto, tope 4 h, típicas | 100/100 | 60/60 | 100/100 | 60/60 |
| c: ITM jornada y sede por defecto, tope 4 h, difíciles | 21/30 | 21/30 | 8/20 | 21/30 |
| c: ITM jornada y sede days+gaps+avoid, tope 4 h, típicas | 100/100 | 54/60 | 57/60 | 57/60 |
| c: ITM jornada y sede days+gaps+avoid, tope 4 h, difíciles | 27/30 | 0/20 | 0/20 | 0/20 |
| c: ITM jornada y sede campus_changes, típicas | 100/100 | 60/60 | 100/100 | 57/60 |
| c: ITM jornada y sede campus_changes, difíciles | 50/50 | 6/20 | 4/20 | 4/20 |

## 5. Cómo leerlo

**El armado no explica la diferencia.** Armar el modelo tomó una mediana de entre 0,09 y 6,8 ms; casi todo el tiempo de los
externos es resolver. Pero resolver incluye, cinco veces (una por combinación), arrancar una búsqueda desde cero: en
problemas pequeños ese costo fijo pesa mucho (en los casos con solución, la mediana de CP-SAT no bajó de 5 ms), y por eso las razones más grandes
salen ahí.

**Al crecer el problema la ventaja se achica.** Con días+huecos+franjas, CP-SAT de ocho hilos tarda 181 veces lo del motor
en 4x8 y 17 veces en 12x16. Los tiempos del motor también crecen (de 0,2 a 42 ms). No se midió más allá de 12 cursos.

**La cola difícil.** Mirando los 450 problemas distintos uno por uno (mediana de cada uno), CP-SAT con un hilo fue más
rápido que el motor en 6, Choco en 1 y CP-SAT con ocho hilos en 9. Todos son solicitudes difíciles reales:

| Solicitudes difíciles del ITM | p95 del motor | p95 de CP-SAT (1 / 8 hilos) |
|---|---|---|
| por defecto, tope 4 h | 5.000 ms (cortada) | 845 / 369 ms |
| jornada y sede, por defecto, tope 4 h | 3.945 ms | 1.209 / 390 ms |
| jornada y sede, por defecto | 567 ms | 315 / 650 ms |
| por criterio `gaps` | 1.395 ms | 1.405 / 691 ms |

El motor cortó **1 solicitud de las 450** (en sus 2 repeticiones): "por defecto, tope 4 h". CP-SAT la completó en 0,7 s
(0,36 s con ocho hilos). Con el límite real de 150 ms ninguno la completa.

**Cuándo convendría CP-SAT.** Cuando lo que cuesta es **demostrar** que no hay nada mejor (o que no hay solución): topes
diarios ajustados, muchos empates. Ahí sus técnicas de propagación y aprendizaje, y varios hilos, rinden. Fuera de esa
cola, y con el límite de 150 ms, CP-SAT completó menos respuestas que el motor. Una opción que **no se evaluó** sería usarlo solo
como respaldo de las solicitudes que el motor corta.

**Choco** fue más rápido que CP-SAT con un hilo en la mayoría de los casos pequeños y medianos, pero se cortó mucho más en
las solicitudes difíciles.

## 6. Limitaciones

- **Los externos son de propósito general y los modelos los escribimos nosotros.** Alguien que los conozca mejor podría
  afinarlos más. No se probó: reutilizar el aprendizaje entre una combinación y la siguiente, el aprendizaje de cláusulas
  de Choco, otros parámetros de CP-SAT (linealización, estrategias de búsqueda, pistas) ni otros modelos (por ejemplo,
  agrupar los grupos con el mismo horario, que el motor sí aprovecha).
- La configuración se eligió con un piloto **sintético** y en este mismo equipo ([`piloto.md`](comparacion-con-otros-buscadores/piloto.md)).
  Ninguna fue la mejor en todo: por ejemplo, en 8x8 días+huecos+franjas la búsqueda de fábrica de Choco fue más rápida que
  la usada. Con datos reales no se repitió el piloto.
- **Datos.** Las materias y créditos del ITM son reales; grupos, horarios, cupos, sedes y estudiantes son sintéticos. No
  hay datos de matrícula reales.
- **OR-Tools se llama por JNI** (C++ desde Java): cada llamada cruza esa frontera y la librería nativa carga una vez. Un
  programa en C++ puro podría tardar algo menos en problemas diminutos.
- Se midió un tiempo por solicitud, **en frío para cada solicitud pero con la JVM caliente**, de a una: sin HTTP, sin
  carga concurrente y sin medir memoria. CP-SAT con ocho hilos ocuparía los núcleos que el motor usa para atender otras
  solicitudes.
- El equipo tenía abierto el escritorio (navegador incluido) con poca actividad; el regulador de frecuencia no estaba
  fijo. Las diferencias pequeñas entre corridas (decenas de por ciento) no son significativas; las de órdenes de magnitud
  sí. Una sola máquina y sistema operativo (no se midió en Windows).
- El motor se calentó con los mismos problemas cortos que los externos; no se usó JMH.
