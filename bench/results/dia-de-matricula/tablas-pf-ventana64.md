| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |
|---|---:|---:|---:|---:|---|---|---|---|---:|---:|
| 8000 | 8 000 | 108.8 | 53.8 | 1.23 | - / - / - | 2 / 3 / 5 | 16 / 33 / 41 | 2 / 4 / 7 | 0 | 39 |

**Qué terminó pasando con cada estudiante**

| Nivel | agoto_intentos | inscrito | sin_opciones |
|---|---:|---:|---:|
| 8000 | 153 | 4286 | 3531 |

**`sin_cupo` y sugerencias viejas**

| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |
|---|---:|---:|---:|---:|---|---:|---:|
| 8000 | 1783 | 118 | 6 | 1659 | 86 / 256 | 1 de 1630 | 0 |

**Retraso del SDK (base → motor) y servidor del motor**

| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Cola de la API tras k6 (s) | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 8000 | 0.27 / 0.87 / 1.81 | 23 249 | 0.045 | 0 | 0.5 | 1.0 | 1.0 | 6.6 |

**Envío de los cambios del SDK al motor** (por ciclo con cambios; `sdk_envio_duracion_seconds`, solo desde el 2026-12-13)

| Nivel | Ciclos con cambios | Cambios por ciclo (media) | Duración del envío p50 / p95 / p99 (s) | Media (s) | Total (s) |
|---|---:|---:|---|---:|---:|
| 8000 | 318 | 73.5 | 0.029 / 0.226 / 0.429 | 0.063 | 19.9 |

**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima

| Nivel | api | db | docker-socket-proxy | engine-1 | engine-2 | ingest | k6 | lb | nats | prometheus | sdk |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 8000 | 48 / 109 (67 MiB) | 38 / 75 (74 MiB) | 1 / 3 (32 MiB) | 26 / 66 (245 MiB) | 29 / 73 (236 MiB) | 20 / 65 (249 MiB) | 27 / 50 (235 MiB) | 19 / 37 (56 MiB) | 8 / 18 (19 MiB) | 0 / 1 (29 MiB) | 15 / 44 (252 MiB) |

**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)

| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 8000 | 23 712 | 525 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
