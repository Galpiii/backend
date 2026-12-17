import crypto from 'k6/crypto';
import encoding from 'k6/encoding';

// 앱과 같은 .env.perf에서 JWT 설정을 읽는다. 비밀값을 명령어에 직접 쓰지 않기 위해서다.
// open()은 init 단계에서만 쓸 수 있다. import.meta.resolve로 이 파일 기준 경로를 만든다.
const env = Object.fromEntries(
  open(import.meta.resolve('../.env.perf'))
    .split('\n')
    .filter((line) => line.includes('='))
    .map((line) => [line.slice(0, line.indexOf('=')), line.slice(line.indexOf('=') + 1)]),
);

// 앱의 JwtTokenProvider와 같은 형식으로 액세스 토큰을 만든다.
export function createAccessToken(userId) {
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
