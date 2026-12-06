# Caché AOT de la JVM: arranque, calentamiento y primeras solicitudes de una réplica

Pregunta: ¿cuánto acelera el arranque de una réplica la caché AOT del JDK 25 ([ADR 0015](../../docs/adr/0015-cache-aot.md)), y se puede acortar el
calentamiento sin que los primeros estudiantes lo noten? Medido el 2026-12-05 con `bench/aot-compare.sh` (usa `bench/first-requests.js` y
`bench/aot-summary.py`); datos crudos en `aot_runs_*.tsv` de esta carpeta.

## Resumen

1. **Arranque de Spring Boot: de 4,7 s a 2,4 s** hasta `Started SchedServer` (-49 %). Un tercio de la mejora (4,6 a 3,8 s) es solo extraer el jar
   (la caché exige un classpath estable); el resto es la caché.
2. **Las primeras solicitudes mejoran mucho más que el arranque.** Con el calentamiento completo, a 400/s el p99 de las primeras 500 solicitudes pasa de ~63-75 ms a ~30-33 ms, y
   el p99 de las 2.000 primeras de 39-44 ms a 8 ms. A 1.200/s (la réplica de 2 núcleos con ~60 % de su capacidad), la diferencia es de órdenes de magnitud:
   **p50 de las primeras 2.000 solicitudes de 160 ms sin caché contra 0,9 ms con ella**, y p99 de 578 ms contra 42 ms. Sin caché, las clases de Tomcat, Spring MVC y Jackson
   se cargan en esas primeras solicitudes reales (el calentamiento por defecto no pasa por HTTP); con la caché ya están cargadas y enlazadas.
3. **El calentamiento NO se acorta por sí solo; el tiempo hasta `/ready` empeora un poco con la caché** (con el mismo criterio "JIT estable"): 31,7 s sin caché contra 36,7-40,3 s
   con ella (rangos que se solapan, n=5). El compilador trabaja más (compilación JIT acumulada de ~16 s contra ~7 s) porque desde el primer segundo ya tiene perfiles y
   compila antes; el criterio de parada espera a que se calme. No es una regresión de latencia (las primeras solicitudes salen mejor), pero sí de tiempo de espera.
4. **Por eso con la caché se acorta el tope del calentamiento** (`SCHED_WARMUP_MAX_S`, automático: 25 s con caché, 60 s sin ella): `/ready` llega a los ~27,8 s en vez de ~33,6 s
   con las primeras solicitudes igual de buenas (1.200/s: p50 0,9 ms; p99 54 ms contra 74 ms con el calentamiento completo; medianas de p99 42 y 40 ms). Con 20 s las medias son parecidas
   (p99 60 ms), con menos margen; **con 15 s ya se nota** (1.200/s: p99 de las primeras 2.000 de 202 ms contra 42 ms). El tope no es una mejora gratis: sigue habiendo antes de `/ready`
   el mismo calentamiento que ahora, solo que sin esperar a que el JIT "se calme del todo".
5. **Memoria: +17 a +21 MB de RSS** (193-197 a 214 MB al estar lista; el archivo de 81 MB queda mapeado y parte de él se toca). No baja el uso de memoria; con un límite de 1 GB sobra.
6. **Imagen: +20 MB comprimida** (171 a 191 MB; 594 a 695 MB en disco) por el archivo `app.aot` de 81 MB. **Construcción: +~38 s** (el paso de entrenamiento dura ~35 s, en la imagen se hace una sola vez).

## Condiciones (iguales en todas las corridas)

- Equipo: AMD Ryzen 7 2700 (8 núcleos, 16 hilos), 30 GB, kernel 7.0, Docker 29.1.3, Java 25.0.5.1 (Temurin, la imagen `eclipse-temurin:25-jre`). **Escritorio con otros programas y otras
  construcciones corriendo** (otros agentes compilaban en paralelo): las cifras absolutas varían de corrida en corrida, por eso se alternan las variantes.
- Una réplica de consulta (`SCHED_ROLE=query`, `SCHED_AUTH=none`, recolector Serial, 1 GB, **2 núcleos fijados** `4,6`) como la de `bench/docker-compose.pico.yml`; NATS e ingesta en los núcleos `5,7`;
  catálogo del perfil `itm` ya cargado cuando arranca el motor; k6 en los núcleos `8-15`. `Started`, fin del calentamiento y `/ready` se miden desde el arranque del contenedor
  (`docker inspect .State.StartedAt`) con los instantes del log del motor y un sondeo de `/ready` cada 50 ms; k6 empieza apenas `/ready` responde 200 (como hace el balanceador).
- Carga: `bench/first-requests.js`, tasa constante, 80 % `/combinations` y 20 % `/alternatives` del escenario `itm` (`bench/students.json` y `alternatives.json`). "Primeras" = las primeras 500 solicitudes
  (400/s) o 2.000 (1.200/s); "Resto" = las demás. Total de 2.000 (400/s) y 7.200 (1.200/s) solicitudes.
- Variantes: **antes** = imagen de `master` (jar anidado, sin caché), `sched-engine-java:base-aot-antes`; **sinaot** = la imagen nueva con `JAVA_TOOL_OPTIONS=-XX:AOTMode=off` (solo jar extraído);
  **conaot** = la imagen nueva con la caché; **aot-maxN** = con la caché y `SCHED_WARMUP_MAX_S=N`. Corridas alternadas (a, b, c, a, b, c...), 5 de cada una, 3 s de pausa. Valor = media (mínimo-máximo).

```sh
python3 bench/generate_scenario.py --profile itm --out-dir "$DATA"
docker build -f <Dockerfile de master> -t sched-engine-java:base-aot-antes .   # la imagen "antes"
docker build -t sched-engine-java:aot-despues .
DATA=$DATA REPS=5 OUT=/tmp/aot-run VARIANTS="antes|sched-engine-java:base-aot-antes| sinaot|sched-engine-java:aot-despues|JAVA_TOOL_OPTIONS=-XX:AOTMode=off conaot|sched-engine-java:aot-despues|" bench/aot-compare.sh
RATE=1200 TOTAL=7200 FIRST=2000 ...                                                # la serie de 1.200/s
```

## 1. Arranque y primeras solicitudes a 400/s (`aot_runs_400_arranque.tsv`)

| Medida | antes (n=5) | sinaot: solo jar extraído (n=5) | conaot (n=5) |
|---|--:|--:|--:|
| Segundos hasta `Started SchedServer` | 4,6 (4,4-4,8) | 3,8 (3,6-3,9) | 2,4 (2,4-2,5) |
| Segundos hasta el fin del calentamiento | 31,6 (28,6-40,0) | 34,2 (21,0-43,0) | 36,6 (32,7-46,6) |
| Segundos hasta `/ready` = 200 | 31,7 (28,6-40,0) | 34,2 (21,0-43,0) | 36,7 (32,8-46,6) |
| RSS de la JVM al estar lista (MB) | 193 (188-199) | 195 (192-199) | 214 (207-227) |
| Primeras 500: p50 (ms) | 1,6 (1,5-1,6) | 1,6 (1,4-1,9) | 0,9 (0,8-0,9) |
| Primeras 500: p99 (ms) | 74,7 (42,7-139,9) | 65,9 (47,6-91,6) | 30,0 (22,6-45,0) |
| Resto: p50 / p99 (ms) | 1,0 / 3,6 | 1,0 / 4,0 | 0,8 / 3,2 |
| Las 2.000: p99 (ms) | 44,4 (27,7-65,5) | 43,9 (29,6-78,7) | 8,5 (6,2-11,3) |
| Respuestas distintas de 200 y 422 | 0 | 0 | 0 |

## 2. Topes del calentamiento con caché, a 400/s (`aot_runs_400_topes.tsv`)

| Medida | antes (n=5) | conaot (tope 60) | aot-max20 | aot-max15 |
|---|--:|--:|--:|--:|
| Hasta `Started` (s) | 4,7 (4,6-4,9) | 2,4 (2,4-2,5) | 2,4 (2,3-2,5) | 2,4 (2,4-2,5) |
| Hasta `/ready` (s) | 29,8 (24,2-39,9) | 40,3 (32,6-47,6) | 22,6 (22,5-22,7) | 17,6 (17,6-17,7) |
| RSS al estar lista (MB) | 197 (190-212) | 214 (202-224) | 216 (210-222) | 218 (214-223) |
| Primeras 500: p50 / p99 (ms) | 1,6 / 62,7 (46,6-99,3) | 0,9 / 33,3 (24,2-38,9) | 0,9 / 37,6 (32,1-46,8) | 0,9 / 33,3 (19,5-45,2) |
| Las 2.000: p99 (ms) | 39,0 (31,0-60,5) | 7,8 (5,3-12,2) | 11,3 (5,0-23,0) | 8,1 (5,7-11,5) |
| Respuestas distintas de 200 y 422 | 0 | 0 | 0 | 0 |

## 3. A 1.200/s: donde se ve la diferencia (`aot_runs_1200_a.tsv` y `aot_runs_1200_b.tsv`)

Serie A (antes, conaot y tope 15):

| Medida | antes (n=5) | conaot (n=5) | aot-max15 (n=5) |
|---|--:|--:|--:|
| Hasta `/ready` (s) | 32,7 (29,0-41,0) | 35,2 (28,7-46,5) | 17,7 (17,6-17,8) |
| Primeras 2.000: p50 (ms) | **160,0** (125,5-186,9) | **0,9** (0,8-1,0) | 1,4 (1,0-1,6) |
| Primeras 2.000: p99 (ms) | **577,7** (390,2-804,8) | **41,9** (29,1-59,6) | 202,0 (73,1-372,7) |
| Resto: p99 (ms) | 10,0 (4,3-17,1) | 4,0 (3,5-4,7) | 4,8 (3,8-7,0) |
| Solicitudes que k6 no pudo lanzar a tiempo (suma de 5) | 515 | 0 | 11 |

Serie B (conaot, tope 25 y tope 20; corrida aparte, también alternada):

| Medida | conaot (n=5) | aot-max25 (n=5) | aot-max20 (n=5) |
|---|--:|--:|--:|
| Hasta `/ready` (s) | 33,6 (32,8-35,7) | 27,8 (27,7-27,9) | 22,8 (22,7-22,8) |
| Primeras 2.000: p50 (ms) | 0,9 (0,8-0,9) | 0,9 (0,8-0,9) | 0,9 (0,8-1,1) |
| Primeras 2.000: p99 (ms) | 74,5 (31,6-222,0) | 54,2 (31,5-122,1) | 60,2 (31,4-93,3) |
| Resto: p99 (ms) | 3,9 (3,6-4,6) | 4,6 (4,0-5,4) | 4,5 (4,1-5,3) |
| Solicitudes que k6 no pudo lanzar a tiempo (suma de 5) | 17 | 0 | 0 |

Los p99 de las primeras 2.000 son muy ruidosos (un solo pico de otro proceso del equipo mueve la media: rangos de 31 a 222 ms para la misma variante). Las **medianas** de las 5 corridas son 40 (conaot), 42 (tope 25) y 55 ms (tope 20).

## 4. A 3.000/s no se puede comparar (`aot_runs_3000_saturado.tsv`)

Con `SCHED_AUTH=none`, 2 núcleos y el equipo compartido, 3.000/s del escenario `itm` **satura la réplica en las cuatro variantes** (p99 de 1 a 2,6 s, 10.000-18.000 solicitudes que k6 no pudo lanzar):
la medida no distingue variantes. No se usa como evidencia. Para el pico real (con token, ~3.500/s) falta repetir esta comparación con `bench/overflow-run.sh` (ver "Sin verificar" del ADR).

## Qué no se midió o amenaza la validez

- **El equipo es compartido y estaba ocupado** (otras construcciones y pruebas en paralelo): las medias absolutas se mueven, y la duración del calentamiento es especialmente ruidosa
  (el criterio "JIT estable" depende de la CPU libre). Por eso las corridas se alternan y se reportan rangos.
- La imagen "antes" se construyó desde este mismo árbol con el `Dockerfile` de `master`: incluye la clase `AotTraining` (sin usar), diferencia sin efecto medible.
- Sin token (`SCHED_AUTH=none`): con `jwt` cada solicitud verifica una firma EdDSA y el costo del arranque en frío es mayor; no se midió con token.
- Una sola máquina y un solo escenario (`itm`); el efecto absoluto en otro equipo (más núcleos, otro disco) será distinto.
- `jlink` (JRE mínima) no se evaluó: ver el ADR 0015.

## 5. Comprobación final con la imagen definitiva y el tope automático (`aot_runs_1200_final.tsv`)

Imagen final del `Dockerfile` (con detección de la caché y `SCHED_WARMUP_MAX_S` sin definir), 1.200/s, 4 corridas alternadas, otra hora del día y otras cargas en el equipo:

| Medida | antes (n=4) | caché AOT, tope automático (n=4) |
|---|--:|--:|
| Hasta `Started SchedServer` (s) | 4,8 (4,7-4,9) | 2,5 (2,4-2,6) |
| Hasta `/ready` (s) | 32,1 (28,1-41,1) | 27,7 (27,6-27,9) |
| RSS al estar lista (MB) | 195 (191-201) | 219 (212-225) |
| Primeras 2.000: p50 (ms) | 184,4 (138,6-239,6) | 1,0 (0,8-1,3) |
| Primeras 2.000: p99 (ms) | 492,7 (306,8-758,6) | 225,7 (39,2-431,8) |
| Resto: p99 (ms) | 8,3 (4,6-16,0) | 4,6 (3,6-5,1) |
| Solicitudes que k6 no pudo lanzar a tiempo (suma de 4) | 483 | 102 |

Esta serie tuvo más ruido en el p99 de las primeras 2.000 (el equipo estaba más cargado que en la serie 3), pero conserva la conclusión: el p50 de las primeras solicitudes pasa de ~180 ms a ~1 ms y `/ready` llega ~4 s antes.
