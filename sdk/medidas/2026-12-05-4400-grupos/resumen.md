| Modo | Escenario | CPU BD media (%) | Consultas del SDK (ms/min) | Consultas del SDK (% de 1 CPU) | Filas leídas/min | Lect. completas | Lect. increm. | Operaciones API | Eventos enviados | Cargas completas | Retraso 1.ª réplica n/min/med/p95/max (ms) | Retraso 3 resp. seguidas (ms) | Verificación |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| ninguno | reposo | 1.2 | 0.0 | 0.0 | 0 | 0 | 0 | 0 | 0 | 0 |  |  |  |
| completa | reposo | 3.74 | 1212.0 | 2.02 | 227781 | 87 | 0 | 0 | 22 | 0 | 20/155/1298.5/2136/2141 | 20/460/1603.5/2441/2446 | todo coincide |
| incremental | reposo | 2.06 | 240.7 | 0.401 | 7912 | 3 | 87 | 0 | 22 | 0 | 20/155/1071.5/2134/2142 | 20/461/1376.5/2439/2447 | todo coincide |
| completa | trafico | 7.32 | 1265.5 | 2.109 | 225192 | 86 | 0 | 843 | 783 | 0 | 20/156/1148.5/1991/2144 | 20/461/1453/2296/2449 | todo coincide |
| incremental | trafico | 5.6 | 281.0 | 0.468 | 10081 | 3 | 85 | 843 | 779 | 0 | 20/155/1221.5/2135/2139 | 20/460/1526.5/2441/2443 | todo coincide |
