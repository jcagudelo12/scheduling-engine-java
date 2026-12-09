| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |
|---|---:|---:|---:|---:|---|---|---|---|---:|---:|
| 1000 | 1 000 | 22.7 | 0.0 | - | 30 000 / 30 001 / 30 001 | - / - / - | - / - / - | - / - / - | 822 | 194 |
| 300 | 300 | 6.8 | 99.0 | 1.08 | 1 734 / 2 527 / 2 667 | 3 / 4 / 6 | 506 / 1 263 / 1 338 | 3 / 4 / 4 | 0 | 0 |
| 600 | 600 | 13.6 | 6.2 | 1.00 | 30 000 / 30 001 / 30 001 | 2 / 3 / 4 | 30 000 / 30 001 / 30 001 | - / - / - | 512 | 78 |

**Qué terminó pasando con cada estudiante**

| Nivel | error_inscripcion | inscrito | login_fallido | sin_opciones |
|---|---:|---:|---:|---:|
| 1000 | 0 | 0 | 822 | 0 |
| 300 | 0 | 297 | 0 | 3 |
| 600 | 39 | 34 | 473 | 1 |

**`sin_cupo` y sugerencias viejas**

| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |
|---|---:|---:|---:|---:|---|---:|---:|
| 1000 | 0 | 0 | 0 | 0 | - / - | 0 de 0 | 0 |
| 300 | 24 | 10 | 0 | 14 | 914 / 1 576 | 2 de 24 | 0 |
| 600 | 0 | 0 | 0 | 0 | - / - | 0 de 0 | 0 |

**Retraso del SDK (base → motor) y servidor del motor**

| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |
|---|---|---:|---:|---:|---:|---:|---:|
| 1000 | 1.45 / 1.94 / 1.99 | 126 | 0.044 | 0 | 0.6 | 0.4 | 0.9 |
| 300 | 1.48 / 2.83 / 2.97 | 1 855 | 0.045 | 0 | 1.3 | 1.7 | 1.2 |
| 600 | 2.01 / 4.59 / 4.92 | 926 | 0.047 | 0 | 1.0 | 0.8 | 1.1 |

**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima

| Nivel | api | db | engine-1 | engine-2 | ingest | k6 | lb | nats | prometheus | sdk |
|---|---|---|---|---|---|---|---|---|---|---|
| 1000 | 8 / 32 (102 MiB) | 2 / 4 (70 MiB) | 2 / 5 (403 MiB) | 1 / 5 (402 MiB) | 2 / 5 (363 MiB) | 3 / 5 (136 MiB) | 2 / 5 (85 MiB) | 0 / 0 (11 MiB) | 0 / 1 (33 MiB) | 1 / 1 (233 MiB) |
| 300 | 154 / 204 (65 MiB) | 20 / 34 (67 MiB) | 6 / 20 (386 MiB) | 7 / 20 (389 MiB) | 6 / 19 (350 MiB) | 4 / 11 (97 MiB) | 2 / 3 (45 MiB) | 1 / 3 (10 MiB) | 0 / 1 (33 MiB) | 5 / 13 (232 MiB) |
| 600 | 32 / 203 (81 MiB) | 3 / 13 (68 MiB) | 2 / 8 (402 MiB) | 2 / 8 (402 MiB) | 2 / 6 (362 MiB) | 2 / 4 (110 MiB) | 2 / 6 (54 MiB) | 0 / 2 (11 MiB) | 0 / 1 (33 MiB) | 2 / 7 (232 MiB) |

**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)

| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 1000 | 0 | 0 / 1829 | 0 | 0 | 0 | 0 | 0 | 0 de 1829 | 0 |
| 300 | 1 615 | 13 / 1829 | 0 | 0 | 0 | 0 | 0 | 0 de 1829 | 0 |
| 600 | 202 | 0 / 1829 | 0 | 0 | 0 | 0 | 0 | 0 de 1829 | 0 |
