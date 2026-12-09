| Nivel | Estudiantes | Pico (est./s) | Éxito % | Intentos medios | login p50 / p95 / p99 (ms) | combinaciones p50 / p95 / p99 | inscripción p50 / p95 / p99 | alternativas p50 / p95 / p99 | 5xx + timeouts | descartados por k6 |
|---|---:|---:|---:|---:|---|---|---|---|---:|---:|
| 2500 | 2 500 | 34.0 | 94.2 | 1.40 | - / - / - | 2 / 3 / 5 | 45 / 107 / 200 | 3 / 3 / 4 | 0 | 0 |

**Qué terminó pasando con cada estudiante**

| Nivel | agoto_intentos | inscrito | sin_opciones |
|---|---:|---:|---:|
| 2500 | 123 | 2355 | 22 |

**`sin_cupo` y sugerencias viejas**

| Nivel | `sin_cupo` | Sugerencia vieja | En vuelo | Carrera (pensando) | Edad de la vieja p50 / p95 (ms) | Motor aún lo ofrecía al pedir alternativas | Reintentos con los mismos grupos |
|---|---:|---:|---:|---:|---|---:|---:|
| 2500 | 1132 | 184 | 2 | 946 | 230 / 683 | 19 de 1009 | 0 |

**Retraso del SDK (base → motor) y servidor del motor**

| Nivel | SDK retraso p50 / p95 / p99 (s) | Cambios publicados | Lectura p95 (s) | Errores del SDK | Cola de la API tras k6 (s) | Motor /combinations tiempo medio en el servidor (ms) | Motor /alternatives tiempo medio en el servidor (ms) | Segundos hasta catálogo consistente |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 2500 | 0.55 / 1.36 / 2.41 | 12 810 | 0.048 | 0 | 0.5 | 1.1 | 1.3 | 6.7 |

**CPU por contenedor** (media / p95 durante la prueba; 100 % = un hilo) y memoria máxima

| Nivel | api | db | engine-1 | engine-2 | ingest | k6 | lb | nats | prometheus | sdk |
|---|---|---|---|---|---|---|---|---|---|---|
| 2500 | 54 / 92 (63 MiB) | 73 / 120 (71 MiB) | 12 / 28 (398 MiB) | 14 / 45 (400 MiB) | 13 / 32 (364 MiB) | 14 / 35 (177 MiB) | 8 / 14 (51 MiB) | 5 / 8 (18 MiB) | 0 / 1 (33 MiB) | 19 / 46 (245 MiB) |

**Consistencia al final de cada nivel** (consultas directas a PostgreSQL y al motor)

| Nivel | Inscripciones | Grupos llenos / total | Sobreinscritos | Cupo fuera de rango o que no cuadra | A medias | Choques | Sobre el tope | Motor vs base (grupos distintos) | Deadlocks |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 2500 | 12 975 | 238 / 2183 | 0 | 0 | 0 | 0 | 0 | 0 de 2183 | 0 |
