#!/usr/bin/env bash

set -euo pipefail

REPO_DIR="$(cd "$(dirname "$0")/.." && pwd)"
DEPLOY_DIR="${DEPLOY_DIR:-$HOME/yeonji/galpi/deploy}"
cd "$DEPLOY_DIR"

# 1. 지금 켜진 색 확인
if grep -q app-blue nginx/upstream.conf; then
  CURRENT=blue;  NEXT=green; NEXT_PORT=8082
else
  CURRENT=green; NEXT=blue;  NEXT_PORT=8081
fi
echo "현재: $CURRENT → 새 버전: $NEXT"

# 2. 새 이미지 빌드 (지금 받은 저장소 코드로)
docker build -t galpi-backend:latest "$REPO_DIR"

# 3. 쉬던 색을 새 이미지로 기동
docker compose up -d --no-deps --force-recreate "app-$NEXT"

# 4. 새 버전이 응답할 때까지 최대 3분 대기
for i in $(seq 1 90); do
  CODE=$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:$NEXT_PORT/" || true)
  if [ "$CODE" = "401" ]; then
    echo "app-$NEXT 준비 완료"
    break
  fi
  if [ "$i" = "90" ]; then
    echo "app-$NEXT 가 응답하지 않음. 전환하지 않고 중단 (기존 $CURRENT 유지)"
    docker compose logs --tail 50 "app-$NEXT"
    docker compose stop "app-$NEXT"
    exit 1
  fi
  sleep 2
done

# 5. nginx 전환
sed -i "s/app-$CURRENT/app-$NEXT/" nginx/upstream.conf
docker compose exec -T nginx nginx -t
docker compose exec -T nginx nginx -s reload
echo "nginx → app-$NEXT"

# 6. 이전 버전 종료
docker compose stop "app-$CURRENT"
echo "배포 완료: app-$NEXT"