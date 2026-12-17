import http from 'k6/http';
import { check } from 'k6';
import { markRequestEnd } from './stage-window.js';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const PROJECT_ID = __ENV.PROJECT_ID || '1';
const SPEC_ID = __ENV.SPEC_ID || '1';
const FEATURE_ID = __ENV.FEATURE_ID || '10';

// 사용자가 기능대조 화면에서 하는 조회 3개. 요청마다 name 태그를 붙여 API별로 결과를 나눠 본다.
export function browseFeatureMatch(token) {
  const headers = { Authorization: `Bearer ${token}` };

  const features = http.get(`${BASE_URL}/feature-specs/${SPEC_ID}/features`, {
    headers,
    tags: { name: 'features' },
  });
  markRequestEnd();
  check(features, { '기능 목록 200': (r) => r.status === 200 });

  const results = http.get(`${BASE_URL}/projects/${PROJECT_ID}/feature-match-results`, {
    headers,
    tags: { name: 'match-results' },
  });
  markRequestEnd();
  check(results, { '대조 결과 목록 200': (r) => r.status === 200 });

  const detail = http.get(`${BASE_URL}/features/${FEATURE_ID}/feature-match-result`, {
    headers,
    tags: { name: 'match-detail' },
  });
  markRequestEnd();
  check(detail, { '기능별 대조 결과 200': (r) => r.status === 200 });
}
