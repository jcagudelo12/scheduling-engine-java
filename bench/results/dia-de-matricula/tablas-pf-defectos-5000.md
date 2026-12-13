| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |
|---|---:|---:|---:|---:|---|---|---|---|---:|---:|
| 5000 | 5 000 | 68.0 | 79.2 | 1.14 | - / - / - | 2 / 4 / 6 | 17 / 31 / 107 | 2 / 4 / 5 | 0 | 0 |

**Qué terminó pasando con cada estudiante**

| Nivel | agoto_intentos | inscrito | sin_opciones |
|---|---:|---:|---:|
| 5000 | 69 | 3957 | 971 |

**`sin_cupo` y sugerencias viejas**

| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |
|---|---:|---:|---:|---:|---|---:|---:|
| 5000 | 866 | 53 | 1 | 812 | 106 / 229 | 0 de 797 | 0 |

**Retraso del SDK (base → motor) y servidor del motor**

| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Cola de la API tras k6 (s) | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 5000 | 0.24 / 0.58 / 1.77 | 21 663 | 0.047 | 0 | 0.5 | 1.2 | 1.0 | 6.7 |

**Envío de los cambios del SDK al motor** (por ciclo con cambios; `sdk_envio_duracion_seconds`, solo desde el 2026-12-13)

| Nivel | Ciclos con cambios | Cambios por ciclo (media) | Duración del envío p50 / p95 / p99 (s) | Media (s) | Total (s) |
|---|---:|---:|---|---:|---:|
| 5000 | 316 | 68.5 | 0.043 / 0.192 / 0.250 | 0.057 | 18.2 |

**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima

| Nivel | api | db | docker-socket-proxy | engine-1 | engine-2 | ingest | k6 | lb | nats | prometheus | sdk |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 5000 | 44 / 85 (67 MiB) | 38 / 63 (73 MiB) | 1 / 3 (30 MiB) | 21 / 41 (228 MiB) | 21 / 50 (230 MiB) | 16 / 34 (246 MiB) | 20 / 40 (186 MiB) | 14 / 24 (66 MiB) | 8 / 14 (19 MiB) | 0 / 1 (38 MiB) | 14 / 27 (249 MiB) |

**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)

| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 5000 | 21 852 | 498 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
