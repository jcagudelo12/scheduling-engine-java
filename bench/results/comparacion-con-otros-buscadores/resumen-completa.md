# Salida de la corrida completa (2026-12-28)

Generada por `Measure --completa`; las conclusiones están en [la página principal](../comparacion-con-otros-buscadores.md).

## Tiempo por solicitud con tiempo máximo de 5 s (ms)

`n` = mediciones; `cortes` = respuestas que llegaron al tiempo máximo (cuentan con el tiempo que alcanzaron a correr). `armado` y `resolución` son medianas, solo en los externos.

| caso | buscador | n | mediana | p95 | máximo | armado | resolución | cortes |
|---|---|---|---|---|---|---|---|---|
| a: matrícula 7x6 con costo (semilla 42) | motor | 60 | 0.053 | 0.114 | 0.134 | - | - | 0 |
|  | cp-sat | 60 | 16.1 | 19.8 | 22.8 | 0.184 | 15.9 | 0 |
|  | choco | 60 | 0.910 | 1.04 | 2.14 | 0.197 | 0.701 | 0 |
|  | cp-sat-8-hilos | 60 | 21.1 | 27.5 | 36.2 | 0.144 | 20.9 | 0 |
| a: sin solución 7x8 | motor | 60 | 0.040 | 0.109 | 0.222 | - | - | 0 |
|  | cp-sat | 60 | 0.826 | 1.06 | 1.24 | 0.170 | 0.657 | 0 |
|  | choco | 60 | 0.347 | 0.449 | 0.494 | 0.218 | 0.124 | 0 |
|  | cp-sat-8-hilos | 60 | 2.76 | 3.42 | 3.79 | 0.134 | 2.62 | 0 |
| b: 4x8 seats (semilla 1408) | motor | 60 | 0.036 | 0.072 | 0.076 | - | - | 0 |
|  | cp-sat | 60 | 8.17 | 10.9 | 17.0 | 0.158 | 7.96 | 0 |
|  | choco | 60 | 0.642 | 0.796 | 1.20 | 0.190 | 0.427 | 0 |
|  | cp-sat-8-hilos | 60 | 19.4 | 21.2 | 21.7 | 0.123 | 19.3 | 0 |
| b: 6x8 seats (semilla 1608) | motor | 60 | 0.041 | 0.084 | 0.092 | - | - | 0 |
|  | cp-sat | 60 | 18.6 | 26.3 | 38.3 | 0.206 | 18.4 | 0 |
|  | choco | 60 | 1.54 | 1.88 | 4.05 | 0.240 | 1.28 | 0 |
|  | cp-sat-8-hilos | 60 | 24.1 | 42.6 | 146.2 | 0.167 | 23.8 | 0 |
| b: 8x8 seats (semilla 1808) | motor | 60 | 0.059 | 0.136 | 0.164 | - | - | 0 |
|  | cp-sat | 60 | 29.3 | 39.2 | 45.8 | 0.257 | 29.0 | 0 |
|  | choco | 60 | 1.38 | 1.85 | 3.75 | 0.309 | 1.05 | 0 |
|  | cp-sat-8-hilos | 60 | 29.5 | 43.0 | 243.2 | 0.206 | 29.3 | 0 |
| b: 8x16 seats (semilla 1816) | motor | 60 | 0.072 | 0.093 | 0.167 | - | - | 0 |
|  | cp-sat | 60 | 33.5 | 41.0 | 44.9 | 0.409 | 33.0 | 0 |
|  | choco | 60 | 3.30 | 4.39 | 8.94 | 0.518 | 2.76 | 0 |
|  | cp-sat-8-hilos | 44 | 61.1 | 91.3 | 202.7 | 0.400 | 60.4 | 0 |
| b: 10x8 seats (semilla 2008) | motor | 60 | 0.110 | 0.136 | 0.272 | - | - | 0 |
|  | cp-sat | 60 | 32.0 | 35.2 | 43.4 | 0.310 | 31.7 | 0 |
|  | choco | 60 | 4.30 | 5.10 | 5.82 | 0.378 | 3.90 | 0 |
|  | cp-sat-8-hilos | 60 | 31.0 | 38.8 | 56.3 | 0.279 | 30.7 | 0 |
| b: 12x8 seats (semilla 2208) | motor | 60 | 0.233 | 0.289 | 0.584 | - | - | 0 |
|  | cp-sat | 57 | 52.7 | 58.8 | 64.3 | 0.356 | 52.3 | 0 |
|  | choco | 60 | 6.01 | 6.97 | 13.6 | 0.425 | 5.55 | 0 |
|  | cp-sat-8-hilos | 60 | 37.4 | 49.3 | 129.4 | 0.322 | 37.0 | 0 |
| b: 12x16 seats (semilla 2216) | motor | 60 | 0.244 | 0.265 | 0.325 | - | - | 0 |
|  | cp-sat | 33 | 90.7 | 103.9 | 149.2 | 0.617 | 90.1 | 0 |
|  | choco | 60 | 6.31 | 8.57 | 15.5 | 0.717 | 5.57 | 0 |
|  | cp-sat-8-hilos | 26 | 111.3 | 120.9 | 273.1 | 0.574 | 110.5 | 0 |
| b: 4x8 days (semilla 1408) | motor | 60 | 0.058 | 0.071 | 0.107 | - | - | 0 |
|  | cp-sat | 60 | 23.3 | 26.6 | 27.3 | 0.212 | 22.9 | 0 |
|  | choco | 60 | 0.908 | 1.08 | 1.20 | 0.230 | 0.670 | 0 |
|  | cp-sat-8-hilos | 60 | 20.5 | 22.8 | 42.5 | 0.186 | 20.3 | 0 |
| b: 6x8 days (semilla 1608) | motor | 60 | 0.098 | 0.217 | 0.240 | - | - | 0 |
|  | cp-sat | 60 | 24.0 | 31.2 | 41.6 | 0.262 | 23.7 | 0 |
|  | choco | 60 | 1.65 | 2.15 | 4.43 | 0.288 | 1.35 | 0 |
|  | cp-sat-8-hilos | 60 | 24.8 | 50.5 | 147.8 | 0.219 | 24.5 | 0 |
| b: 8x8 days (semilla 1808) | motor | 60 | 0.274 | 0.466 | 0.687 | - | - | 0 |
|  | cp-sat | 50 | 60.5 | 66.7 | 73.3 | 0.342 | 60.1 | 0 |
|  | choco | 60 | 3.53 | 4.63 | 9.27 | 0.396 | 3.09 | 0 |
|  | cp-sat-8-hilos | 60 | 31.3 | 38.8 | 84.6 | 0.316 | 31.0 | 0 |
| b: 8x16 days (semilla 1816) | motor | 60 | 0.569 | 0.728 | 1.02 | - | - | 0 |
|  | cp-sat | 59 | 50.9 | 52.6 | 56.9 | 0.506 | 50.3 | 0 |
|  | choco | 60 | 9.72 | 10.7 | 10.9 | 0.593 | 9.11 | 0 |
|  | cp-sat-8-hilos | 60 | 43.3 | 50.2 | 101.7 | 0.460 | 42.8 | 0 |
| b: 10x8 days (semilla 2008) | motor | 60 | 0.695 | 0.866 | 1.65 | - | - | 0 |
|  | cp-sat | 30 | 101.1 | 111.1 | 118.6 | 0.369 | 100.6 | 0 |
|  | choco | 60 | 9.46 | 11.9 | 17.0 | 0.484 | 8.99 | 0 |
|  | cp-sat-8-hilos | 60 | 40.3 | 64.7 | 160.1 | 0.382 | 39.8 | 0 |
| b: 12x8 days (semilla 2208) | motor | 60 | 0.683 | 1.22 | 1.62 | - | - | 0 |
|  | cp-sat | 23 | 127.8 | 141.1 | 179.8 | 0.496 | 127.2 | 0 |
|  | choco | 60 | 13.7 | 17.3 | 20.9 | 0.544 | 13.1 | 0 |
|  | cp-sat-8-hilos | 53 | 46.8 | 146.4 | 178.6 | 0.495 | 46.3 | 0 |
| b: 12x16 days (semilla 2216) | motor | 60 | 1.47 | 2.54 | 3.71 | - | - | 0 |
|  | cp-sat | 5 | 608.4 | 644.4 | 644.4 | 0.739 | 607.7 | 0 |
|  | choco | 16 | 194.8 | 217.5 | 217.5 | 0.822 | 194.0 | 0 |
|  | cp-sat-8-hilos | 6 | 561.1 | 642.5 | 642.5 | 0.730 | 560.4 | 0 |
| b: 4x8 days+gaps+avoid (semilla 1408) | motor | 60 | 0.197 | 0.268 | 0.428 | - | - | 0 |
|  | cp-sat | 55 | 55.3 | 58.0 | 58.8 | 0.362 | 54.9 | 0 |
|  | choco | 60 | 4.87 | 5.67 | 7.23 | 0.365 | 4.50 | 0 |
|  | cp-sat-8-hilos | 60 | 35.7 | 39.0 | 49.5 | 0.294 | 35.3 | 0 |
| b: 6x8 days+gaps+avoid (semilla 1608) | motor | 60 | 0.407 | 0.523 | 0.953 | - | - | 0 |
|  | cp-sat | 36 | 84.2 | 88.0 | 88.6 | 0.433 | 83.8 | 0 |
|  | choco | 60 | 12.5 | 15.6 | 25.9 | 0.461 | 12.0 | 0 |
|  | cp-sat-8-hilos | 60 | 48.5 | 59.0 | 63.0 | 0.377 | 48.1 | 0 |
| b: 8x8 days+gaps+avoid (semilla 1808) | motor | 60 | 2.62 | 3.50 | 6.96 | - | - | 0 |
|  | cp-sat | 12 | 257.0 | 273.4 | 273.4 | 0.537 | 256.5 | 0 |
|  | choco | 55 | 53.6 | 63.1 | 78.8 | 0.588 | 53.0 | 0 |
|  | cp-sat-8-hilos | 48 | 63.1 | 76.8 | 77.7 | 0.513 | 62.5 | 0 |
| b: 8x16 days+gaps+avoid (semilla 1816) | motor | 60 | 2.81 | 3.43 | 4.18 | - | - | 0 |
|  | cp-sat | 12 | 259.8 | 271.4 | 271.4 | 0.819 | 259.0 | 0 |
|  | choco | 5 | 586.8 | 659.0 | 659.0 | 1.37 | 585.4 | 0 |
|  | cp-sat-8-hilos | 43 | 70.7 | 75.5 | 77.7 | 0.800 | 69.9 | 0 |
| b: 10x8 days+gaps+avoid (semilla 2008) | motor | 60 | 17.5 | 25.6 | 27.7 | - | - | 0 |
|  | cp-sat | 5 | 1594.1 | 1631.7 | 1631.7 | 0.632 | 1593.3 | 0 |
|  | choco | 5 | 1387.2 | 1408.1 | 1408.1 | 0.729 | 1386.5 | 0 |
|  | cp-sat-8-hilos | 7 | 429.4 | 495.6 | 495.6 | 0.671 | 428.7 | 0 |
| b: 12x8 days+gaps+avoid (semilla 2208) | motor | 60 | 16.6 | 19.8 | 26.2 | - | - | 0 |
|  | cp-sat | 5 | 1787.2 | 1807.5 | 1807.5 | 0.758 | 1786.4 | 0 |
|  | choco | 7 | 482.7 | 511.2 | 511.2 | 0.843 | 481.8 | 0 |
|  | cp-sat-8-hilos | 11 | 288.5 | 319.0 | 319.0 | 0.745 | 287.7 | 0 |
| b: 12x16 days+gaps+avoid (semilla 2216) | motor | 60 | 41.6 | 51.1 | 52.1 | - | - | 0 |
|  | cp-sat | 3 | 3981.0 | 4064.3 | 4064.3 | 1.12 | 3979.8 | 0 |
|  | choco | 3 | 4987.7 | 5000.2 | 5000.2 | 1.81 | 4982.8 | 1 |
|  | cp-sat-8-hilos | 5 | 700.0 | 708.8 | 708.8 | 1.10 | 698.9 | 0 |
| b: 4x8 campus_changes (semilla 1408) | motor | 60 | 0.076 | 0.159 | 0.178 | - | - | 0 |
|  | cp-sat | 60 | 20.6 | 27.5 | 52.0 | 0.645 | 19.9 | 0 |
|  | choco | 60 | 6.03 | 7.26 | 10.5 | 0.708 | 5.29 | 0 |
|  | cp-sat-8-hilos | 60 | 40.7 | 56.8 | 184.7 | 0.582 | 40.1 | 0 |
| b: 6x8 campus_changes (semilla 1608) | motor | 60 | 0.066 | 0.078 | 0.084 | - | - | 0 |
|  | cp-sat | 60 | 28.3 | 30.5 | 34.0 | 0.957 | 27.3 | 0 |
|  | choco | 60 | 6.96 | 8.00 | 8.28 | 1.01 | 5.90 | 0 |
|  | cp-sat-8-hilos | 60 | 50.1 | 54.1 | 56.2 | 0.883 | 49.1 | 0 |
| b: 8x8 campus_changes (semilla 1808) | motor | 60 | 0.154 | 0.204 | 0.369 | - | - | 0 |
|  | cp-sat | 17 | 183.2 | 187.4 | 187.4 | 1.50 | 181.7 | 0 |
|  | choco | 60 | 18.9 | 21.3 | 28.3 | 1.57 | 17.3 | 0 |
|  | cp-sat-8-hilos | 34 | 86.0 | 114.4 | 127.3 | 1.44 | 84.6 | 0 |
| b: 8x16 campus_changes (semilla 1816) | motor | 60 | 0.379 | 0.444 | 0.513 | - | - | 0 |
|  | cp-sat | 28 | 107.3 | 112.7 | 136.5 | 3.66 | 103.6 | 0 |
|  | choco | 5 | 834.7 | 873.8 | 873.8 | 4.49 | 830.3 | 0 |
|  | cp-sat-8-hilos | 21 | 140.8 | 152.5 | 152.5 | 3.62 | 137.1 | 0 |
| b: 10x8 campus_changes (semilla 2008) | motor | 60 | 0.670 | 0.776 | 1.74 | - | - | 0 |
|  | cp-sat | 16 | 196.2 | 212.8 | 212.8 | 2.05 | 194.2 | 0 |
|  | choco | 8 | 396.6 | 403.0 | 403.0 | 2.22 | 394.3 | 0 |
|  | cp-sat-8-hilos | 23 | 121.6 | 159.8 | 200.2 | 2.02 | 119.6 | 0 |
| b: 12x8 campus_changes (semilla 2208) | motor | 60 | 2.28 | 3.45 | 5.70 | - | - | 0 |
|  | cp-sat | 5 | 1529.7 | 1554.0 | 1554.0 | 2.61 | 1526.9 | 0 |
|  | choco | 3 | 4999.9 | 5000.1 | 5000.1 | 2.81 | 4997.1 | 3 |
|  | cp-sat-8-hilos | 19 | 153.4 | 268.8 | 268.8 | 2.66 | 150.7 | 0 |
| b: 12x16 campus_changes (semilla 2216) | motor | 60 | 4.82 | 8.84 | 12.0 | - | - | 0 |
|  | cp-sat | 7 | 449.9 | 455.1 | 455.1 | 5.32 | 444.5 | 0 |
|  | choco | 3 | 5000.4 | 5000.4 | 5000.4 | 6.81 | 4993.5 | 3 |
|  | cp-sat-8-hilos | 8 | 360.3 | 482.2 | 482.2 | 5.31 | 354.9 | 0 |
| c: ITM por defecto, típicas | motor | 1200 | 0.045 | 0.443 | 1.13 | - | - | 0 |
|  | cp-sat | 100 | 16.3 | 132.9 | 179.2 | 0.313 | 15.8 | 0 |
|  | choco | 100 | 2.16 | 38.3 | 630.3 | 0.514 | 1.68 | 0 |
|  | cp-sat-8-hilos | 100 | 28.8 | 201.9 | 246.3 | 0.300 | 28.6 | 0 |
| c: ITM por defecto, difíciles | motor | 600 | 2.80 | 8.29 | 13.3 | - | - | 0 |
|  | cp-sat | 50 | 185.2 | 251.2 | 257.7 | 1.40 | 183.7 | 0 |
|  | choco | 30 | 47.9 | 4999.6 | 5000.0 | 2.26 | 45.7 | 3 |
|  | cp-sat-8-hilos | 50 | 160.7 | 283.6 | 453.3 | 1.37 | 159.1 | 0 |
| c: ITM days, típicas | motor | 1200 | 0.045 | 1.40 | 1.80 | - | - | 0 |
|  | cp-sat | 100 | 20.1 | 147.0 | 159.1 | 0.337 | 19.6 | 0 |
|  | choco | 520 | 2.38 | 25.5 | 34.3 | 0.455 | 1.71 | 0 |
|  | cp-sat-8-hilos | 100 | 27.8 | 130.9 | 146.7 | 0.274 | 27.5 | 0 |
| c: ITM days, difíciles | motor | 600 | 2.21 | 3.08 | 7.77 | - | - | 0 |
|  | cp-sat | 50 | 132.6 | 227.2 | 237.9 | 1.27 | 129.1 | 0 |
|  | choco | 50 | 67.3 | 92.0 | 97.8 | 1.86 | 65.3 | 0 |
|  | cp-sat-8-hilos | 50 | 125.0 | 236.0 | 379.7 | 1.26 | 123.6 | 0 |
| c: ITM gaps, típicas | motor | 340 | 0.152 | 41.6 | 149.2 | - | - | 0 |
|  | cp-sat | 80 | 52.2 | 1018.7 | 1258.1 | 0.396 | 51.8 | 0 |
|  | choco | 20 | 13.1 | 4999.9 | 4999.9 | 0.626 | 12.4 | 4 |
|  | cp-sat-8-hilos | 100 | 40.3 | 547.7 | 712.5 | 0.348 | 39.9 | 0 |
| c: ITM gaps, difíciles | motor | 50 | 32.5 | 1395.3 | 1409.4 | - | - | 0 |
|  | cp-sat | 20 | 541.8 | 1405.0 | 1414.6 | 0.964 | 540.0 | 0 |
|  | choco | 10 | 4999.5 | 5000.1 | 5000.1 | 1.66 | 4997.1 | 9 |
|  | cp-sat-8-hilos | 40 | 289.0 | 690.9 | 754.4 | 1.47 | 287.9 | 0 |
| c: ITM days+gaps+avoid, típicas | motor | 460 | 0.156 | 34.8 | 107.0 | - | - | 0 |
|  | cp-sat | 60 | 75.3 | 904.1 | 1383.9 | 0.465 | 74.6 | 0 |
|  | choco | 20 | 11.7 | 4999.4 | 4999.7 | 1.06 | 10.2 | 4 |
|  | cp-sat-8-hilos | 100 | 57.6 | 378.8 | 941.1 | 0.418 | 57.2 | 0 |
| c: ITM days+gaps+avoid, difíciles | motor | 50 | 51.0 | 260.7 | 284.1 | - | - | 0 |
|  | cp-sat | 20 | 759.5 | 1999.8 | 2024.6 | 1.89 | 757.1 | 0 |
|  | choco | 10 | 4999.5 | 5000.0 | 5000.0 | 3.22 | 4996.2 | 10 |
|  | cp-sat-8-hilos | 30 | 451.4 | 868.5 | 1082.4 | 1.96 | 449.4 | 0 |
| c: ITM por defecto, tope 4 h, típicas | motor | 1200 | 0.047 | 0.197 | 0.409 | - | - | 0 |
|  | cp-sat | 120 | 15.2 | 88.4 | 115.5 | 0.399 | 15.0 | 0 |
|  | choco | 40 | 2.10 | 4999.4 | 4999.9 | 0.566 | 1.60 | 4 |
|  | cp-sat-8-hilos | 100 | 28.1 | 138.5 | 203.6 | 0.340 | 27.5 | 0 |
| c: ITM por defecto, tope 4 h, difíciles | motor | 20 | 36.5 | 5000.1 | 5000.1 | - | - | 2 |
|  | cp-sat | 30 | 413.5 | 845.0 | 868.9 | 1.26 | 412.4 | 0 |
|  | choco | 10 | 4999.2 | 4999.8 | 4999.8 | 2.68 | 4996.1 | 6 |
|  | cp-sat-8-hilos | 50 | 291.0 | 368.7 | 395.7 | 1.26 | 290.1 | 0 |
| c: ITM days+gaps+avoid, tope 4 h, típicas | motor | 1200 | 0.107 | 1.76 | 4.02 | - | - | 0 |
|  | cp-sat | 40 | 66.5 | 1222.8 | 1735.6 | 0.504 | 66.0 | 0 |
|  | choco | 20 | 8.29 | 4999.5 | 4999.8 | 1.08 | 7.69 | 3 |
|  | cp-sat-8-hilos | 100 | 48.2 | 261.7 | 635.8 | 0.552 | 47.3 | 0 |
| c: ITM days+gaps+avoid, tope 4 h, difíciles | motor | 60 | 50.7 | 124.6 | 136.2 | - | - | 0 |
|  | cp-sat | 10 | 5000.7 | 5006.9 | 5006.9 | 1.92 | 4997.9 | 7 |
|  | choco | 10 | 4999.6 | 5000.2 | 5000.2 | 3.16 | 4996.2 | 10 |
|  | cp-sat-8-hilos | 10 | 2189.9 | 5022.5 | 5022.5 | 1.92 | 2187.2 | 4 |
| c: ITM campus_changes, típicas | motor | 1200 | 0.062 | 0.706 | 0.812 | - | - | 0 |
|  | cp-sat | 200 | 9.58 | 52.7 | 68.7 | 0.234 | 9.33 | 0 |
|  | choco | 1200 | 0.855 | 5.41 | 13.1 | 0.273 | 0.570 | 0 |
|  | cp-sat-8-hilos | 100 | 24.7 | 79.6 | 150.1 | 0.237 | 24.3 | 0 |
| c: ITM campus_changes, difíciles | motor | 600 | 0.742 | 1.45 | 1.91 | - | - | 0 |
|  | cp-sat | 60 | 52.1 | 86.6 | 94.0 | 0.896 | 51.3 | 0 |
|  | choco | 600 | 4.65 | 7.77 | 18.9 | 1.30 | 3.40 | 0 |
|  | cp-sat-8-hilos | 50 | 70.4 | 143.5 | 147.5 | 0.829 | 69.5 | 0 |
| c: ITM jornada y sede por defecto, típicas | motor | 1200 | 0.029 | 0.118 | 0.287 | - | - | 0 |
|  | cp-sat | 200 | 8.49 | 59.7 | 73.6 | 0.141 | 8.30 | 0 |
|  | choco | 1200 | 0.536 | 7.97 | 14.8 | 0.102 | 0.400 | 0 |
|  | cp-sat-8-hilos | 140 | 17.9 | 58.7 | 169.8 | 0.107 | 17.8 | 0 |
| c: ITM jornada y sede por defecto, difíciles | motor | 60 | 1.71 | 566.8 | 599.8 | - | - | 0 |
|  | cp-sat | 50 | 151.6 | 315.3 | 318.7 | 0.435 | 151.1 | 0 |
|  | choco | 20 | 124.2 | 4999.8 | 4999.8 | 0.668 | 123.4 | 2 |
|  | cp-sat-8-hilos | 50 | 102.3 | 649.6 | 655.2 | 0.440 | 101.9 | 0 |
| c: ITM jornada y sede days, típicas | motor | 1200 | 0.029 | 0.536 | 0.910 | - | - | 0 |
|  | cp-sat | 140 | 9.35 | 72.3 | 191.3 | 0.166 | 9.12 | 0 |
|  | choco | 980 | 0.560 | 18.9 | 24.7 | 0.131 | 0.463 | 0 |
|  | cp-sat-8-hilos | 140 | 18.9 | 58.8 | 139.9 | 0.129 | 18.7 | 0 |
| c: ITM jornada y sede days, difíciles | motor | 600 | 0.935 | 2.23 | 2.44 | - | - | 0 |
|  | cp-sat | 50 | 114.0 | 290.3 | 291.8 | 0.658 | 113.6 | 0 |
|  | choco | 60 | 35.7 | 140.3 | 147.1 | 0.802 | 33.6 | 0 |
|  | cp-sat-8-hilos | 50 | 60.9 | 130.2 | 154.8 | 0.516 | 60.2 | 0 |
| c: ITM jornada y sede gaps, típicas | motor | 1200 | 0.029 | 0.833 | 4.61 | - | - | 0 |
|  | cp-sat | 100 | 10.4 | 93.6 | 218.0 | 0.196 | 10.4 | 0 |
|  | choco | 60 | 1.08 | 31.7 | 5000.1 | 0.231 | 0.804 | 3 |
|  | cp-sat-8-hilos | 120 | 22.3 | 79.3 | 115.7 | 0.185 | 22.0 | 0 |
| c: ITM jornada y sede gaps, difíciles | motor | 210 | 15.0 | 25.3 | 31.4 | - | - | 0 |
|  | cp-sat | 30 | 307.5 | 895.1 | 916.5 | 0.832 | 306.0 | 0 |
|  | choco | 10 | 4999.6 | 5000.2 | 5000.2 | 1.47 | 4998.1 | 8 |
|  | cp-sat-8-hilos | 50 | 157.8 | 381.1 | 391.2 | 0.836 | 157.3 | 0 |
| c: ITM jornada y sede days+gaps+avoid, típicas | motor | 1200 | 0.061 | 1.71 | 7.15 | - | - | 0 |
|  | cp-sat | 100 | 20.0 | 234.6 | 643.3 | 0.285 | 19.6 | 0 |
|  | choco | 100 | 2.37 | 26.1 | 1078.8 | 0.290 | 1.87 | 0 |
|  | cp-sat-8-hilos | 100 | 26.8 | 144.5 | 424.9 | 0.242 | 26.6 | 0 |
| c: ITM jornada y sede days+gaps+avoid, difíciles | motor | 130 | 20.5 | 56.7 | 68.4 | - | - | 0 |
|  | cp-sat | 20 | 581.7 | 2364.4 | 2399.0 | 1.21 | 580.9 | 0 |
|  | choco | 10 | 4999.2 | 4999.8 | 4999.8 | 2.12 | 4996.1 | 6 |
|  | cp-sat-8-hilos | 30 | 329.3 | 930.9 | 960.3 | 1.23 | 328.2 | 0 |
| c: ITM jornada y sede por defecto, tope 4 h, típicas | motor | 1200 | 0.030 | 0.180 | 0.243 | - | - | 0 |
|  | cp-sat | 220 | 7.13 | 52.1 | 115.0 | 0.153 | 7.03 | 0 |
|  | choco | 1200 | 0.711 | 16.5 | 33.3 | 0.125 | 0.538 | 0 |
|  | cp-sat-8-hilos | 160 | 15.5 | 108.9 | 154.5 | 0.121 | 15.4 | 0 |
| c: ITM jornada y sede por defecto, tope 4 h, difíciles | motor | 30 | 6.18 | 3945.3 | 3964.7 | - | - | 0 |
|  | cp-sat | 50 | 86.1 | 1209.3 | 1233.8 | 0.501 | 85.7 | 0 |
|  | choco | 10 | 1561.6 | 5000.0 | 5000.0 | 0.719 | 1560.9 | 3 |
|  | cp-sat-8-hilos | 50 | 100.4 | 390.2 | 409.1 | 0.726 | 100.0 | 0 |
| c: ITM jornada y sede days+gaps+avoid, tope 4 h, típicas | motor | 1200 | 0.042 | 0.825 | 5.69 | - | - | 0 |
|  | cp-sat | 80 | 12.4 | 372.4 | 3279.9 | 0.311 | 12.0 | 0 |
|  | choco | 60 | 2.01 | 39.0 | 4999.9 | 0.318 | 1.75 | 3 |
|  | cp-sat-8-hilos | 100 | 21.2 | 101.5 | 829.7 | 0.267 | 20.9 | 0 |
| c: ITM jornada y sede days+gaps+avoid, tope 4 h, difíciles | motor | 60 | 32.6 | 222.5 | 228.8 | - | - | 0 |
|  | cp-sat | 10 | 4343.7 | 5005.5 | 5005.5 | 1.42 | 4341.6 | 5 |
|  | choco | 10 | 4999.5 | 5000.1 | 5000.1 | 2.82 | 4997.1 | 10 |
|  | cp-sat-8-hilos | 10 | 1621.0 | 5015.7 | 5015.7 | 1.41 | 1619.6 | 4 |
| c: ITM jornada y sede campus_changes, típicas | motor | 1200 | 0.025 | 0.398 | 1.10 | - | - | 0 |
|  | cp-sat | 160 | 5.11 | 96.9 | 133.9 | 0.105 | 4.98 | 0 |
|  | choco | 600 | 0.330 | 28.8 | 92.1 | 0.102 | 0.215 | 0 |
|  | cp-sat-8-hilos | 100 | 16.9 | 124.6 | 197.4 | 0.087 | 16.8 | 0 |
| c: ITM jornada y sede campus_changes, difíciles | motor | 430 | 2.63 | 28.3 | 38.5 | - | - | 0 |
|  | cp-sat | 30 | 219.2 | 2190.8 | 2233.8 | 5.08 | 214.0 | 0 |
|  | choco | 10 | 2958.1 | 5000.7 | 5000.7 | 5.27 | 2950.5 | 5 |
|  | cp-sat-8-hilos | 50 | 233.2 | 338.4 | 686.7 | 4.75 | 228.4 | 0 |

## Respuestas completas con el límite real del motor (150 ms)

| caso | motor | cp-sat | choco | cp-sat-8-hilos |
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

## ¿Dan las mismas respuestas?

Respuestas completas de los externos comparadas con las del motor en las mediciones: 18056; diferencias: 0.

Duración de la corrida: 1743 s.
