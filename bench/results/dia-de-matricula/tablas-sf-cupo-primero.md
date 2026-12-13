| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |
|---|---:|---:|---:|---:|---|---|---|---|---:|---:|
| 8000 | 8 000 | 108.8 | 54.1 | 1.34 | - / - / - | 2 / 3 / 8 | 16 / 34 / 47 | 2 / 4 / 9 | 0 | 87 |

**Qué terminó pasando con cada estudiante**

| Nivel | agoto_intentos | inscrito | sin_opciones |
|---|---:|---:|---:|
| 8000 | 271 | 4289 | 3362 |

**`sin_cupo` y sugerencias viejas**

| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |
|---|---:|---:|---:|---:|---|---:|---:|
| 8000 | 2491 | 463 | 0 | 2028 | 339 / 920 | 163 de 2220 | 1 |

**Retraso del SDK (base → motor) y servidor del motor**

| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Cola de la API tras k6 (s) | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 8000 | 0.80 / 1.99 / 2.80 | 19 417 | 0.045 | 0 | 0.5 | 0.8 | 1.3 | 6.7 |

**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima

| Nivel | api | db | docker-socket-proxy | engine-1 | engine-2 | ingest | k6 | lb | nats | prometheus | sdk |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 8000 | 50 / 111 (67 MiB) | 38 / 76 (76 MiB) | 1 / 3 (28 MiB) | 42 / 123 (226 MiB) | 44 / 125 (233 MiB) | 16 / 50 (232 MiB) | 58 / 136 (343 MiB) | 32 / 68 (71 MiB) | 8 / 18 (18 MiB) | 0 / 1 (34 MiB) | 22 / 62 (241 MiB) |

**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)

| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 8000 | 23 700 | 533 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
