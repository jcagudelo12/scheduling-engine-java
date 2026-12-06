// Latencia de las primeras solicitudes tras /ready (bench/aot-compare.sh, ADR 0015): una tasa moderada y constante, con la
// mezcla 80 % /combinations y 20 % /alternatives de bench/load-pico.js, y se mide por separado el principio (las primeras
// FIRST solicitudes, donde pesa lo que la JVM aún no ha cargado ni compilado) y el resto. Sin autenticación (SCHED_AUTH=none).
//
// Variables: TARGET, RATE (solicitudes/s), TOTAL (solicitudes), FIRST (tamaño del tramo inicial), DATA_DIR (carpeta de los datos, /data), COMBOS_FILE, ALTS_FILE, OUT (resumen JSON).
import http from 'k6/http';
import exec from 'k6/execution';
import { SharedArray } from 'k6/data';
import { Trend, Counter } from 'k6/metrics';

const TARGET = __ENV.TARGET || 'http://localhost:8080';
const RATE = parseInt(__ENV.RATE || '400');
const TOTAL = parseInt(__ENV.TOTAL || '2000');
const FIRST = parseInt(__ENV.FIRST || '500');

const combos = new SharedArray('combos', () => JSON.parse(open((__ENV.DATA_DIR || '/data') + '/' + (__ENV.COMBOS_FILE || 'students.json'))).map((s) => JSON.stringify(s)));
const alts = new SharedArray('alts', () => JSON.parse(open((__ENV.DATA_DIR || '/data') + '/' + (__ENV.ALTS_FILE || 'alternatives.json'))).map((s) => JSON.stringify(s)));

const first = new Trend('lat_first', true);
const rest = new Trend('lat_rest', true);
const all = new Trend('lat_all', true);
const bad = new Counter('bad_status');

export const options = {
  scenarios: {
    first: {
      executor: 'constant-arrival-rate', rate: RATE, timeUnit: '1s', duration: Math.ceil(TOTAL / RATE) + 's',
      preAllocatedVUs: 200, maxVUs: 1000,
    },
  },
  discardResponseBodies: true,
  summaryTrendStats: ['med', 'p(90)', 'p(99)', 'max', 'count'],
};

export default function () {
  const n = exec.scenario.iterationInTest;
  if (n >= TOTAL) return;
  const isAlt = n % 5 === 4;
  const body = isAlt ? alts[n % alts.length] : combos[n % combos.length];
  const res = http.post(TARGET + (isAlt ? '/alternatives' : '/combinations'), body, { headers: { 'content-type': 'application/json' } });
  if (res.status !== 200 && res.status !== 422) bad.add(1);
  const ms = res.timings.duration;
  all.add(ms);
  (n < FIRST ? first : rest).add(ms);
}

export function handleSummary(data) {
  const t = (name) => {
    const v = (data.metrics[name] || {}).values || {};
    return { count: v.count, p50: v.med, p90: v['p(90)'], p99: v['p(99)'], max: v.max };
  };
  const out = { first: t('lat_first'), rest: t('lat_rest'), all: t('lat_all'),
    bad: ((data.metrics.bad_status || {}).values || {}).count || 0,
    dropped: ((data.metrics.dropped_iterations || {}).values || {}).count || 0 };
  return { [__ENV.OUT || '/tmp/first-requests.json']: JSON.stringify(out) };
}
