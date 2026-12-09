| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |
|---|---:|---:|---:|---:|---|---|---|---|---:|---:|
| 5000 | 5 000 | 68.0 | 73.4 | 1.93 | - / - / - | 2 / 4 / 6 | 72 / 131 / 176 | 2 / 4 / 6 | 0 | 58 |
| 8000 | 8 000 | 108.8 | 55.1 | 2.16 | - / - / - | 2 / 3 / 5 | 394 / 1 159 / 1 442 | 2 / 3 / 5 | 0 | 472 |

**Qué terminó pasando con cada estudiante**

| Nivel | agoto_intentos | inscrito | sin_opciones |
|---|---:|---:|---:|
| 5000 | 846 | 3625 | 468 |
| 8000 | 1649 | 4150 | 1738 |

**`sin_cupo` y sugerencias viejas**

| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |
|---|---:|---:|---:|---:|---|---:|---:|
| 5000 | 5232 | 2479 | 3 | 2750 | 1 007 / 2 651 | 1267 de 4386 | 1 |
| 8000 | 9404 | 3850 | 3 | 5551 | 918 / 2 338 | 2013 de 7755 | 7 |

**Retraso del SDK (base → motor) y servidor del motor**

| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Cola de la API tras k6 (s) | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 5000 | 1.72 / 4.20 / 4.84 | 14 715 | 0.047 | 0 | 0.5 | 0.9 | 1.3 | 6.8 |
| 8000 | 1.62 / 3.08 / 4.62 | 17 773 | 0.049 | 0 | 0.5 | 0.8 | 0.7 | 6.6 |

**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima

| Nivel | api | db | engine-1 | engine-2 | ingest | k6 | lb | nats | prometheus | sdk |
|---|---|---|---|---|---|---|---|---|---|---|
| 5000 | 110 / 178 (144 MiB) | 174 / 288 (100 MiB) | 25 / 67 (364 MiB) | 24 / 57 (366 MiB) | 14 / 64 (363 MiB) | 30 / 57 (244 MiB) | 19 / 31 (56 MiB) | 5 / 19 (18 MiB) | 0 / 1 (33 MiB) | 17 / 68 (238 MiB) |
| 8000 | 128 / 221 (156 MiB) | 231 / 398 (109 MiB) | 15 / 27 (369 MiB) | 16 / 32 (367 MiB) | 9 / 32 (365 MiB) | 42 / 90 (493 MiB) | 27 / 47 (155 MiB) | 5 / 19 (17 MiB) | 0 / 1 (34 MiB) | 12 / 49 (242 MiB) |

**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)

| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 5000 | 20 037 | 503 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
| 8000 | 22 961 | 622 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
