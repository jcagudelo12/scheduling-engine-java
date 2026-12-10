| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |
|---|---:|---:|---:|---:|---|---|---|---|---:|---:|
| 2500 | 2 500 | 34.0 | 90.4 | 1.42 | - / - / - | 2 / 3 / 4 | 45 / 103 / 164 | 2 / 3 / 4 | 0 | 0 |
| 5000 | 5 000 | 68.0 | 60.0 | 1.81 | - / - / - | 2 / 2 / 3 | 1 366 / 3 160 / 3 284 | 2 / 3 / 4 | 0 | 276 |

**Qué terminó pasando con cada estudiante**

| Nivel | agoto_intentos | inscrito | sin_opciones |
|---|---:|---:|---:|
| 2500 | 100 | 2261 | 139 |
| 5000 | 620 | 2834 | 1267 |

**`sin_cupo` y sugerencias viejas**

| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |
|---|---:|---:|---:|---:|---|---:|---:|
| 2500 | 1149 | 187 | 1 | 961 | 195 / 641 | 15 de 1049 | 0 |
| 5000 | 4204 | 518 | 6 | 3680 | 287 / 714 | 86 de 3584 | 0 |

**Retraso del SDK (base → motor) y servidor del motor**

| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Cola de la API tras k6 (s) | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 2500 | 0.53 / 1.77 / 2.95 | 12 053 | 0.040 | 0 | 0.5 | 1.1 | 1.4 | 6.7 |
| 5000 | 0.67 / 1.91 / 2.75 | 15 785 | 0.076 | 0 | 0.5 | 0.8 | 0.6 | 6.6 |

**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima

| Nivel | api | db | engine-1 | engine-2 | ingest | k6 | lb | nats | prometheus | sdk |
|---|---|---|---|---|---|---|---|---|---|---|
| 2500 | 52 / 87 (66 MiB) | 72 / 119 (70 MiB) | 15 / 38 (408 MiB) | 12 / 27 (391 MiB) | 14 / 34 (355 MiB) | 14 / 34 (170 MiB) | 8 / 14 (51 MiB) | 5 / 9 (16 MiB) | 0 / 1 (35 MiB) | 17 / 42 (238 MiB) |
| 5000 | 65 / 108 (80 MiB) | 124 / 196 (74 MiB) | 10 / 16 (413 MiB) | 10 / 20 (399 MiB) | 9 / 16 (363 MiB) | 26 / 59 (374 MiB) | 16 / 27 (142 MiB) | 6 / 11 (20 MiB) | 0 / 1 (36 MiB) | 15 / 30 (242 MiB) |

**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)

| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 2500 | 12 464 | 252 / 2014 | 0 | 0 | 0 | 0 | 0 | 0 de 2014 | 0 |
| 5000 | 15 734 | 357 / 2014 | 0 | 0 | 0 | 0 | 0 | 0 de 2014 | 0 |
