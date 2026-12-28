# Política de seguridad

Este proyecto valida horarios para una universidad y maneja datos de estudiantes y claves de firma,
así que nos tomamos en serio los fallos de seguridad. Esta página explica cómo avisar de uno y qué
nunca debe llegar al repositorio.

## Cómo reportar una vulnerabilidad

**No abras un issue público** ni un pull request con los detalles: cualquiera podría leerlos antes
de que exista una corrección.

Usa el **reporte privado de vulnerabilidades de GitHub**:

1. Entra a la pestaña **Security** del repositorio.
2. Pulsa **Report a vulnerability** (Reportar una vulnerabilidad).
3. Describe qué encontraste, cómo reproducirlo y qué impacto crees que tiene.

Solo lo verán las personas que mantienen el repositorio, que recibirán el aviso y responderán por ahí.

**Si no ves el botón "Report a vulnerability"** (el reporte privado puede no estar activado en el
repositorio):

1. Abre un issue normal **sin ningún detalle técnico**: ni qué falla, ni dónde, ni cómo reproducirlo.
2. Escribe solo que quieres reportar un problema de seguridad y pides un contacto privado.
3. Espera a que quien mantiene el repositorio te dé ese contacto y envía los detalles únicamente por ahí.

Qué esperar: confirmaremos la recepción, evaluaremos el problema y te avisaremos cuando haya una
corrección, antes de publicar los detalles.

## Qué nunca debe subirse al repositorio

- Claves privadas de firma de tokens (por ejemplo `deploy/keys/`) y certificados o claves de mTLS
  (`deploy/certs/*`, salvo `generate.sh`).
- Archivos `.env` (`deploy/.env`, `university/.env`) y cualquier contraseña, token de acceso o
  secreto de API, incluidas las claves de administración de la universidad simulada.
- Cadenas de conexión a bases de datos reales y datos personales de estudiantes.

Esos archivos ya están en el [`.gitignore`](.gitignore): las claves de desarrollo se generan en tu
máquina con `deploy/setup-dev.sh`. Si subes un secreto por error, **considéralo comprometido**:
cámbialo de inmediato y avísanos, porque borrarlo del último commit no lo quita del historial.

## Dónde están las decisiones de seguridad

Las decisiones están documentadas en [`docs/adr/`](docs/adr/). Las más relacionadas con seguridad:

- [ADR 0004](docs/adr/0004-contexto-del-estudiante-en-token-firmado.md): el contexto del estudiante
  viaja en un token firmado (Ed25519) y cómo se verifica.
- [ADR 0002](docs/adr/0002-roles-de-la-institucion.md): qué papel tiene la institución frente al motor.

Los chequeos automáticos de seguridad de la integración continua (unos bloquean un pull request y otros
solo informan) están descritos en [CONTRIBUTING.md](CONTRIBUTING.md#revisiones-automáticas-ci).
