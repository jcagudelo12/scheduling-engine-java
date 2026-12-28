# comparison

**Compara el buscador del motor con dos buscadores externos reconocidos: ¿dan las mismas respuestas? ¿quién tarda menos?**

El motor tiene su propio [solver](../docs/conceptos-base.md#el-problema-del-horario-y-el-solver) (la parte que busca las
combinaciones de horario sin cruces). Este módulo le plantea los mismos problemas a dos librerías de propósito general:

| Buscador | Qué es | Licencia |
|---|---|---|
| [OR-Tools CP-SAT](https://developers.google.com/optimization/cp/cp_solver) 9.15.6755 | El buscador de restricciones de Google, escrito en C++ y llamado desde Java (por [JNI](https://docs.oracle.com/en/java/javase/25/docs/specs/jni/)) | Apache-2.0 |
| [Choco](https://choco-solver.org/) 6.0.5 | Librería de programación con restricciones escrita en Java | BSD-3-Clause |

*Programación con restricciones*: en vez de escribir cómo buscar, se declaran variables (qué grupos se eligen) y
reglas (uno por curso, sin cruces) y la librería busca.

**Los resultados están en
[`bench/results/comparacion-con-otros-buscadores.md`](../bench/results/comparacion-con-otros-buscadores.md).**

## No forma parte del motor

Se construye **solo** con el perfil `comparacion` de Maven (un *perfil* es una parte de la construcción que hay que pedir
a propósito). Sin él, `./mvnw verify`, la CI y las imágenes Docker ni lo ven ni descargan OR-Tools, que trae binarios de
más de 100 MB.

## Cómo correrlo

Se necesita Java 25 y, para los casos con datos reales, Python 3. Desde la raíz del repositorio.

Linux y macOS:

```sh
./mvnw -Pcomparacion -pl comparison -am package -DskipTests

# Datos reales (materias del ITM; grupos, horarios, cupos y estudiantes inventados con semilla fija)
python3 bench/generate_scenario.py --profile itm --plans bench/itm/planes.json --out-dir comparison/target/itm
python3 bench/generate_scenario.py --profile itm --plans bench/itm/planes.json --jornada-sede \
  --out-dir comparison/target/itm-jornada-sede

# Corrida corta (menos de un minuto en el equipo de los resultados)
java -jar comparison/target/sched-comparison-0.1.0.jar --reales comparison/target/itm

# Corrida completa (la de los resultados publicados; unos 30 minutos)
java -jar comparison/target/sched-comparison-0.1.0.jar --completa --reales comparison/target/itm \
  --jornada-sede comparison/target/itm-jornada-sede
```

Windows (PowerShell):

```powershell
.\mvnw.cmd -Pcomparacion -pl comparison -am package -DskipTests
py bench\generate_scenario.py --profile itm --plans bench\itm\planes.json --out-dir comparison\target\itm
py bench\generate_scenario.py --profile itm --plans bench\itm\planes.json --jornada-sede --out-dir comparison\target\itm-jornada-sede
java -jar comparison\target\sched-comparison-0.1.0.jar --reales comparison\target\itm
java -jar comparison\target\sched-comparison-0.1.0.jar --completa --reales comparison\target\itm --jornada-sede comparison\target\itm-jornada-sede
```

Deja `resumen.md` (las tablas) y `mediciones.csv` (cada medición) en `comparison/target/resultados/`; con
`--salida <carpeta>` van a otra. Sin `--reales` se miden solo los casos sintéticos. `--piloto` compara varias
configuraciones de los externos (así se eligió la que se usa).

Para medir bien: cierre lo que consuma procesador y no compile ni corra pruebas al mismo tiempo.

## Las pruebas de corrección

```sh
./mvnw -Pcomparacion -pl comparison -am verify
```

[`CorrectnessTest`](src/test/java/sched/comparison/CorrectnessTest.java) genera 1.750 problemas al azar con semilla fija
(con y sin solución, cada criterio, combinaciones de criterios, tope diario, costo) y exige que el motor, CP-SAT, Choco y
la enumeración exhaustiva (`BacktrackingSolver`) den lo mismo. Cada horario devuelto se revisa aparte
([`Evaluator`](src/main/java/sched/comparison/Evaluator.java)): un grupo por curso, sin cruces y dentro del tope.

Una prueba está desactivada a propósito: reproduce un fallo encontrado en CP-SAT (ver los resultados).

## Qué se compara y qué no

- **Sí:** la solicitud al buscador, desde el problema (cursos y grupos candidatos) hasta las 5 mejores combinaciones,
  **incluido armar el modelo**.
- **No:** HTTP, el catálogo, la verificación del token ni la memoria usada. Tampoco las alternativas ni la prioridad por
  materia como casos aparte (usan el mismo solver).

Qué es igual según el contrato del motor:

| La solicitud se ordena por | Se exige |
|---|---|
| Criterios (lo normal: "más cupo primero") | mismos puntajes **y mismos grupos** (el desempate por id es exacto) |
| Solo costo (penalización, sin criterios) | mismos costos (entre empates el motor no promete cuáles) |
| Nada | la misma cantidad de combinaciones |

## Cómo se les planteó el problema a los externos

Los dos traducen el mismo modelo ([`Model`](src/main/java/sched/comparison/Model.java)):

- Una variable sí/no por grupo; exactamente un grupo por curso.
- Cruces: por cada instante en que empieza una clase, "a lo sumo uno" de los grupos con clase en ese instante. Es más
  fuerte que prohibir los cruces de dos en dos.
- Tope diario: la suma de minutos de cada día no pasa del tope.
- Cada criterio (días, huecos, franjas a evitar, cupo, cambios de sede y el criterio previo de las alternativas) es una
  suma que se minimiza. Los ids de los grupos, curso por curso, son los últimos criterios: así el desempate es el del motor.
- **Orden de los criterios.** Se juntan en objetivos ponderados (cada criterio pesa más que todo lo posible de los que le
  siguen) hasta un peso de 2^50 en CP-SAT y de 2^30 en Choco (sus números son de 32 bits); si no cabe, se optimiza por
  tandas. El cálculo de los pesos comprueba que no desborden.
- Las 5 mejores: se resuelve, se prohíbe la combinación hallada y se resuelve otra vez.

Configuración elegida con `--piloto` (la mejor en conjunto de las probadas; no gana en todos los casos):

| | Se usa | Se probó también |
|---|---|---|
| CP-SAT | un hilo, objetivo ponderado, sin *presolve* (la simplificación previa del modelo) | con presolve, un criterio a la vez, pesos hasta 2^20 |
| Choco | búsqueda guiada: curso con menos grupos primero y el grupo más prometedor primero | la búsqueda de fábrica, "último conflicto", un criterio a la vez |

La fila `cp-sat-8-hilos` es CP-SAT con ocho hilos; el motor y los otros usan uno (así trabaja el motor: un hilo por
búsqueda).
