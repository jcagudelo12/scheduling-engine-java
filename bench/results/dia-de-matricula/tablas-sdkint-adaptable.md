| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |
|---|---:|---:|---:|---:|---|---|---|---|---:|---:|
| 2500 | 2 500 | 34.0 | 90.4 | 1.43 | - / - / - | 2 / 3 / 4 | 46 / 101 / 148 | 2 / 3 / 4 | 0 | 0 |
| 5000 | 5 000 | 68.0 | 59.8 | 1.80 | - / - / - | 2 / 2 / 3 | 1 195 / 2 739 / 2 858 | 2 / 2 / 3 | 0 | 244 |

**Qué terminó pasando con cada estudiante**

| Nivel | agoto_intentos | inscrito | sin_opciones |
|---|---:|---:|---:|
| 2500 | 103 | 2261 | 136 |
| 5000 | 603 | 2840 | 1310 |

**`sin_cupo` y sugerencias viejas**

| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |
|---|---:|---:|---:|---:|---|---:|---:|
| 2500 | 1171 | 202 | 2 | 967 | 234 / 657 | 28 de 1068 | 0 |
| 5000 | 4084 | 492 | 3 | 3589 | 267 / 721 | 69 de 3481 | 0 |

**Retraso del SDK (base → motor) y servidor del motor**

| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Cola de la API tras k6 (s) | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 2500 | 0.53 / 1.27 / 2.36 | 12 191 | 0.043 | 0 | 0.5 | 1.1 | 1.3 | 6.7 |
| 5000 | 0.68 / 2.03 / 2.81 | 15 658 | 0.081 | 0 | 0.5 | 0.8 | 0.6 | 6.6 |

**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima

| Nivel | api | db | engine-1 | engine-2 | ingest | k6 | lb | nats | prometheus | sdk |
|---|---|---|---|---|---|---|---|---|---|---|
| 2500 | 52 / 89 (65 MiB) | 74 / 123 (71 MiB) | 13 / 31 (419 MiB) | 14 / 42 (392 MiB) | 13 / 29 (361 MiB) | 14 / 34 (170 MiB) | 8 / 14 (49 MiB) | 5 / 9 (16 MiB) | 0 / 1 (32 MiB) | 18 / 38 (236 MiB) |
| 5000 | 65 / 110 (77 MiB) | 122 / 196 (75 MiB) | 10 / 18 (429 MiB) | 11 / 20 (398 MiB) | 8 / 17 (366 MiB) | 25 / 52 (351 MiB) | 16 / 27 (136 MiB) | 6 / 12 (17 MiB) | 0 / 1 (33 MiB) | 15 / 31 (240 MiB) |

**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)

| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 2500 | 12 463 | 251 / 2014 | 0 | 0 | 0 | 0 | 0 | 0 de 2014 | 0 |
| 5000 | 15 773 | 358 / 2014 | 0 | 0 | 0 | 0 | 0 | 0 de 2014 | 0 |
