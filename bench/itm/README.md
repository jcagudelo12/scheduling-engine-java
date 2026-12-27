# Importador de planes de estudio del ITM (prototipo)

Esta carpeta tiene un **prototipo** que lee los planes de estudio ("mallas curriculares") de algunos programas del
ITM y los guarda en un JSON: qué **materias** tiene cada programa, cuántos **créditos** vale cada una y en qué
**nivel** (semestre) se cursa. Sirve para que, más adelante, los datos de prueba del motor se parezcan a los
programas reales en vez de ser inventados.

## De dónde salen los datos

Son datos **públicos** del sitio https://www.itm.edu.co (consultados el 2026-12-03):

- `https://www.itm.edu.co/robots.txt` permite el acceso a estas páginas.
- `https://www.itm.edu.co/page-sitemap.xml` lista las páginas de los 37 programas de pregrado.
- Cada página de programa (por ejemplo `https://www.itm.edu.co/aspirante-pregrado/programas-profesionales/ciencias-ambientales/`)
  tiene el enlace **"Descargar Malla Curricular"**, un PDF con una cuadrícula: una columna por nivel y un recuadro por
  materia.

El prototipo se probó primero con tres programas y después con los 37 (ver "Resultados con los 37 programas"). Es
amable con el sitio: se identifica como
`sched-engine-research/0.1` (sin datos personales), espera 2 segundos o más entre peticiones y guarda todo lo
descargado en `bench/itm/cache/` para no repetir peticiones. Recorrer los 37 pide `--all --yes-all` (ver más abajo), y
con `--offline` se puede repetir sin tocar la red.

> Si el ITM entrega los datos oficiales (por ejemplo desde su sistema académico), son preferibles a estos: este
> importador lee PDFs pensados para humanos y es un plan B.

## Resultados con los 37 programas

Con `--all --yes-all` (una sola descarga; después se repite con `--offline`): **36 de 37 programas validados**
(35 por el pie de cada nivel y 1 por el total del programa), 1 sin validar y 0 sin malla. Las dos formas de validar
están explicadas en la sección [Validación](#validación).

| Grupo | Programas | Qué pasó |
|---|---|---|
| Validados por `pie_por_nivel` | 35 | La suma de cada nivel coincide con su pie. |
| Validados por `total_programa` | 1 (Física) | Los pies de algunos niveles no cuadran, pero el total impreso del programa sí coincide con la suma de todas las materias. |
| Sin validar | 1 (Artes de la Grabación) | Ningún chequeo cuadra (abajo). |
| Sin malla (`sin_malla`) | 0 | Los 37 programas tienen PDF con texto. |

**Física** se valida por `total_programa` (50 materias, 144 créditos). Los pies de los niveles 2 a 5 **no incluyen
"Inglés I-IV"** (2 créditos cada una), así que cada uno queda 2 créditos por debajo de la suma de sus materias (los
pies suman 136), pero el cuadro resumen del PDF dice 144 y es exactamente lo que suman las materias. Cada nivel que no
cuadra queda anotado en `avisos`, no en `problemas`.

El que **no** se valida (se verificó a ojo con `pdftotext -layout`; el importador no corrige estos números):

| Programa | Materias | Créditos leídos | Pies | Por qué |
|---|---|---|---|---|
| Artes de la Grabación y Producción Musical | 64 | 176 | 170 | Nivel 5: la materia "Electroacústica" trae 3+3 horas semanales pero **4 créditos** (3+3 horas serían 2; con 4 el nivel suma 20 y el pie dice 18, y las horas del pie sí cuadran con las de las cajas). Nivel 10: las cajas suman 16 créditos y 16+32 horas, y el pie dice 12 créditos y 12+24 horas. El resumen del PDF dice 174, que no es ninguna de las dos sumas (176 de las materias, 170 de los pies), así que tampoco el total del programa sirve. |

Los 35 validados por pie son: administración tecnológica, artes visuales, biología, ciencia y tecnología de alimentos, ciencias
ambientales, cine, contaduría pública, diseño, diseño para la comunicación interactiva, ingeniería biomédica, de la
calidad, de producción, de sistemas, de telecomunicaciones, electromecánica, electrónica, financiera, mecatrónica,
interpretación y traducción de lengua de señas colombiana-español, marketing, química industrial y las tecnologías.
El detalle por programa (materias, créditos, `validacion`, `avisos`) está en `planes.json`.

### Qué cambió para pasar de 21 a 35 validados

Los 21 que ya validaban siguen con **exactamente** las mismas materias y créditos. Las reglas nuevas del lector:

- **Notas, leyendas y porcentajes dentro de la cuadrícula** ("54%", "Consejo de Facultad número 2", números de
  prerrequisito suelto): un texto con 1 a 3 números que no forma un recuadro de materia se **ignora** (queda en
  `ignorados` del nivel). Si fuera una materia de verdad, la suma contra el pie lo delataría.
- **Recuadros de 0 créditos** (Cátedra de Ciudadanía y Paz, Deporte y Cultura, Trabajo de Grado de una tecnología):
  van a `sin_creditos`, no son un problema.
- **Recuadro sin el número de créditos** (cine, artes de la grabación): si quedan 4 números que cuadran
  (totales = 16 x horas), los créditos se **deducen de las horas** (créditos = horas semanales / 3) y se deja un
  aviso. El pie del nivel confirma o desmiente la deducción.
- **Números de más o desordenados dentro del recuadro**: se descartan los códigos largos (`670304032`) y se
  prueba otro orden de lectura, pero solo si todas las lecturas coherentes dan los mismos créditos. Un total
  independiente mal digitado en el PDF (32 en vez de 80) no tumba la materia.
- **Pie con basura**: en Cine el pie de un nivel dice `169`; sus horas (20+28 = 48 = 3 x 16) y `16` como prefijo de
  `169` indican un dígito sobrante, así que se usa 16 y se deja aviso. Un número válido que discrepa (p. ej. 18 en
  vez de 16) **no** se corrige.
- **Pie con otra forma**: la fila de créditos puede estar separada de la de horas (Diseño), o el pie puede ser corto
  de solo 3 números sin fila de totales (Diseño para la Comunicación Interactiva).
- **Encabezados "Semestre N"** además de "Nivel I" (Lengua de señas), y solo se aceptan los de la fila más poblada.
- **Lienzo gigante** (Diseño: página de 2346 x 3092 pt): se reescalan las coordenadas para que valgan las mismas
  tolerancias.
- **Texto vertical** letra sobre letra ("UMBRAL DE VERIFICACIÓN") que partía un recuadro en dos.
- **Componente propedéutico** (Ingeniería Financiera y su tecnología): las materias bajo el rótulo "COMPONENTE
  PROPEDÉUTICO" se leen aparte (`propedeuticas` del nivel) porque el pie del nivel **no** las suma; el resumen del PDF
  (169 = 155 + 14) lo confirma.
- **PDF de varias páginas**: se lee la primera; si otra página trae encabezados de nivel, es un problema (no ocurre
  hoy: la segunda página de Administración Tecnológica solo trae la oferta de optativas).

Dos programas que comparten el mismo PDF (mismo hash) lo dicen en `comparte_malla_con`: Ingeniería de Sistemas y
Tecnología en Desarrollo de Software, Telecomunicaciones y Gestión de Redes, Electromecánica y Sistemas
Electromecánicos, Electrónica y Automatización Electrónica, e Ingeniería Financiera y Análisis de Costos presencial.

## Por qué hay un certificado extra

El servidor del ITM **no envía su certificado intermedio** (`DigiCert Global G2 TLS RSA SHA256 2020 CA1`), así que
`curl` y `requests` fallan al verificar la conexión segura (HTTPS). La mala solución sería desactivar la verificación;
**no lo hacemos**. En su lugar:

- `digicert-global-g2-tls-rsa-sha256-2020-ca1.pem` es ese certificado intermedio (público, lo publica DigiCert en
  `http://cacerts.digicert.com/DigiCertGlobalG2TLSRSASHA2562020CA1-1.crt`).
- Al arrancar, el script arma `cache/ca-bundle.pem` = certificados raíz de `certifi` + ese intermedio, y verifica la
  conexión contra ese paquete. Así la verificación sigue activa y completa.

El intermedio vence en marzo de 2031; si cambia, hay que reemplazar el `.pem`.

## Cómo se ejecuta

Desde la raíz del repositorio (las rutas del repo pueden tener espacios: ponlas entre comillas):

```bash
python3 -m venv /tmp/venv-itm
/tmp/venv-itm/bin/pip install -r bench/requirements.txt     # incluye pdfplumber y requests
/tmp/venv-itm/bin/python bench/itm/import_planes.py          # los 3 programas del prototipo
/tmp/venv-itm/bin/python bench/itm/import_planes.py --programs ingenieria-de-sistemas,ciencias-ambientales
/tmp/venv-itm/bin/python bench/itm/import_planes.py --refresh   # vuelve a descargar aunque esté en cache
/tmp/venv-itm/bin/python bench/itm/import_planes.py --all --yes-all --offline   # los 37, solo desde la cache (0 peticiones)
```

`--offline` no abre ninguna conexión: lee solo `bench/itm/cache/` y falla con un error claro si falta algo (no se
combina con `--refresh`). `--programs` recibe el final de la URL de cada programa (el "slug"). Escribe `bench/itm/planes.json`
(versionado). `--all` solo avisa y se niega salvo que agregues `--yes-all`: la primera vez son más de 70 peticiones al
sitio del ITM (después todo sale de la cache).

La imagen del laboratorio (`lab/`) **no** instala pdfplumber: el importador se corre en un entorno virtual aparte.
Las pruebas que leen PDFs se saltan solas si el PDF o pdfplumber no están.

Pruebas: `/tmp/venv-itm/bin/python -m pytest bench/tests/test_import_planes.py` (las pruebas con PDFs reales solo corren
si ya hiciste una descarga en `bench/itm/cache/`; los PDFs del ITM no se suben al repositorio).

## Cómo lee el PDF

Los PDFs tienen texto (no son imágenes), así que se usa `pdfplumber`, que da cada palabra con su posición:

1. Los encabezados "Nivel I … Nivel X" definen las columnas (el límite entre dos niveles es el punto medio entre sus
   encabezados).
2. En cada columna, cada materia es un recuadro: primero el nombre (1 a 3 líneas), luego cinco números: horas
   presenciales y horas independientes por semana, **créditos**, y los totales del semestre.
3. Los iconos de requisitos (letras sueltas como `X`, `p`, `FMX34` o símbolos Wingdings) se ignoran.
4. El pie de cada nivel trae el **total de créditos del nivel**.

## Validación

Hay dos formas de dar por bueno un programa, y se prueban en este orden:

1. **Pie por nivel** (`"validacion": "pie_por_nivel"`). Para cada nivel se compara la **suma de créditos de las
   materias leídas** con el **total del pie** del PDF. Si todos los niveles coinciden, queda validado.
2. **Total del programa** (`"validacion": "total_programa"`). Si algún pie no coincide pero el PDF imprime un total de
   créditos del programa y la suma de **todas** las materias es exactamente ese número, también queda validado. Es
   el caso de Física: los pies de los niveles 2 a 5 olvidaron contar Inglés I-IV, pero el total del programa (144)
   sí incluye esas materias. Los niveles que no cuadraban se pasan de `problemas` a `avisos`, con un texto como
   "El pie del nivel 2 dice 16 y las materias suman 18; se valido con el total del programa (144)".

Si ninguna de las dos se cumple (o no hay total impreso, o un recuadro no tiene los números esperados y no se puede
deducir), el programa queda con `"validado": false`, `"validacion": "ninguna"` y la lista `problemas` explica qué
falló. Además hay `avisos` (cosas que no invalidan, como un número suelto del PDF que se
descartó). Como chequeo extra, las horas por semana deben ser `3 x créditos` y los totales `16 x horas semanales`.

## Qué trae `planes.json`

En la raíz, `resumen` (programas, validados, sin validar, sin malla y `por_metodo`, los validados por cada método). Por programa: `slug`, `nombre`, `pdf_url`,
`pdf_sha256`, `pagina_url`, `pensum`, `fecha_pensum`, `propedeutico`, `validado`, `validacion`, `problemas`, `avisos`,
`comparte_malla_con` (si otro programa usa el mismo PDF), `sin_malla` (motivo, si no hay PDF o no tiene texto),
`creditos_total_programa_pdf` (el total del cuadro resumen del PDF, si se encontró), conteos y `niveles`. Cada nivel tiene `nivel`, `creditos_pie`, `creditos_materias` y `materias`;
cada materia tiene `nombre` (limpio del ruido del PDF, ver [Limpieza de los nombres](#limpieza-de-los-nombres)), `nombre_normalizado` (minúsculas y sin tildes, para
comparar), `creditos`, `horas_presenciales` y `horas_independientes`. Los recuadros sin créditos (por ejemplo
"Requisitos de Grado") aparecen en `sin_creditos` del nivel, los textos que no son materia en `ignorados` y las
materias propedéuticas en `propedeuticas`.

## Limpieza de los nombres

El texto de una caja del PDF trae, pegado al nombre de la materia, cosas que no son parte de él: los números de las
materias que son prerrequisito, el número de la caja, el código de la materia, iconos, marcas de nivel y hasta notas
al pie. `limpiar_nombre` (en `import_planes.py`) las quita **en el origen**, así que `planes.json` ya trae nombres
limpios y cada programa que repite la materia escribe el mismo nombre. Solo cambia el **nombre** (y `nombre_normalizado`,
que sale de él); ids, créditos, horas y niveles no se tocan. Casos reales de los 37 PDFs (1.096 nombres distintos; 658 cambiaron):

| Ruido | Antes | Después |
|---|---|---|
| Prerrequisitos delante, número de caja y tipo detrás | `28-29-32 Biotecnología de Alimentos (41) T-P` | `Biotecnología de Alimentos` |
| Código de la materia | `Algoritmos y Programacion APR53`, `Cálculo Integral XRCI03 p` | `Algoritmos y Programacion`, `Cálculo Integral` |
| Marca de nivel (Diseño) | `ANIMACIÓN 3D N3` | `ANIMACIÓN 3D` |
| Encabezado de la tabla que se coló | `Electiva I Código Créditos`, `Ética del contador X2 Prerrequisito` | `Electiva I`, `Ética del contador` |
| Iconos y símbolos | `Biofísica y Laboratorio ϖ`, `Lingüística I - Fonética y Fonología ●`, `Economía II l` | sin el icono |
| Glifo sin texto | `Matemáticas Básicas (cid:9)11` | `Matemáticas Básicas` |
| Ligadura "ti" perdida (la fuente la dibuja pero no la guarda) | `Elec va I N3`, `Ges ón del proyecto de diseño`, `grá fi cos` | `Electiva I`, `Gestión del proyecto de diseño`, `gráficos` |
| Guiones sin espacio uniforme | `Fotografía- Teoría de la Imagen`, `Trabajo de grado –Profesional` | `Fotografía - Teoría de la Imagen`, `Trabajo de grado - Profesional` |
| Nota al pie pegada a la caja | `*Las Optativas para la Línea Creación Artística se habilitan … Optativa I` | `Optativa I` |

Si al limpiar no queda nada legible (`N1`, `T-P`, `ϕ`), se conserva el texto original. `avisos` y `problemas` siguen
citando el texto crudo del PDF cuando hablan de una caja que no se pudo leer, para poder ubicarla.

Los generadores de `bench/` y del simulador ya quitaban parte de esas marcas al armar sus catálogos; esa limpieza sigue
y no estorba (es idempotente). Con los nombres limpios en el origen se juntan además materias que antes no coincidían
por tener la ligadura rota o una nota pegada (por ejemplo `Elec va I` con `Electiva I`): un escenario **regenerado** con
`generate_scenario.py --plans bench/itm/planes.json` tiene 909 asignaturas en vez de 916. Los escenarios ya generados
(carpetas de `bench/lab-runs/`, que no se versionan) no cambian, ni los volcados que se midieron con ellos.

## Limitaciones

- Solo hay **materias, créditos y nivel**. No hay grupos, horarios, cupos, jornadas ni sedes. Los PDFs tampoco traen
  **códigos de materia**: no se inventan.
- Los PDFs pueden estar desactualizados: el de Ciencias Ambientales es el pensum 1 de **2018**.
- Las **tecnologías propedéuticas comparten la malla de su ingeniería**: por ejemplo, la página de Tecnología en
  Desarrollo de Software enlaza el PDF de Ingeniería de Sistemas (que lista la tecnología como "Programa
  Propedéutico"). Por eso se probó con Tecnología en Sistemas de Producción, que sí tiene malla propia.
- Se leen solo las materias de la cuadrícula de niveles (más el componente propedéutico, aparte). Las listas de
  optativas por línea que algunos PDFs traen debajo del pie (Ingeniería de Sistemas, Ciencias Ambientales,
  Administración Tecnológica) **no** se importan.
- Algunos PDFs no traen legible la fecha del pensum (`fecha_pensum` queda `null`).
- Cada PDF tiene su propio diseño; las reglas de arriba salen de los 37 actuales y una malla nueva puede requerir más.
  Si no cuadra con su pie, el importador lo dice en `problemas` en vez de adivinar.
- Los créditos deducidos de las horas y el pie corregido de Cine quedan como `avisos`: revísalos si vas a depender de
  esos recuadros.

## Quién usa `planes.json`

- **Generador de escenarios de la prueba de carga** (hecho): `python3 bench/generate_scenario.py --profile itm
  --plans bench/itm/planes.json` usa las materias y créditos reales; los grupos, horarios, cupos y estudiantes siguen
  siendo sintéticos. Reglas y ejemplo en [`bench/README.md`](../README.md#con-materias-y-créditos-reales-del-itm---plans);
  el [laboratorio](../../lab/README.md#1-escenario) lo ofrece con una casilla. Con `--jornada-sede` además se inventan
  jornada y sede para los grupos y los estudiantes filtran por ellas
  ([`bench/README.md`](../README.md#escenario-realista---plans----jornada-sede)).
- **Catálogo de demostración** (hecho): `demo-catalog` (y `lab/run-demo.sh`) lee `bench/itm/planes.json` y arma el catálogo
  de la demo con las materias y créditos reales: `RealDemoCatalog` en el simulador. Aplica las mismas reglas que el generador
  de `bench/` (solo programas validados, sin repetir los que comparten malla, una materia por nombre y créditos, casillas
  genéricas por programa y nivel; se omiten las de 0 créditos y los recuadros sin nombre legible) y limpia las marcas del
  PDF de los nombres ("(33) T-P", códigos). Los grupos, horarios, jornadas, sedes y cupos son inventados y salen de una
  semilla fija (`--seed`, 42). El id de cada curso es el nombre en mayúsculas, recortado a 20 caracteres
  (`ALGEBRA-LINEAL`, `ADMINI-BASES-DATOS`; con un sufijo de 4 letras/números si chocan). Para volver al catálogo
  inventado: `demo-catalog --catalogo sintetico`. Ver [`docs/simulador.md`](../../docs/simulador.md).
- El simulador de la tesis no lo usa y no cambia.
