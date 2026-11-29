#!/usr/bin/env bash
# e2e-reset.sh —— 重置 8181 测试实例：停旧进程、归档旧夹具与测试库、重建 fixture 静态站、重启后端。
# 用法：bash scripts/e2e-reset.sh [port]   （默认 8181，仅用于测试，不影响用户 8180 实例）
# 环境要求：Java 21 在 PATH（CI 用 Java 镜像）、jar 已构建（mvn package）、curl、git。
#   macOS 本地若 java 不在 PATH，可显式传 JAVA_HOME：
#   JAVA_HOME=/opt/homebrew/opt/openjdk@21 bash scripts/e2e-reset.sh 8181
set -euo pipefail
PORT="${1:-8181}"
SERVICE_DIR="$(cd "$(dirname "$0")/.." && pwd)"

# 跨平台解析 Java：优先使用传入的 JAVA_HOME，否则用 PATH 中的 java
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
  JAVA_BIN="$JAVA_HOME/bin/java"
elif command -v java >/dev/null 2>&1; then
  JAVA_BIN="$(command -v java)"
else
  echo "[reset] ERROR: java not found in PATH and JAVA_HOME not set" >&2
  exit 1
fi

# 动态解析 jar 路径，避免写死版本号
JAR="$(ls -1 "$SERVICE_DIR"/target/project-scoring-system-service-*.jar 2>/dev/null | grep -v '/original-' | head -1 || true)"
if [ -z "$JAR" ]; then
  echo "[reset] ERROR: no built jar in target/, run 'mvn package -DskipTests' first" >&2
  exit 1
fi

echo "[reset] use java: $JAVA_BIN"
echo "[reset] use jar:  $JAR"

echo "[reset] kill port $PORT ..."
# 跨平台端口检测：优先 lsof（macOS），其次 fuser（Linux），最后 pkill 兜底
if command -v lsof >/dev/null 2>&1; then
  PIDS="$(lsof -ti:"$PORT" 2>/dev/null || true)"
elif command -v fuser >/dev/null 2>&1; then
  PIDS="$(fuser "$PORT"/tcp 2>/dev/null || true)"
else
  PIDS=""
fi
for pid in $PIDS; do kill -9 "$pid" 2>/dev/null || true; done
[ -n "$PIDS" ] && sleep 1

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
echo "[reset] archive test db + sandbox data ..."
rm -f data/scoring-e2e.mv.db data/scoring-e2e.trace.db
# 不批量删除旧夹具：一次 E2E 可能留下上百个文件，rm -rf 会触发环境的安全删除保护。
# 改为重命名归档（server/data/projects* 已被 .gitignore 忽略），每次使用干净目录，语义等价且无破坏性。
if [ -d data/projects-e2e ]; then
  ARCHIVE="data/projects-e2e.prev-$(date +%Y%m%d-%H%M%S)-$$"
  mv data/projects-e2e "$ARCHIVE"
  echo "[reset] archived old fixture -> $ARCHIVE"
fi

echo "[reset] rebuild fixture static site ..."
mkdir -p data/projects-e2e/fixture
cd data/projects-e2e/fixture
git init -q -b main . 2>/dev/null || git init -q .
printf '<!DOCTYPE html>\n<html lang="zh"><head><meta charset="UTF-8"><title>E2E Fixture 静态站</title></head>\n<body><h1>E2E Fixture</h1><p>自动化测试用静态站</p></body>\n</html>\n' > index.html
git add index.html
git -c user.email=e2e@test -c user.name=e2e commit -qm init 2>/dev/null || true

cd "$SERVICE_DIR"

# PREPARE_ONLY=1：只做清理与 fixture 准备，不启动后端（供 e2e-run.sh 同进程启动用）
if [ "${PREPARE_ONLY:-0}" = "1" ]; then
  echo "[reset] PREPARE_ONLY=1, skip backend start"
  exit 0
fi

echo "[reset] start backend on :$PORT ..."
# E2E 固定密钥（仅测试用，≥32 字节）；与生产同源走 APP_JWT_SECRET 环境变量
export APP_JWT_SECRET="${E2E_JWT_SECRET:-ci-e2e-fixed-secret-for-tests-only-32bytes}"
nohup "$JAVA_BIN" -jar "$JAR" \
  --server.port="$PORT" \
  --spring.datasource.url="jdbc:h2:file:./data/scoring-e2e" \
  --app.run.data-dir=./data/projects-e2e \
  --app.run.container-prefix=scoring-e2e-p \
  --app.seed.demo=false \
  > data/e2e-server.log 2>&1 &

# 就绪判定必须等"管理员已落库"：应用 started 与 DataInitializer 建号之间有短暂窗口，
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
tail -50 data/e2e-server.log >&2 || true
exit 1
