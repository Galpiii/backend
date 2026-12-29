#!/usr/bin/env bash
# load.js 부하 중 앱의 CPU 사용 구간을 JFR로 기록한다.
# 사용법: ./profile.sh [이름]
set -euo pipefail
cd "$(dirname "$0")"

NAME="${1:-profile-$(date +%Y%m%d-%H%M%S)}"
OUT_DIR="${OUT_DIR:-../../perf-testdata/jfr}"
mkdir -p "$OUT_DIR"
OUT_DIR="$(cd "$OUT_DIR" && pwd)"
JFR_FILE=/tmp/galpi.jfr

wait_for_app() {
  for _ in $(seq 1 90); do
    if [ "$(curl -s -o /dev/null -w '%{http_code}' http://localhost:8080/ || true)" != "000" ]; then
      return 0
    fi
    sleep 2
  done
  echo "앱이 3분 안에 뜨지 않았습니다." >&2
  exit 1
}

# JFR 켜고 앱 재시작
export APP_JAVA_TOOL_OPTIONS="-XX:StartFlightRecording=filename=${JFR_FILE},settings=profile,dumponexit=true"
docker compose up -d --force-recreate app
wait_for_app

# 부하 실행 (threshold 초과(99)는 무시)
k6 run -e OUT="$OUT_DIR/$NAME-k6.json" load.js || [ $? -eq 99 ]

# 앱 종료 시 JFR 파일 저장
docker compose stop -t 60 app
docker compose cp "app:$JFR_FILE" "$OUT_DIR/$NAME.jfr"

# JFR 끄고 앱 재시작
unset APP_JAVA_TOOL_OPTIONS
docker compose up -d --force-recreate app

# 메서드별 CPU 사용 요약
docker run --rm -v "$OUT_DIR":/data eclipse-temurin:21-jdk \
  jfr view --width 200 hot-methods "/data/$NAME.jfr" | tee "$OUT_DIR/$NAME-hot-methods.txt"

echo "완료: $OUT_DIR/$NAME.jfr"
