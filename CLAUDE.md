# Instrucciones para Claude en este repositorio

## Grafo del proyecto (graphify)

- Si existe `graphify-out/graph.json`, úsalo **primero** para preguntas de arquitectura, de cómo se conectan
  las piezas o de dónde vive algo: `graphify query "<pregunta>"`, `graphify path "<A>" "<B>"`,
  `graphify explain "<nodo>"`. Es más rápido y barato que recorrer el repo archivo por archivo.
- El grafo es un mapa, no la verdad: antes de cambiar código, confirma en el archivo real. Las relaciones
  marcadas `INFERRED` o `AMBIGUOUS` son suposiciones del modelo, y el grafo tiene relaciones hacia símbolos
  externos que no están en el repo.
- Puede estar desactualizado. Si el código cambió desde que se generó, actualízalo con `/graphify . --update`
  (el código se reprocesa sin costo; solo los documentos cambiados gastan tokens).
- El grafo **se versiona** (`graph.json`, `graph.html`, `GRAPH_REPORT.md`, `manifest.json`, etiquetas y
  exclusiones); la caché y los archivos con rutas de cada máquina no. Para que se actualice solo tras cada commit,
  cada persona instala una vez el hook: `graphify hook install` (reprocesa solo el código cambiado, sin tokens).
  El hook deja `graphify-out/` modificado: inclúyelo en el siguiente commit.

## El repositorio

- La ruta local del repositorio puede tener espacios (por ejemplo `1. Projects`): cita siempre las rutas en scripts.
- La documentación está pensada para personas que no conocen las tecnologías: empieza por
  [README.md](README.md) y [docs/conceptos-base.md](docs/conceptos-base.md). Mantén ese nivel al escribir docs.
- Commits en el estilo de [Conventional Commits](CONTRIBUTING.md#commits), sin líneas de atribución a Claude.
