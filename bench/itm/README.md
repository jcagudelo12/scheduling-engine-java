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

El prototipo se probó solo con tres programas y es amable con el sitio: se identifica como
`sched-engine-research/0.1` (sin datos personales), espera 2 segundos o más entre peticiones y guarda todo lo
descargado en `bench/itm/cache/` para no repetir peticiones. **No** recorre los 37 programas (ver `--all` más abajo).

> Si el ITM entrega los datos oficiales (por ejemplo desde su sistema académico), son preferibles a estos: este
> importador lee PDFs pensados para humanos y es un plan B.

## Qué se probó

| Programa | Pensum | Niveles | Materias | Créditos | Validado |
|---|---|---|---|---|---|
| Ingeniería de Sistemas | 5 (1/08/2023) | 10 | 55 | 156 | sí |
| Ciencias Ambientales | 1 (15 de agosto de 2018) | 9 | 44 | 119 | sí |
| Tecnología en Sistemas de Producción | 2 | 5 | 35 | 92 | sí |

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
```

`--programs` recibe el final de la URL de cada programa (el "slug"). Escribe `bench/itm/planes.json`
(versionado). `--all` existe, pero solo avisa y se niega salvo que agregues `--yes-all`: son más de 70 peticiones y
este es un prototipo.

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

Para cada nivel se compara la **suma de créditos de las materias leídas** con el **total del pie** del PDF. Si no
coinciden (o un recuadro no tiene los 5 números esperados), el programa queda con `"validado": false` y la lista
`problemas` explica qué falló. Además hay `avisos` (cosas que no invalidan, como un número suelto del PDF que se
descartó). Como chequeo extra, las horas por semana deben ser `3 x créditos` y los totales `16 x horas semanales`.

## Qué trae `planes.json`

Por programa: `slug`, `nombre`, `pdf_url`, `pagina_url`, `pensum`, `fecha_pensum`, `propedeutico`, `validado`,
`problemas`, `avisos`, conteos y `niveles`. Cada nivel tiene `nivel`, `creditos_pie`, `creditos_materias` y `materias`;
cada materia tiene `nombre` (tal como está en el PDF, recortado), `nombre_normalizado` (minúsculas y sin tildes, para
comparar), `creditos`, `horas_presenciales` y `horas_independientes`. Los recuadros sin créditos (por ejemplo
"Requisitos de Grado") aparecen en `sin_creditos` del nivel.

## Limitaciones

- Solo hay **materias, créditos y nivel**. No hay grupos, horarios, cupos, jornadas ni sedes. Los PDFs tampoco traen
  **códigos de materia**: no se inventan.
- Los PDFs pueden estar desactualizados: el de Ciencias Ambientales es el pensum 1 de **2018**.
- Las **tecnologías propedéuticas comparten la malla de su ingeniería**: por ejemplo, la página de Tecnología en
  Desarrollo de Software enlaza el PDF de Ingeniería de Sistemas (que lista la tecnología como "Programa
  Propedéutico"). Por eso se probó con Tecnología en Sistemas de Producción, que sí tiene malla propia.
- Se leen solo las materias de la cuadrícula de niveles. Las "Asignaturas Propedéuticas" adicionales y las listas de
  optativas por línea que algunos PDFs traen aparte (Ingeniería de Sistemas, Ciencias Ambientales) **no** se importan.
- Algunos PDFs no traen legible la fecha del pensum (`fecha_pensum` queda `null`).
- Cada PDF tiene su propio diseño. Con solo tres programas probados, otros pueden requerir ajustes; si una malla no
  cuadra con su pie, el importador lo dice en `problemas` en vez de adivinar.

## Siguiente paso (todavía no hecho)

Conectar `planes.json` con el generador de escenarios (`bench/generate_scenario.py`) y con el catálogo de
demostración (`DemoCatalog`) para usar materias y créditos reales. Hoy `planes.json` no se usa en ninguno de los dos.
