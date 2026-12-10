#!/usr/bin/env bash
# blue/green 무중단 배포.
#   1. 새 이미지를 빌드한다.
#   2. 쉬고 있는 색(blue/green)을 새 이미지로 띄운다.
#   3. 그 색이 응답할 때까지 기다린다. 실패하면 새 컨테이너만 내리고 기존 색은 그대로 둔다.
#   4. nginx upstream을 새 색으로 바꾸고 reload한다(진행 중인 연결은 끊지 않는다).
#   5. 이전 색을 graceful shutdown으로 내린다.
#
# 사용법: DEPLOY_HOME=~/galpi-deploy deploy/deploy.sh [이미지 태그]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
: "${DEPLOY_HOME:?DEPLOY_HOME을 지정해야 한다 (예: ~/galpi-deploy)}"
export DEPLOY_HOME

TAG="${1:-$(git -C "$REPO_DIR" rev-parse --short HEAD)}"
export APP_IMAGE="galpi-backend:$TAG"

HEALTH_TIMEOUT="${HEALTH_TIMEOUT:-180}"
UPSTREAM_FILE="$DEPLOY_HOME/nginx/upstream.conf"
ACTIVE_FILE="$DEPLOY_HOME/active-color"

compose() {
  docker compose -f "$SCRIPT_DIR/docker-compose.yml" --env-file "$DEPLOY_HOME/.env" "$@"
}

log() { echo "[deploy $(date '+%H:%M:%S')] $*"; }

write_upstream() {
  local color="$1"
  mkdir -p "$(dirname "$UPSTREAM_FILE")"
  cat > "$UPSTREAM_FILE.tmp" <<EOF
upstream galpi_app {
    server app-$color:8080;
    keepalive 16;
}
EOF
  mv "$UPSTREAM_FILE.tmp" "$UPSTREAM_FILE"
}

port_of() { [ "$1" = blue ] && echo 8081 || echo 8082; }

# 앱에 별도 헬스 엔드포인트가 없어서, 인증이 필요한 경로에 요청해 Spring이 응답하는지 본다.
# 내장 톰캣은 컨텍스트(DB 연결, Flyway 마이그레이션 포함) 기동이 끝난 뒤에 요청을 받으므로,
# 401/403/404 같은 응답이 오면 앱이 요청을 처리할 준비가 됐다는 뜻이다.
wait_healthy() {
  local port="$1" deadline=$((SECONDS + HEALTH_TIMEOUT)) code
  while [ $SECONDS -lt $deadline ]; do
    code="$(curl -s -o /dev/null -w '%{http_code}' --max-time 3 "http://127.0.0.1:$port/" || true)"
    case "$code" in
      2??|3??|401|403|404) log "포트 $port 응답 $code"; return 0 ;;
    esac
    sleep 2
  done
  return 1
}

mkdir -p "$DEPLOY_HOME/logs/blue" "$DEPLOY_HOME/logs/green"

ACTIVE="$(cat "$ACTIVE_FILE" 2>/dev/null || echo none)"
if [ "$ACTIVE" = blue ]; then NEXT=green; else NEXT=blue; fi
log "현재 활성: $ACTIVE → 새 버전: $NEXT ($APP_IMAGE)"

log "이미지 빌드"
docker build -t "$APP_IMAGE" -t galpi-backend:latest "$REPO_DIR"

# 첫 배포라면 nginx가 바라볼 upstream 파일이 아직 없다. 새 색을 미리 적어 둔다.
[ -f "$UPSTREAM_FILE" ] || write_upstream "$NEXT"

log "DB/Redis/nginx 기동 확인"
compose up -d --wait postgres redis
compose up -d nginx

log "app-$NEXT 기동"
compose up -d --no-deps --force-recreate "app-$NEXT"

if ! wait_healthy "$(port_of "$NEXT")"; then
  log "app-$NEXT 가 ${HEALTH_TIMEOUT}초 안에 응답하지 않음. 배포 중단, 기존 버전($ACTIVE) 유지"
  compose logs --tail 100 "app-$NEXT" || true
  compose stop "app-$NEXT" || true
  exit 1
fi

log "nginx 전환: app-$NEXT"
write_upstream "$NEXT"
compose exec -T nginx nginx -t
compose exec -T nginx nginx -s reload
echo "$NEXT" > "$ACTIVE_FILE"

if [ "$ACTIVE" != none ]; then
  log "이전 버전 app-$ACTIVE 종료"
  compose stop "app-$ACTIVE"
fi

if grep -q '^CLOUDFLARE_TUNNEL_TOKEN=.\+' "$DEPLOY_HOME/.env"; then
  compose --profile tunnel up -d cloudflared
fi

docker image prune -f >/dev/null 2>&1 || true
log "배포 완료: app-$NEXT ($APP_IMAGE)"
