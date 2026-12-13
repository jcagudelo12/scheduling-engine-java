| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |
|---|---:|---:|---:|---:|---|---|---|---|---:|---:|
| 5000 | 5 000 | 68.0 | 75.4 | 1.75 | - / - / - | 2 / 3 / 5 | 17 / 33 / 42 | 2 / 3 / 5 | 0 | 12 |
| 8000 | 8 000 | 108.8 | 54.5 | 1.99 | - / - / - | 2 / 3 / 5 | 18 / 55 / 248 | 2 / 3 / 5 | 0 | 255 |

**Qué terminó pasando con cada estudiante**

| Nivel | agoto_intentos | inscrito | sin_opciones |
|---|---:|---:|---:|
| 5000 | 591 | 3760 | 634 |
| 8000 | 1249 | 4228 | 2277 |

**`sin_cupo` y sugerencias viejas**

| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |
|---|---:|---:|---:|---:|---|---:|---:|
| 5000 | 4088 | 813 | 3 | 3272 | 306 / 796 | 131 de 3497 | 0 |
| 8000 | 7463 | 1798 | 7 | 5658 | 388 / 1 165 | 407 de 6214 | 2 |

**Retraso del SDK (base → motor) y servidor del motor**

| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Cola de la API tras k6 (s) | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 5000 | 0.58 / 1.61 / 2.12 | 19 317 | 0.045 | 0 | 0.5 | 1.0 | 1.0 | 6.6 |
| 8000 | 0.71 / 1.86 / 2.41 | 20 348 | 0.045 | 0 | 0.5 | 0.9 | 1.0 | 6.7 |

**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima

| Nivel | api | db | docker-socket-proxy | engine-1 | engine-2 | ingest | k6 | lb | nats | prometheus | sdk |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 5000 | 55 / 104 (67 MiB) | 47 / 75 (75 MiB) | 1 / 3 (29 MiB) | 23 / 54 (226 MiB) | 24 / 54 (240 MiB) | 14 / 43 (228 MiB) | 26 / 54 (223 MiB) | 18 / 32 (55 MiB) | 7 / 13 (16 MiB) | 0 / 1 (37 MiB) | 21 / 50 (246 MiB) |
| 8000 | 69 / 136 (70 MiB) | 57 / 101 (73 MiB) | 1 / 3 (28 MiB) | 30 / 74 (230 MiB) | 31 / 74 (227 MiB) | 16 / 46 (229 MiB) | 40 / 87 (365 MiB) | 27 / 50 (89 MiB) | 7 / 14 (16 MiB) | 0 / 1 (36 MiB) | 22 / 54 (245 MiB) |

**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)

| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 5000 | 20 784 | 550 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
| 8000 | 23 352 | 663 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
