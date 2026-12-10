# El SDK en cada base de datos (2026-12-10)

Qué se midió: cuánto le cuesta al SDK **un ciclo de lectura** en cada una de las bases que sabe leer (PostgreSQL, MySQL, MariaDB, SQL Server y Oracle), con un catálogo del tamaño del
real (~2 000 grupos), para comprobar que el [adaptador genérico y los dialectos](../../docs/adr/0016-sdk-para-cualquier-base-sql.md) son viables en todas y no solo en PostgreSQL.
Cómo está hecho el SDK y qué hace cada ciclo: [`sdk/README.md`](../../sdk/README.md).

## Cómo se midió

- **Datos:** 2 002 grupos con 2 franjas horarias cada uno (4 000 filas en `sdk_grupos`), 200 asignaturas con créditos y un tope de créditos. Los mismos datos, con las mismas sentencias, en las cinco bases.
- **Bases reales**, cada una en un contenedor (Testcontainers), con los esquemas de referencia de [`sdk/esquemas/`](../../sdk/esquemas) (PostgreSQL: el de [`university/db/`](../../university/db)): PostgreSQL 17.6, MySQL 8.4.13, MariaDB 11.4.14,
  SQL Server 2022 (16.00.4335) y Oracle 23ai Free (23.26.4). Controladores: PostgreSQL 42.7.13, MySQL Connector/J 9.7.0, MariaDB Connector/J 3.5.10, mssql-jdbc 13.4.0 y ojdbc11 23.26.3.
- **Máquina:** un equipo de desarrollo de 16 núcleos x86_64 con 30 GB, la base y el SDK en el mismo equipo (red local de Docker): lo medido es **el costo de la consulta y del SDK, sin latencia de red**. Con la base en otra
  máquina, súmese un viaje de ida y vuelta por consulta (un ciclo sin cambios son 2 consultas; con la huella en Java, 5).
- **Método:** `FuenteJdbcContratoTest.medirElCostoPorCiclo` (`./mvnw -pl sdk test -Psdk-medida`). Cada operación: 5 repeticiones de calentamiento y después 15 (lecturas completas) o 60 (ciclos); se informa la **mediana** y el
  **percentil 95** en milisegundos. Una sola corrida por base: sirve para el orden de magnitud, no para comparar diferencias de 2 ms.
- **Ciclo incremental sin cambios** es el de reposo: pide la hora del servidor y los grupos con `updated_at` posterior a la marca (ninguno). **Con huella** además calcula la huella (cada `SDK_HUELLA_CADA_MS` = 10 s, no en
  todos los ciclos). Con ~20 cambios: se actualizan 20 grupos y el ciclo los lee con sus franjas.

## Resultados (milisegundos, mediana / p95)

| Operación | PostgreSQL | MySQL | MariaDB | SQL Server | Oracle |
|---|--:|--:|--:|--:|--:|
| **Ciclo incremental sin cambios, sin huella** (el de cada 0,5-2 s) | 1,1 / 1,5 | 1,0 / 1,5 | 0,9 / 1,7 | 1,4 / 1,8 | 0,9 / 1,1 |
| Ciclo incremental sin cambios, con huella (cada 10 s) | 6,4 / 6,9 | 22,4 / 26,6 | 11,4 / 17,9 | 15,0 / 16,4 | 9,5 / 13,8 |
| Ciclo incremental con ~20 grupos cambiados, sin huella | 17,6 / 22,6 | 22,3 / 27,2 | 27,0 / 30,9 | 33,5 / 37,5 | 37,1 / 60,2 |
| Lectura completa, sin huella (arranque, el respaldo cada 60 s) | 21,1 / 26,5 | 31,4 / 38,6 | 29,3 / 33,0 | 27,8 / 29,8 | 28,1 / 30,6 |
| Lectura completa, con huella | 27,6 / 39,9 | 61,7 / 74,6 | 36,4 / 51,4 | 43,3 / 51,0 | 35,0 / 59,6 |
| La huella en PostgreSQL calculada **en Java** (en vez de la vista `sdk_huellas`), ciclo con huella | 7,3 / 8,1 | | | | |

(Las filas "con huella" de MySQL, MariaDB, SQL Server y Oracle usan la huella calculada por el SDK en Java; en PostgreSQL, la vista. La columna de PostgreSQL de la última fila es el mismo cálculo en Java, que es el de las otras cuatro.)

Lo que significa, en términos de carga sobre la base de la universidad (con el intervalo adaptable, 0,5 a 2 s, y la huella cada 10 s):

- **En reposo** (un ciclo cada 2 s): ~1 ms de consulta cada 2 s, más una huella de 6 a 22 ms cada 10 s: menos de **0,3 % de un núcleo de la base** en las cinco.
- **Con actividad** (un ciclo cada 0,5 s): ~1 ms por ciclo sin cambios y 20 a 40 ms si hay ~20 grupos cambiados en ese ciclo; unos pocos por ciento de un núcleo.
- **La peor operación** es la lectura completa con huella de MySQL (62 ms, una vez por minuto): irrelevante.

**Conclusión:** el SDK es viable en las cinco bases; las diferencias (de 1 a 3 veces) vienen de cómo cada base ejecuta el `SELECT DISTINCT` sobre una vista con *joins*, no de algo del SDK. MySQL es la más lenta en la huella
(22 ms, materializa la vista para el `DISTINCT`); PostgreSQL, la más rápida.

## Catálogo idéntico

Además de la velocidad: con los mismos 2 002 grupos, el catálogo que el SDK arma (grupos ordenados con sus franjas, créditos y tope) tiene el **mismo resumen SHA-256 (`e2d923197b5cc3e4`, 64 bits) en las cinco bases**, y la prueba de contrato
compara cada base con el mismo catálogo esperado escrito a mano. Es decir, lo que se publica al motor no depende de la base.

## Tamaño del jar

| | Tamaño |
|---|--:|
| `sched-sdk.jar` solo con PostgreSQL (antes) | 22,3 MB |
| `sched-sdk.jar` con los cuatro controladores (ahora) | **35,0 MB** |
| De ese aumento, por controlador (comprimido): Oracle / MySQL / SQL Server / MariaDB | 7,8 / 2,6 / 1,5 / 0,8 MB |

Se incluyen todos para que el usuario no instale nada aparte (ver el [ADR 0016](../../docs/adr/0016-sdk-para-cualquier-base-sql.md#alternativas-consideradas)).

## Qué no se midió

- Red entre el SDK y la base, ni la carga de una base real con otras aplicaciones; ni catálogos mucho mayores que 2 000 grupos (la huella en Java baja los identificadores: ~2 000 por huella; con 20 000 serían ~10 veces más: una estimación, no una medida).
- Una sola corrida por base (los percentiles 95 con 15 muestras son indicativos).
- La caída de la conexión y los errores de conexión están en las pruebas de corrección (`FuenteJdbcContratoTest`), no aquí.
