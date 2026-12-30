// Pruebas de la lógica pura del cliente web: `node --test adapters/gateway-http/src/test/js/` (Node >= 22.7).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  CRITERIA, DEFAULT_TIMEOUT_MS, FILTER_MODES, MAX_CRITERIA, TIMEOUT_MESSAGE, criteriaFrom, scoresText,
  buildAlternativesRequest, buildCombinationsRequest, callEngine, cellKey, cellsToAvoid, cellsToWindows, conflictsText,
  courseColors, creditsText, decodeTokenPayload, dropOrderFrom, droppedText, emptyReasonText, errorMessage, extraFiltersFrom, filtersFrom, hasFilters, hhmmToMinutes, minutesToHHMM,
  noOptionsText, parseCourses, parseFilterList, reasonText, sectionExtraText, seatsText, selectionFrom, slotsText, timeoutFromQuery,
  UNIVERSITY_BASE, buildEnrollRequest, buildLoginRequest, enrollmentErrorMessage, enrollmentSuccessText, loginErrorMessage,
  sessionText, studentText, calendarNote, NO_SCHEDULE_TEXT, calendarBlocks, datesText,
} from '../../main/resources/static/app/js/logic.js';

const b64url = (value) => Buffer.from(JSON.stringify(value)).toString('base64url');
const token = (payload) => `${b64url({ alg: 'EdDSA' })}.${b64url(payload)}.firma`;

test('minutos y HH:MM son inversos', () => {
  assert.equal(minutesToHHMM(360), '06:00');
  assert.equal(minutesToHHMM(1335), '22:15');
  assert.equal(hhmmToMinutes('06:00'), 360);
  assert.equal(hhmmToMinutes('7:30'), 450);
  assert.equal(hhmmToMinutes('24:00'), 1440);
  for (const bad of ['', 'abc', '25:00', '10:60', '24:01', '1030']) assert.equal(hhmmToMinutes(bad), null, bad);
  for (const m of [0, 59, 360, 1439]) assert.equal(hhmmToMinutes(minutesToHHMM(m)), m);
});

test('las celdas marcadas se unen en ventanas por día', () => {
  const cells = new Set([
    cellKey('monday', 6), cellKey('monday', 7), cellKey('monday', 9),
    cellKey('saturday', 21),
  ]);
  assert.deepEqual(cellsToAvoid(cells), [
    { day: 'monday', start_minute: 360, end_minute: 480 },
    { day: 'monday', start_minute: 540, end_minute: 600 },
    { day: 'saturday', start_minute: 1260, end_minute: 1320 },
  ]);
  assert.deepEqual(cellsToAvoid(new Set()), []);
});

test('las asignaturas se limpian, sin repetidos y señalando las inválidas', () => {
  assert.deepEqual(parseCourses(' MAT101, FIS101  MAT101;QUI-1 '), { courses: ['MAT101', 'FIS101', 'QUI-1'], invalid: [] });
  assert.deepEqual(parseCourses('MAT 101, a/b').invalid, ['a/b']);
  assert.deepEqual(parseCourses('').courses, []);
});

test('con token el cuerpo no lleva estudiante ni cursos; sin token sí', () => {
  const avoid = [{ day: 'monday', start_minute: 360, end_minute: 480 }];
  assert.deepEqual(buildCombinationsRequest({ studentId: 's', courses: ['A'], avoid, withToken: true }), { avoid });
  assert.deepEqual(buildCombinationsRequest({ studentId: 's', courses: ['A'], avoid: [], withToken: false }),
    { student_id: 's', eligible_courses: ['A'] });
});

test('alternativas: selection y solo los inscritos que están en la selección', () => {
  const body = buildAlternativesRequest({
    studentId: 's', courses: ['A', 'B'], avoid: [], withToken: false,
    selection: { A: 'A-01', B: 'B-02' }, enrolled: ['A-01', 'Z-09'],
  });
  assert.deepEqual(body, {
    student_id: 's', eligible_courses: ['A', 'B'], selection: { A: 'A-01', B: 'B-02' }, enrolled: ['A-01'],
  });
  const none = buildAlternativesRequest({ withToken: true, selection: { A: 'A-01' }, enrolled: [] });
  assert.equal('enrolled' in none, false);
  assert.deepEqual(selectionFrom([{ course_id: 'A', section_id: 'A-01' }]), { A: 'A-01' });
});

test('el payload del token se decodifica solo para mostrarlo', () => {
  const info = decodeTokenPayload(token({ sub: 'est-001', courses: ['MAT101', 'FIS101'], exp: 2000 }), 1000);
  assert.deepEqual(info, { ok: true, studentId: 'est-001', courses: ['MAT101', 'FIS101'], exp: 2000, expired: false });
  assert.equal(decodeTokenPayload(token({ sub: 'x', exp: 10 }), 1000).expired, true);
  // con tildes (UTF-8) y sin relleno base64
  assert.equal(decodeTokenPayload(token({ sub: 'estudiante-ñ', courses: [] })).studentId, 'estudiante-ñ');
  for (const bad of ['', 'a.b', 'a.!!.c', `x.${b64url('texto')}.y`, `x.${b64url(null)}.y`]) {
    assert.deepEqual(decodeTokenPayload(bad), { ok: false }, bad);
  }
});

test('cada razón tiene su explicación', () => {
  assert.match(reasonText({ course: 'MAT', from: 'MAT-01', to: 'MAT-02', reason: 'no_seats' }), /MAT-01 se quedó sin cupo.*MAT-02/);
  assert.match(reasonText({ course: 'MAT', from: 'MAT-01', to: 'MAT-02', reason: 'clash' }), /se cruza/);
  assert.match(reasonText({ course: 'MAT', from: 'MAT-01', to: 'MAT-02', reason: 'rearranged' }), /acomodar/);
  assert.match(reasonText({ course: 'MAT', from: null, to: 'MAT-02', reason: 'not_selected' }), /aún no tenías grupo/);
  assert.match(reasonText({ course: 'MAT', from: null, to: 'MAT-02', reason: 'otra' }), /sin grupo/);
});

test('conflictos, créditos y franjas en texto', () => {
  assert.deepEqual(conflictsText({
    without_seats: [{ course: 'MAT', section: 'MAT-01' }], clashes: [{ first: 'A-01', second: 'B-01' }],
  }), ['Sin cupo: el grupo MAT-01 de MAT.', 'Cruce de horario entre A-01 y B-01.']);
  // El motor manda cada grupo del cruce como { course, section }.
  assert.deepEqual(conflictsText({
    without_seats: [], clashes: [{ first: { course: 'A', section: 'A-01' }, second: { course: 'B', section: 'B-01' } }],
  }), ['Cruce de horario entre A-01 y B-01.']);
  assert.deepEqual(conflictsText(undefined), []);
  assert.equal(creditsText(7, 18), 'Créditos: 7 de 18');
  assert.match(creditsText(7, 0), /no tienes tope/);
  assert.equal(slotsText([{ day: 'monday', start_minute: 360, end_minute: 480 }, { day: 'wednesday', start_minute: 360, end_minute: 480 }]),
    'Lun 06:00–08:00, Mié 06:00–08:00');
});

test('un grupo sin franjas se muestra como sin horario fijo y se explica que no se pinta', () => {
  const slot = { day: 'monday', start_minute: 360, end_minute: 480 };
  assert.equal(NO_SCHEDULE_TEXT, 'sin horario fijo');
  assert.equal(slotsText([]), 'sin horario fijo');
  assert.equal(calendarNote([{ course_id: 'MAT', slots: [slot] }]), null);
  assert.equal(calendarNote([{ course_id: 'MAT', slots: [slot] }, { course_id: 'ETI', slots: [] }, { course_id: 'ING', slots: [] }]),
    'No se pinta en el calendario (sin horario fijo): ETI, ING.');
});

test('mensajes para 400, 401, 413, 422 y 503', () => {
  assert.match(errorMessage({ status: 401, body: '{"error":"unauthorized"}' }).detail, /token/);
  assert.equal(errorMessage({ status: 400, body: '{"error":"invalid_request","message":"se requiere al menos una asignatura"}' }).detail,
    'se requiere al menos una asignatura');
  assert.match(errorMessage({ status: 422, body: '{"error":"credit_limit_exceeded","total_credits":21,"max_credits":18}' }).detail, /21 créditos.*tu tope es 18/);
  assert.match(errorMessage({ status: 422, body: '{}' }).detail, /tu tope de créditos/);
  assert.match(errorMessage({ status: 503, body: 'el catálogo aún no se ha cargado' }).title, /no disponible/);
  assert.match(errorMessage({ status: 413, body: '' }).title, /grande/);
  assert.match(errorMessage({ status: 500, body: '<html>' }).detail, /500/);
});

test('el timeout sale de ?timeout= y cae al valor por defecto si no es válido', () => {
  assert.equal(timeoutFromQuery(''), DEFAULT_TIMEOUT_MS);
  assert.equal(timeoutFromQuery('?timeout=1500'), 1500);
  for (const bad of ['?timeout=abc', '?timeout=-5', '?timeout=0', '?timeout=999999', '?timeout=1.5']) {
    assert.equal(timeoutFromQuery(bad), DEFAULT_TIMEOUT_MS, bad);
  }
});

test('los colores son estables y reparten una paleta circular', () => {
  const colors = courseColors(['FIS', 'MAT', 'FIS', 'ALG'], 2);
  assert.deepEqual([...colors], [['ALG', 0], ['FIS', 1], ['MAT', 0]]);
});

// Red: un fetch falso que respeta la señal de aborto, como el real.
function fakeFetch(behaviour) {
  return (url, init) => new Promise((resolve, reject) => {
    init.signal.addEventListener('abort', () => reject(new DOMException('abortado', 'AbortError')));
    behaviour(resolve, reject, init);
  });
}
const response = (status, text, headers = {}) => ({
  ok: status >= 200 && status < 300, status, text: async () => text, headers: new Headers(headers),
});
const call = (fetchImpl, extra = {}) => callEngine({
  fetchImpl, url: '/combinations', token: 'T', body: { a: 1 }, timeoutMs: 40, requestId: 'rid-1', ...extra,
});

test('una respuesta a tiempo trae los datos y envía token e id de solicitud', async () => {
  let sent;
  const result = await call(fakeFetch((resolve, _r, init) => { sent = init; resolve(response(200, '{"ok":true}', { 'X-Request-Id': 'del-servidor' })); }));
  assert.deepEqual(result, { kind: 'ok', data: { ok: true }, requestId: 'del-servidor' });
  assert.equal(sent.headers.Authorization, 'Bearer T');
  assert.equal(sent.headers['X-Request-Id'], 'rid-1');
  assert.equal(sent.body, '{"a":1}');
  const anonymous = await call(fakeFetch((resolve, _r, init) => { sent = init; resolve(response(200, '{}')); }), { token: '' });
  assert.equal('Authorization' in sent.headers, false);
  assert.equal(anonymous.requestId, 'rid-1');
});

test('si vence el plazo se aborta y se informa un timeout (E5)', async () => {
  const started = Date.now();
  const result = await call(fakeFetch(() => {}));
  assert.equal(result.kind, 'timeout');
  assert.ok(Date.now() - started < 500);
  assert.match(TIMEOUT_MESSAGE, /continúa tu matrícula en la plataforma institucional/);
});

test('también vence si el cuerpo llega demasiado lento', async () => {
  const slowBody = fakeFetch((resolve, _r, init) => resolve({
    ok: true, status: 200, headers: new Headers(),
    text: () => new Promise((_ok, reject) => init.signal.addEventListener('abort', () => reject(new Error('abortado')))),
  }));
  assert.equal((await call(slowBody)).kind, 'timeout');
});

test('una falla de red no es un timeout, y un error HTTP conserva estado y cuerpo', async () => {
  assert.equal((await call(fakeFetch((_ok, reject) => reject(new TypeError('red caída'))))).kind, 'network');
  const http = await call(fakeFetch((resolve) => resolve(response(422, '{"error":"credit_limit_exceeded"}'))));
  assert.deepEqual(http, { kind: 'http', status: 422, body: '{"error":"credit_limit_exceeded"}', requestId: 'rid-1' });
});

test('se limpia el temporizador cuando responde a tiempo', async () => {
  const cleared = [];
  const timers = { setTimeout: (fn, ms) => ({ fn, ms }), clearTimeout: (t) => cleared.push(t) };
  await call(fakeFetch((resolve) => resolve(response(200, '{}'))), { timers });
  assert.equal(cleared.length, 1);
  assert.equal(cleared[0].ms, 40);
});

// Filtros estrictos

test('cellsToWindows es el mismo cálculo que cellsToAvoid', () => {
  const cells = new Set([cellKey('monday', 6), cellKey('monday', 7), cellKey('monday', 18)]);
  assert.equal(cellsToAvoid, cellsToWindows);
  assert.deepEqual(cellsToWindows(cells), [
    { day: 'monday', start_minute: 360, end_minute: 480 },
    { day: 'monday', start_minute: 1080, end_minute: 1140 },
  ]);
});

test('la lista de jornadas o sedes se separa por coma, sin vacíos ni repetidos', () => {
  assert.deepEqual(parseFilterList(' diurna, Nocturna ;DIURNA,, '), { values: ['diurna', 'Nocturna'], invalid: [] });
  assert.deepEqual(parseFilterList('').values, []);
  const bad = parseFilterList(`${'x'.repeat(65)}, ok, mal\u0007`);
  assert.deepEqual(bad.values, ['ok']);
  assert.equal(bad.invalid.length, 2);
});

test('los filtros de la pantalla respetan el modo: jornada y franjas son excluyentes', () => {
  const allowedCells = new Set([cellKey('monday', 6), cellKey('monday', 7)]);
  const none = filtersFrom({ mode: FILTER_MODES.NONE, shiftsText: 'diurna', campusesText: '', allowedCells });
  assert.deepEqual(none, { shifts: [], campuses: [], allowed: [], error: null });
  const shift = filtersFrom({ mode: FILTER_MODES.SHIFT, shiftsText: 'diurna, noche', campusesText: 'Sede Norte', allowedCells });
  assert.deepEqual(shift, { shifts: ['diurna', 'noche'], campuses: ['Sede Norte'], allowed: [], error: null });
  const allowed = filtersFrom({ mode: FILTER_MODES.ALLOWED, shiftsText: 'diurna', campusesText: '', allowedCells });
  assert.deepEqual(allowed.allowed, [{ day: 'monday', start_minute: 360, end_minute: 480 }]);
  assert.deepEqual(allowed.shifts, []);
});

test('filtros incompletos o inválidos dan un error para el estudiante', () => {
  assert.match(filtersFrom({ mode: FILTER_MODES.SHIFT, shiftsText: ' ', campusesText: '' }).error, /al menos una jornada/);
  assert.match(filtersFrom({ mode: FILTER_MODES.ALLOWED, campusesText: '', allowedCells: new Set() }).error, /al menos una hora/);
  assert.match(filtersFrom({ mode: FILTER_MODES.NONE, campusesText: 'x'.repeat(70) }).error, /Sede no válida/);
  assert.match(filtersFrom({ mode: FILTER_MODES.SHIFT, shiftsText: Array.from({ length: 11 }, (_, i) => `j${i}`).join(',') }).error, /a lo sumo 10/);
});

test('la solicitud lleva los filtros solo si no están vacíos', () => {
  const allowed = [{ day: 'monday', start_minute: 360, end_minute: 480 }];
  assert.deepEqual(buildCombinationsRequest({ withToken: true, shifts: [], campuses: [], allowed: [] }), {});
  assert.deepEqual(buildCombinationsRequest({ withToken: true, shifts: ['diurna'], campuses: ['Norte'] }),
    { shifts: ['diurna'], campuses: ['Norte'] });
  const alt = buildAlternativesRequest({ withToken: true, selection: { A: 'A-01' }, allowed });
  assert.deepEqual(alt.allowed, allowed);
  assert.equal('shifts' in alt, false);
  assert.equal(hasFilters({ shifts: [], campuses: [], allowed: [] }), false);
  assert.equal(hasFilters({ campuses: ['Norte'] }), true);
});

test('jornada y sede del grupo, y el aviso de asignaturas sin grupos', () => {
  assert.equal(sectionExtraText({ shift: 'noche', campus: 'Sede Norte' }), 'Jornada: noche · Sede: Sede Norte');
  assert.equal(sectionExtraText({ shift: null, campus: null }), '');
  assert.equal(noOptionsText([], true), null);
  assert.match(noOptionsText(['MAT101', 'FIS101'], true),
    /Con los filtros elegidos, estas asignaturas no tienen ningún grupo disponible: MAT101, FIS101/);
  assert.match(noOptionsText(['MAT101'], false), /ningún grupo con cupo disponible: MAT101/);
  assert.match(reasonText({ course: 'MAT', from: 'MAT-01', to: 'MAT-02', reason: 'filtered' }), /no cumple los filtros/);
});

test('el cupo del grupo y la marca de casi lleno', () => {
  assert.equal(seatsText({ seats_left: 9, almost_full: false }), 'quedan 9 cupos');
  assert.equal(seatsText({ seats_left: 2, almost_full: true }), 'casi lleno: quedan 2 cupos');
  assert.equal(seatsText({ seats_left: 1, almost_full: true }), 'casi lleno: queda 1 cupo');
  assert.equal(seatsText({ section_id: 'MAT-01' }), '');
  assert.equal(seatsText({ seats_left: null }), '');
});

// Criterios de orden

test('los criterios elegidos salen en el orden de los selectores y sin los vacíos', () => {
  assert.deepEqual(criteriaFrom(['days', '', 'gaps', 'avoid', '', '']), { criteria: ['days', 'gaps', 'avoid'], error: null });
  assert.deepEqual(criteriaFrom(['', '', '']), { criteria: [], error: null });
  assert.deepEqual(criteriaFrom(undefined), { criteria: [], error: null });
  assert.equal(MAX_CRITERIA, 5);
  assert.deepEqual(CRITERIA.map((c) => c.key).sort(), ['avoid', 'campus_changes', 'days', 'gaps', 'seats']);
});

test('un criterio repetido o desconocido es un error legible', () => {
  assert.match(criteriaFrom(['days', 'gaps', 'days']).error, /No repitas "Menos días con clase"/);
  assert.match(criteriaFrom(['fama']).error, /Criterio desconocido: fama/);
  assert.deepEqual(criteriaFrom(['days', 'days']).criteria, []);
});

test('criteria solo viaja en la solicitud si el estudiante eligió alguno', () => {
  const base = { studentId: 'e1', courses: ['MAT101'], avoid: [], withToken: false };
  assert.equal('criteria' in buildCombinationsRequest(base), false);
  assert.equal('criteria' in buildCombinationsRequest({ ...base, criteria: [] }), false);
  assert.deepEqual(buildCombinationsRequest({ ...base, criteria: ['gaps', 'days'] }).criteria, ['gaps', 'days']);
  const alt = buildAlternativesRequest({ ...base, selection: { MAT101: 'M1' }, criteria: ['seats'] });
  assert.deepEqual(alt.criteria, ['seats']);
  assert.equal('criteria' in buildAlternativesRequest({ ...base, selection: {} }), false);
});

test('los puntajes de una combinación se explican en español', () => {
  assert.equal(
    scoresText({ days: 3, gaps: 0, seats: 5, campus_changes: 1, avoid: 2 }),
    '3 días con clase · sin huecos entre clases · cupo mínimo 5 · 1 cambio de sede · franjas a evitar: 2');
  assert.equal(scoresText({ days: 1, gaps: 90, campus_changes: 0 }), '1 día con clase · 90 min de huecos entre clases · sin cambios de sede');
  assert.equal(scoresText(undefined), '');
  assert.equal(scoresText({}), '');
});

test('días libres, horas por día y créditos mínimos pasan a minutos y a la solicitud', () => {
  const none = extraFiltersFrom({ freeDays: [], maxDailyHoursText: ' ', minCreditsText: '' });
  assert.deepEqual(none, { freeDays: [], maxDailyMinutes: 0, minCredits: 0, error: null });
  const all = extraFiltersFrom({ freeDays: ['saturday', 'friday', 'friday'], maxDailyHoursText: '4,5', minCreditsText: ' 12 ' });
  assert.deepEqual(all, { freeDays: ['friday', 'saturday'], maxDailyMinutes: 270, minCredits: 12, error: null });
  assert.equal(extraFiltersFrom({ maxDailyHoursText: '6' }).maxDailyMinutes, 360);
  assert.equal(extraFiltersFrom({ maxDailyHoursText: '0.5' }).maxDailyMinutes, 30);
  const body = buildCombinationsRequest({ withToken: true, freeDays: all.freeDays, maxDailyMinutes: 270, minCredits: 12 });
  assert.deepEqual(body, { free_days: ['friday', 'saturday'], max_daily_minutes: 270, min_credits: 12 });
  const alt = buildAlternativesRequest({ withToken: true, selection: { A: 'A-01' }, maxDailyMinutes: 60 });
  assert.equal(alt.max_daily_minutes, 60);
  assert.equal('free_days' in alt, false);
  assert.equal('min_credits' in alt, false);
  // Sin usar los filtros nuevos, la solicitud es la de siempre.
  assert.deepEqual(buildCombinationsRequest({ withToken: true, freeDays: [], maxDailyMinutes: 0, minCredits: 0 }), {});
});

test('los valores inválidos de los filtros nuevos dan un error para el estudiante', () => {
  for (const text of ['0', '-2', '25', 'abc', '1e2', '4,5,6']) {
    assert.match(extraFiltersFrom({ maxDailyHoursText: text }).error, /horas de clase por día/, text);
  }
  for (const text of ['0', '-1', '501', '3,5', 'doce']) {
    assert.match(extraFiltersFrom({ minCreditsText: text }).error, /créditos mínimos/, text);
  }
  assert.match(extraFiltersFrom({ freeDays: ['sunday-x'] }).error, /Día libre/);
});

test('los filtros nuevos cuentan como filtros y el motivo de respuesta vacía se explica', () => {
  assert.equal(hasFilters({ freeDays: ['monday'] }), true);
  assert.equal(hasFilters({ maxDailyMinutes: 60 }), true);
  assert.equal(hasFilters({ minCredits: 3 }), true);
  assert.equal(hasFilters({ freeDays: [], maxDailyMinutes: 0, minCredits: 0 }), false);
  assert.match(emptyReasonText('min_credits_not_met', 7, 12), /suman 7 créditos y pediste al menos 12/);
  assert.equal(emptyReasonText(undefined, 7, 12), null);
});

// Universidad: inicio de sesión e inscripción

test('el inicio de sesión pide código y clave y no recorta la clave', () => {
  assert.deepEqual(buildLoginRequest({ code: ' E000001 ', password: ' clave con espacios ' }),
    { body: { codigo: 'E000001', clave: ' clave con espacios ' } });
  assert.match(buildLoginRequest({ code: '  ', password: 'x' }).error, /código/);
  assert.match(buildLoginRequest({ code: 'E1', password: '' }).error, /clave/);
  assert.match(buildLoginRequest({}).error, /código/);
});

test('los errores de login no delatan si el código existe', () => {
  assert.equal(loginErrorMessage({ status: 401 }).detail, 'El código o la clave no son correctos.');
  assert.equal(loginErrorMessage({ status: 429 }).title, 'Demasiados intentos');
  assert.equal(loginErrorMessage({ status: 502 }).title, 'La universidad no responde');
  assert.match(loginErrorMessage({ status: 500 }).detail, /500/);
});

test('los datos del estudiante y la vigencia de la sesión se muestran en una frase', () => {
  assert.equal(studentText({ codigo: 'E1', nombre: 'Ana Pérez', programa: 'sistemas', semestre: 3 }), 'Ana Pérez · sistemas · semestre 3');
  assert.equal(studentText({ codigo: 'E1' }), 'E1');
  assert.equal(studentText(null), '');
  assert.equal(sessionText(1000 + 9 * 60 + 30, 1000), 'Tu sesión vence en 9 min.');
  assert.equal(sessionText(1030, 1000), 'Tu sesión vence en menos de 1 min.');
  assert.match(sessionText(900, 1000), /ya venció/);
  assert.equal(sessionText(undefined), '');
});

test('la inscripción pide los grupos de la selección que aún no están inscritos, en orden', () => {
  const selection = { MAT101: 'mat-b', FIS101: 'fis-a', QUI101: 'qui-a' };
  assert.deepEqual(buildEnrollRequest(selection, []), { body: { grupos: ['fis-a', 'mat-b', 'qui-a'] }, groups: ['mat-b', 'fis-a', 'qui-a'] });
  assert.deepEqual(buildEnrollRequest(selection, ['fis-a', 'otro-que-no-esta']).body, { grupos: ['mat-b', 'qui-a'] });
  assert.match(buildEnrollRequest(selection, ['fis-a', 'mat-b', 'qui-a']).error, /todos los grupos/);
  assert.match(buildEnrollRequest({}, []).error, /elige una combinación/);
});

test('un cupo agotado entre la sugerencia y la inscripción se explica y señala el grupo', () => {
  const body = JSON.stringify({ detail: 'No se inscribió ningún grupo. El grupo no tiene cupo. (grupo mat-a)', codigo: 'sin_cupo', grupo: 'mat-a' });
  const message = enrollmentErrorMessage({ status: 409, body });
  assert.equal(message.title, 'Un grupo se quedó sin cupo');
  assert.equal(message.soldOutSection, 'mat-a');
  assert.match(message.detail, /mat-a/);
  assert.match(message.detail, /No se inscribió ninguno/);
});

test('los demás motivos de la universidad tienen su mensaje y no marcan grupo agotado', () => {
  const casos = {
    choque_de_horario: 'Choque de horario',
    tope_de_creditos: 'Superarías el tope de créditos',
    ya_inscrito: 'Ya tienes esa asignatura',
    otro_grupo_de_la_asignatura: 'Ya tienes esa asignatura',
    no_habilitada: 'Asignatura no habilitada',
  };
  for (const [codigo, title] of Object.entries(casos)) {
    const message = enrollmentErrorMessage({ status: 409, body: JSON.stringify({ detail: 'texto', codigo, grupo: 'g-1' }) });
    assert.equal(message.title, title, codigo);
    assert.equal(message.soldOutSection, null, codigo);
  }
  assert.match(enrollmentErrorMessage({ status: 409, body: JSON.stringify({ detail: 'Superarías el tope', codigo: 'tope_de_creditos' }) }).detail, /Superarías el tope/);
});

test('sin motivo conocido, el mensaje de la inscripción sale del estado HTTP', () => {
  assert.equal(enrollmentErrorMessage({ status: 401, body: '{"detail":"x"}' }).title, 'Tu sesión venció');
  assert.equal(enrollmentErrorMessage({ status: 429, body: '' }).title, 'Demasiadas solicitudes');
  assert.match(enrollmentErrorMessage({ status: 503, body: '<html>' }).detail, /No se inscribió nada/);
  assert.equal(enrollmentErrorMessage({ status: 422, body: '{"detail":"Un lote admite como máximo 12 grupos."}' }).detail, 'Un lote admite como máximo 12 grupos.');
  assert.match(enrollmentErrorMessage({ status: 500, body: 'no es json' }).detail, /500.*No se inscribió ningún grupo/);
});

test('el éxito de la inscripción dice cuántos grupos y créditos', () => {
  assert.equal(enrollmentSuccessText({ inscritas: [{}, {}, {}], creditos: 9 }), 'Quedaste inscrito en 3 grupos (9 créditos en total este periodo).');
  assert.equal(enrollmentSuccessText({ inscritas: [{}] }), 'Quedaste inscrito en 1 grupo.');
});

test('con sesión de la universidad un 401 del motor pide volver a entrar', () => {
  assert.equal(errorMessage({ status: 401, body: '' }).title, 'No autorizado');
  const withLogin = errorMessage({ status: 401, body: '' }, { universityLogin: true });
  assert.equal(withLogin.title, 'Tu sesión venció');
  assert.match(withLogin.detail, /código y tu clave/);
  assert.equal(UNIVERSITY_BASE, '/universidad');
});

test('callEngine sirve para la universidad: manda el token y devuelve el cuerpo JSON', async () => {
  let seen;
  const fetchImpl = async (url, init) => {
    seen = { url, init };
    return { ok: true, status: 201, text: async () => '{"inscritas":[]}', headers: new Map() };
  };
  const result = await callEngine({ fetchImpl, url: '/universidad/inscripciones/lote', token: 'T', body: { grupos: ['a'] },
    timeoutMs: 5000, requestId: 'r1', timers: { setTimeout: () => 0, clearTimeout: () => {} } });
  assert.equal(result.kind, 'ok');
  assert.equal(seen.url, '/universidad/inscripciones/lote');
  assert.equal(seen.init.headers.Authorization, 'Bearer T');
  assert.deepEqual(JSON.parse(seen.init.body), { grupos: ['a'] });
});

test('las materias quitables se leen en orden, sin repetir y solo entre las pedidas', () => {
  const asked = ['MAT101', 'FIS101', 'QUI101'];
  assert.deepEqual(dropOrderFrom('', asked), { dropOrder: [], error: null });
  assert.deepEqual(dropOrderFrom('QUI101, FIS101 QUI101', asked), { dropOrder: ['QUI101', 'FIS101'], error: null });
  assert.match(dropOrderFrom('QUI101, XXX999', asked).error, /XXX999/);
  assert.match(dropOrderFrom('QUI 101$', asked).error, /101\$/);
});

test('drop_order solo viaja si hay materias quitables', () => {
  const base = { withToken: true };
  assert.equal('drop_order' in buildCombinationsRequest(base), false);
  assert.equal('drop_order' in buildCombinationsRequest({ ...base, dropOrder: [] }), false);
  assert.deepEqual(buildCombinationsRequest({ ...base, dropOrder: ['QUI101', 'FIS101'] }).drop_order, ['QUI101', 'FIS101']);
  assert.equal('drop_order' in buildAlternativesRequest({ ...base, selection: {} }), false);
  assert.equal('drop_order' in buildAlternativesRequest({ ...base, selection: {}, dropOrder: [] }), false);
});

test('/alternatives lleva drop_order, sin las materias cuyo grupo ya está inscrito', () => {
  const selection = { MAT101: 'MAT-1', FIS101: 'FIS-1', QUI101: 'QUI-1' };
  const base = { withToken: true, selection, dropOrder: ['QUI101', 'FIS101'] };
  assert.deepEqual(buildAlternativesRequest(base).drop_order, ['QUI101', 'FIS101']);
  const enrolled = buildAlternativesRequest({ ...base, enrolled: ['FIS-1'] });
  assert.deepEqual(enrolled.drop_order, ['QUI101']);
  assert.deepEqual(enrolled.enrolled, ['FIS-1']);
  // Si todas las quitables están inscritas, el campo no viaja.
  assert.equal('drop_order' in buildAlternativesRequest({ ...base, dropOrder: ['FIS101'], enrolled: ['FIS-1'] }), false);
  // Un grupo inscrito que ya no está en la selección no cuenta (tampoco viaja en `enrolled`).
  const stale = buildAlternativesRequest({ ...base, enrolled: ['OTRO-1'] });
  assert.deepEqual(stale.drop_order, ['QUI101', 'FIS101']);
  assert.equal('enrolled' in stale, false);
});

test('se avisa de las materias quitadas solo cuando el motor quitó alguna', () => {
  assert.equal(droppedText(undefined), null);
  assert.equal(droppedText([]), null);
  assert.match(droppedText(['FIS101', 'QUI101']), /^Se quitó: FIS101, QUI101\./);
});

test('fechas de un grupo que no dura todo el periodo', () => {
  const dated = { campus: 'Norte', start_date: '2027-02-01', end_date: '2027-03-07' };
  assert.equal(datesText(dated), 'del 01/02/2027 al 07/03/2027');
  assert.equal(datesText({ campus: 'Norte' }), '');
  assert.equal(sectionExtraText(dated), 'Sede: Norte · Fechas: del 01/02/2027 al 07/03/2027');
});

test('dos grupos a la misma hora se reparten en carriles; sin solapamiento, uno solo', () => {
  const slot = (day, start, end) => ({ day, start_minute: start, end_minute: end });
  const blocks = calendarBlocks([
    { course_id: 'A', slots: [slot('monday', 480, 600), slot('tuesday', 480, 600)] },
    { course_id: 'B', slots: [slot('monday', 480, 600)] },
    { course_id: 'C', slots: [slot('monday', 540, 660), slot('tuesday', 600, 720), slot('sunday', 480, 600)] },
    { course_id: 'D', slots: [slot('monday', 660, 720)] },
  ]);
  assert.deepEqual(blocks.map((b) => [b.course, b.day, b.lane, b.lanes]), [
    ['A', 'monday', 0, 3],
    ['A', 'tuesday', 0, 1],
    ['B', 'monday', 1, 3],
    ['C', 'monday', 2, 3],
    ['C', 'tuesday', 0, 1],
    ['D', 'monday', 0, 1],
  ]);
});
