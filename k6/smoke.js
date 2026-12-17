import http from 'k6/http';
import crypto from 'k6/crypto';
import encoding from 'k6/encoding';
import { check, sleep } from 'k6';

// 1명이 10초 동안 조회 API 3개를 반복 호출해서 200이 나오는지만 확인한다.
export const options = {
  vus: 1,
  duration: '10s',
  thresholds: {
    checks: ['rate==1.0'], // 응답 확인이 하나라도 실패하면 테스트 실패
  },
};

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const USER_ID = __ENV.USER_ID || '1';
const PROJECT_ID = __ENV.PROJECT_ID || '1';
const SPEC_ID = __ENV.SPEC_ID || '1';
const FEATURE_ID = __ENV.FEATURE_ID || '10';

// 앱과 같은 .env.perf에서 JWT 설정을 읽는다. 비밀값을 명령어에 직접 쓰지 않기 위해서다.
const env = Object.fromEntries(
  open('./.env.perf')
    .split('\n')
    .filter((line) => line.includes('='))
    .map((line) => [line.slice(0, line.indexOf('=')), line.slice(line.indexOf('=') + 1)]),
);

// 액세스토큰 직접 생성
function createAccessToken(userId) {
  const now = Math.floor(Date.now() / 1000);
  const header = encoding.b64encode(JSON.stringify({ alg: 'HS256' }), 'rawurl');
  const payload = encoding.b64encode(
    JSON.stringify({
      sub: String(userId),
      iss: env.JWT_ISSUER,
      jti: `k6-${now}`,
      typ: 'ACCESS',
      iat: now,
      exp: now + 60 * 60,
    }),
    'rawurl',
  );
  const signature = crypto.hmac('sha256', env.JWT_SECRET, `${header}.${payload}`, 'base64rawurl');
  return `${header}.${payload}.${signature}`;
}

// setup()은 테스트 시작 전에 한 번만 실행되고, 반환값이 모든 VU에 전달된다.
export function setup() {
  return { token: createAccessToken(USER_ID) };
}

export default function (data) {
  const params = { headers: { Authorization: `Bearer ${data.token}` } };

  const features = http.get(`${BASE_URL}/feature-specs/${SPEC_ID}/features`, params);
  check(features, { '기능 목록 200': (r) => r.status === 200 });

  const results = http.get(`${BASE_URL}/projects/${PROJECT_ID}/feature-match-results`, params);
  check(results, { '대조 결과 목록 200': (r) => r.status === 200 });

  const detail = http.get(`${BASE_URL}/features/${FEATURE_ID}/feature-match-result`, params);
  check(detail, { '기능별 대조 결과 200': (r) => r.status === 200 });

  sleep(1);
}
