| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |
|---|---:|---:|---:|---:|---|---|---|---|---:|---:|
| 5000 | 5 000 | 68.0 | 73.1 | 1.94 | - / - / - | 2 / 4 / 6 | 16 / 27 / 34 | 2 / 4 / 6 | 0 | 44 |
| 8000 | 8 000 | 108.8 | 54.2 | 2.14 | - / - / - | 2 / 3 / 6 | 16 / 29 / 40 | 2 / 4 / 6 | 0 | 302 |

**Qué terminó pasando con cada estudiante**

| Nivel | agoto_intentos | inscrito | sin_opciones |
|---|---:|---:|---:|
| 5000 | 848 | 3621 | 484 |
| 8000 | 1595 | 4181 | 1931 |

**`sin_cupo` y sugerencias viejas**

| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |
|---|---:|---:|---:|---:|---|---:|---:|
| 5000 | 5315 | 2441 | 2 | 2872 | 996 / 2 580 | 1294 de 4467 | 1 |
| 8000 | 9063 | 4203 | 5 | 4855 | 958 / 2 501 | 2015 de 7468 | 8 |

**Retraso del SDK (base → motor) y servidor del motor**

| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Cola de la API tras k6 (s) | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 5000 | 1.65 / 3.87 / 4.77 | 15 342 | 0.048 | 0 | 0.5 | 1.0 | 1.2 | 6.6 |
| 8000 | 1.57 / 3.20 / 4.64 | 18 095 | 0.049 | 0 | 0.5 | 0.8 | 0.7 | 6.6 |

**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima

| Nivel | api | db | docker-socket-proxy | engine-1 | engine-2 | ingest | k6 | lb | nats | prometheus | sdk |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 5000 | 71 / 124 (150 MiB) | 61 / 107 (77 MiB) | 1 / 3 (31 MiB) | 26 / 65 (218 MiB) | 26 / 56 (226 MiB) | 13 / 45 (224 MiB) | 28 / 55 (238 MiB) | 20 / 34 (59 MiB) | 5 / 17 (18 MiB) | 0 / 1 (35 MiB) | 16 / 67 (243 MiB) |
| 8000 | 86 / 155 (150 MiB) | 77 / 140 (99 MiB) | 1 / 3 (31 MiB) | 15 / 30 (221 MiB) | 16 / 31 (230 MiB) | 8 / 24 (226 MiB) | 41 / 85 (391 MiB) | 28 / 49 (67 MiB) | 6 / 19 (20 MiB) | 0 / 1 (34 MiB) | 12 / 40 (247 MiB) |

**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)

| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 5000 | 20 034 | 512 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
| 8000 | 23 114 | 634 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
