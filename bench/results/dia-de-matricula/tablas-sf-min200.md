| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |
|---|---:|---:|---:|---:|---|---|---|---|---:|---:|
| 8000 | 8 000 | 108.8 | 55.3 | 2.01 | - / - / - | 3 / 207 / 346 | 19 / 70 / 116 | 11 / 246 / 407 | 0 | 391 |

**Qué terminó pasando con cada estudiante**

| Nivel | agoto_intentos | inscrito | sin_opciones |
|---|---:|---:|---:|
| 8000 | 1269 | 4213 | 2136 |

**`sin_cupo` y sugerencias viejas**

| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |
|---|---:|---:|---:|---:|---|---:|---:|
| 8000 | 7704 | 1583 | 143 | 5978 | 401 / 1 556 | 460 de 6435 | 1 |

**Retraso del SDK (base → motor) y servidor del motor**

| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Cola de la API tras k6 (s) | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 8000 | 0.37 / 0.99 / 2.16 | 22 416 | 0.041 | 0 | 0.5 | 0.7 | 2.8 | 6.7 |

**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima

| Nivel | api | db | docker-socket-proxy | engine-1 | engine-2 | ingest | k6 | lb | nats | prometheus | sdk |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 8000 | 67 / 131 (68 MiB) | 55 / 102 (73 MiB) | 1 / 3 (29 MiB) | 96 / 204 (244 MiB) | 94 / 204 (237 MiB) | 16 / 42 (229 MiB) | 91 / 170 (658 MiB) | 43 / 73 (172 MiB) | 8 / 16 (19 MiB) | 0 / 1 (30 MiB) | 26 / 58 (259 MiB) |

**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)

| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 8000 | 23 269 | 658 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
