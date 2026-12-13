| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |
|---|---:|---:|---:|---:|---|---|---|---|---:|---:|
| 8000 | 8 000 | 108.8 | 53.9 | 1.24 | - / - / - | 2 / 3 / 5 | 17 / 38 / 392 | 2 / 4 / 5 | 1 | 63 |

**Qué terminó pasando con cada estudiante**

| Nivel | agoto_intentos | error_inscripcion | inscrito | sin_opciones |
|---|---:|---:|---:|---:|
| 8000 | 159 | 1 | 4281 | 3505 |

**`sin_cupo` y sugerencias viejas**

| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |
|---|---:|---:|---:|---:|---|---:|---:|
| 8000 | 1920 | 169 | 2 | 1749 | 128 / 357 | 3 de 1761 | 0 |

**Retraso del SDK (base → motor) y servidor del motor**

| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Cola de la API tras k6 (s) | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 8000 | 0.36 / 0.99 / 1.89 | 22 788 | 0.043 | 0 | 0.5 | 1.0 | 1.0 | 6.8 |

**Envío de los cambios del SDK al motor** (por ciclo con cambios; `sdk_envio_duracion_seconds`, solo desde el 2026-12-13)

| Nivel | Ciclos con cambios | Cambios por ciclo (media) | Duración del envío p50 / p95 / p99 (s) | Media (s) | Total (s) |
|---|---:|---:|---|---:|---:|
| 8000 | 285 | 80.0 | 0.037 / 0.411 / 0.831 | 0.096 | 27.4 |

**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima

| Nivel | api | db | docker-socket-proxy | engine-1 | engine-2 | ingest | k6 | lb | nats | prometheus | sdk |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 8000 | 48 / 110 (68 MiB) | 37 / 75 (76 MiB) | 1 / 3 (28 MiB) | 26 / 70 (230 MiB) | 26 / 66 (226 MiB) | 16 / 48 (229 MiB) | 28 / 61 (246 MiB) | 19 / 40 (76 MiB) | 8 / 19 (19 MiB) | 0 / 1 (37 MiB) | 25 / 61 (280 MiB) |

**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)

| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 8000 | 23 668 | 517 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
