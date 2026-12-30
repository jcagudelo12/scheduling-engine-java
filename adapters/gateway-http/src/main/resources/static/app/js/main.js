// Cliente de demostración del motor de horarios. Solo DOM y red del navegador; la lógica pura
// (solicitudes, textos, token, tiempo máximo) está en logic.js y se prueba con `node --test`.
import {
  DAYS, START_HOUR, END_HOUR, TIMEOUT_MESSAGE, CRITERIA, MAX_CRITERIA, criteriaFrom, scoresText, seatsText,
  FILTER_MODES, buildAlternativesRequest, buildCombinationsRequest, callEngine, cellKey, cellsToWindows,
  conflictsText, courseColors, creditsText, decodeTokenPayload, dropOrderFrom, droppedText, emptyReasonText, errorMessage, extraFiltersFrom, filtersFrom, hasFilters,
  minutesToHHMM, newRequestId, noOptionsText, parseCourses, reasonText, sectionExtraText, selectionFrom,
  slotsText, timeoutFromQuery, tooManyWindows, calendarNote, calendarBlocks,
  UNIVERSITY_BASE, UNIVERSITY_TIMEOUT_MS, buildEnrollRequest, buildLoginRequest, enrollmentErrorMessage,
  enrollmentSuccessText, loginErrorMessage, sessionText, studentText,
} from './logic.js';

const TOKEN_KEY = 'sched.token'; // solo sessionStorage: nunca localStorage
const timeoutMs = timeoutFromQuery(location.search);
const $ = (id) => document.getElementById(id);

const state = {
  token: '',
  tokenInfo: null,
  university: null, // { student } si el token viene de iniciar sesión en la universidad; solo en memoria
  enrolling: false,
  cells: new Set(), // franjas a evitar
  allowedCells: new Set(), // franjas en que puede asistir (filtro estricto)
  selection: {}, // { curso: grupo }
  sectionsById: new Map(), // grupo -> sección (con franjas), de la última combinación o alternativa elegida
  enrolled: new Set(),
  alerted: new Set(),
  catalogSeq: 0,
  colors: new Map(),
  generation: { combinations: 0, alternatives: 0 }, // descarta respuestas de llamadas anteriores
};

function el(tag, { text, cls, attrs } = {}, ...children) {
  const node = document.createElement(tag);
  if (text !== undefined) node.textContent = text;
  if (cls) node.className = cls;
  for (const [k, v] of Object.entries(attrs ?? {})) node.setAttribute(k, v);
  for (const child of children) node.append(child);
  return node;
}

// Aviso general (E5 y errores de red): no bloquea la página.
function showNotice(message, kind = 'warn') {
  const box = $('aviso');
  box.className = `notice notice-${kind}`;
  box.textContent = message;
  box.hidden = false;
}
function clearNotice() {
  $('aviso').hidden = true;
  $('aviso').textContent = '';
}

// Token

function loadToken() {
  state.token = sessionStorage.getItem(TOKEN_KEY) ?? '';
  applyToken();
}

function applyToken() {
  const withToken = state.token !== '';
  state.tokenInfo = withToken ? decodeTokenPayload(state.token) : null;
  // El token de la universidad no se muestra ni se guarda: vive solo en state.token.
  $('token').value = state.university ? '' : state.token;
  $('modo-con-token').hidden = !withToken;
  $('modo-sin-token').hidden = withToken;
  const status = $('estado-token');
  if (!withToken) {
    status.textContent = 'Sin token: el estudiante y las asignaturas se envían en la solicitud (solo desarrollo).';
    return;
  }
  const info = state.tokenInfo;
  if (!info.ok) {
    status.textContent = 'No pude leer el contenido del token; igual se enviará y el motor decidirá si es válido.';
    $('token-estudiante').textContent = '(desconocido)';
    $('token-asignaturas').replaceChildren();
    return;
  }
  status.textContent = info.expired
    ? 'El token ya venció: el motor lo rechazará. Pega uno nuevo.'
    : state.university ? 'Entraste con tu cuenta de la universidad.' : 'Token cargado (guardado solo en esta pestaña).';
  $('token-estudiante').textContent = info.studentId || '(sin identificador)';
  $('token-asignaturas').replaceChildren(...info.courses.map((c) => el('li', { text: c })));
}

$('usar-token').addEventListener('click', () => {
  state.university = null;
  renderSession();
  const value = $('token').value.trim();
  if (value) sessionStorage.setItem(TOKEN_KEY, value);
  else sessionStorage.removeItem(TOKEN_KEY);
  state.token = value;
  applyToken();
});
$('olvidar-token').addEventListener('click', () => {
  state.university = null;
  renderSession();
  sessionStorage.removeItem(TOKEN_KEY);
  state.token = '';
  applyToken();
});

// Sesión de la universidad: el estudiante entra con su código y su clave; la universidad (que firma con la llave que el
// motor ya reconoce) le da un token de 10 minutos. Mismo origen (Traefik): sin CORS. La clave se borra del campo en cuanto
// se envía y nunca se guarda; el token queda solo en state.token (memoria, no sessionStorage).

async function universityAvailable() {
  try {
    const response = await fetch(`${UNIVERSITY_BASE}/salud`, { cache: 'no-store' });
    return response.ok;
  } catch {
    return false;
  }
}

function renderSession() {
  const open = state.university !== null;
  $('sesion-cerrada').hidden = open;
  $('sesion-abierta').hidden = !open;
  $('inscripcion-universidad').hidden = !open || $('seccion-seleccion').hidden;
  if (open) {
    $('sesion-estudiante').textContent = studentText(state.university.student);
    $('sesion-vigencia').textContent = sessionText(state.tokenInfo?.exp);
  }
}

/** La sesión terminó (vencida o cerrada): se olvida el token y se pide entrar de nuevo. */
function endSession(message) {
  state.university = null;
  state.token = '';
  applyToken();
  renderSession();
  $('resultado-login').replaceChildren(message ? el('div', { cls: 'notice notice-warn' }, el('p', { text: message })) : '');
}

async function login(event) {
  event.preventDefault();
  const request = buildLoginRequest({ code: $('codigo-universidad').value, password: $('clave-universidad').value });
  const box = $('resultado-login');
  if (request.error) return void box.replaceChildren(el('div', { cls: 'notice notice-error' }, el('p', { text: request.error })));
  const button = $('entrar');
  button.disabled = true;
  box.replaceChildren();
  const result = await callEngine({
    fetchImpl: (url, init) => fetch(url, init),
    url: `${UNIVERSITY_BASE}/auth/login`,
    body: request.body,
    timeoutMs: UNIVERSITY_TIMEOUT_MS,
    requestId: newRequestId(),
  });
  button.disabled = false;
  $('clave-universidad').value = '';
  if (result.kind !== 'ok') {
    const { title, detail } = result.kind === 'http'
      ? loginErrorMessage(result)
      : { title: 'La universidad no responde', detail: 'Revisa tu conexión e inténtalo de nuevo.' };
    return void box.replaceChildren(el('div', { cls: 'notice notice-error' }, el('p', {}, el('strong', { text: title })), el('p', { text: detail })));
  }
  sessionStorage.removeItem(TOKEN_KEY); // un token pegado antes ya no es el que vale
  state.token = String(result.data.token ?? '');
  state.university = { student: result.data.estudiante ?? null };
  state.selection = {};
  state.sectionsById = new Map();
  state.enrolled = new Set();
  state.alerted = new Set();
  $('seccion-seleccion').hidden = true;
  $('codigo-universidad').value = '';
  applyToken();
  renderSession();
  clearNotice();
}

$('form-login').addEventListener('submit', login);
$('salir').addEventListener('click', () => endSession(null));
// La sesión dura 10 minutos: se muestra cuánto queda y se cierra sola al vencer.
setInterval(() => {
  if (!state.university) return;
  if (state.tokenInfo?.ok && state.tokenInfo.exp !== null && state.tokenInfo.exp * 1000 <= Date.now()) {
    return endSession('Tu sesión venció. Vuelve a entrar con tu código y tu clave.');
  }
  $('sesion-vigencia').textContent = sessionText(state.tokenInfo?.exp);
}, 15000);

/** Estudiante y asignaturas según el modo; null y un aviso si falta algo. */
function identity() {
  if (state.token) {
    return { studentId: state.tokenInfo?.studentId ?? '', courses: state.tokenInfo?.courses ?? [], withToken: true };
  }
  const studentId = $('estudiante').value.trim();
  const { courses, invalid } = parseCourses($('asignaturas').value);
  if (!studentId) return fail('Indica el identificador del estudiante.');
  if (invalid.length > 0) return fail(`Códigos no válidos: ${invalid.join(', ')}. Usa letras, dígitos, punto, guion o guion bajo.`);
  if (courses.length === 0) return fail('Indica al menos una asignatura.');
  return { studentId, courses, withToken: false };
}

function fail(message) {
  showNotice(message, 'error');
  return null;
}

// Grillas de horas (franjas a evitar y franjas permitidas): mismo código, distinto conjunto de celdas

/**
 * Construye y conecta una grilla de horas en el elemento `gridId`. `cells` es el conjunto de
 * celdas marcadas; `onChange` se llama cada vez que cambia. Devuelve `clear()`.
 */
function setupHourGrid({ gridId, cells, onChange }) {
  const grid = $(gridId);
  const hours = [];
  for (let h = START_HOUR; h < END_HOUR; h++) hours.push(h);
  grid.append(el('div', { attrs: { role: 'row' }, cls: 'row' }, el('div', { attrs: { role: 'columnheader' }, text: '' }),
    ...DAYS.map((d) => el('div', { attrs: { role: 'columnheader', 'aria-label': d.label }, text: d.short }))));
  for (const hour of hours) {
    const row = el('div', { attrs: { role: 'row' }, cls: 'row' },
      el('div', { attrs: { role: 'rowheader' }, text: `${String(hour).padStart(2, '0')}:00` }));
    for (const day of DAYS) {
      row.append(el('div', {
        attrs: {
          role: 'gridcell',
          tabindex: '-1',
          'aria-selected': 'false',
          'aria-label': `${day.label} ${minutesToHHMM(hour * 60)} a ${minutesToHHMM((hour + 1) * 60)}`,
          'data-day': day.key,
          'data-hour': String(hour),
        },
      }));
    }
    grid.append(row);
  }
  grid.querySelector('[role="gridcell"]').tabIndex = 0;

  const cellOf = (node) => node?.closest?.('[role="gridcell"]') ?? null;

  function setCell(cell, marked) {
    const key = cellKey(cell.dataset.day, Number(cell.dataset.hour));
    if (marked) cells.add(key);
    else cells.delete(key);
    cell.setAttribute('aria-selected', String(marked));
    onChange();
  }

  function focusCell(cell) {
    grid.querySelectorAll('[tabindex="0"]').forEach((c) => { c.tabIndex = -1; });
    cell.tabIndex = 0;
    cell.focus();
  }

  function neighbour(cell, dDay, dHour) {
    const dayIndex = DAYS.findIndex((d) => d.key === cell.dataset.day) + dDay;
    const hour = Number(cell.dataset.hour) + dHour;
    if (dayIndex < 0 || dayIndex >= DAYS.length || hour < START_HOUR || hour >= END_HOUR) return null;
    return grid.querySelector(`[data-day="${DAYS[dayIndex].key}"][data-hour="${hour}"]`);
  }

  let dragging = null; // estado que se pinta mientras se arrastra con el mouse

  grid.addEventListener('pointerdown', (event) => {
    const cell = cellOf(event.target);
    if (!cell || event.button !== 0) return;
    const marked = cell.getAttribute('aria-selected') !== 'true';
    setCell(cell, marked);
    focusCell(cell);
    // En pantallas táctiles solo se marca con un toque: así no se pierde el desplazamiento.
    if (event.pointerType !== 'touch') dragging = marked;
    event.preventDefault();
  });
  grid.addEventListener('pointerover', (event) => {
    const cell = cellOf(event.target);
    if (dragging !== null && cell && event.buttons === 1) setCell(cell, dragging);
  });
  document.addEventListener('pointerup', () => { dragging = null; });
  document.addEventListener('pointercancel', () => { dragging = null; });

  grid.addEventListener('keydown', (event) => {
    const cell = cellOf(event.target);
    if (!cell) return;
    const moves = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] };
    if (event.key in moves) {
      const next = neighbour(cell, ...moves[event.key]);
      if (next) {
        // Con Mayús se "pinta" al moverse, como el arrastre.
        if (event.shiftKey) setCell(next, cell.getAttribute('aria-selected') === 'true');
        focusCell(next);
      }
      event.preventDefault();
    } else if (event.key === ' ' || event.key === 'Enter') {
      setCell(cell, cell.getAttribute('aria-selected') !== 'true');
      event.preventDefault();
    } else if (event.key === 'Home' || event.key === 'End') {
      const target = grid.querySelector(`[data-day="${cell.dataset.day}"][data-hour="${event.key === 'Home' ? START_HOUR : END_HOUR - 1}"]`);
      focusCell(target);
      event.preventDefault();
    }
  });

  return () => {
    cells.clear();
    grid.querySelectorAll('[aria-selected="true"]').forEach((c) => c.setAttribute('aria-selected', 'false'));
    onChange();
  };
}

function summaryText(cells, none, verb) {
  const hours = cells.size;
  const windows = cellsToWindows(cells).length;
  return hours === 0
    ? none
    : `${hours} hora${hours === 1 ? '' : 's'} ${verb} en ${windows} ventana${windows === 1 ? '' : 's'}.`;
}

function updateAvoidSummary() {
  $('resumen-franjas').textContent = summaryText(state.cells, 'Sin franjas a evitar.', 'a evitar');
}

function updateAllowedSummary() {
  $('resumen-permitidas').textContent = summaryText(state.allowedCells, 'Sin franjas marcadas.', 'en que puedes asistir');
}

// Filtros estrictos: el modo (sin filtro, jornada o franjas permitidas) decide qué controles se ven.

function currentFilterMode() {
  return document.querySelector('input[name="modo-filtro"]:checked')?.value ?? FILTER_MODES.NONE;
}

function applyFilterMode() {
  const mode = currentFilterMode();
  $('filtro-jornada').hidden = mode !== FILTER_MODES.SHIFT;
  $('filtro-permitidas').hidden = mode !== FILTER_MODES.ALLOWED;
}

/** Filtros listos para la solicitud, o null (y un aviso) si hay algo mal escrito. */
function readFilters() {
  const filters = filtersFrom({
    mode: currentFilterMode(),
    shiftsText: $('jornadas').value,
    campusesText: $('sedes').value,
    allowedCells: state.allowedCells,
  });
  if (filters.error) return fail(filters.error);
  const extra = extraFiltersFrom({
    freeDays: [...document.querySelectorAll('input[name="dia-libre"]:checked')].map((box) => box.value),
    maxDailyHoursText: $('horas-por-dia').value,
    minCreditsText: $('creditos-minimos').value,
  });
  if (extra.error) return fail(extra.error);
  return { ...filters, freeDays: extra.freeDays, maxDailyMinutes: extra.maxDailyMinutes, minCredits: extra.minCredits };
}

// Criterios de orden: hasta MAX_CRITERIA selectores "1.º, 2.º, ..."; cada criterio se puede elegir una vez.

function setupCriteria() {
  const list = $('criterios');
  for (let i = 0; i < MAX_CRITERIA; i++) {
    const select = el('select', { attrs: { id: `criterio-${i}`, 'aria-label': `Criterio ${i + 1}` } },
      el('option', { text: '(ninguno)', attrs: { value: '' } }),
      ...CRITERIA.map((c) => el('option', { text: c.label, attrs: { value: c.key } })));
    list.append(el('li', {}, el('label', { text: `${i + 1}.º `, attrs: { for: `criterio-${i}` } }), select));
  }
  $('limpiar-criterios').addEventListener('click', () => {
    list.querySelectorAll('select').forEach((select) => { select.value = ''; });
  });
}

/** Materias quitables en el orden escrito, o null (y un aviso) si alguna no es válida o no está entre las pedidas. */
function readDropOrder(courses) {
  const result = dropOrderFrom($('quitables').value, courses);
  if (result.error) return fail(result.error);
  return result.dropOrder;
}

/** Criterios listos para la solicitud, o null (y un aviso) si hay uno repetido. */
function readCriteria() {
  const values = [...$('criterios').querySelectorAll('select')].map((select) => select.value);
  const result = criteriaFrom(values);
  if (result.error) return fail(result.error);
  return result.criteria;
}

// Calendario semanal de una combinación

function renderCalendar(sections) {
  const calendar = el('div', { cls: 'calendar', attrs: { 'aria-hidden': 'true' } });
  calendar.append(el('div', { cls: 'head' }));
  DAYS.forEach((d) => calendar.append(el('div', { cls: 'head', text: d.short })));
  for (let h = START_HOUR; h < END_HOUR; h += 2) {
    const row = (h - START_HOUR) * 2 + 2;
    const label = el('div', { cls: 'hour', text: String(h) });
    label.style.gridRow = `${row} / span 2`;
    calendar.append(label);
    const line = el('div', { cls: 'line' });
    line.style.gridRow = `${row} / span 1`;
    calendar.append(line);
  }
  for (const { course, day, start, end, lane, lanes } of calendarBlocks(sections)) {
    const color = state.colors.get(course) ?? 0;
    const block = el('div', { cls: `block c${color}`, text: course });
    const first = Math.max(0, Math.floor((start - START_HOUR * 60) / 30)) + 2;
    const last = Math.min(32, Math.ceil((end - START_HOUR * 60) / 30)) + 2;
    block.style.gridColumn = String(DAYS.findIndex((d) => d.key === day) + 2);
    block.style.gridRow = `${first} / ${Math.max(last, first + 1)}`;
    // Grupos de fechas distintas a la misma hora: lado a lado en la celda (no son un cruce).
    if (lanes > 1) {
      block.style.width = `${100 / lanes}%`;
      block.style.marginLeft = `${(100 * lane) / lanes}%`;
    }
    calendar.append(block);
  }
  const note = calendarNote(sections);
  return note ? el('div', {}, calendar, el('p', { cls: 'muted', text: note })) : calendar;
}

function sectionList(sections) {
  const list = el('ul', { cls: 'sections' });
  for (const section of sections) {
    const swatch = el('span', { cls: `swatch c${state.colors.get(section.course_id) ?? 0}`, attrs: { 'aria-hidden': 'true' } });
    const extra = sectionExtraText(section);
    const seats = seatsText(section);
    const item = el('li', {}, swatch, el('strong', { text: `${section.course_id} · ${section.section_id}` }),
      document.createTextNode(`: ${slotsText(section.slots)}${extra ? ` (${extra})` : ''}`));
    // "Casi lleno" va destacado: es el grupo que más probablemente se agote antes de que el estudiante se inscriba.
    if (seats) item.append(document.createTextNode(' · '), el('span', { cls: section.almost_full ? 'seats almost-full' : 'seats', text: seats }));
    list.append(item);
  }
  return list;
}

// Llamadas al motor

async function ask(path, body) {
  const requestId = newRequestId();
  const result = await callEngine({
    fetchImpl: (url, init) => fetch(url, init),
    url: path,
    token: state.token,
    body,
    timeoutMs,
    requestId,
  });
  return result;
}

/** Muestra el error en el área de resultados (aria-live) y, si es de tiempo/red, el aviso E5. */
function showFailure(container, result) {
  if (result.kind === 'timeout' || result.kind === 'network') {
    container.replaceChildren();
    showNotice(TIMEOUT_MESSAGE);
    return;
  }
  const { title, detail } = errorMessage(result, { universityLogin: state.university !== null });
  if (result.status === 401 && state.university) endSession(`${title}. ${detail}`);
  container.replaceChildren(el('div', { cls: 'notice notice-error', attrs: { role: 'alert' } },
    el('p', {}, el('strong', { text: title })),
    el('p', { text: detail }),
    el('p', { cls: 'muted', text: `Código de solicitud para soporte: ${result.requestId}` })));
}

function setBusy(button, busy, idleText) {
  button.disabled = busy;
  button.textContent = busy ? 'Consultando…' : idleText;
}

function summary(data) {
  const box = el('div', {});
  box.append(el('p', { text: creditsText(data.total_credits, data.max_credits) }));
  const dropped = droppedText(data.dropped_courses);
  if (dropped) box.append(el('p', { cls: 'notice notice-warn', text: dropped }));
  if (data.complete === false) {
    box.append(el('p', { cls: 'notice notice-warn', text: 'La búsqueda se cortó por el tiempo máximo: estas opciones son válidas, pero podría haber mejores.' }));
  }
  if (data.stale === true) {
    box.append(el('p', { cls: 'notice notice-warn', text: 'Los cupos podrían no estar actualizados: el motor perdió sincronía con la institución.' }));
  }
  return box;
}

async function seeCombinations() {
  const who = identity();
  if (!who) return;
  const windows = cellsToWindows(state.cells);
  if (tooManyWindows(windows)) return void showNotice('Marcaste demasiadas ventanas separadas; agrúpalas o quita algunas.', 'error');
  const filters = readFilters();
  if (!filters) return;
  const criteria = readCriteria();
  if (!criteria) return;
  const dropOrder = readDropOrder(who.courses);
  if (!dropOrder) return;
  clearNotice();
  const generation = ++state.generation.combinations;
  const button = $('ver-combinaciones');
  const container = $('resultado-combinaciones');
  setBusy(button, true);
  const result = await ask('/combinations', buildCombinationsRequest({ ...who, avoid: windows, ...filters, criteria, dropOrder }));
  if (generation !== state.generation.combinations) return;
  setBusy(button, false, 'Ver combinaciones');
  if (result.kind !== 'ok') return showFailure(container, result);

  const data = result.data;
  state.catalogSeq = data.catalog_seq;
  state.colors = courseColors(who.courses);
  const box = el('div', {});
  box.append(summary(data));
  if (data.schedules.length === 0) {
    const missing = emptyReasonText(data.empty_reason, data.total_credits, filters.minCredits)
      ?? noOptionsText(data.courses_without_options, hasFilters(filters));
    box.append(el('p', { cls: 'notice notice-warn', text: missing ?? (hasFilters(filters)
      ? 'Con los filtros elegidos no hay ninguna combinación completa sin cruces con cupo para esas asignaturas.'
      : 'No hay ninguna combinación completa sin cruces con cupo para esas asignaturas.') }));
  } else {
    const orderedBy = criteria.length > 0
      ? 'según los criterios que elegiste'
      : 'con más cupo primero (el orden por defecto del motor; si evitaste franjas, antes cuentan esas)';
    box.append(el('p', { text: `${data.schedules.length} ${data.schedules.length === 1 ? 'combinación' : 'combinaciones'}, ${orderedBy}.` }));
    const cards = el('ol', { cls: 'cards' });
    data.schedules.slice(0, 12).forEach((schedule, i) => {
      const choose = el('button', { text: 'Elegir esta combinación', attrs: { type: 'button' } });
      choose.addEventListener('click', () => chooseSections(schedule.sections));
      cards.append(el('li', { cls: 'card' },
        el('h3', { text: `Combinación ${i + 1}` }),
        el('p', { cls: 'meta', text: scoresText(schedule.scores) || `Penalización: ${schedule.penalty}` }),
        renderCalendar(schedule.sections), sectionList(schedule.sections), choose));
    });
    box.append(cards);
    if (data.schedules.length > 12) box.append(el('p', { cls: 'muted', text: `Se muestran las 12 primeras de ${data.schedules.length}.` }));
  }
  container.replaceChildren(box);
}

// Selección y alternativas

function chooseSections(sections) {
  state.selection = selectionFrom(sections);
  state.sectionsById = new Map(sections.map((s) => [s.section_id, s]));
  const chosen = new Set(Object.values(state.selection));
  state.enrolled = new Set([...state.enrolled].filter((id) => chosen.has(id)));
  state.alerted = new Set([...state.alerted].filter((id) => chosen.has(id)));
  renderSelection();
  $('seccion-seleccion').hidden = false;
  $('resultado-alternativas').replaceChildren();
  $('t-seleccion').scrollIntoView({ block: 'start' });
  $('t-seleccion').focus?.();
}

function renderSelection() {
  const list = $('lista-seleccion');
  list.replaceChildren();
  for (const section of [...state.sectionsById.values()].sort((a, b) => a.course_id.localeCompare(b.course_id))) {
    const id = section.section_id;
    const swatch = el('span', { cls: `swatch c${state.colors.get(section.course_id) ?? 0}`, attrs: { 'aria-hidden': 'true' } });
    const check = el('input', { attrs: { type: 'checkbox', id: `inscrito-${id}` } });
    check.checked = state.enrolled.has(id);
    check.addEventListener('change', () => (check.checked ? state.enrolled.add(id) : state.enrolled.delete(id)));
    const alert = el('button', { cls: 'danger', text: 'Este grupo se quedó sin cupo', attrs: { type: 'button' } });
    alert.addEventListener('click', () => {
      state.alerted.add(id);
      requestAlternatives();
    });
    list.append(el('li', {},
      el('div', { cls: 'info' }, swatch, el('strong', { text: `${section.course_id} · ${id}` }),
        document.createTextNode(`: ${slotsText(section.slots)}${sectionExtraText(section) ? ` (${sectionExtraText(section)})` : ''}`)),
      el('label', { cls: 'check', attrs: { for: `inscrito-${id}` } }, check, document.createTextNode('Ya inscrito')),
      alert));
  }
  renderSimulationHelp();
  $('inscripcion-universidad').hidden = state.university === null;
  $('inscribir-combinacion').disabled = state.enrolling;
}

/** Para que el motor también vea el cupo en 0, la institución simulada envía el cambio (solo demo). */
function renderSimulationHelp() {
  const box = $('ayuda-simulacion');
  // Con la universidad conectada el cupo sí cambia de verdad: no hay nada que simular.
  if (state.alerted.size === 0 || state.university) return void (box.hidden = true);
  const commands = [...state.alerted].map((id) =>
    `java -jar simulation/target/sched-simulation.jar seats ${state.catalogSeq + 1} ${id} 0 --plaintext`);
  box.replaceChildren(
    el('p', { text: 'En esta demostración el cupo real no cambia solo. Para que el motor también vea el grupo sin cupo, envía el cambio desde el simulador de la institución y vuelve a pedir alternativas:' }),
    el('pre', { cls: 'cmd', text: commands.join('\n') }));
  box.hidden = false;
}

async function requestAlternatives() {
  const who = identity();
  if (!who) return;
  const filters = readFilters();
  if (!filters) return;
  const criteria = readCriteria();
  if (!criteria) return;
  const dropOrder = readDropOrder(who.courses);
  if (!dropOrder) return;
  clearNotice();
  const generation = ++state.generation.alternatives;
  const container = $('resultado-alternativas');
  const button = $('pedir-alternativas');
  setBusy(button, true);
  const body = buildAlternativesRequest({
    ...who,
    avoid: cellsToWindows(state.cells),
    selection: state.selection,
    enrolled: [...state.enrolled],
    ...filters,
    criteria,
    dropOrder,
  });
  const result = await ask('/alternatives', body);
  if (generation !== state.generation.alternatives) return;
  setBusy(button, false, 'Pedir alternativas');
  renderSimulationHelp();
  if (result.kind !== 'ok') return showFailure(container, result);

  const data = result.data;
  state.catalogSeq = data.catalog_seq;
  state.colors = courseColors(who.courses);
  renderSelection();
  const box = el('div', {});
  box.append(summary(data));
  const conflicts = conflictsText(data.conflicts);
  if (data.selection_valid) {
    box.append(el('p', { cls: 'notice notice-ok', text: 'Tu selección sigue siendo válida: todos los grupos tienen cupo y no se cruzan.' }));
  }
  if (conflicts.length > 0) {
    box.append(el('div', { cls: 'notice notice-error' }, el('p', {}, el('strong', { text: 'Conflictos en tu selección' })),
      ...conflicts.map((line) => el('p', { text: line }))));
  }
  const withoutSeats = new Set((data.conflicts?.without_seats ?? []).map((c) => c.section));
  const unseen = [...state.alerted].filter((id) => !withoutSeats.has(id));
  if (unseen.length > 0) {
    box.append(el('p', { cls: 'notice notice-warn', text: `El motor todavía ve cupo en ${unseen.join(', ')}: la alerta no coincide con su réplica del catálogo.` }));
  }
  if (data.alternatives.length === 0) {
    const missing = emptyReasonText(data.empty_reason, data.total_credits, filters.minCredits)
      ?? noOptionsText(data.courses_without_options, hasFilters(filters));
    box.append(el('p', { cls: 'notice notice-warn', text: missing ?? (hasFilters(filters)
      ? 'Con los filtros elegidos no hay ninguna combinación completa con cupo y sin cruces para estas asignaturas.'
      : 'No hay ninguna combinación completa con cupo y sin cruces para estas asignaturas.') }));
  } else {
    box.append(el('p', { text: 'Alternativas, de la que cambia menos a la que cambia más:' }));
    const cards = el('ol', { cls: 'cards' });
    data.alternatives.forEach((alt, i) => {
      const choose = el('button', { text: 'Elegir esta alternativa', attrs: { type: 'button' } });
      choose.addEventListener('click', () => {
        state.alerted.clear();
        chooseSections(alt.sections);
      });
      const changes = alt.changes.length === 0
        ? el('p', { text: 'Sin cambios: es tu selección actual.' })
        : el('ul', { cls: 'changes' }, ...alt.changes.map((c) => el('li', { text: reasonText(c) })));
      cards.append(el('li', { cls: 'card' },
        el('h3', { text: `Alternativa ${i + 1}` }),
        el('p', { cls: 'meta', text: `Distancia: ${alt.distance} · ${scoresText(alt.scores) || `Penalización: ${alt.penalty}`}` }),
        changes, renderCalendar(alt.sections), sectionList(alt.sections), choose));
    });
    box.append(cards);
  }
  container.replaceChildren(box);
}

// Inscripción en la universidad (la dueña de los datos): todo o nada, con el error claro si falla.

async function enrollSelection() {
  if (!state.university || state.enrolling) return;
  const request = buildEnrollRequest(state.selection, state.enrolled);
  const box = $('resultado-inscripcion');
  if (request.error) return void box.replaceChildren(el('div', { cls: 'notice notice-warn' }, el('p', { text: request.error })));
  state.enrolling = true;
  $('inscribir-combinacion').disabled = true;
  $('inscribir-combinacion').textContent = 'Inscribiendo…';
  box.replaceChildren();
  const result = await callEngine({
    fetchImpl: (url, init) => fetch(url, init),
    url: `${UNIVERSITY_BASE}/inscripciones/lote`,
    token: state.token,
    body: request.body,
    timeoutMs: UNIVERSITY_TIMEOUT_MS,
    requestId: newRequestId(),
  });
  state.enrolling = false;
  $('inscribir-combinacion').textContent = 'Inscribirme en esta combinación';
  if (result.kind === 'ok') {
    request.groups.forEach((id) => state.enrolled.add(id));
    state.alerted.clear();
    renderSelection();
    $('resultado-inscripcion').replaceChildren(el('div', { cls: 'notice notice-ok' }, el('p', { text: enrollmentSuccessText(result.data) })));
    return;
  }
  renderSelection();
  if (result.kind !== 'http') {
    // Sin respuesta no se sabe si la universidad alcanzó a inscribir: se dice así, sin asumir nada.
    return void $('resultado-inscripcion').replaceChildren(el('div', { cls: 'notice notice-error', attrs: { role: 'alert' } },
      el('p', {}, el('strong', { text: 'La universidad no respondió a tiempo' })),
      el('p', { text: 'No sabemos si se alcanzó a inscribir. Revisa tu inscripción en la plataforma de la universidad antes de intentarlo otra vez.' })));
  }
  const { title, detail, soldOutSection } = enrollmentErrorMessage(result);
  if (result.status === 401) endSession(`${title}. ${detail}`);
  $('resultado-inscripcion').replaceChildren(el('div', { cls: 'notice notice-error', attrs: { role: 'alert' } },
    el('p', {}, el('strong', { text: title })), el('p', { text: detail }),
    el('p', { cls: 'muted', text: `Código de solicitud para soporte: ${result.requestId}` })));
  // El grupo agotado se pasa al motor como "sin cupo" y se piden alternativas que conserven el resto.
  if (soldOutSection && state.university && state.sectionsById.has(soldOutSection)) {
    state.alerted.add(soldOutSection);
    requestAlternatives();
  }
}

// Arranque

const clearAvoid = setupHourGrid({ gridId: 'grilla-evitar', cells: state.cells, onChange: updateAvoidSummary });
const clearAllowed = setupHourGrid({ gridId: 'grilla-permitidas', cells: state.allowedCells, onChange: updateAllowedSummary });
$('limpiar-franjas').addEventListener('click', clearAvoid);
$('limpiar-permitidas').addEventListener('click', clearAllowed);
document.querySelectorAll('input[name="modo-filtro"]').forEach((radio) => radio.addEventListener('change', applyFilterMode));
applyFilterMode();
setupCriteria();
updateAvoidSummary();
updateAllowedSummary();
loadToken();
$('inscribir-combinacion').addEventListener('click', enrollSelection);
// Si la universidad está publicada en este mismo origen (Traefik), se ofrece entrar con ella; si no, queda el token a mano.
universityAvailable().then((available) => {
  $('acceso-universidad').hidden = !available;
  $('acceso-manual').open = !available;
});
$('ver-combinaciones').addEventListener('click', seeCombinations);
$('pedir-alternativas').addEventListener('click', requestAlternatives);
