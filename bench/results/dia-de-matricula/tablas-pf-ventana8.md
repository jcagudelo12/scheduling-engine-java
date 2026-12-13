| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |
|---|---:|---:|---:|---:|---|---|---|---|---:|---:|
| 8000 | 8 000 | 108.8 | 53.8 | 1.21 | - / - / - | 2 / 3 / 5 | 16 / 37 / 497 | 2 / 4 / 6 | 0 | 43 |

**Qué terminó pasando con cada estudiante**

| Nivel | agoto_intentos | inscrito | sin_opciones |
|---|---:|---:|---:|
| 8000 | 133 | 4289 | 3544 |

**`sin_cupo` y sugerencias viejas**

| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |
|---|---:|---:|---:|---:|---|---:|---:|
| 8000 | 1727 | 152 | 3 | 1572 | 121 / 277 | 0 de 1594 | 0 |

**Retraso del SDK (base → motor) y servidor del motor**

| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Cola de la API tras k6 (s) | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 8000 | 0.28 / 0.83 / 1.60 | 23 025 | 0.045 | 0 | 0.5 | 1.0 | 1.0 | 6.9 |

**Envío de los cambios del SDK al motor** (por ciclo con cambios; `sdk_envio_duracion_seconds`, solo desde el 2026-12-13)

| Nivel | Ciclos con cambios | Cambios por ciclo (media) | Duración del envío p50 / p95 / p99 (s) | Media (s) | Total (s) |
|---|---:|---:|---|---:|---:|
| 8000 | 309 | 74.5 | 0.027 / 0.233 / 0.460 | 0.067 | 20.7 |

**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima

| Nivel | api | db | docker-socket-proxy | engine-1 | engine-2 | ingest | k6 | lb | nats | prometheus | sdk |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 8000 | 47 / 108 (70 MiB) | 38 / 78 (74 MiB) | 0 / 3 (28 MiB) | 27 / 75 (238 MiB) | 28 / 74 (241 MiB) | 17 / 54 (245 MiB) | 28 / 56 (238 MiB) | 19 / 36 (74 MiB) | 8 / 18 (18 MiB) | 0 / 1 (36 MiB) | 14 / 33 (244 MiB) |

**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)

| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 8000 | 23 704 | 532 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
