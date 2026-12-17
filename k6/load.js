import { sleep } from 'k6';
import { textSummary } from 'https://jslib.k6.io/k6-summary/0.1.0/index.js';
import { createAccessToken } from './lib/auth.js';
import { browseFeatureMatch } from './lib/scenario.js';

// 동시 사용자 1 → 10 → 50 → 100명을 차례로 1분씩 유지하며 측정한다.
// VU 1 단계는 경쟁 없는 상태의 응답시간(기준선)이고, 뒤 단계가 여기서 얼마나 느려지는지 본다.
// 맨 앞 30초는 워밍업이라 결과 비교에서 뺀다.
// 각 단계 사이에 10초씩 비워, 앞 단계 요청이 다음 단계 숫자에 섞이지 않게 한다.
const STAGE = '1m';
const GAP = 10; // 초

function step(vus, startSeconds) {
  return {
    executor: 'constant-vus',
    vus,
    duration: STAGE,
    startTime: `${startSeconds}s`,
    gracefulStop: '5s',
    tags: { stage: `vu${vus}` },
  };
}

const STAGES = ['vu1', 'vu10', 'vu50', 'vu100'];
const APIS = ['features', 'match-results', 'match-detail'];

export const options = {
  scenarios: {
    warmup: { ...step(5, 0), duration: '30s', tags: { stage: 'warmup' } },
    vu1: step(1, 30 + GAP),
    vu10: step(10, 30 + GAP + (60 + GAP)),
    vu50: step(50, 30 + GAP + (60 + GAP) * 2),
    vu100: step(100, 30 + GAP + (60 + GAP) * 3),
  },
  thresholds: Object.fromEntries([
    ...STAGES.flatMap((stage) => [
      [`http_req_duration{stage:${stage}}`, ['p(95)<1000']],
      [`http_req_failed{stage:${stage}}`, ['rate<0.01']],
      [`http_reqs{stage:${stage}}`, ['count>0']],
      [`stage_window_ms{stage:${stage}}`, ['max>0']],
    ]),
    ...APIS.map((api) => [`http_req_duration{stage:vu100,name:${api}}`, ['p(95)<1000']]),
  ]),
  summaryTrendStats: ['avg', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

const USER_ID = __ENV.USER_ID || '1';

export function setup() {
  return { token: createAccessToken(USER_ID) };
}

export default function (data) {
  browseFeatureMatch(data.token);
  sleep(1); // 실제 사용자처럼 화면을 보는 시간
}

// 단계별 RPS는 "그 단계 요청 수 / 그 단계의 실제 측정 구간"으로 계산한다.
export function handleSummary(data) {
  const metric = (name, stage) => data.metrics[`${name}{stage:${stage}}`].values;
  const ms = (value) => `${value.toFixed(1)}ms`;

  const rows = STAGES.map((stage) => {
    const count = metric('http_reqs', stage).count;
    const windowSeconds = metric('stage_window_ms', stage).max / 1000;
    const duration = metric('http_req_duration', stage);
    return {
      stage,
      requests: count,
      windowSeconds: Number(windowSeconds.toFixed(2)),
      rps: Number((count / windowSeconds).toFixed(1)),
      med: duration.med,
      p95: duration['p(95)'],
      p99: duration['p(99)'],
      failedRate: metric('http_req_failed', stage).rate,
    };
  });

  const table = [
    '',
    '█ 단계별 결과 (RPS = 요청 수 / 실제 측정 구간)',
    '',
    '| 단계 | 요청 수 | 측정 구간 | RPS | 중앙값 | p95 | p99 | 에러율 |',
    '|---|---|---|---|---|---|---|---|',
    ...rows.map((r) => `| ${r.stage} | ${r.requests} | ${r.windowSeconds}s | ${r.rps} | ${ms(r.med)} | ${ms(r.p95)} | ${ms(r.p99)} | ${(r.failedRate * 100).toFixed(2)}% |`),
    '',
  ].join('\n');

  const output = { stdout: textSummary(data, { indent: ' ', enableColors: true }) + table };
  if (__ENV.OUT) {
    output[__ENV.OUT] = JSON.stringify({ stages: rows, summary: data }, null, 2);
  }
  return output;
}
