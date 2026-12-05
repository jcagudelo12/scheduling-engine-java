| Modo | Escenario | CPU BD media (%) | Consultas del SDK (ms/min) | Consultas del SDK (% de 1 CPU) | Filas leídas/min | Lect. completas | Lect. increm. | Operaciones API | Eventos enviados | Cargas completas | Retraso 1.ª réplica n/min/med/p95/max (ms) | Retraso 3 resp. seguidas (ms) | Verificación |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| ninguno | reposo | 1.85 | 0.0 | 0.0 | 0 | 0 | 0 | 0 | 0 | 0 |  |  |  |
| completa | reposo | 2.18 | 562.9 | 0.938 | 113652 | 89 | 0 | 0 | 0 | 0 | 20/156/1075.5/1995/2151 | 20/463/1381/2302/2458 | todo coincide |
| incremental | reposo | 1.43 | 117.1 | 0.195 | 3915 | 3 | 87 | 0 | 22 | 0 | 20/155/995.5/1991/1995 | 20/459/1300.5/2297/2300 | todo coincide |
| completa | trafico | 6.47 | 569.5 | 0.949 | 112368 | 88 | 0 | 844 | 765 | 0 | 20/155/996/1988/2144 | 20/460/1300.5/2293/2449 | todo coincide |
| incremental | trafico | 5.25 | 155.7 | 0.26 | 6043 | 3 | 86 | 844 | 770 | 0 | 20/156/1300/2133/2138 | 20/461/1605.5/2437/2445 | todo coincide |
