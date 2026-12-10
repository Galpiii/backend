#!/usr/bin/env bash
# 배포하는 동안 nginx로 요청을 계속 보내, 실패한 요청 수와 가장 길게 이어진 실패 구간을 잰다.
# 인증이 필요한 경로라 정상 응답은 401이다. 연결 실패(000)나 5xx는 다운타임으로 센다.
#
# 사용법: DEPLOY_HOME=~/galpi-deploy deploy/measure-downtime.sh [URL]
set -uo pipefail

URL="${1:-http://127.0.0.1:8080/}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RESULT="$(mktemp)"

(
  while :; do
    start=$(date +%s%3N)
    code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 "$URL" || true)
    echo "$start $code"
    sleep 0.05
  done
) > "$RESULT" &
PROBE=$!

"$SCRIPT_DIR/deploy.sh"
DEPLOY_STATUS=$?
sleep 2
kill "$PROBE" 2>/dev/null; wait "$PROBE" 2>/dev/null

awk '
  { total++; ok = ($2 ~ /^(2|3|401|403|404)/) }
  !ok { failed++; if (!in_gap) { gap_start = $1; in_gap = 1 }; last_fail = $1 }
  ok && in_gap { gap = $1 - gap_start; if (gap > max_gap) max_gap = gap; in_gap = 0 }
  END {
    if (in_gap) { gap = last_fail - gap_start; if (gap > max_gap) max_gap = gap }
    printf "요청 %d건, 실패 %d건 (%.2f%%), 최장 실패 구간 %d ms\n",
      total, failed, total ? failed * 100 / total : 0, max_gap
  }' "$RESULT"
awk '{print $2}' "$RESULT" | sort | uniq -c | sed 's/^/  응답코드 /'
rm -f "$RESULT"
exit $DEPLOY_STATUS
