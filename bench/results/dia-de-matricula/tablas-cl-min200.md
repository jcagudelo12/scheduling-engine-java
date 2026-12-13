| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |
|---|---:|---:|---:|---:|---|---|---|---|---:|---:|
| 8000 | 8 000 | 108.8 | 54.5 | 1.94 | - / - / - | 2 / 3 / 5 | 18 / 52 / 465 | 2 / 3 / 5 | 0 | 234 |

**Qué terminó pasando con cada estudiante**

| Nivel | agoto_intentos | inscrito | sin_opciones |
|---|---:|---:|---:|
| 8000 | 1119 | 4235 | 2421 |

**`sin_cupo` y sugerencias viejas**

| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |
|---|---:|---:|---:|---:|---|---:|---:|
| 8000 | 6916 | 1023 | 8 | 5885 | 178 / 577 | 70 de 5797 | 0 |

**Retraso del SDK (base → motor) y servidor del motor**

| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Cola de la API tras k6 (s) | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 8000 | 0.39 / 1.36 / 2.22 | 21 315 | 0.040 | 0 | 0.5 | 0.9 | 0.9 | 6.6 |

**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima

| Nivel | api | db | docker-socket-proxy | engine-1 | engine-2 | ingest | k6 | lb | nats | prometheus | sdk |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 8000 | 67 / 128 (71 MiB) | 56 / 98 (73 MiB) | 1 / 3 (28 MiB) | 33 / 85 (227 MiB) | 29 / 68 (237 MiB) | 18 / 44 (230 MiB) | 40 / 86 (353 MiB) | 27 / 49 (84 MiB) | 9 / 17 (16 MiB) | 0 / 1 (29 MiB) | 26 / 52 (241 MiB) |

**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)

| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 8000 | 23 407 | 675 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
