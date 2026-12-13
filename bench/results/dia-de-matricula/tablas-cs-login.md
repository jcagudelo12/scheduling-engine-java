| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |
|---|---:|---:|---:|---:|---|---|---|---|---:|---:|
| 1000 | 1 000 | 22.7 | 35.2 | 1.06 | 30 000 / 30 001 / 30 001 | 2 / 2 / 3 | 19 / 29 / 48 | 2 / 3 / 3 | 544 | 174 |
| 300 | 300 | 6.8 | 99.3 | 1.05 | 1 404 / 2 425 / 2 545 | 3 / 3 / 4 | 18 / 26 / 31 | 3 / 4 / 4 | 0 | 0 |
| 600 | 600 | 13.6 | 63.3 | 1.06 | 22 438 / 30 001 / 30 001 | 2 / 3 / 5 | 19 / 27 / 31 | 2 / 3 / 3 | 208 | 0 |

**Qué terminó pasando con cada estudiante**

| Nivel | inscrito | login_fallido | sin_opciones |
|---|---:|---:|---:|
| 1000 | 296 | 544 | 2 |
| 300 | 298 | 0 | 2 |
| 600 | 380 | 208 | 12 |

**`sin_cupo` y sugerencias viejas**

| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |
|---|---:|---:|---:|---:|---|---:|---:|
| 1000 | 17 | 7 | 0 | 10 | 1 023 / 1 655 | 3 de 17 | 0 |
| 300 | 16 | 5 | 0 | 11 | 938 / 1 227 | 5 de 16 | 0 |
| 600 | 28 | 11 | 0 | 17 | 923 / 1 682 | 8 de 28 | 0 |

**Retraso del SDK (base → motor) y servidor del motor**

| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Cola de la API tras k6 (s) | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 1000 | 0.96 / 1.99 / 2.78 | 2 356 | 0.042 | 0 | 0.5 | 0.7 | 0.4 | 6.4 |
| 300 | 1.53 / 3.44 / 4.69 | 2 302 | 0.046 | 0 | 0.5 | 1.2 | 1.1 | 6.7 |
| 600 | 1.44 / 4.28 / 4.86 | 2 603 | 0.043 | 0 | 0.5 | 0.9 | 0.7 | 6.6 |

**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima

| Nivel | api | db | docker-socket-proxy | engine-1 | engine-2 | ingest | k6 | lb | nats | prometheus | sdk |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 1000 | 200 / 203 (83 MiB) | 6 / 12 (55 MiB) | 1 / 3 (28 MiB) | 2 / 5 (226 MiB) | 2 / 6 (219 MiB) | 4 / 11 (222 MiB) | 4 / 6 (140 MiB) | 4 / 11 (72 MiB) | 2 / 5 (11 MiB) | 0 / 1 (34 MiB) | 4 / 11 (238 MiB) |
| 300 | 156 / 203 (70 MiB) | 7 / 13 (51 MiB) | 1 / 3 (31 MiB) | 6 / 18 (209 MiB) | 5 / 11 (202 MiB) | 5 / 22 (221 MiB) | 5 / 19 (100 MiB) | 4 / 10 (44 MiB) | 2 / 4 (13 MiB) | 0 / 1 (34 MiB) | 5 / 24 (236 MiB) |
| 600 | 198 / 202 (75 MiB) | 8 / 13 (55 MiB) | 1 / 3 (30 MiB) | 5 / 16 (229 MiB) | 6 / 20 (218 MiB) | 4 / 10 (222 MiB) | 3 / 5 (108 MiB) | 4 / 10 (61 MiB) | 2 / 5 (12 MiB) | 0 / 1 (34 MiB) | 4 / 11 (237 MiB) |

**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)

| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 1000 | 1 608 | 13 / 1829 | 0 | 0 | 0 | 0 | 0 | 0 de 1829 | 0 |
| 300 | 1 620 | 13 / 1829 | 0 | 0 | 0 | 0 | 0 | 0 de 1829 | 0 |
| 600 | 2 069 | 22 / 1829 | 0 | 0 | 0 | 0 | 0 | 0 de 1829 | 0 |
