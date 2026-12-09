// Lógica pura del cliente de demostración: sin DOM ni red propia, para probarla con `node --test`.
// Todo lo que toca el navegador (DOM, sessionStorage, fetch real) vive en main.js.

export const DAYS = [
  { key: 'monday', label: 'Lunes', short: 'Lun' },
  { key: 'tuesday', label: 'Martes', short: 'Mar' },
  { key: 'wednesday', label: 'Miércoles', short: 'Mié' },
  { key: 'thursday', label: 'Jueves', short: 'Jue' },
  { key: 'friday', label: 'Viernes', short: 'Vie' },
  { key: 'saturday', label: 'Sábado', short: 'Sáb' },
];

export const START_HOUR = 6;
export const END_HOUR = 22;
export const DEFAULT_TIMEOUT_MS = 800;
/** Aviso E5: el motor es una ayuda no crítica; el estudiante sigue en la plataforma institucional. */
export const TIMEOUT_MESSAGE =
  'El asistente no respondió a tiempo; continúa tu matrícula en la plataforma institucional.';
const MAX_AVOID = 42;
const ID_PATTERN = /^[A-Za-z0-9._-]{1,64}$/;

const dayByKey = new Map(DAYS.map((d) => [d.key, d]));

// Tiempo

/** 450 -> "07:30". */
export function minutesToHHMM(minutes) {
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  return `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}`;
}

/** "07:30" -> 450; null si no es una hora válida (00:00 a 24:00). */
export function hhmmToMinutes(text) {
  const match = /^(\d{1,2}):(\d{2})$/.exec(String(text).trim());
  if (!match) return null;
  const h = Number(match[1]);
  const m = Number(match[2]);
  if (m > 59 || h > 24 || (h === 24 && m !== 0)) return null;
  return h * 60 + m;
}

/** "Lun 06:00–08:00, Mié 06:00–08:00". */
export function slotsText(slots) {
  return slots
    .map((s) => `${dayByKey.get(s.day)?.short ?? s.day} ${minutesToHHMM(s.start_minute)}–${minutesToHHMM(s.end_minute)}`)
    .join(', ');
}

// Franjas a evitar y franjas permitidas (misma grilla y mismo formato de ventana)

export const cellKey = (day, hour) => `${day}:${hour}`;

/**
 * Celdas marcadas (conjunto de "día:hora", una celda = 1 h) a ventanas `{ day, start_minute,
 * end_minute }`: las horas consecutivas de un mismo día se unen en una sola ventana. Sirve igual
 * para `avoid` (franjas a evitar) y para `allowed` (franjas en que el estudiante puede asistir).
 */
export function cellsToWindows(cells) {
  const windows = [];
  for (const day of DAYS) {
    let start = null;
    for (let hour = START_HOUR; hour <= END_HOUR; hour++) {
      const marked = hour < END_HOUR && cells.has(cellKey(day.key, hour));
      if (marked && start === null) start = hour;
      if (!marked && start !== null) {
        windows.push({ day: day.key, start_minute: start * 60, end_minute: hour * 60 });
        start = null;
      }
    }
  }
  return windows;
}

/** Nombre anterior de {@link cellsToWindows}, para las franjas a evitar. */
export const cellsToAvoid = cellsToWindows;

/** Cantidad máxima de ventanas que acepta el motor por defecto (SCHED_MAX_AVOID). */
export const tooManyWindows = (windows) => windows.length > MAX_AVOID;

// Asignaturas

/** "MAT101, FIS101 mat101" -> { courses: ['MAT101','FIS101'], invalid: [] } (sin repetidos). */
export function parseCourses(text) {
  const courses = [];
  const invalid = [];
  for (const raw of String(text).split(/[\s,;]+/)) {
    if (!raw) continue;
    if (!ID_PATTERN.test(raw)) invalid.push(raw);
    else if (!courses.includes(raw)) courses.push(raw);
  }
  return { courses, invalid };
}

// Filtros estrictos (jornada, sede, franjas permitidas)

export const FILTER_MODES = { NONE: 'none', SHIFT: 'shift', ALLOWED: 'allowed' };
const MAX_SHIFTS = 10;
const MAX_CAMPUSES = 20;
const MAX_FILTER_TEXT = 64;

/**
 * "diurna, Nocturna; diurna" -> { values: ['diurna','Nocturna'], invalid: [] }. Separa por coma,
 * punto y coma o salto de línea; quita espacios y repetidos (sin distinguir mayúsculas). Son
 * inválidos los textos de más de 64 caracteres o con caracteres de control.
 */
export function parseFilterList(text) {
  const values = [];
  const invalid = [];
  const seen = new Set();
  for (const raw of String(text ?? '').split(/[,;\n]/)) {
    const value = raw.trim();
    if (!value) continue;
    // eslint-disable-next-line no-control-regex
    if (value.length > MAX_FILTER_TEXT || /[\u0000-\u001f\u007f-\u009f]/.test(value)) {
      invalid.push(value);
      continue;
    }
    const key = value.toLowerCase();
    if (!seen.has(key)) {
      seen.add(key);
      values.push(value);
    }
  }
  return { values, invalid };
}

/**
 * Filtros de la pantalla a los campos de la solicitud. Jornada y franjas permitidas son
 * excluyentes: solo cuenta la que indica `mode`. La sede se combina con cualquiera. Devuelve
 * { shifts, campuses, allowed, error }; `error` es un texto para el estudiante o null.
 */
export function filtersFrom({ mode, shiftsText, campusesText, allowedCells }) {
  const result = { shifts: [], campuses: [], allowed: [], error: null };
  const campuses = parseFilterList(campusesText);
  if (campuses.invalid.length > 0) result.error = `Sede no válida: ${campuses.invalid.join(', ')}.`;
  else if (campuses.values.length > MAX_CAMPUSES) result.error = `Indica a lo sumo ${MAX_CAMPUSES} sedes.`;
  else result.campuses = campuses.values;
  if (mode === FILTER_MODES.SHIFT) {
    const shifts = parseFilterList(shiftsText);
    if (shifts.invalid.length > 0) result.error ??= `Jornada no válida: ${shifts.invalid.join(', ')}.`;
    else if (shifts.values.length > MAX_SHIFTS) result.error ??= `Indica a lo sumo ${MAX_SHIFTS} jornadas.`;
    else if (shifts.values.length === 0) result.error ??= 'Escribe al menos una jornada o elige "Sin filtro".';
    else result.shifts = shifts.values;
  } else if (mode === FILTER_MODES.ALLOWED) {
    const allowed = cellsToWindows(allowedCells ?? new Set());
    if (allowed.length === 0) result.error ??= 'Marca al menos una hora en que puedas asistir o elige "Sin filtro".';
    else if (tooManyWindows(allowed)) result.error ??= 'Marcaste demasiadas ventanas separadas; agrúpalas o quita algunas.';
    else result.allowed = allowed;
  }
  return result;
}

/** `true` si la solicitud lleva algún filtro estricto. */
export const hasFilters = ({ shifts, campuses, allowed, freeDays, maxDailyMinutes, minCredits }) =>
  (shifts?.length ?? 0) > 0 || (campuses?.length ?? 0) > 0 || (allowed?.length ?? 0) > 0
  || (freeDays?.length ?? 0) > 0 || (maxDailyMinutes ?? 0) > 0 || (minCredits ?? 0) > 0;

const MAX_DAILY_MINUTES = 24 * 60;
const MAX_MIN_CREDITS = 500;

/**
 * Días libres, máximo de horas de clase por día y mínimo de créditos de la pantalla a los campos de la solicitud
 * (`free_days`, `max_daily_minutes`, `min_credits`). `freeDays` son las claves de día marcadas; las horas se
 * escriben en entero o decimal ("4", "4,5") y se envían en minutos. Un campo vacío = sin ese filtro. Devuelve
 * { freeDays, maxDailyMinutes, minCredits, error }; `error` es un texto para el estudiante o null.
 */
export function extraFiltersFrom({ freeDays, maxDailyHoursText, minCreditsText }) {
  const result = { freeDays: [], maxDailyMinutes: 0, minCredits: 0, error: null };
  const days = [...new Set(freeDays ?? [])];
  if (days.some((day) => !dayByKey.has(day))) result.error = 'Día libre no válido.';
  else result.freeDays = DAYS.map((d) => d.key).filter((key) => days.includes(key));
  const hoursText = String(maxDailyHoursText ?? '').trim().replace(',', '.');
  if (hoursText) {
    const hours = /^\d+(\.\d+)?$/.test(hoursText) ? Number(hoursText) : NaN;
    const minutes = Math.round(hours * 60);
    if (!(minutes >= 1 && minutes <= MAX_DAILY_MINUTES)) {
      result.error ??= 'Las horas de clase por día deben ser un número mayor que 0 y de hasta 24 (por ejemplo 6 o 4,5).';
    } else result.maxDailyMinutes = minutes;
  }
  const creditsText = String(minCreditsText ?? '').trim();
  if (creditsText) {
    const credits = /^\d+$/.test(creditsText) ? Number(creditsText) : NaN;
    if (!(credits >= 1 && credits <= MAX_MIN_CREDITS)) {
      result.error ??= `Los créditos mínimos deben ser un entero entre 1 y ${MAX_MIN_CREDITS}.`;
    } else result.minCredits = credits;
  }
  return result;
}

// Criterios para ordenar las combinaciones (ADR 0006)

/** Los criterios que entiende el motor (`criteria` en la solicitud), con el texto para elegirlos. */
export const CRITERIA = [
  { key: 'days', label: 'Menos días con clase' },
  { key: 'gaps', label: 'Menos huecos entre clases' },
  { key: 'seats', label: 'Más cupo disponible' },
  { key: 'campus_changes', label: 'Menos cambios de sede' },
  { key: 'avoid', label: 'Menos clases en las franjas a evitar' },
];
export const MAX_CRITERIA = CRITERIA.length;
const criterionLabel = new Map(CRITERIA.map((c) => [c.key, c.label]));

/**
 * Lo elegido en los selectores "1.º, 2.º, ..." (un criterio por selector; '' = ninguno) a la lista
 * `criteria` de la solicitud, en ese orden. Los selectores vacíos se ignoran. Devuelve
 * { criteria, error }; `error` es un texto para el estudiante (criterio repetido o desconocido) o null.
 */
export function criteriaFrom(values) {
  const criteria = [];
  for (const raw of values ?? []) {
    const key = String(raw ?? '').trim();
    if (!key) continue;
    if (!criterionLabel.has(key)) return { criteria: [], error: `Criterio desconocido: ${key}.` };
    if (criteria.includes(key)) {
      return { criteria: [], error: `No repitas "${criterionLabel.get(key)}": cada criterio se elige una sola vez.` };
    }
    criteria.push(key);
  }
  return { criteria, error: null };
}

const plural = (n, one, many) => `${n} ${n === 1 ? one : many}`;

/**
 * Los valores de una combinación en los criterios que pidió el estudiante (`scores`, en el orden
 * pedido) como frases cortas: "2 días con clase · sin huecos · cupo mínimo 5". Vacío si no pidió ninguno.
 */
export function scoresText(scores) {
  const parts = [];
  for (const [key, value] of Object.entries(scores ?? {})) {
    switch (key) {
      case 'days': parts.push(`${plural(value, 'día', 'días')} con clase`); break;
      case 'gaps': parts.push(value === 0 ? 'sin huecos entre clases' : `${value} min de huecos entre clases`); break;
      case 'seats': parts.push(`cupo mínimo ${value}`); break;
      case 'campus_changes': parts.push(value === 0 ? 'sin cambios de sede' : plural(value, 'cambio de sede', 'cambios de sede')); break;
      case 'avoid': parts.push(`franjas a evitar: ${value}`); break;
      default: parts.push(`${key}: ${value}`);
    }
  }
  return parts.join(' · ');
}

// Solicitudes

/**
 * Cuerpo de /combinations. Con token, el estudiante y los cursos salen del token firmado: no se
 * envían. Sin token (SCHED_AUTH=none) van en el cuerpo. `criteria` solo se envía si el estudiante
 * eligió alguno: sin él el motor ordena únicamente por las franjas a evitar.
 */
export function buildCombinationsRequest({
  studentId, courses, avoid, withToken, shifts, campuses, allowed, criteria, freeDays, maxDailyMinutes, minCredits,
}) {
  const body = {};
  if (!withToken) {
    body.student_id = studentId;
    body.eligible_courses = courses;
  }
  if (avoid && avoid.length > 0) body.avoid = avoid;
  if (shifts && shifts.length > 0) body.shifts = shifts;
  if (campuses && campuses.length > 0) body.campuses = campuses;
  if (allowed && allowed.length > 0) body.allowed = allowed;
  if (freeDays && freeDays.length > 0) body.free_days = freeDays;
  if (maxDailyMinutes > 0) body.max_daily_minutes = maxDailyMinutes;
  if (minCredits > 0) body.min_credits = minCredits;
  if (criteria && criteria.length > 0) body.criteria = criteria;
  return body;
}

/** `selection` es { curso: grupo }; `enrolled`, lista de grupos que deben estar en `selection`. */
export function buildAlternativesRequest({
  studentId, courses, avoid, withToken, selection, enrolled, shifts, campuses, allowed, criteria,
  freeDays, maxDailyMinutes, minCredits,
}) {
  const body = buildCombinationsRequest({
    studentId, courses, avoid, withToken, shifts, campuses, allowed, criteria, freeDays, maxDailyMinutes, minCredits,
  });
  body.selection = { ...selection };
  const chosen = new Set(Object.values(selection));
  const kept = (enrolled ?? []).filter((section) => chosen.has(section));
  if (kept.length > 0) body.enrolled = kept;
  return body;
}

/** Selección { curso: grupo } a partir de las secciones de una combinación o alternativa. */
export function selectionFrom(sections) {
  return Object.fromEntries(sections.map((s) => [s.course_id, s.section_id]));
}

// Token

function base64UrlToText(segment) {
  const base64 = segment.replace(/-/g, '+').replace(/_/g, '/');
  const padded = base64 + '='.repeat((4 - (base64.length % 4)) % 4);
  const binary = atob(padded);
  const bytes = Uint8Array.from(binary, (c) => c.charCodeAt(0));
  return new TextDecoder().decode(bytes);
}

/**
 * Decodifica el payload SOLO para mostrarlo. No verifica la firma ni se debe confiar en él: el
 * servidor es quien valida el token.
 */
export function decodeTokenPayload(token, nowSeconds = Date.now() / 1000) {
  try {
    const parts = String(token).trim().split('.');
    if (parts.length !== 3) return { ok: false };
    const payload = JSON.parse(base64UrlToText(parts[1]));
    if (payload === null || typeof payload !== 'object') return { ok: false };
    const courses = Array.isArray(payload.courses) ? payload.courses.filter((c) => typeof c === 'string') : [];
    const exp = typeof payload.exp === 'number' ? payload.exp : null;
    return {
      ok: true,
      studentId: typeof payload.sub === 'string' ? payload.sub : '',
      courses,
      exp,
      expired: exp !== null && exp < nowSeconds,
    };
  } catch {
    return { ok: false };
  }
}

// Texto para el estudiante

const courseOf = (change) => change.course;

/** Explicación en lenguaje natural de un cambio de /alternatives según su `reason`. */
export function reasonText(change) {
  const course = courseOf(change);
  switch (change.reason) {
    case 'no_seats':
      return `${course}: el grupo ${change.from} se quedó sin cupo; te proponemos el ${change.to}.`;
    case 'clash':
      return `${course}: el grupo ${change.from} se cruza con otro de tu selección; te proponemos el ${change.to}.`;
    case 'filtered':
      return `${course}: el grupo ${change.from} no cumple los filtros que elegiste; te proponemos el ${change.to}.`;
    case 'rearranged':
      return `${course}: cambia del ${change.from} al ${change.to} para acomodar los demás cambios (el ${change.from} seguía siendo válido).`;
    case 'not_selected':
      return `${course}: aún no tenías grupo; te proponemos el ${change.to}.`;
    default:
      return `${course}: cambia ${change.from ?? 'sin grupo'} por ${change.to}.`;
  }
}

/** Jornada y sede de un grupo en una frase corta ("Jornada: noche · Sede: Sede Norte"); vacía si no hay. */
export function sectionExtraText(section) {
  const parts = [];
  if (section.shift) parts.push(`Jornada: ${section.shift}`);
  if (section.campus) parts.push(`Sede: ${section.campus}`);
  return parts.join(' · ');
}

/** Aviso cuando algún curso se quedó sin ningún grupo; null si todos tienen opciones. */
export function noOptionsText(courses, filtersActive) {
  if (!courses || courses.length === 0) return null;
  const list = courses.join(', ');
  return filtersActive
    ? `Con los filtros elegidos, estas asignaturas no tienen ningún grupo disponible: ${list}. Prueba con otros filtros o quítalos.`
    : `Estas asignaturas no tienen ningún grupo con cupo disponible: ${list}.`;
}

/**
 * Por qué la respuesta está vacía cuando el motor lo dice (`empty_reason`); null si no hay motivo.
 * `min_credits_not_met`: los cursos pedidos no suman el mínimo de créditos que se exigió.
 */
export function emptyReasonText(reason, totalCredits, minCredits) {
  if (reason !== 'min_credits_not_met') return null;
  const found = Number.isInteger(totalCredits) ? `suman ${totalCredits}` : 'no alcanzan';
  const wanted = minCredits > 0 ? ` y pediste al menos ${minCredits}` : '';
  return `Las asignaturas que pediste ${found} créditos${wanted}. Agrega asignaturas o baja el mínimo de créditos.`;
}

export function creditsText(totalCredits, maxCredits) {
  return maxCredits > 0
    ? `Créditos: ${totalCredits} de ${maxCredits}`
    : `Créditos: ${totalCredits} (el periodo no tiene tope)`;
}

/** Conflictos de la selección en frases. */
export function conflictsText(conflicts) {
  const lines = [];
  for (const item of conflicts?.without_seats ?? []) {
    lines.push(`Sin cupo: el grupo ${item.section} de ${item.course}.`);
  }
  for (const pair of conflicts?.clashes ?? []) {
    lines.push(`Cruce de horario entre ${pair.first} y ${pair.second}.`);
  }
  return lines;
}

/**
 * Mensaje claro para una respuesta que no fue 200. `body` es el texto crudo (el 503 puede no ser
 * JSON). Devuelve { title, detail }.
 */
export function errorMessage({ status, body }) {
  let json = null;
  try {
    json = JSON.parse(body);
  } catch {
    json = null;
  }
  switch (status) {
    case 401:
      return { title: 'No autorizado', detail: 'El token falta, es inválido o venció. Pega un token nuevo e inténtalo otra vez.' };
    case 400:
      return { title: 'Solicitud no válida', detail: json?.message ?? 'Revisa las asignaturas, los filtros y las franjas elegidas.' };
    case 413:
      return { title: 'Solicitud demasiado grande', detail: 'Reduce las asignaturas, los filtros o las franjas elegidas.' };
    case 422:
      return {
        title: 'Demasiados créditos',
        detail:
          json?.error === 'credit_limit_exceeded'
            ? `Las asignaturas suman ${json.total_credits} créditos y el tope del periodo es ${json.max_credits}. Quita alguna asignatura.`
            : 'Las asignaturas superan el tope de créditos del periodo.',
      };
    case 503:
      return { title: 'Asistente no disponible', detail: 'El catálogo aún no está cargado o un servicio del motor no responde. Inténtalo en un momento.' };
    default:
      return { title: 'Error inesperado', detail: `El asistente respondió con el código ${status}.` };
  }
}

// Red

/** Id para `X-Request-Id`: letras, dígitos y guiones (UUID). */
export function newRequestId(cryptoImpl = globalThis.crypto) {
  return cryptoImpl.randomUUID();
}

/** `?timeout=1200` -> 1200 ms; si falta o no es un entero entre 1 y 60000, el valor por defecto. */
export function timeoutFromQuery(search, fallback = DEFAULT_TIMEOUT_MS) {
  const raw = new URLSearchParams(search).get('timeout');
  if (raw === null || !/^\d+$/.test(raw)) return fallback;
  const value = Number(raw);
  return value >= 1 && value <= 60000 ? value : fallback;
}

/**
 * Una llamada JSON con tiempo máximo (E5). Nunca lanza: devuelve
 * { kind: 'ok', data, requestId } | { kind: 'http', status, body, requestId } | { kind: 'timeout' | 'network', requestId }.
 * El plazo cubre también la lectura del cuerpo.
 */
export async function callEngine({ fetchImpl, url, token, body, timeoutMs, requestId, timers = globalThis }) {
  const controller = new AbortController();
  let timedOut = false;
  const timer = timers.setTimeout(() => {
    timedOut = true;
    controller.abort();
  }, timeoutMs);
  const headers = { 'Content-Type': 'application/json', 'X-Request-Id': requestId };
  if (token) headers.Authorization = `Bearer ${token}`;
  try {
    const response = await fetchImpl(url, { method: 'POST', headers, body: JSON.stringify(body), signal: controller.signal });
    const text = await response.text();
    const id = response.headers?.get?.('X-Request-Id') || requestId;
    if (response.ok) return { kind: 'ok', data: JSON.parse(text), requestId: id };
    return { kind: 'http', status: response.status, body: text, requestId: id };
  } catch {
    return { kind: timedOut ? 'timeout' : 'network', requestId };
  } finally {
    timers.clearTimeout(timer);
  }
}

// Presentación

/** Índice de color estable por asignatura (orden alfabético dentro de la lista dada). */
export function courseColors(courseIds, paletteSize = 8) {
  const sorted = [...new Set(courseIds)].sort();
  return new Map(sorted.map((id, i) => [id, i % paletteSize]));
}
