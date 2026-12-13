| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |
|---|---:|---:|---:|---:|---|---|---|---|---:|---:|
| 8000 | 8 000 | 108.8 | 54.2 | 2.18 | - / - / - | 2 / 3 / 5 | 18 / 56 / 81 | 2 / 3 / 5 | 0 | 319 |

**Qué terminó pasando con cada estudiante**

| Nivel | agoto_intentos | inscrito | sin_opciones |
|---|---:|---:|---:|
| 8000 | 1661 | 4165 | 1864 |

**`sin_cupo` y sugerencias viejas**

| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |
|---|---:|---:|---:|---:|---|---:|---:|
| 8000 | 9425 | 4545 | 8 | 4872 | 997 / 2 869 | 2424 de 7764 | 5 |

**Retraso del SDK (base → motor) y servidor del motor**

| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Cola de la API tras k6 (s) | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 8000 | 1.77 / 4.39 / 4.89 | 15 689 | 0.047 | 0 | 0.5 | 0.9 | 0.9 | 6.6 |

**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima

| Nivel | api | db | docker-socket-proxy | engine-1 | engine-2 | ingest | k6 | lb | nats | prometheus | sdk |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 8000 | 72 / 136 (66 MiB) | 59 / 96 (76 MiB) | 1 / 3 (29 MiB) | 28 / 72 (230 MiB) | 28 / 64 (228 MiB) | 14 / 61 (232 MiB) | 45 / 95 (403 MiB) | 29 / 51 (81 MiB) | 6 / 21 (16 MiB) | 0 / 1 (29 MiB) | 17 / 69 (242 MiB) |

**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)

| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 8000 | 23 038 | 629 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
