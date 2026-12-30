# Decisiones de arquitectura (ADR)

Un **ADR** (*Architecture Decision Record*) es un documento corto que registra una decisión importante de
diseño, **por qué** se tomó y qué alternativas se descartaron ([qué es y cómo escribir uno](../conceptos-base.md#adr-decisiones-de-arquitectura),
[reglas](../../CONTRIBUTING.md#decisiones-de-arquitectura-adr)). Un ADR aceptado no se reescribe: se le agregan
notas fechadas o lo reemplaza otro. Términos técnicos: [conceptos-base.md](../conceptos-base.md) y [glosario](../glosario.md).

| ADR | Decisión | Estado |
|---|---|---|
| [0000](0000-plantilla.md) | Plantilla para escribir un ADR nuevo |  |
| [0001](0001-arquitectura-hexagonal.md) | Usar arquitectura hexagonal con un módulo Maven por capa | Aceptado |
| [0002](0002-roles-de-la-institucion.md) | La institución empuja todos los datos; el motor nunca la consulta | Aceptado |
| [0003](0003-replica-del-catalogo.md) | Mantener una réplica en memoria del catálogo, alimentada por la institución | Aceptado |
| [0004](0004-contexto-del-estudiante-en-token-firmado.md) | Recibir el contexto del estudiante en un token firmado por la institución | Aceptado |
| [0005](0005-varias-instancias-con-historial-compartido.md) | Compartir el catálogo entre instancias con un historial en NATS JetStream | Aceptado |
| [0006](0006-mejores-combinaciones-con-ramificacion-y-poda.md) | Devolver las 5 mejores combinaciones con ramificación y poda y filtros del estudiante | Aceptado (implementación parcial) |
| [0007](0007-sdk-de-integracion-propio.md) | Construir el SDK de integración como un agente propio | Aceptado |
| [0008](0008-grupos-llenos-en-el-pico-de-matricula.md) | Evitar recomendar grupos que ya se llenaron durante el pico de matrícula | Propuesto (la señal de casi lleno se implementó en el ADR 0019) |
| [0009](0009-tiempo-maximo-de-la-busqueda.md) | Acotar el tiempo de búsqueda de las 5 mejores combinaciones | Aceptado |
| [0010](0010-deteccion-de-cambios-en-el-sdk.md) | Detectar los cambios de cupo en el SDK sin cargar la base académica | Propuesto (lectura incremental implementada y por defecto; CDC no) |
| [0011](0011-repartir-la-demanda-entre-grupos.md) | Evitar que el top 5 envíe a todos los estudiantes a los mismos grupos | Propuesto |
| [0012](0012-laboratorio-de-pruebas.md) | Construir un laboratorio de pruebas como página web local en Python | Aceptado |
| [0013](0013-filtros-estrictos-del-estudiante.md) | Aplicar filtros estrictos del estudiante (jornada, sede y franjas) antes de buscar, y devolver 5 combinaciones por defecto | Aceptado |
| [0014](0014-universidad-simulada-y-sdk.md) | Construir una universidad simulada (PostgreSQL y FastAPI) y desarrollar contra ella el SDK en Java | Aceptado |
| [0015](0015-cache-aot.md) | Arrancar cada réplica con una caché AOT de la JVM entrenada al construir la imagen | Aceptado |
| [0016](0016-sdk-para-cualquier-base-sql.md) | Hacer que el SDK lea cualquier base SQL (PostgreSQL, MySQL/MariaDB, SQL Server y Oracle) | Aceptado |
| [0017](0017-probar-que-no-hay-menos-dias-para-podar-los-criterios.md) | Podar la cola de los criterios probando que ninguna combinación usa menos días | Aceptado |
| [0018](0018-controladores-jdbc-aparte.md) | Distribuir aparte los controladores JDBC de licencia no permisiva (MySQL, MariaDB y Oracle) | Aceptado |
| [0019](0019-orden-por-defecto-mas-cupo-primero.md) | Ordenar por "más cupo primero" cuando el estudiante no elige criterios, y marcar los grupos casi llenos | Aceptado |
| [0020](0020-prioridad-por-materia-en-combinaciones.md) | Quitar las materias menos importantes cuando no caben todas (prioridad por materia en `/combinations` y, por nota, en `/alternatives`) | Aceptado |
| [0021](0021-probar-el-minimo-de-dias-y-buscar-por-conjuntos-de-dias.md) | Probar el mínimo de días desde la raíz y buscar conjunto de días por conjunto de días (criterios con `days` primero) | Aceptado |
| [0022](0022-grupos-sin-horario.md) | Aceptar grupos sin horario fijo (virtuales asincrónicos), marcados de forma explícita por la universidad | Aceptado |
| [0023](0023-teoria-y-laboratorio-por-separado.md) | Elegir por separado los componentes de una materia (teoría y laboratorio) | Propuesto (sin implementar) |
| [0024](0024-tope-de-creditos-por-estudiante.md) | Firmar en el token un tope de créditos propio de cada estudiante, que reemplaza el del periodo | Aceptado |
| [0025](0025-grupos-con-fechas.md) | Aceptar grupos que duran solo parte del periodo (medio semestre, módulos), con fecha de inicio y de fin | Aceptado |

Los ADR 0008 a 0011 salen del [análisis de calidad](../calidad/README.md) (escenarios E1 a E5).

**"5 mejores" en los títulos** (0006, 0009 y 0011) es el objetivo de producto. Hoy el motor devuelve las
`SCHED_MAX_COMBINATIONS` mejores, **5 por defecto** desde el [ADR 0013](0013-filtros-estrictos-del-estudiante.md): ver la
[nota de implementación del ADR 0006](0006-mejores-combinaciones-con-ramificacion-y-poda.md#nota-de-implementación-2026-11-23).
