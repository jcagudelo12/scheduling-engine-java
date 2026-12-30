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

/** Texto de un grupo sin franjas (por ejemplo, virtual asincrónico). */
export const NO_SCHEDULE_TEXT = 'sin horario fijo';

/** "Lun 06:00–08:00, Mié 06:00–08:00"; sin franjas, {@link NO_SCHEDULE_TEXT}. */
export function slotsText(slots) {
  if (slots.length === 0) return NO_SCHEDULE_TEXT;
  return slots
    .map((s) => `${dayByKey.get(s.day)?.short ?? s.day} ${minutesToHHMM(s.start_minute)}–${minutesToHHMM(s.end_minute)}`)
    .join(', ');
}

/** "2027-02-01" -> "01/02/2027". */
const dayMonthYear = (iso) => String(iso).split('-').reverse().join('/');

/** "del 01/02/2027 al 07/03/2027" si el grupo no dura todo el periodo; vacío si no trae fechas. */
export function datesText(section) {
  if (!section.start_date || !section.end_date) return '';
  return `del ${dayMonthYear(section.start_date)} al ${dayMonthYear(section.end_date)}`;
}

/**
 * Los bloques del calendario: { course, day, start, end, lane, lanes }, en el orden de los grupos. Las clases de un
 * mismo día que comparten hora (grupos con fechas distintas) se reparten en carriles para que se vean todas;
 * sin solapamientos, `lanes` es 1.
 */
export function calendarBlocks(sections) {
  const blocks = sections.flatMap((section) => section.slots
    .filter((slot) => dayByKey.has(slot.day)) // el domingo no se dibuja
    .map((slot) => ({
      course: section.course_id, day: slot.day, start: slot.start_minute, end: slot.end_minute, lane: 0, lanes: 1,
    })));
  for (const day of DAYS) {
    let cluster = [];
    let laneEnds = [];
    const close = () => {
      for (const block of cluster) block.lanes = laneEnds.length;
      cluster = [];
      laneEnds = [];
    };
    for (const block of blocks.filter((b) => b.day === day.key).sort((a, b) => a.start - b.start)) {
      if (laneEnds.every((end) => end <= block.start)) close();
      const free = laneEnds.findIndex((end) => end <= block.start);
      block.lane = free < 0 ? laneEnds.length : free;
      laneEnds[block.lane] = block.end;
      cluster.push(block);
    }
    close();
  }
  return blocks;
}

/** Aviso bajo el calendario con las asignaturas cuyo grupo no se pinta por no tener franjas; null si no hay. */
export function calendarNote(sections) {
  const courses = sections.filter((s) => s.slots.length === 0).map((s) => s.course_id);
  return courses.length === 0 ? null : `No se pinta en el calendario (${NO_SCHEDULE_TEXT}): ${courses.join(', ')}.`;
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

// Materias que se pueden quitar (ADR 0020)

/**
 * "FIS101, QUI101" (de la que quitarías primero a la que quitarías al final) -> { dropOrder, error }. Cada código debe
 * estar entre las asignaturas pedidas (`courses`); `error` es un texto para el estudiante o null. Vacío = ninguna.
 */
export function dropOrderFrom(text, courses) {
  const { courses: dropOrder, invalid } = parseCourses(text);
  if (invalid.length > 0) {
    return { dropOrder: [], error: `Códigos no válidos en las materias que puedes quitar: ${invalid.join(', ')}.` };
  }
  const unknown = dropOrder.filter((course) => !courses.includes(course));
  if (unknown.length > 0) {
    return {
      dropOrder: [],
      error: `Solo puedes marcar como quitables materias que pediste; no están en tu lista: ${unknown.join(', ')}.`,
    };
  }
  return { dropOrder, error: null };
}

/** Aviso cuando el motor quitó materias (`dropped_courses`) para armar el horario; null si no quitó ninguna. */
export function droppedText(dropped) {
  if (!Array.isArray(dropped) || dropped.length === 0) return null;
  return `Se quitó: ${dropped.join(', ')}. No cabían todas sin cruces; se conservó lo más importante para ti.`;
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
 * eligió alguno: sin él el motor ordena únicamente por las franjas a evitar. `drop_order` (materias que se pueden
 * quitar, de la menos a la más importante) solo si marcó alguna.
 */
export function buildCombinationsRequest({
  studentId, courses, avoid, withToken, shifts, campuses, allowed, criteria, freeDays, maxDailyMinutes, minCredits,
  dropOrder,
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
  if (dropOrder && dropOrder.length > 0) body.drop_order = dropOrder;
  return body;
}

/**
 * `selection` es { curso: grupo }; `enrolled`, lista de grupos que deben estar en `selection`. `dropOrder` como en
 * /combinations, pero sin las materias cuyo grupo ya está inscrito: esas no se pueden quitar (el servidor respondería 400).
 */
export function buildAlternativesRequest({
  studentId, courses, avoid, withToken, selection, enrolled, shifts, campuses, allowed, criteria,
  freeDays, maxDailyMinutes, minCredits, dropOrder,
}) {
  const chosen = new Set(Object.values(selection));
  const kept = (enrolled ?? []).filter((section) => chosen.has(section));
  const body = buildCombinationsRequest({
    studentId, courses, avoid, withToken, shifts, campuses, allowed, criteria, freeDays, maxDailyMinutes, minCredits,
    dropOrder: (dropOrder ?? []).filter((course) => !kept.includes(selection[course])),
  });
  body.selection = { ...selection };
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

/** Jornada, sede y fechas de un grupo en una frase corta ("Jornada: noche · Sede: Sede Norte"); vacía si no hay. */
export function sectionExtraText(section) {
  const parts = [];
  if (section.shift) parts.push(`Jornada: ${section.shift}`);
  if (section.campus) parts.push(`Sede: ${section.campus}`);
  const dates = datesText(section);
  if (dates) parts.push(`Fechas: ${dates}`);
  return parts.join(' · ');
}

/**
 * El cupo que el motor informa de un grupo (`seats_left`, `almost_full`) en una frase corta: "quedan 9 cupos",
 * "casi lleno: queda 1 cupo". Vacía si el motor no lo informó (por ejemplo, un grupo en el que ya estás inscrito).
 */
export function seatsText(section) {
  const left = section.seats_left;
  if (!Number.isInteger(left)) return '';
  const seats = left === 1 ? 'queda 1 cupo' : `quedan ${left} cupos`;
  return section.almost_full ? `casi lleno: ${seats}` : seats;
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
    : `Créditos: ${totalCredits} (no tienes tope)`;
}

/** El motor describe cada grupo de un cruce como { course, section }; se acepta también un texto suelto. */
const choiceName = (choice) => (choice !== null && typeof choice === 'object' ? choice.section : choice);

/** Conflictos de la selección en frases. */
export function conflictsText(conflicts) {
  const lines = [];
  for (const item of conflicts?.without_seats ?? []) {
    lines.push(`Sin cupo: el grupo ${item.section} de ${item.course}.`);
  }
  for (const pair of conflicts?.clashes ?? []) {
    lines.push(`Cruce de horario entre ${choiceName(pair.first)} y ${choiceName(pair.second)}.`);
  }
  return lines;
}

/**
 * Mensaje claro para una respuesta que no fue 200. `body` es el texto crudo (el 503 puede no ser
 * JSON). Devuelve { title, detail }.
 */
export function errorMessage({ status, body }, { universityLogin = false } = {}) {
  let json = null;
  try {
    json = JSON.parse(body);
  } catch {
    json = null;
  }
  switch (status) {
    case 401:
      return universityLogin
        ? { title: 'Tu sesión venció', detail: 'La sesión de la universidad dura 10 minutos. Vuelve a entrar con tu código y tu clave.' }
        : { title: 'No autorizado', detail: 'El token falta, es inválido o venció. Pega un token nuevo e inténtalo otra vez.' };
    case 400:
      return { title: 'Solicitud no válida', detail: json?.message ?? 'Revisa las asignaturas, los filtros y las franjas elegidas.' };
    case 413:
      return { title: 'Solicitud demasiado grande', detail: 'Reduce las asignaturas, los filtros o las franjas elegidas.' };
    case 422:
      return {
        title: 'Demasiados créditos',
        detail:
          json?.error === 'credit_limit_exceeded'
            ? `Las asignaturas suman ${json.total_credits} créditos y tu tope es ${json.max_credits}. Quita alguna asignatura.`
            : 'Las asignaturas superan tu tope de créditos.',
      };
    case 503:
      return { title: 'Asistente no disponible', detail: 'El catálogo aún no está cargado o un servicio del motor no responde. Inténtalo en un momento.' };
    default:
      return { title: 'Error inesperado', detail: `El asistente respondió con el código ${status}.` };
  }
}

// Universidad: inicio de sesión e inscripción (la universidad es la dueña de los datos; el motor solo sugiere)

/** Ruta de la universidad en el mismo origen que esta página (Traefik la publica, ver university/docker-compose.motor.yml). */
export const UNIVERSITY_BASE = '/universidad';
/** Cuánto esperar a la universidad (el login verifica una clave con bcrypt y la inscripción bloquea filas). */
export const UNIVERSITY_TIMEOUT_MS = 10000;

/** Cuerpo de POST /auth/login, o { error } si falta algo. No recorta la clave: se envía tal como se escribió. */
export function buildLoginRequest({ code, password }) {
  const codigo = String(code ?? '').trim();
  if (!codigo) return { error: 'Escribe tu código de estudiante.' };
  if (!password) return { error: 'Escribe tu clave.' };
  return { body: { codigo, clave: password } };
}

/** Mensaje para una respuesta de login que no fue 200. Nunca revela si el código existe. */
export function loginErrorMessage({ status }) {
  switch (status) {
    case 401:
      return { title: 'No pudimos iniciar tu sesión', detail: 'El código o la clave no son correctos.' };
    case 429:
      return { title: 'Demasiados intentos', detail: 'Espera unos segundos antes de volver a intentarlo.' };
    case 502:
    case 503:
    case 504:
      return { title: 'La universidad no responde', detail: 'Inténtalo de nuevo en un momento.' };
    default:
      return { title: 'No se pudo iniciar la sesión', detail: `La universidad respondió con el código ${status}.` };
  }
}

/** Datos del estudiante que devuelve el login, en una frase ("Ana Pérez · ingenieria-de-sistemas · semestre 3"). */
export function studentText(student) {
  if (!student || typeof student !== 'object') return '';
  const parts = [];
  if (typeof student.nombre === 'string' && student.nombre) parts.push(student.nombre);
  else if (typeof student.codigo === 'string') parts.push(student.codigo);
  if (typeof student.programa === 'string' && student.programa) parts.push(student.programa);
  if (Number.isInteger(student.semestre)) parts.push(`semestre ${student.semestre}`);
  return parts.join(' · ');
}

/** "Tu sesión vence en 9 min" / "...en menos de 1 min" / "ya venció", a partir del `exp` del token (segundos). */
export function sessionText(expSeconds, nowSeconds = Date.now() / 1000) {
  if (typeof expSeconds !== 'number') return '';
  const left = Math.floor(expSeconds - nowSeconds);
  if (left <= 0) return 'Tu sesión ya venció: vuelve a entrar.';
  if (left < 60) return 'Tu sesión vence en menos de 1 min.';
  return `Tu sesión vence en ${Math.floor(left / 60)} min.`;
}

/**
 * Cuerpo de POST /inscripciones/lote con los grupos de la selección. Los que ya están marcados como inscritos no se
 * piden otra vez (la universidad respondería "ya estás inscrito"). { error } si no queda ninguno.
 */
export function buildEnrollRequest(selection, enrolled) {
  const done = new Set(enrolled ?? []);
  const groups = Object.values(selection ?? {}).filter((section) => !done.has(section));
  if (Object.keys(selection ?? {}).length === 0) return { error: 'Primero elige una combinación.' };
  if (groups.length === 0) return { error: 'Ya estás inscrito en todos los grupos de esta selección.' };
  return { body: { grupos: [...groups].sort() }, groups };
}

/**
 * Mensaje claro para un fallo de POST /inscripciones/lote. La universidad responde `detail` (en español), `codigo` (el
 * motivo) y `grupo` (cuál falló); el lote es todo o nada, así que siempre se dice que no se inscribió nada.
 * Devuelve { title, detail, soldOutSection } (`soldOutSection`: el grupo que se quedó sin cupo, para pedir alternativas).
 */
export function enrollmentErrorMessage({ status, body }) {
  let json = null;
  try {
    json = JSON.parse(body);
  } catch {
    json = null;
  }
  const group = typeof json?.grupo === 'string' ? json.grupo : null;
  const withGroup = (text) => (group ? `${text} (grupo ${group})` : text);
  switch (json?.codigo) {
    case 'sin_cupo':
      return {
        title: 'Un grupo se quedó sin cupo',
        detail: `El grupo ${group ?? ''} se llenó entre la sugerencia y tu inscripción. No se inscribió ninguno de los grupos; `
          + 'pide alternativas para armar otra combinación.',
        soldOutSection: group,
      };
    case 'choque_de_horario':
      return { title: 'Choque de horario', detail: `${withGroup('Un grupo se cruza con otro en el que ya estás inscrito')}. No se inscribió ninguno.`, soldOutSection: null };
    case 'tope_de_creditos':
      return { title: 'Superarías el tope de créditos', detail: `${json.detail ?? 'Los créditos superan tu tope.'}`, soldOutSection: null };
    case 'ya_inscrito':
    case 'otro_grupo_de_la_asignatura':
      return { title: 'Ya tienes esa asignatura', detail: `${json.detail ?? 'Ya estás inscrito en esa asignatura.'}`, soldOutSection: null };
    case 'no_habilitada':
      return { title: 'Asignatura no habilitada', detail: `${withGroup('Esa asignatura no es de tu programa y semestre')}. No se inscribió ninguno.`, soldOutSection: null };
  }
  switch (status) {
    case 401:
      return { title: 'Tu sesión venció', detail: 'La sesión de la universidad dura 10 minutos. Vuelve a entrar y repite la inscripción.', soldOutSection: null };
    case 429:
      return { title: 'Demasiadas solicitudes', detail: 'Espera unos segundos e inténtalo de nuevo.', soldOutSection: null };
    case 502:
    case 503:
    case 504:
      return { title: 'La universidad no responde', detail: 'No se inscribió nada. Inténtalo de nuevo en un momento.', soldOutSection: null };
    default:
      return {
        title: 'No se pudo inscribir',
        detail: typeof json?.detail === 'string' ? json.detail : `La universidad respondió con el código ${status}. No se inscribió ningún grupo.`,
        soldOutSection: null,
      };
  }
}

/** "Quedaste inscrito en 3 grupos (9 créditos)." a partir de la respuesta 201 del lote. */
export function enrollmentSuccessText(data) {
  const n = Array.isArray(data?.inscritas) ? data.inscritas.length : 0;
  const credits = Number.isInteger(data?.creditos) ? ` (${data.creditos} créditos en total este periodo)` : '';
  return `Quedaste inscrito en ${n} ${n === 1 ? 'grupo' : 'grupos'}${credits}.`;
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
