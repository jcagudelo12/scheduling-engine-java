| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |
|---|---:|---:|---:|---:|---|---|---|---|---:|---:|
| 1000 | 1 000 | 13.6 | 98.6 | 1.19 | - / - / - | 3 / 3 / 5 | 37 / 77 / 92 | 3 / 3 / 4 | 0 | 0 |
| 2500 | 2 500 | 34.0 | 91.6 | 1.54 | - / - / - | 2 / 3 / 4 | 42 / 99 / 147 | 2 / 2 / 3 | 0 | 0 |
| 5000 | 5 000 | 68.0 | 72.7 | 2.05 | - / - / - | 2 / 3 / 5 | 3 522 / 6 165 / 6 463 | 2 / 2 / 3 | 0 | 565 |
| 8000 | 8 000 | 108.8 | 58.8 | 2.29 | - / - / - | 2 / 3 / 4 | 11 032 / 16 952 / 17 172 | 2 / 3 / 3 | 0 | 1 922 |

**Qué terminó pasando con cada estudiante**

| Nivel | agoto_intentos | inscrito | sin_opciones |
|---|---:|---:|---:|
| 1000 | 13 | 986 | 1 |
| 2500 | 188 | 2291 | 21 |
| 5000 | 1012 | 3223 | 197 |
| 8000 | 1929 | 3582 | 576 |

**`sin_cupo` y sugerencias viejas**

| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |
|---|---:|---:|---:|---:|---|---:|---:|
| 1000 | 207 | 93 | 1 | 113 | 911 / 1 855 | 47 de 194 | 0 |
| 2500 | 1529 | 630 | 2 | 897 | 801 / 2 119 | 317 de 1341 | 0 |
| 5000 | 5704 | 1328 | 4 | 4372 | 886 / 2 261 | 714 de 4692 | 1 |
| 8000 | 10107 | 1434 | 3 | 8670 | 884 / 2 247 | 679 de 8178 | 4 |

**Retraso del SDK (base → motor) y servidor del motor**

| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Cola de la API tras k6 (s) | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 1000 | 1.55 / 3.58 / 4.72 | 5 646 | 0.073 | 0 | 0.5 | 1.2 | 1.2 | 6.7 |
| 2500 | 1.54 / 3.64 / 4.73 | 11 493 | 0.065 | 0 | 0.5 | 0.9 | 0.5 | 6.6 |
| 5000 | 1.52 / 2.93 / 4.35 | 15 628 | 0.095 | 0 | 0.5 | 0.9 | 0.6 | 6.6 |
| 8000 | 1.56 / 2.95 / 4.44 | 17 122 | 0.099 | 0 | 0.5 | 0.8 | 0.6 | 6.6 |

**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima

| Nivel | api | db | engine-1 | engine-2 | ingest | k6 | lb | nats | prometheus | sdk |
|---|---|---|---|---|---|---|---|---|---|---|
| 1000 | 27 / 57 (62 MiB) | 28 / 55 (56 MiB) | 8 / 22 (412 MiB) | 8 / 23 (393 MiB) | 8 / 27 (372 MiB) | 6 / 20 (149 MiB) | 3 / 5 (48 MiB) | 2 / 6 (11 MiB) | 0 / 1 (34 MiB) | 8 / 26 (232 MiB) |
| 2500 | 52 / 93 (64 MiB) | 69 / 113 (71 MiB) | 7 / 14 (414 MiB) | 7 / 13 (399 MiB) | 7 / 20 (371 MiB) | 15 / 34 (182 MiB) | 8 / 14 (49 MiB) | 3 / 11 (20 MiB) | 0 / 1 (34 MiB) | 10 / 30 (235 MiB) |
| 5000 | 80 / 121 (86 MiB) | 157 / 198 (73 MiB) | 12 / 25 (416 MiB) | 12 / 23 (400 MiB) | 8 / 24 (371 MiB) | 30 / 59 (552 MiB) | 18 / 25 (197 MiB) | 5 / 16 (17 MiB) | 0 / 1 (34 MiB) | 12 / 41 (238 MiB) |
| 8000 | 86 / 125 (128 MiB) | 170 / 198 (78 MiB) | 11 / 19 (420 MiB) | 11 / 18 (404 MiB) | 7 / 18 (372 MiB) | 39 / 79 (1 346 MiB) | 24 / 38 (397 MiB) | 4 / 15 (29 MiB) | 0 / 1 (35 MiB) | 11 / 36 (242 MiB) |

**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)

| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 1000 | 5 400 | 52 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
| 2500 | 12 621 | 217 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
| 5000 | 17 806 | 388 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
| 8000 | 19 803 | 438 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
