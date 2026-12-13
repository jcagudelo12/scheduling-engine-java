| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |
|---|---:|---:|---:|---:|---|---|---|---|---:|---:|
| 1000 | 1 000 | 13.6 | 98.7 | 1.20 | - / - / - | 3 / 3 / 6 | 16 / 22 / 28 | 3 / 3 / 5 | 0 | 0 |
| 2500 | 2 500 | 34.0 | 92.6 | 1.51 | - / - / - | 2 / 3 / 5 | 16 / 29 / 39 | 2 / 3 / 4 | 0 | 0 |
| 5000 | 5 000 | 68.0 | 73.7 | 1.88 | - / - / - | 2 / 2 / 4 | 16 / 34 / 46 | 2 / 3 / 4 | 0 | 39 |
| 8000 | 8 000 | 108.8 | 54.6 | 2.16 | - / - / - | 2 / 3 / 4 | 19 / 77 / 131 | 2 / 3 / 4 | 0 | 312 |

**Qué terminó pasando con cada estudiante**

| Nivel | agoto_intentos | inscrito | sin_opciones |
|---|---:|---:|---:|
| 1000 | 12 | 987 | 1 |
| 2500 | 165 | 2314 | 21 |
| 5000 | 811 | 3656 | 491 |
| 8000 | 1640 | 4202 | 1855 |

**`sin_cupo` y sugerencias viejas**

| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |
|---|---:|---:|---:|---:|---|---:|---:|
| 1000 | 210 | 88 | 0 | 122 | 820 / 2 079 | 45 de 198 | 0 |
| 2500 | 1431 | 585 | 2 | 844 | 716 / 1 915 | 250 de 1266 | 0 |
| 5000 | 5020 | 2232 | 4 | 2784 | 876 / 2 234 | 1068 de 4209 | 1 |
| 8000 | 9285 | 4323 | 6 | 4956 | 945 / 2 511 | 2099 de 7645 | 11 |

**Retraso del SDK (base → motor) y servidor del motor**

| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Cola de la API tras k6 (s) | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 1000 | 1.36 / 2.84 / 3.29 | 5 324 | 0.056 | 0 | 0.5 | 1.2 | 1.1 | 6.7 |
| 2500 | 1.43 / 2.80 / 2.96 | 11 520 | 0.048 | 0 | 0.5 | 0.9 | 0.7 | 6.8 |
| 5000 | 1.54 / 2.91 / 4.16 | 16 406 | 0.048 | 0 | 0.5 | 0.8 | 0.5 | 6.6 |
| 8000 | 1.61 / 3.36 / 4.67 | 17 391 | 0.048 | 0 | 0.5 | 0.8 | 0.6 | 6.8 |

**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima

| Nivel | api | db | docker-socket-proxy | engine-1 | engine-2 | ingest | k6 | lb | nats | prometheus | sdk |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 1000 | 18 / 44 (67 MiB) | 11 / 21 (119 MiB) | 1 / 3 (29 MiB) | 7 / 17 (220 MiB) | 10 / 27 (224 MiB) | 8 / 28 (225 MiB) | 6 / 8 (149 MiB) | 5 / 11 (48 MiB) | 2 / 6 (11 MiB) | 0 / 1 (105 MiB) | 8 / 23 (240 MiB) |
| 2500 | 35 / 66 (66 MiB) | 28 / 47 (139 MiB) | 1 / 3 (30 MiB) | 8 / 20 (223 MiB) | 9 / 19 (227 MiB) | 6 / 17 (222 MiB) | 12 / 26 (177 MiB) | 9 / 18 (51 MiB) | 4 / 10 (18 MiB) | 0 / 1 (104 MiB) | 9 / 25 (242 MiB) |
| 5000 | 58 / 104 (69 MiB) | 47 / 74 (140 MiB) | 1 / 3 (29 MiB) | 11 / 27 (228 MiB) | 12 / 31 (236 MiB) | 7 / 22 (227 MiB) | 27 / 57 (237 MiB) | 19 / 32 (53 MiB) | 5 / 16 (22 MiB) | 0 / 1 (104 MiB) | 11 / 36 (246 MiB) |
| 8000 | 73 / 143 (69 MiB) | 60 / 102 (141 MiB) | 1 / 3 (29 MiB) | 14 / 28 (228 MiB) | 15 / 32 (232 MiB) | 8 / 24 (224 MiB) | 43 / 93 (399 MiB) | 28 / 51 (78 MiB) | 6 / 19 (32 MiB) | 0 / 1 (104 MiB) | 13 / 40 (250 MiB) |

**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)

| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 1000 | 5 403 | 51 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
| 2500 | 12 742 | 227 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
| 5000 | 20 202 | 518 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
| 8000 | 23 227 | 650 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
