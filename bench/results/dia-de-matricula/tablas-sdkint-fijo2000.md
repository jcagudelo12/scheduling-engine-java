| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |
|---|---:|---:|---:|---:|---|---|---|---|---:|---:|
| 2500 | 2 500 | 34.0 | 88.6 | 1.57 | - / - / - | 2 / 3 / 4 | 46 / 110 / 166 | 2 / 3 / 4 | 0 | 0 |
| 5000 | 5 000 | 68.0 | 60.5 | 1.96 | - / - / - | 2 / 2 / 3 | 1 924 / 3 679 / 3 838 | 2 / 3 / 3 | 0 | 364 |

**Qué terminó pasando con cada estudiante**

| Nivel | agoto_intentos | inscrito | sin_opciones |
|---|---:|---:|---:|
| 2500 | 186 | 2216 | 98 |
| 5000 | 836 | 2803 | 994 |

**`sin_cupo` y sugerencias viejas**

| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |
|---|---:|---:|---:|---:|---|---:|---:|
| 2500 | 1611 | 686 | 1 | 924 | 872 / 2 199 | 352 de 1425 | 1 |
| 5000 | 5107 | 1540 | 1 | 3566 | 838 / 2 239 | 736 de 4271 | 1 |

**Retraso del SDK (base → motor) y servidor del motor**

| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Cola de la API tras k6 (s) | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 2500 | 1.50 / 2.93 / 4.36 | 10 462 | 0.049 | 0 | 0.5 | 1.1 | 1.2 | 6.6 |
| 5000 | 1.56 / 2.92 / 4.22 | 13 666 | 0.086 | 0 | 0.5 | 0.8 | 0.6 | 6.5 |

**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima

| Nivel | api | db | engine-1 | engine-2 | ingest | k6 | lb | nats | prometheus | sdk |
|---|---|---|---|---|---|---|---|---|---|---|
| 2500 | 56 / 97 (64 MiB) | 78 / 122 (72 MiB) | 15 / 38 (418 MiB) | 14 / 34 (404 MiB) | 12 / 44 (354 MiB) | 16 / 38 (175 MiB) | 9 / 15 (49 MiB) | 3 / 11 (18 MiB) | 0 / 1 (34 MiB) | 14 / 52 (232 MiB) |
| 5000 | 74 / 127 (79 MiB) | 138 / 198 (73 MiB) | 11 / 26 (430 MiB) | 10 / 24 (408 MiB) | 7 / 19 (358 MiB) | 26 / 44 (425 MiB) | 17 / 26 (168 MiB) | 4 / 14 (18 MiB) | 0 / 1 (34 MiB) | 11 / 38 (236 MiB) |

**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)

| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 2500 | 12 228 | 240 / 2014 | 0 | 0 | 0 | 0 | 0 | 0 de 2014 | 0 |
| 5000 | 15 586 | 342 / 2014 | 0 | 0 | 0 | 0 | 0 | 0 de 2014 | 0 |
