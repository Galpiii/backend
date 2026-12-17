import { sleep } from 'k6';
import { createAccessToken } from './lib/auth.js';
import { browseFeatureMatch } from './lib/scenario.js';

// 1명이 10초 동안 조회 API 3개를 반복 호출해서 200이 나오는지만 확인한다.
export const options = {
  vus: 1,
  duration: '10s',
  thresholds: {
    checks: ['rate==1.0'], // 응답 확인이 하나라도 실패하면 테스트 실패
  },
};

const USER_ID = __ENV.USER_ID || '1';

// setup()은 테스트 시작 전에 한 번만 실행되고, 반환값이 모든 VU에 전달된다.
export function setup() {
  return { token: createAccessToken(USER_ID) };
}

export default function (data) {
  browseFeatureMatch(data.token);
  sleep(1);
}
