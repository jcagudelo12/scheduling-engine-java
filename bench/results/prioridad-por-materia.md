# Prioridad por materia en `/combinations` (2026-12-13)

Resultados de la [decisión 0020](../../docs/adr/0020-prioridad-por-materia-en-combinaciones.md): el campo opcional `drop_order` de `POST /combinations`, que permite al estudiante marcar qué materias puede quitar (y en qué orden) cuando no existe horario con todas. Todo se midió con `SearchEffort` (sin red ni HTTP, los mismos casos de uso y el mismo solver que el servidor), una JVM a la vez y en silencio.

## 1. Lo que no cambia: sin `drop_order`, las respuestas son las de siempre

Volcados de `SearchEffort` (34.755 respuestas por escenario, tiempo máximo 5 s, 2 pasadas; ver [busquedas-completas.md](busquedas-completas.md)), con el jar de esta rama, **sin** `drop_order`:

| Escenario | `DEFAULT_CRITERIA` vacío | `DEFAULT_CRITERIA=seats` |
|---|---|---|
| Sintético | `d65a7c6b9c66789486c02e71fd52165ff3ed4cb88befc7dbe2084a15e6da9514` | `b06473e310921c1c3e0fd8531b7c1342bc8094268f69cd457a91a85a798fe9bc` |
| Real | `4a44b28fadd5e826ee4d2d2756f3b5f64086ca8d7892dd49e4b5b480b64f9dd9` | `e45586be6ccaa949b7074e1f74552d026849ed9d6390be3dbc7de5bc7455265c` |
| Jornada y sede | `a14f90d8f059f6cdaed88cadf78414d1f0ac3fad7338dfd7c3b03a76dd28065d` | `d93689a7f54a99a2f761c68725271c31b9be6895abcf7cc9655a8f1a5ccff830` |

Los seis coinciden con los de `main`. `git diff main -- solver` está vacío: no se tocó el solver, así que no hace falta repetir JMH.

## 2. Costo de las solicitudes con `drop_order`

`SearchEffort` acepta ahora `DROP_ORDER=random:<semilla>[:<k>]`: cada solicitud de `/combinations` marca como quitables `k` de sus cursos (todos si se omite) en un orden aleatorio reproducible. Se midió el escenario **real** (ITM, 29.755 solicitudes a `/combinations`; las otras 5.000 son `/alternatives`, que se miden en la sección 5), con el orden por defecto `DEFAULT_CRITERIA=seats`, 150 ms de tiempo máximo, 3 pasadas (solo cuenta la última, con la JVM caliente), 5 combinaciones, **dos rondas** alternando las variantes (los valores van como ronda 1 / ronda 2):

```sh
DEFAULT_CRITERIA=seats [DROP_ORDER=random:42[:2]] java -cp simulation/target/sched-simulation.jar \
    sched.simulation.SearchEffort bench/lab-runs/pico-1205/real-esc salida.tsv 150 3 5 5 volcado.txt
```

Variantes: **base** (sin `drop_order`), **todas** (`random:42`: todas las materias quitables, en orden aleatorio, el peor caso para el costo) y **k=2** (`random:42:2`: solo 2 materias quitables, lo que haría un estudiante prudente).

### Qué logra

De las 29.755 solicitudes, **441 (1,5 %)** no tenían horario con todas sus materias (`schedules: []`).

| | Todas quitables | k = 2 quitables |
|---|---:|---:|
| Solicitudes vacías que pasan a tener horario | **438 de 441 (99,3 %)** | 200 de 441 (45 %) |
| Solicitudes con alguna materia quitada | 441 | 203 |
| Materias quitadas por solicitud (media, entre las que quitaron) | 1,01 | 1,00 |
| Solicitudes que quedan vacías | 3 | 241 |

- Casi siempre basta **quitar una sola materia**. Las 3 que siguen vacías con "todas quitables" son solicitudes de una sola materia sin ningún grupo con cupo: se quita (queda `credits=0` y `dropped_courses` con ella) y no hay nada que combinar.
- Las **29.314 solicitudes que ya tenían horario** dan exactamente la misma línea canónica con y sin `drop_order` (29.314 de 29.314, en las dos rondas): el camino rápido no cambia nada.

### Qué cuesta (microsegundos por solicitud entera: leer el catálogo, buscar y armar la respuesta)

| | Media | p99 | Máximo |
|---|---:|---:|---:|
| **Todas las solicitudes**, base | 116,6 / 115,3 | 849 / 788 | 32.886 / 31.390 |
| **Todas las solicitudes**, todas quitables | 113,7 / 117,4 | 758 / 786 | 31.258 / 30.709 |
| **Todas las solicitudes**, k = 2 | 115,4 / 117,6 | 783 / 793 | 31.287 / 31.783 |
| **Las 441 sin horario con todas**, base (vacía) | 11,3 / 11,6 | 38 / 38 | |
| **Las 441**, todas quitables | **85,4 / 88,1** | 257 / 268 | 301 / 304 |
| **Las 441**, k = 2 | 43,2 / 43,2 | 181 / 182 | 219 / 221 |

- Sobre **todo** el tráfico el costo es imperceptible (la media no se mueve, dentro del ruido entre rondas): el camino con búsquedas extra solo se recorre cuando no hay horario con todas y el estudiante mandó `drop_order`.
- En esa minoría el costo es **7 a 8 veces** el de responder vacío (11 a 86 us de media con todas quitables, p99 de 38 a ~260 us), todavía décimas de milisegundo: son búsquedas de existencia con `maxResults = 1`, sin ranking, más una búsqueda final con el ranking de siempre.
- **Ninguna solicitud llegó al tope de 150 ms** (`complete=false`: 0 de 29.755, en las tres variantes y las dos rondas). Los máximos de ~31 a 33 ms de la tabla "todas las solicitudes" son parecidos con y sin `drop_order` (la solicitud más pesada del escenario, sin relación con esta función).

## 3. Cómo se comprobó que es óptimo

`PriorityByCoursePropertiesTest` (jqwik, 1.000 casos por defecto): catálogos aleatorios de 2 a 5 cursos con 1 a 3 grupos cada uno en 6 bloques de un mismo día (hay muchos cruces), una prioridad aleatoria y una cantidad aleatoria de materias obligatorias. Se enumeran **todos** los subconjuntos que contienen las obligatorias y caben (con un chequeo de cruces propio, sin usar el solver) y se toma el lexicográficamente mejor por importancia; el caso de uso debe quitar exactamente las materias que el oráculo deja fuera, y toda combinación devuelta debe tener justo los cursos conservados. Las pruebas unitarias (`PriorityByCourseTest`) incluyen el contraejemplo de la alternativa descartada: con `[P, Q, R]` y solo `Q`-`R` en cruce, "quitar desde la menos importante" quita P y Q; el método voraz por inserción quita solo Q.

## 4. Qué no se midió

- El costo con catálogos más grandes que el del ITM o con solicitudes de 12 materias que no caben por **muchos** cruces a la vez (el escenario real casi siempre se resuelve quitando una). El peor caso son n + 1 búsquedas de existencia más la final, todas dentro de un único `SCHED_SEARCH_TIMEOUT_MS`.
- El HTTP completo con Spring (solo se midió el caso de uso; la validación y el JSON de `drop_order` los cubren `PriorityHttpTest` y las pruebas del gateway).
- `/alternatives` con `drop_order`: ver la sección 5 (la sección 2 es solo de `/combinations`).

## 5. Prioridad por materia en `/alternatives` (2026-12-13)

La [nota del ADR 0020](../../docs/adr/0020-prioridad-por-materia-en-combinaciones.md#nota-2026-12-13-prioridad-por-materia-también-en-alternatives) lleva `drop_order` a `POST /alternatives`. `SearchEffort` aplica ahora `DROP_ORDER=random:<semilla>[:<k>]` también a las 5.000 solicitudes de `/alternatives` del escenario real (nunca marca quitables los cursos de grupos inscritos), y la línea canónica agrega `dropped=[...]` solo si se quitó algo.

### 5.1 Lo que no cambia

Con el jar de esta rama y **sin** `DROP_ORDER`, los seis volcados (tres escenarios, con `DEFAULT_CRITERIA` vacío y con `seats`) dan los mismos sha256 de la tabla de la sección 1, que son los de `main`: la tabla sigue siendo exacta. El solver no se tocó (`git diff main -- solver` vacío). Además, con `DROP_ORDER` puesto, las 4.925 solicitudes de `/alternatives` que ya tenían alternativas dan **exactamente la misma línea** que sin él, en las dos rondas y en las dos variantes (4.925 de 4.925): el camino rápido no cambia nada.

### 5.2 Qué logra

Mismo montaje que la sección 2 (escenario real, `DEFAULT_CRITERIA=seats`, 150 ms, 3 pasadas, 5 alternativas), **dos rondas alternando** base, todas y k=2. Valores iguales en las dos rondas:

| | Todas quitables (`random:42`) | k = 2 quitables (`random:42:2`) |
|---|---:|---:|
| Solicitudes de `/alternatives` | 5.000 | 5.000 |
| Vacías sin `drop_order` | 75 (1,5 %) | 75 |
| **Vacías que ganan resultado** | **75 de 75 (100 %)** | 45 de 75 (60 %) |
| Solicitudes con alguna materia quitada | 75 | 45 |
| Materias quitadas por solicitud (media, entre las que quitaron) | 1,00 | 1,00 |
| Siguen vacías | 0 | 30 |

Casi siempre basta quitar una sola materia.

### 5.3 Qué cuesta (microsegundos por solicitud entera; ronda 1 / ronda 2)

| | Media | p99 | Máximo |
|---|---:|---:|---:|
| **Las 5.000**, base | 383,3 / 430,4 | 3.210 / 3.568 | 150.155 / 150.200 |
| **Las 5.000**, todas quitables | 391,3 / 400,8 | 3.128 / 3.271 | 150.169 / 150.190 |
| **Las 5.000**, k = 2 | 411,9 / 419,5 | 3.265 / 3.462 | 150.189 / 150.179 |
| **Las 75 vacías**, base | 19,5 / 22,5 | 84 / 101 | |
| **Las 75**, todas quitables | **106,4 / 113,0** | 306 / 282 | |
| **Las 75**, k = 2 | 107,3 / 85,2 | 1.769 / 282 | |

- Sobre **todo** el tráfico de `/alternatives` el costo no se nota: las medias de las tres variantes están dentro del ruido entre rondas (la base misma varía de 383 a 430 us entre rondas).
- En la minoría de las 75 sin alternativas con todas las materias, quitar cuesta unas **5 veces** lo de responder vacío (de ~20 a ~110 us de media), décimas de milisegundo. Con 75 solicitudes el p99 es en la práctica el máximo: el 1.769 us de k=2 en la ronda 1 es un valor aislado (no se repitió en la ronda 2).
- **Llegan al tope de 150 ms: 1 de 5.000** (la solicitud nº 4.776), **igual en base, todas y k=2 y en las dos rondas**; no es una de las que quitan materias. Ninguna solicitud con materias quitadas llegó al tope.

**Ojo con el ruido.** Otra tarea compilaba y corría pruebas en la misma máquina durante las mediciones (la carga rondaba 3 a 5 con las JVM de esta tarea). Por eso se repitió todo en dos rondas alternadas (base, todas, k=2, base, todas, k=2): el ruido le toca por igual a las tres variantes. Las diferencias de media entre variantes sobre las 5.000 solicitudes (menores al 10 %) están dentro de la variación entre las dos rondas de la misma variante; solo la comparación sobre las 75 vacías (5 veces) supera el ruido con claridad.

### 5.4 Cómo se comprobó que es óptimo

`PriorityAlternativesPropertiesTest` (jqwik, 1.000 casos por defecto): igual que `PriorityByCoursePropertiesTest`, con una selección aleatoria (cada curso, sin elección o con uno de sus grupos) y algunos grupos inscritos. Los cursos inscritos son siempre obligatorios; de los demás, una cantidad aleatoria son quitables en orden aleatorio. Se enumeran todos los subconjuntos y se compara el conjunto conservado con el oráculo; además, la distancia de la primera alternativa debe ser la **mínima** posible sobre lo conservado (enumeración exhaustiva de grupos), y toda alternativa debe tener justo los cursos conservados y ningún cambio sobre cursos quitados.
