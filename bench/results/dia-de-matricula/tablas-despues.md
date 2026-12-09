| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |
|---|---:|---:|---:|---:|---|---|---|---|---:|---:|
| 1000 | 1 000 | 22.7 | 34.0 | 1.06 | 30 000 / 30 001 / 30 001 | 2 / 2 / 3 | 78 / 124 / 135 | 2 / 3 / 3 | 552 | 175 |
| 300 | 300 | 6.8 | 99.3 | 1.05 | 1 634 / 2 934 / 3 078 | 3 / 4 / 6 | 79 / 121 / 140 | 3 / 3 / 3 | 0 | 0 |
| 600 | 600 | 13.6 | 61.7 | 1.07 | 23 366 / 30 001 / 30 001 | 2 / 3 / 4 | 76 / 131 / 159 | 2 / 3 / 3 | 220 | 0 |

**Qué terminó pasando con cada estudiante**

| Nivel | inscrito | login_fallido | sin_opciones |
|---|---:|---:|---:|
| 1000 | 286 | 552 | 3 |
| 300 | 298 | 0 | 2 |
| 600 | 370 | 220 | 10 |

**`sin_cupo` y sugerencias viejas**

| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |
|---|---:|---:|---:|---:|---|---:|---:|
| 1000 | 18 | 4 | 0 | 14 | 768 / 1 678 | 6 de 18 | 0 |
| 300 | 16 | 6 | 0 | 10 | 922 / 1 458 | 5 de 16 | 0 |
| 600 | 29 | 11 | 0 | 18 | 594 / 1 366 | 6 de 29 | 0 |

**Retraso del SDK (base → motor) y servidor del motor**

| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |
|---|---|---:|---:|---:|---:|---:|---:|
| 1000 | 1.08 / 2.03 / 2.81 | 2 271 | 0.044 | 0 | 0.8 | 0.3 | 0.9 |
| 300 | 1.43 / 2.97 / 4.52 | 1 880 | 0.043 | 0 | 1.3 | 1.6 | 1.1 |
| 600 | 1.53 / 4.04 / 4.81 | 2 502 | 0.045 | 0 | 0.9 | 0.8 | 1.0 |

**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima

| Nivel | api | db | engine-1 | engine-2 | ingest | k6 | lb | nats | prometheus | sdk |
|---|---|---|---|---|---|---|---|---|---|---|
| 1000 | 200 / 204 (76 MiB) | 15 / 35 (61 MiB) | 2 / 6 (422 MiB) | 2 / 7 (418 MiB) | 3 / 8 (358 MiB) | 5 / 18 (134 MiB) | 3 / 7 (76 MiB) | 1 / 3 (11 MiB) | 0 / 1 (35 MiB) | 2 / 9 (232 MiB) |
| 300 | 156 / 204 (63 MiB) | 21 / 38 (52 MiB) | 7 / 21 (389 MiB) | 7 / 19 (391 MiB) | 6 / 19 (355 MiB) | 4 / 12 (100 MiB) | 2 / 3 (44 MiB) | 1 / 3 (10 MiB) | 0 / 1 (34 MiB) | 5 / 14 (230 MiB) |
| 600 | 199 / 204 (69 MiB) | 20 / 44 (55 MiB) | 5 / 12 (420 MiB) | 5 / 19 (411 MiB) | 5 / 19 (356 MiB) | 4 / 6 (109 MiB) | 3 / 4 (63 MiB) | 1 / 3 (11 MiB) | 0 / 1 (35 MiB) | 6 / 15 (231 MiB) |

**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)

| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 1000 | 1 554 | 11 / 1829 | 0 | 0 | 0 | 0 | 0 | 0 de 1829 | 0 |
| 300 | 1 620 | 13 / 1829 | 0 | 0 | 0 | 0 | 0 | 0 de 1829 | 0 |
| 600 | 2 019 | 19 / 1829 | 0 | 0 | 0 | 0 | 0 | 0 de 1829 | 0 |
