# 0023. Elegir por separado los componentes de una materia (teoría y laboratorio)

- **Estado:** Propuesto (sin implementar; espera una decisión)
- **Fecha:** 2026-12-27
- **Relacionado con:** [0006](0006-mejores-combinaciones-con-ramificacion-y-poda.md) (búsqueda), [0020](0020-prioridad-por-materia-en-combinaciones.md) (retirar materias),
  [0022](0022-grupos-sin-horario.md) (columna opcional del SDK)

## Contexto

Hoy cada combinación lleva **un solo grupo por materia**. Las universidades organizan el laboratorio de tres formas:

| Forma | Ejemplo | ¿Funciona hoy? |
|---|---|---|
| **1. Incluido en el grupo** | "Química Básica y Laboratorio": un grupo con todas sus clases | Sí: todas las franjas van en el mismo grupo |
| **2. Materia aparte**, con sus créditos | "Química Orgánica" (3 créditos) y "Laboratorio Química Orgánica" (1 crédito) | Sí: son dos materias en el token |
| **3. Una materia, dos inscripciones** | Física: un grupo de teoría **y** uno de laboratorio, a elegir | **No** |

En los planes públicos del ITM que usa el proyecto (1.796 materias) hay 82 con "y Laboratorio" en el nombre (forma 1) y 8 laboratorios
con créditos propios (forma 2). Esos planes no dicen cómo se arman los grupos, así que no
descartan la forma 3. La propuesta es para **otras universidades** que la usen.

A veces, además, hay **parejas obligadas**: el laboratorio L3 solo lo puede tomar quien esté en la teoría T1.

## Decisión propuesta

Dos datos **opcionales** por grupo. Quien no los envíe no nota ningún cambio.

| Dato | Qué significa | Ejemplo |
|---|---|---|
| `component` | Qué parte de la materia es | `teoria`, `laboratorio` |
| `link` | Código que une grupos obligados a ir juntos | `A` en T1 y en L3 |

Reglas:

1. Una combinación lleva **un grupo de cada componente** de la materia. Los componentes son los que existan en el catálogo, tengan cupo o no: si todos los
   laboratorios están llenos, la materia no tiene opciones y se informa en `courses_without_options`.
2. Dos grupos de la misma materia pueden ir juntos si alguno no tiene `link` o si los dos tienen el mismo.
3. Los créditos siguen siendo **de la materia** y se cuentan una vez.
4. Retirar una materia (`drop_order`) retira **todos** sus componentes.
5. Una materia con unos grupos marcados y otros sin marcar es contradictoria: el SDK la deja fuera y avisa.

### Qué cambia en cada pieza

| Pieza | Cambio |
|---|---|
| Contrato gRPC | Dos campos opcionales nuevos en `Section`. Los clientes actuales siguen sirviendo |
| Motor (búsqueda) | La unidad que se elige pasa de "materia" a "materia + componente". Los `link` distintos se tratan como un cruce más. Hoy el motor **no** compara el horario de dos grupos de la misma materia, y tendría que hacerlo. También cambia la poda por grupos equivalentes |
| `/combinations` | La respuesta ya es una lista de grupos; se agrega `component` |
| `/alternatives` | Es el cambio mayor: hoy la selección es "materia → grupo". Aceptaría también una lista de grupos, sin romper la forma actual |
| SDK | Dos columnas opcionales, con el mismo patrón de `no_schedule` |
| Universidad simulada | Una inscripción por componente, créditos una sola vez, no permitir dejar la materia a medias, y cancelar la materia completa |
| Token | Ninguno |

## Cuánto cuesta en rendimiento

Se comparó con el buscador actual, simulando el componente como una materia aparte. "Parejas" es la salida que hoy recomienda la documentación: un grupo
combinado por cada teoría y laboratorio compatibles. Son 6 materias y 5 resultados, con el tiempo máximo normal de 150 ms. Tiempos en milisegundos.

| Materias con laboratorio | Grupos por componente | Primer criterio | Parejas: mediana / p99 | Separado: mediana / p99 | Cortadas por tiempo: parejas / separado |
|---|---|---|---|---|---|
| 2 | 4 | cupo | 0,2 / 0,6 | 0,1 / 0,5 | 0 % / 0 % |
| 2 | 10 | cupo | 0,8 / 5,7 | 0,3 / 2,3 | 0 % / 0 % |
| 2 | 10 | días | 11 / 32 | 3,3 / 8,9 | 0 % / 0 % |
| 2 | 30 | cupo | 7,4 / 138 | 0,8 / 7,9 | 0,3 % / 0 % |
| 2 | 30 | días | 152 / 162 | 12 / 34 | 97 % / 0 % |
| 6 | 10 | cupo | 6,1 / 110 | 1,5 / 19 | 0,3 % / 0 % |
| 6 | 10 | días | 103 / 151 | 26 / 84 | 33 % / 0 % |
| 6 | 30 | cupo | 158 / 250 | 12 / 150 | 72 % / 5 % |
| 6 | 30 | días | 153 / 196 | 150 / 150 | 100 % / 65 % |

- Elegir por separado fue **más rápido en todos los casos, salvo el último**, donde ambas agotan el tiempo. Las dos formas dieron **los mismos puntajes** siempre que ambas terminaron.
- En el extremo (las 6 materias con 30 teorías y 30 laboratorios) ninguna alcanza siempre: el motor devuelve lo mejor que encontró y avisa que no terminó.
- **Límites de la medición:** horarios al azar, un programa de prueba fuera del repositorio, sin parejas obligadas y sin medir `/alternatives`. Son 300 casos
  por fila (60 en las tres últimas). Sirve para comparar las dos formas, no como cifra oficial.

## Consecuencias

- Sirve a universidades con la forma 3 sin inventar grupos combinados ni sumar cupos a mano: cada componente conserva su propio cupo.
- El buscador, la pieza más delicada, cambia. Habría que ampliar las pruebas que lo comparan con la enumeración completa.
- Una solicitud de 12 materias podría tener 24 elecciones. El tiempo máximo ya la acota, pero hay que medirlo.
- **Queda fuera:** un laboratorio válido para T1 y T2 pero no para T3 (cada grupo tiene un solo `link`), y una materia que se pueda cursar con o sin laboratorio.

## Cómo se haría

1. **Primer PR:** `component`, de punta a punta (contrato, motor, API, SDK, universidad y página).
2. **Segundo PR:** `link`, las parejas obligadas.

Hasta el segundo, una universidad con parejas obligadas no debería usar `component`: recibiría parejas no permitidas.

## Alternativas consideradas

- **Dejarlo como está** (enviar parejas combinadas): no cuesta desarrollo, pero es más lento, el cupo de una teoría queda repetido en todas sus parejas, un solo
  cambio de cupo genera muchos avisos, y la universidad debe traducir cada pareja a dos inscripciones.
- **Tratar el laboratorio como otra materia:** ya funciona y es lo correcto en la forma 2. En la forma 3 obliga a repartir los créditos de una materia entre dos, y
  permitiría retirar la teoría y dejar el laboratorio.
- **Una lista de parejas válidas en el contrato:** cubre cualquier caso, pero es más grande y más difícil de mantener al día que un código por grupo.
