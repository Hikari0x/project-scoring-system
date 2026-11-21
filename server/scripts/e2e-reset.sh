#!/usr/bin/env bash
# e2e-reset.sh —— 重置 8181 测试实例：杀掉旧进程、清空测试库与沙箱数据、重建 fixture 静态站、重启后端。
# 用法：bash scripts/e2e-reset.sh [port]   （默认 8181，仅用于本地 E2E，不影响用户 8180 实例）
set -euo pipefail
PORT="${1:-8181}"
SERVICE_DIR="$(cd "$(dirname "$0")/.." && pwd)"
JAVA_HOME_21="/opt/homebrew/Cellar/openjdk@21/21.0.13.0.3/libexec/openjdk.jdk/Contents/Home"

echo "[reset] kill port $PORT ..."
for pid in $(lsof -ti:"$PORT" 2>/dev/null || true); do kill -9 "$pid" 2>/dev/null || true; done
sleep 1

# 清理 E2E 遗留容器（SIGKILL 评分实例不会触发 @PreDestroy，容器不会自行退出）。
# E2E 实例的容器/镜像统一用 scoring-e2e-p 前缀（启动参数 --app.run.container-prefix），
# 与用户 8180 实例（scoring-p 前缀）在同一 Docker daemon 下互不干扰。
echo "[reset] remove leftover e2e containers ..."
if command -v docker >/dev/null 2>&1 && docker info >/dev/null 2>&1; then
  docker ps -aq --filter "name=scoring-e2e-p" | xargs -r docker rm -f >/dev/null 2>&1 || true
  docker images --format "{{.Repository}}" | grep "^scoring-e2e-p" | xargs -r docker rmi -f >/dev/null 2>&1 || true
else
  echo "[reset] docker not running, skip container cleanup"
fi

cd "$SERVICE_DIR"
echo "[reset] clean test db + sandbox data ..."
rm -f data/scoring-e2e.mv.db data/scoring-e2e.trace.db
rm -rf data/projects-e2e

echo "[reset] rebuild fixture static site ..."
mkdir -p data/projects-e2e/fixture
cd data/projects-e2e/fixture
git init -q -b main . 2>/dev/null || git init -q .
printf '<!DOCTYPE html>\n<html lang="zh"><head><meta charset="UTF-8"><title>E2E Fixture 静态站</title></head>\n<body><h1>E2E Fixture</h1><p>自动化测试用静态站</p></body>\n</html>\n' > index.html
git add index.html
git -c user.email=e2e@test -c user.name=e2e commit -qm init 2>/dev/null || true

cd "$SERVICE_DIR"
export JAVA_HOME="$JAVA_HOME_21"
echo "[reset] start backend on :$PORT ..."
nohup "$JAVA_HOME/bin/java" -jar target/project-scoring-system-service-1.0.0.jar \
  --server.port="$PORT" \
  --spring.datasource.url="jdbc:h2:file:./data/scoring-e2e" \
  --app.run.data-dir=./data/projects-e2e \
  --app.run.container-prefix=scoring-e2e-p \
  --app.seed.demo=false \
  > data/e2e-server.log 2>&1 &

# 就绪判定必须等“管理员已落库”：应用 started 与 DataInitializer 建号之间有短暂窗口，
# 若只探端口/参数校验（400/401），后续用例会撞上 401。
for i in $(seq 1 60); do
  sleep 1
  code=$(curl -s -o /dev/null -w "%{http_code}" -X POST "http://127.0.0.1:$PORT/api/login" \
    -H 'Content-Type: application/json' -d '{"username":"lht","password":"123456"}' 2>/dev/null || true)
  if [ "$code" = "200" ]; then
    echo "[reset] backend ready after ${i}s (admin login HTTP=200)"
    exit 0
  fi
done
echo "[reset] backend NOT ready in 60s (admin login still not 200); check data/e2e-server.log" >&2
exit 1
