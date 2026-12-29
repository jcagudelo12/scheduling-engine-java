# ¿Basta una réplica de consulta con 512 MB? (28 y 29 de diciembre de 2026)

> **Si es tu primera vez.** Una *réplica de consulta* es una copia del motor que responde a los estudiantes. El *contenedor* es la
> "caja" en la que corre y tiene un **tope de memoria**: si lo pasa, Linux lo mata (*OOMKilled*). Dentro, Java guarda sus objetos en
> el **heap** (por defecto, hasta el 75 % del tope: 384 MB con 512 MB) y además usa memoria fuera del heap (su propio código, hilos,
> buffers de red). *GC* es la limpieza de memoria de Java; el **GC completo** es la limpieza grande, que recorre todo el heap.
> *p95 = 2 ms* quiere decir que 95 de cada 100 solicitudes tardaron 2 ms o menos. **Sobrecarga** es mandarle más solicitudes de las
> que puede atender. Más términos en [conceptos-base.md](../../docs/conceptos-base.md).

## Respuesta corta

**No. Con la configuración de hoy, 512 MB no bastan: la réplica muere incluso sin sobrecarga.** A 4.000 solicitudes por segundo, una
réplica con 512 MB murió a los 4,7 minutos y una con 640 MB a los 6,4. Las pruebas de 60 segundos no lo muestran.

**Recomendación: mantener 1 GB por réplica** (el valor actual). Es el menor tope probado que no murió en ninguna corrida, aunque su
margen en sobrecarga larga es casi nulo (llegó a 1.023 de 1.024 MB). 768 MB no alcanza: en sobrecarga larga muere.

Hay un camino hacia 512 MB (limitar el heap a 256 MB): la réplica sobrevivió y, en carga normal, respondió igual de bien. Pero
**todavía no sirve para producción**, porque en sobrecarga atiende mucho peor que con 1 GB (ver el apartado 4). Falta que el motor
sepa rechazar solicitudes cuando está lleno.

| 4.000/s sostenidas | Heap máximo (MB) | Resultado | Pico de memoria (MB) |
|---|---|---|---|
| 1g (hoy) | 742 | viva tras 13,8 min | 923 |
| 768m | 557 | viva tras 13 min | 748 (margen de 20) |
| 640m | 464 | **murió** a los 6,4 min | llegó al tope |
| 512m | 371 | **murió** a los 4,7 min | llegó al tope |
| 512m, `-Xmx256m` y 1.000 conexiones | 248 | viva tras 10 min, 0 % de errores | 444 |

## Cómo se midió

| | |
|---|---|
| Equipo | AMD Ryzen 7 2700 (16 hilos), 31 GB, Linux 7.4.0-6-cachyos, frecuencia `schedutil` |
| Software | Docker 29.10.2, Java 25.0.5.1, k6 2.4.0, imagen construida de `81876bc` (`sched-engine-java:mem512`) |
| Réplica | 1, fijada a 2 núcleos (`4,6`), con token EdDSA como en `deploy/`, `MAX_COMBINATIONS=5`, `SEARCH_TIMEOUT_MS=150` |
| Memoria | el tope indicado y **sin swap** (`memswap` = tope): así un exceso se ve como fallo y no como disco lento |
| Carga | k6 **directo a la réplica** (sin Traefik, salvo donde se dice), mezcla del pico (80 % `/combinations`, 20 % `/alternatives`), ráfaga de grupos vaciados |
| Tiempos | rampa de 30 s y luego la **meseta** (carga constante) de la duración que dice cada tabla |
| Catálogo | perfil `itm` (3.531 grupos); los catálogos grandes, con más programas |

**Tasas.** 2.000/s es una carga "normal" alta (ver [profile-server.md](profile-server.md); el pico real del supuesto es de unas
decenas por segundo), 4.000/s está cerca de la capacidad de la réplica y 8.000/s es más de lo que puede atender. **El motor no tiene
control de admisión** (no rechaza con un error 503 cuando se llena; es una propuesta pendiente de
[profile-server.md](profile-server.md)): en sobrecarga las solicitudes se acumulan en memoria.

```sh
docker build -t sched-engine-java:mem512 .
python3 -m venv /tmp/venv-bench && /tmp/venv-bench/bin/pip install cryptography
export PYTHON=/tmp/venv-bench/bin/python ENGINE_IMAGE=sched-engine-java:mem512
bench/run-memoria.sh barrido catalogo sobrecarga mitigacion decisivas peor
LONG_VARIANTS="512m-xmx256m 512m-xmx256m-conn1000 768m-xmx384m" bench/run-memoria.sh prolongada
LONG_HOLD=300 LONG_VARIANTS="1g 768m-xmx384m 1g-conn1000 768m-conn1000 512m-xmx256m-conn1000" bench/run-memoria.sh prolongada
PROXY_VARIANTS="512m-xmx256m-conn1000" bench/run-memoria.sh traefik
SUSTAINED_VARIANTS=1g SUSTAINED_HOLD=830 bench/run-memoria.sh sostenida
SUSTAINED_VARIANTS=768m SUSTAINED_HOLD=780 bench/run-memoria.sh sostenida
SUSTAINED_VARIANTS=640m SUSTAINED_HOLD=660 bench/run-memoria.sh sostenida
SUSTAINED_VARIANTS="512m 512m-xmx256m-conn1000" SUSTAINED_HOLD=600 bench/run-memoria.sh sostenida
SUSTAINED_VARIANTS=512m SUSTAINED_HOLD=600 SUSTAINED_PROGRAMS=120 SUSTAINED_RATE=3000 SUSTAINED_STORM=2 bench/run-memoria.sh sostenida
START_PROGRAMS=24 START_VARIANTS="1g 512m-xmx256m-conn1000" bench/run-memoria.sh arranque
python3 bench/report_memoria.py bench/lab-runs/memoria/runs bench/results/memoria-512/corridas.tsv
```

Todas las corridas terminadas, una fila cada una, están en [memoria-512/corridas.tsv](memoria-512/corridas.tsv). Algunas coincidieron
con **otros programas del equipo** usando CPU: la columna `busy_after_pct` dice cuánta había al terminar cada corrida, y las que
empiezan por `ajena-` se apartaron para no comparar tiempos con ellas. Las primeras corridas no anotaban esa columna.
Las columnas `full_gc_first_s`, `mib_min_before_full`, `mib_before_full` y `mib_after_full` describen el primer GC completo.

## 1. Carga sostenida: la memoria crece durante minutos

Este es el resultado que decide. En una réplica a 4.000/s la memoria del contenedor **no se queda quieta**: sube unos **43 MB por
minuto** (33 MB a 3.000/s) hasta que Java hace su primer GC completo. En ese momento da un **salto** y después se queda cerca de
**"heap máximo + 180 a 200 MB"**.

| Configuración | Primer GC completo (minuto de meseta) | Memoria justo antes → después (MB) | Heap máximo + ~190 | CPU ajena al terminar |
|---|---|---|---|---|
| 1g | 10,7 | 698 → 916 | 932 (observado 923) | 25 % |
| 768m | 7,7 | 572 → 742 | 747 (observado 748) | 23 % |
| 640m | 6,2 | 504 → 638 y muere | 654, no cabe | 0 % |
| 512m | 4,7 | 439 → muere | 561, no cabe | 0 % |
| 512m, `-Xmx256m` y 1.000 conexiones | 2,7 | 347 → 433 | 438 (observado 444) | 0 % |

Cómo leerlo:

- Lo que crece no son datos que la réplica necesite: después de un GC completo quedan vivos solo 20 a 50 MB. Java va usando partes
  nuevas del heap mientras quepan en su máximo, y Linux las cuenta como memoria usada. Por eso el consumo depende del **máximo del
  heap** (`-Xmx`, o el 75 % del tope) y no de cuánto necesite el motor. Esta explicación es nuestra lectura de los registros; lo
  medido es la tabla.
- La muerte coincide con el primer GC completo en las tres corridas que murieron (640m, 512m, y 512m con catálogo de 10.079 grupos a
  3.000/s, a los 5,2 min).
- La corrida de 640m se hizo dos veces y murió en el mismo punto las dos (la primera se interrumpió después y no está en el TSV).
- A menos solicitudes por segundo el crecimiento es más lento, así que el GC completo llega más tarde. **Suponemos** que con las
  decenas por segundo del pico real tardaría horas; no se midió, y tampoco que entonces no muera.

### Latencia en las sostenidas que sobrevivieron

| Configuración | p95 (ms) | p99 (ms) | Errores | CPU ajena antes / después |
|---|---|---|---|---|
| 1g | 4,4 | 14,2 | 0 % | 24 % / 25 % |
| 768m | 2,8 | 8,5 | 0 % | 14 % / 23 % |
| 512m `-Xmx256m` + 1.000 conexiones | 1,2 | 4,0 | 0 % | 0 % / 0 % |
| la misma, primer intento | 24,4 | 134,8 | 0 % | 20 % / 15 % |

La última fila muestra cuánto pesan otros programas: la misma configuración dio un p99 30 veces mayor con 15 a 20 % de CPU ocupada.
**No compares entre sí filas con distinta CPU ajena**: 1g y 768m habrían salido probablemente mejor con el equipo libre.

## 2. Corridas cortas (60 s): parecen dar la razón a 512 MB

Meseta de 60 s, una corrida por celda. Memoria = `memory.peak` del contenedor (MB de 1.048.576 bytes).

| Tope (heap máx.) | 2.000/s: p95 / p99 (ms) | 2.000/s: pico | 2.000/s: GC en 60 s (ms) | 4.000/s: pico | 4.000/s: GC (ms) |
|---|---|---|---|---|---|
| 1g (742) | 0,95 / 1,72 | 254 | 1.830 | 285 | 3.036 |
| 768m (557) | 1,05 / 1,71 | 251 | 2.353 | 279 | 3.903 |
| 640m (464) | 1,18 / 1,74 | 252 | 2.702 | 292 | 5.212 |
| 512m (371) | 1,33 / 1,81 | 254 | 3.469 | 283 | 5.813 |
| 512m, `-Xmx307m` (298) | 1,33 / 1,82 | 249 | 3.455 | 297 | 5.960 |

En el primer minuto todas usan 250 a 300 MB, **pero es solo el comienzo de la subida del apartado 1**. No sirven para elegir el tope.
Sí muestran el costo en GC: con menos memoria, Java limpia hasta el doble de tiempo. Errores: 0 %.

### Cerca de la capacidad (4.000/s), 3 repeticiones alternando el orden

| Tope | p95 (ms), r1 / r2 / r3 | p99 (ms), r1 / r2 / r3 | Pico (MB) | GC en 60 s (ms) |
|---|---|---|---|---|
| 1g | 1,84 / 1,58 / 1,47 | 9,2 / 4,0 / 3,2 | 277 a 289 | 3.014 a 3.076 |
| 768m | 1,62 / 16,74\* / 2,32 | 4,7 / 39,8\* / 16,0 | 278 a 295 | 3.940 a 5.006 |
| 512m | 2,42 / 3,29 / 5,92 | 10,0 / 26,2 / 45,8 | 282 a 284 | 5.741 a 5.941 |

\* Con 25 % de CPU ajena al terminar. Con el heap al 75 % de 512 MB, el p95 fue peor que con 1 GB en las tres repeticiones.

### Catálogos mucho mayores (3.000/s, 60 s)

| Grupos del catálogo | 1g: pico (MB) / p99 (ms) | 512m: pico / p99 | 512m `-Xmx307m`: pico / p99 | Heap vivo (MB, 512m) |
|---|---|---|---|---|
| 3.531 (normal, a 4.000/s) | 285 / 5,5 | 283 / 7,3 | 297 / 15,8 | 31 |
| 10.079 (2,9 veces) | 277 / 1,8 | 306 / 2,2 | 294 / 2,3 | 34 |
| 19.654 (5,6 veces) | 278 / 1,8 | 330 / 2,3 | 350 / 2,1 | 41 |
| 38.790 (11 veces) | 292 / 3,0 | 362 / 28,9 | 365 / 32,6 | 52 |

El catálogo pesa poco: 11 veces más grupos añaden unos 20 MB de datos vivos.

### Peor caso (solo solicitudes de 7 materias con 8 grupos, 200/s), 2 repeticiones

p99 de 3,3 a 3,6 ms y pico de 214 a 223 MB con 1g, 768m y 512m; 0 % de respuestas incompletas. No distingue entre topes.

## 3. Sobrecarga (8.000/s)

Sin control de admisión, las solicitudes en curso se acumulan y la memoria crece. Corridas sin carga ajena, meseta de 30 s:

| Tope | Sobrevivió | Pico de las que sobrevivieron (MB) |
|---|---|---|
| 1g | 3 de 3 | 527, 532, 607 |
| 768m | 3 de 3 | 540, 544, 556 |
| 640m | 1 de 3 | 544 |
| 512m (75 %) | 0 de 1 | (murió) |
| 512m `-Xmx307m` | 0 de 3 | (murió) |

**Con 30 s no basta.** Sobrecarga larga y por Traefik:

| Configuración | Meseta | Resultado | Pico (MB) | Errores |
|---|---|---|---|---|
| **1g (hoy)** | 120 s | sobrevivió | **996 de 1.024** | 0,7 % |
| **1g (hoy)** | 300 s (11 a 18 % de CPU ajena) | sobrevivió | **1.023 de 1.024** | 1,2 % |
| 768m | 120 s | **murió** a los 22 s | tope | 24 % |
| 1g, por Traefik | 30 s | sobrevivió | 582 (991 en otra corrida con carga ajena) | 0 % |
| 512m, por Traefik | 30 s | **murió** | tope | 91 a 100 % |

## 4. Ajustes para gastar menos memoria (probados, no aplicados)

Se probaron dos ajustes que no cambian código, pasados por `JAVA_TOOL_OPTIONS`: **acotar las conexiones simultáneas**
(`-Dserver.tomcat.max-connections=1000`; por defecto son 8.192) y **acotar el heap** (`-Xmx`).

| Configuración | 30 s | 120 s | 300 s | Por Traefik (30 s) |
|---|---|---|---|---|
| 512m + 1.000 conexiones | 2 de 2 (422 y 452 MB) | murió | | murió |
| 768m + 1.000 conexiones | 2 de 2 (430 y 425 MB) | | **murió** | |
| 1g + 1.000 conexiones | | | sobrevivió (950 MB) | |
| 768m `-Xmx384m` | | sobrevivió (642 MB) | **quedó zombi** | |
| 512m `-Xmx256m` | | murió (`OutOfMemoryError`) | | |
| 512m `-Xmx256m` + 1.000 conexiones | | 2 de 2 (452 y 443 MB) | sobrevivió (454 MB) | viva, pero **24 % de errores** |

"Zombi": el heap se llenó, Java lanzó `OutOfMemoryError`, murieron los hilos que aceptan conexiones y el proceso siguió vivo sin
atender. Docker **no reinicia** un contenedor solo porque esté *unhealthy*, así que es peor que morir.

La última fila es la única configuración de 512 MB que sobrevivió a todo, pero sale cara cuando hay sobrecarga:

| Sobrecarga | p95 / p99 | Errores | Atendidas sin error por segundo |
|---|---|---|---|
| 512m ajustada, directo, 300 s | 168 ms / 48,8 s | 2,8 % | 7.088 |
| 512m ajustada, por Traefik, 30 s | 15,2 s / 17,5 s | **24,2 %** | **974** |
| 1g (hoy), por Traefik, 30 s | 1,27 s / 1,32 s | 0 % | 5.598 |

(La columna `rps` del TSV cuenta todas las respuestas, también las fallidas; aquí se descuentan con `failed_pct`.)

En producción las solicitudes entran por Traefik, así que la tercera comparación es la que importa: **con 1.000 conexiones como tope,
la réplica sobrevive pero deja de atender a buena parte de los estudiantes.** Lo que sobra no recibe un rechazo limpio; espera o
falla. Eso solo lo daría un control de admisión dentro del motor.

## 5. Arranque

Se reinició la réplica con el catálogo ya cargado y sin ráfaga de cupos, 3 veces por configuración, con el equipo libre
(0 a 7 % de CPU ajena).

| Configuración | Proceso iniciado (s) | Calentamiento (s) | Hasta que `/ready` responde 200 (s) | Caché AOT |
|---|---|---|---|---|
| 1g (heap 742 MB) | 2,8 a 2,9 | 25,5 a 25,7 | 28,4 a 28,7 | activa |
| 512m `-Xmx256m` + 1.000 conexiones | 2,8 a 2,9 | 25,5 a 25,6 | 28,4 a 28,6 | activa |

El heap menor **no cambia el arranque**: la caché AOT (entrenada con 768 MB) sigue activa. Casi todo el tiempo es calentamiento.

## Conclusión

**Probado:**

- 512 MB y 640 MB con el heap por defecto mueren en carga sostenida cercana a la capacidad, sin necesidad de sobrecarga.
- 768 MB sobrevive en carga sostenida con 20 MB de margen y muere en sobrecarga de 120 s.
- 1 GB no murió en ninguna corrida, pero en 300 s de sobrecarga usó 1.023 de 1.024 MB.
- 512 MB con `-Xmx256m` y 1.000 conexiones no murió y en carga normal respondió bien, pero en sobrecarga por Traefik falló el 24 %.

**Recomendación:**

1. **Ahora: mantener 1 GB y el 75 % de heap.** No bajar el tope. Contar con que una sobrecarga larga podría matar una réplica: el
   margen medido es de 1 MB.
2. **Después: añadir al motor un control de admisión** (responder 503 cuando hay demasiadas solicitudes en curso) y repetir esta
   medición con `-Xmx256m` y 512 MB. Es la combinación que parece alcanzable, **pero no está probada**.

La advertencia de [`deploy/README.md`](../../deploy/README.md#límites-de-memoria-y-cpu) sobre bajar la memoria se corrigió con
estos resultados. Los valores del despliegue no cambiaron.

**Cambio que se podría proponer** (no se aplicó; el `Dockerfile` sigue igual):

- Añadir `-XX:+ExitOnOutOfMemoryError`, para que una réplica sin heap muera y Docker la reinicie en lugar de quedar zombi.
  Riesgo: se cortan sus solicitudes en curso. No se probó.

**Supuesto, sin probar:** que un `-Xmx` menor con 1 GB dé más margen sin perder rendimiento. Acotar el heap sin control de admisión ya
produjo un zombi con 768 MB, así que no se recomienda sin medirlo.

## Límites de esta medición

- **Un solo equipo**, con k6, NATS y la ingesta en la misma máquina que la réplica, y datos sintéticos.
- **Otros programas del equipo** usaron CPU durante parte de las corridas del día 28. Eso cambia las latencias y reduce la tasa que
  k6 logra enviar, lo que puede **suavizar** la sobrecarga. Las sostenidas de 1g y 768m tienen esa carga y no se repitieron.
- La mayoría de los puntos tienen 1 a 3 corridas; las sostenidas de 1g y 768m, una. La sobrecarga es muy variable.
- La sostenida más larga duró 13,8 minutos. No se sabe qué pasa en horas, ni a la tasa real del pico.
- La sobrecarga es la de k6 con hasta 10.000 usuarios virtuales desde un solo origen. El límite por IP que `deploy/` pone en Traefik
  no se probó, y de todos modos no protege de muchos estudiantes a la vez.
- Las páginas de la imagen (caché AOT y jars) casi no se le cargaron a la réplica porque ya estaban en la caché del equipo
  (`file` cercano a 0). En un equipo recién encendido el pico podría ser hasta ~100 MB mayor.
- Con 512 MB ajustados no se probó la ingesta, los catálogos grandes ni el peor caso.
- No se probó otro recolector de basura (G1), `-Xms`, menos de 2 núcleos ni procesadores ARM.
