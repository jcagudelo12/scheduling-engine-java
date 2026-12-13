| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |
|---|---:|---:|---:|---:|---|---|---|---|---:|---:|
| 8000 | 8 000 | 108.8 | 54.5 | 2.00 | - / - / - | 2 / 3 / 5 | 17 / 49 / 113 | 2 / 3 / 5 | 0 | 258 |

**Qué terminó pasando con cada estudiante**

| Nivel | agoto_intentos | inscrito | sin_opciones |
|---|---:|---:|---:|
| 8000 | 1262 | 4223 | 2266 |

**`sin_cupo` y sugerencias viejas**

| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |
|---|---:|---:|---:|---:|---|---:|---:|
| 8000 | 7586 | 1863 | 4 | 5719 | 361 / 1 153 | 389 de 6324 | 2 |

**Retraso del SDK (base → motor) y servidor del motor**

| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Cola de la API tras k6 (s) | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 8000 | 0.70 / 1.86 / 2.45 | 20 332 | 0.044 | 0 | 0.5 | 0.8 | 0.9 | 6.7 |

**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima

| Nivel | api | db | docker-socket-proxy | engine-1 | engine-2 | ingest | k6 | lb | nats | prometheus | sdk |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 8000 | 70 / 139 (70 MiB) | 55 / 92 (75 MiB) | 1 / 3 (28 MiB) | 35 / 92 (233 MiB) | 36 / 86 (227 MiB) | 17 / 42 (225 MiB) | 58 / 113 (420 MiB) | 35 / 62 (85 MiB) | 8 / 16 (16 MiB) | 0 / 1 (29 MiB) | 23 / 46 (246 MiB) |

**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)

| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 8000 | 23 350 | 657 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
