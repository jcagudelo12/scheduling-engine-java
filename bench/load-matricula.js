// Prueba del "día de matrícula" con k6 (la orquesta bench/dia-de-matricula.sh; ver bench/results/dia-de-matricula.md).
//
// Cada ITERACIÓN es un estudiante que sigue el flujo real de la página /app/ con la universidad simulada, todo por el
// mismo origen (Traefik del motor):
//   1. POST /universidad/auth/login                  -> token
//   2. POST /combinations                            -> combinaciones (la mayoría sin filtros; una parte con filtros y criterios)
//   3. "pensar" unos segundos y POST /universidad/inscripciones/lote con la combinación elegida (todo o nada)
//   4. si la universidad responde un conflicto (`sin_cupo`, etc.): POST /alternatives y reintenta, hasta MAX_INTENTOS
//      inscripciones; si no quedan opciones o se agotan los intentos, abandona.
//
// Las llegadas siguen un pico de apertura de matrícula (ramping-arrival-rate): rampa fuerte, meseta y descenso. El
// número de estudiantes (ESTUDIANTES) y la duración de la ventana (DURACION) fijan la tasa pico (estudiantes/s).
//
// Salida: una línea `MATR|{json}` por estudiante (console.log en formato raw) con TODOS sus pasos (estado, duración y hora de
// cada llamada) y sus intentos; bench/matricula_resumen.py la lee y calcula percentiles exactos, tasas y la consistencia.
// Además, handleSummary escribe k6-resumen.json en /out (iteraciones descartadas por falta de VUs, etc.).
//
// Medición de sugerencias viejas (SOMBRA, opcional; ver bench/results/dia-de-matricula.md, sección 2026-12-13 "sugerencias frescas"):
// con SOMBRA=1, justo al recibir cada sugerencia (combinación o alternativa) se hace una llamada "sombra" POST /alternatives con esa
// selección y criteria ["seats"], que devuelve el MENOR cupo de la combinación TAL COMO LO SABE EL MOTOR en ese instante (lo que un
// criterio de riesgo de cupo podría usar). Con SOMBRA=2, si ese menor cupo es <= SOMBRA_UMBRAL (5), además se pregunta el cupo de cada
// grupo por separado. Con SOMBRA=3 (como 1) y para uno de cada cuatro estudiantes, además se consulta el menor cupo de CADA una de las
// combinaciones que le devolvió /combinations (`lista_min`): sirve para saber si, dentro de lo que ya se le ofrece, había opciones con más
// cupo (lo que ganaría reordenar por riesgo de cupo sin tocar el solver). Se guardan en cada intento (`sombra`, `seq` = catalog_seq de la sugerencia). No cambia las decisiones del
// estudiante (no consume el generador aleatorio); sí añade 1 a ~7 llamadas baratas al motor por sugerencia.
// FORZAR_CRITERIOS (p. ej. "seats"): criterios que se piden cuando el estudiante no eligió ninguno (experimento "cupo primero").
//
// Variables: TOKENS (opcional, ver abajo), TARGET (http://lb), CLAVE (la clave de demostración de la universidad), ESTUDIANTES, DURACION (s), BASE (código del
// primer estudiante menos 1), MAX_INTENTOS (4), PIENSA_MIN / PIENSA_MAX (s, 1 y 3), SEMILLA, VUS_MAX, PREV_VUS.
import http from 'k6/http';
import exec from 'k6/execution';
import { sleep } from 'k6';
import { SharedArray } from 'k6/data';

const TARGET = __ENV.TARGET || 'http://lb';
const CLAVE = __ENV.CLAVE || '';
const N = parseInt(__ENV.ESTUDIANTES || '1000');
const D = parseFloat(__ENV.DURACION || '100');
const BASE = parseInt(__ENV.BASE || '0');
const MAX_INTENTOS = parseInt(__ENV.MAX_INTENTOS || '4');
const PIENSA_MIN = parseFloat(__ENV.PIENSA_MIN || '1');
const PIENSA_MAX = parseFloat(__ENV.PIENSA_MAX || '3');
const SEMILLA = parseInt(__ENV.SEMILLA || '42');
const TIMEOUT = __ENV.TIMEOUT || '30s';
const SOMBRA = parseInt(__ENV.SOMBRA || '0');
const SOMBRA_UMBRAL = parseInt(__ENV.SOMBRA_UMBRAL || '5');
const FORZAR_CRITERIOS = __ENV.FORZAR_CRITERIOS ? __ENV.FORZAR_CRITERIOS.split(',') : null;
// TOKENS: archivo (visto desde el contenedor de k6) con un token por estudiante, en orden. Con él NO se hace el inicio de sesión: simula
// estudiantes que ya tenían sesión abierta (los tokens duran 10 minutos) y deja ver los límites del resto del flujo sin que bcrypt
// (el inicio de sesión) domine. Los genera `matricula_resumen.py tokens`.
const TOKENS = __ENV.TOKENS ? new SharedArray('tokens', () => JSON.parse(open(__ENV.TOKENS))) : null;

// Forma del pico: 15 % de rampa (de 1/s a la tasa pico), 45 % de meseta y 40 % de descenso hasta el 5 % del pico.
const F_RAMPA = 0.15, F_MESETA = 0.45, F_DESCENSO = 0.40, F_FINAL = 0.05;
const AREA = F_RAMPA / 2 + F_MESETA + (F_DESCENSO * (1 + F_FINAL)) / 2;   // estudiantes = pico * D * AREA
const PICO = N / (AREA * D);

export const options = {
  discardResponseBodies: false,
  summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
  // Umbrales "de adorno" (siempre se cumplen): hacen que k6 calcule las métricas por paso en su resumen.
  thresholds: Object.fromEntries(['login', 'combinaciones', 'inscripcion', 'alternativas'].map((p) => [`http_req_duration{paso:${p}}`, ['max>=0']])),
  scenarios: {
    matricula: {
      executor: 'ramping-arrival-rate',
      startRate: 1,
      timeUnit: '1s',
      preAllocatedVUs: parseInt(__ENV.PREV_VUS || '300'),
      maxVUs: parseInt(__ENV.VUS_MAX || '6000'),
      gracefulStop: '120s',
      stages: [
        { duration: `${Math.round(D * F_RAMPA)}s`, target: Math.max(1, Math.round(PICO)) },
        { duration: `${Math.round(D * F_MESETA)}s`, target: Math.max(1, Math.round(PICO)) },
        { duration: `${Math.round(D * F_DESCENSO)}s`, target: Math.max(1, Math.round(PICO * F_FINAL)) },
      ],
    },
  },
};

// Generador pseudoaleatorio con semilla (mulberry32): el mismo estudiante toma las mismas decisiones en cada corrida.
function rng(seed) {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

const JORNADAS = ['mañana', 'tarde', 'noche'];
const SEDES = ['Fraternidad', 'Robledo', 'Castilla', 'Prado'];
const DIAS = ['monday', 'tuesday', 'wednesday', 'thursday', 'friday', 'saturday'];
const CRITERIOS = ['days', 'gaps', 'seats', 'campus_changes'];

function algunos(r, lista, min, max) {
  const copia = lista.slice();
  for (let i = copia.length - 1; i > 0; i--) {
    const j = Math.floor(r() * (i + 1));
    [copia[i], copia[j]] = [copia[j], copia[i]];
  }
  return copia.slice(0, min + Math.floor(r() * (max - min + 1)));
}

// Mezcla de preferencias: 70 % sin nada, 25 % con filtros (60 % de ellos también con criterios), 5 % solo criterios.
function preferencias(r) {
  const x = r();
  const filtros = {};
  let criterios = null;
  if (x < 0.25) {
    const tipos = algunos(r, ['shifts', 'campuses', 'free_days', 'max_daily_minutes'], 1, 2);
    for (const t of tipos) {
      if (t === 'shifts') filtros.shifts = algunos(r, JORNADAS, 1, 2);
      if (t === 'campuses') filtros.campuses = algunos(r, SEDES, 2, 3);
      if (t === 'free_days') filtros.free_days = algunos(r, DIAS, 1, 2);
      if (t === 'max_daily_minutes') filtros.max_daily_minutes = [360, 480, 600][Math.floor(r() * 3)];
    }
    if (r() < 0.6) criterios = algunos(r, CRITERIOS, 1, 3);
  } else if (x < 0.30) {
    criterios = algunos(r, CRITERIOS, 1, 3);
  }
  return { filtros, criterios, tipo: Object.keys(filtros).length ? 'filtros' : criterios ? 'criterios' : 'nada' };
}

const CAB = { headers: { 'Content-Type': 'application/json' }, timeout: TIMEOUT };

function cuerpoMotor(pref, relajado) {
  const b = {};
  if (!relajado) Object.assign(b, pref.filtros);
  if (pref.criterios) b.criteria = pref.criterios;
  else if (FORZAR_CRITERIOS) b.criteria = FORZAR_CRITERIOS;
  return b;
}

function json(res) {
  try {
    return JSON.parse(res.body);
  } catch (e) {
    return null;
  }
}

// Llamada "sombra": el cupo (menor de la combinación, y de cada grupo si es bajo) que el motor tiene en este instante.
function sombra(llamar, sections, token) {
  const sel = {};
  sections.forEach((s) => (sel[s.course_id] = s.section_id));
  const al = llamar('sombra', '/alternatives', { selection: sel, criteria: ['seats'] }, token);
  if (al.res.status !== 200 || !al.data) return { err: al.res.status };
  const alts = al.data.alternatives || [];
  const ids = sections.map((s) => s.section_id).sort().join(',');
  const propia = alts.find((a) => a.sections.map((s) => s.section_id).sort().join(',') === ids);
  const sinCupo = al.data.conflicts && al.data.conflicts.without_seats ? al.data.conflicts.without_seats.map((c) => c.section) : [];
  const out = { seq: al.data.catalog_seq, valida: !!al.data.selection_valid, min: propia && propia.scores ? propia.scores.seats : null, sin_cupo: sinCupo, t: al.inicio };
  if (SOMBRA === 2 && out.valida && out.min !== null && out.min <= SOMBRA_UMBRAL) {
    out.grupos = {};
    for (const s of sections) {
      const g = llamar('sombra', '/alternatives', { selection: { [s.course_id]: s.section_id }, criteria: ['seats'] }, token);
      const a0 = g.data && g.data.alternatives && g.data.alternatives[0];
      out.grupos[s.section_id] = g.res.status !== 200 ? null : g.data.conflicts.without_seats.length ? 0 : a0 && a0.scores ? a0.scores.seats : null;
    }
  }
  return out;
}

export default function () {
  const idx = exec.scenario.iterationInTest;
  if (idx >= N) return;   // el redondeo de las tasas puede dar unos pocos de más: no se simulan
  const r = rng(SEMILLA * 1000003 + idx * 2654435761);
  const codigo = 'E' + String(BASE + idx + 1).padStart(6, '0');
  const t0 = Date.now();
  const pasos = [];     // [paso, estado, ms, inicio_epoch_ms]
  const intentos = [];  // una entrada por POST /inscripciones/lote
  const rec = { i: idx, e: codigo, t0, pasos, intentos, resultado: null };

  // Cada llamada se mide por separado (paso, estado HTTP, duración y hora de inicio): el resumen calcula los percentiles.
  const llamar = (paso, url, cuerpo, token, etiqueta) => {
    const inicio = Date.now();
    const p = { ...CAB, tags: { paso: etiqueta || paso } };
    if (token) p.headers = { ...CAB.headers, Authorization: `Bearer ${token}` };
    const res = http.post(`${TARGET}${url}`, JSON.stringify(cuerpo), p);
    pasos.push([paso, res.status, Math.round(res.timings.duration), inicio]);
    return { res, inicio, fin: Date.now(), data: json(res) };
  };
  const terminar = (resultado, extra) => {
    rec.resultado = resultado;
    rec.t1 = Date.now();
    Object.assign(rec, extra || {});
    console.log('MATR|' + JSON.stringify(rec));
  };

  // 1. Entrar (o, con TOKENS, llegar con la sesión ya abierta)
  let token;
  if (TOKENS) {
    token = TOKENS[BASE + idx];
  } else {
    const lg = llamar('login', '/universidad/auth/login', { codigo, clave: CLAVE });
    if (lg.res.status !== 200 || !lg.data || !lg.data.token) return terminar('login_fallido');
    token = lg.data.token;
  }

  // 2. Combinaciones (si los filtros no dejan nada, el estudiante los quita una vez)
  const pref = preferencias(r);
  rec.pref = pref.tipo;
  let cb = llamar('combinaciones', '/combinations', cuerpoMotor(pref, false), token);
  let relajado = false;
  if (cb.res.status === 200 && cb.data && cb.data.schedules.length === 0 && pref.tipo !== 'nada' && Object.keys(pref.filtros).length) {
    relajado = true;
    cb = llamar('combinaciones', '/combinations', cuerpoMotor(pref, true), token);
  }
  rec.relajo = relajado;
  if (cb.res.status !== 200 || !cb.data) return terminar('error_motor', { estado: cb.res.status });
  if (cb.data.schedules.length === 0) {
    return terminar('sin_opciones', { sin_opciones: cb.data.courses_without_options ? cb.data.courses_without_options.length : 0 });
  }
  // 60 % elige la primera combinación; el resto, cualquiera de las que se le ofrecen.
  const lista = cb.data.schedules;
  let elegida = r() < 0.6 ? lista[0] : lista[Math.floor(r() * lista.length)];
  let sugerida = { inicio: cb.inicio, fin: cb.fin, seq: cb.data.catalog_seq };   // cuándo pidió y recibió la sugerencia que va a intentar
  rec.n_sugeridas = lista.length;
  if (SOMBRA >= 3 && idx % 4 === 0) {
    rec.lista_min = lista.map((c) => {
      const sb = sombra(llamar, c.sections, token);
      return sb.err ? null : sb.valida ? sb.min : 0;
    });
  }
  if (SOMBRA) sugerida.sombra = sombra(llamar, elegida.sections, token);

  for (let n = 1; n <= MAX_INTENTOS; n++) {
    // 3. Pensar y, luego, inscribir
    sleep(PIENSA_MIN + r() * (PIENSA_MAX - PIENSA_MIN));
    const grupos = elegida.sections.map((s) => s.section_id).sort();
    const sel = {};
    elegida.sections.forEach((s) => (sel[s.course_id] = s.section_id));
    const ins = llamar('inscripcion', '/universidad/inscripciones/lote', { grupos }, token);
    const intento = { n, grupos, estado: ins.res.status, t_sug_ini: sugerida.inicio, t_sug_fin: sugerida.fin, t_ins: ins.inicio, seq: sugerida.seq, sombra: sugerida.sombra };
    intentos.push(intento);
    if (ins.res.status === 201) return terminar('inscrito', { creditos: ins.data ? ins.data.creditos : null });
    const codigoErr = ins.data && ins.data.codigo;
    intento.codigo = codigoErr || null;
    intento.fallido = (ins.data && ins.data.grupo) || null;
    if (ins.res.status !== 409 && ins.res.status !== 422) {
      // 5xx, 429, tiempo agotado...: no se sabe si la universidad alcanzó a inscribir. Se abandona y la consistencia lo revisa.
      return terminar(ins.res.status === 401 ? 'sesion_vencida' : 'error_inscripcion', { estado: ins.res.status });
    }
    if (n === MAX_INTENTOS) return terminar('agoto_intentos');

    // 4. Conflicto: pedir alternativas que conserven lo posible y reintentar
    sleep(0.3 + r() * 0.7);
    const al = llamar('alternativas', '/alternatives', { ...cuerpoMotor(pref, relajado), selection: sel }, token);
    if (al.res.status !== 200 || !al.data) return terminar('error_motor', { estado: al.res.status });
    const sinCupo = (al.data.conflicts && al.data.conflicts.without_seats ? al.data.conflicts.without_seats : []).map((c) => c.section);
    // "Sugerencia vieja": el motor todavía da por buena (con cupo) la selección o el grupo que la universidad ya agotó.
    intento.vieja_al_pedir_alt = codigoErr === 'sin_cupo' ? !sinCupo.includes(intento.fallido) : null;
    const alts = al.data.alternatives || [];
    if (alts.length === 0) return terminar('sin_opciones', { alternativas_vacias: true });
    const clave = (a) => a.sections.map((s) => s.section_id).sort().join(',');
    const igual = alts.findIndex((a) => clave(a) !== grupos.join(','));
    elegida = igual >= 0 ? alts[igual] : alts[0];
    intento.repite_mismos_grupos = igual < 0;
    sugerida = { inicio: al.inicio, fin: al.fin, seq: al.data.catalog_seq };
    if (SOMBRA) sugerida.sombra = sombra(llamar, elegida.sections, token);
  }
  terminar('agoto_intentos');
}

export function handleSummary(data) {
  const m = data.metrics;
  const v = (nombre, campo) => (m[nombre] && m[nombre].values ? m[nombre].values[campo] : null);
  const resumen = {
    estudiantes_pedidos: N,
    tasa_pico_estudiantes_s: PICO,
    iteraciones: v('iterations', 'count'),
    descartadas_sin_vus: v('dropped_iterations', 'count') || 0,
    vus_max: v('vus_max', 'max'),
    http_reqs: v('http_reqs', 'count'),
    http_req_failed_rate: v('http_req_failed', 'rate'),
    por_paso: {},
  };
  for (const k of Object.keys(m)) {
    const f = /^http_req_duration\{paso:(\w+)\}$/.exec(k);
    if (f) resumen.por_paso[f[1]] = m[k].values;
  }
  return { '/out/k6-resumen.json': JSON.stringify(resumen, null, 2) };
}
