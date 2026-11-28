#!/usr/bin/env bash
# e2e-run.sh —— 一站式 E2E：准备 → 同进程启动后端 → 冒烟 → 清理。
# 用法：bash scripts/e2e-run.sh [port]（默认 8181）
# 设计要点：启动、等待、冒烟、清理在同一前台进程内完成，后端是本脚本的直接子进程，
#          避免 nohup 进程在 CI stage 结束或工具调用结束时失联；trap 保证任何退出都清理。
set -uo pipefail
PORT="${1:-8181}"
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
SERVICE_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
BACKEND_PID=""

cleanup() {
  if [ -n "$BACKEND_PID" ] && kill -0 "$BACKEND_PID" 2>/dev/null; then
    echo "[e2e-run] stop backend pid=$BACKEND_PID (SIGTERM -> @PreDestroy)"
    kill "$BACKEND_PID" 2>/dev/null || true
    for _ in $(seq 1 15); do
      kill -0 "$BACKEND_PID" 2>/dev/null || break
      sleep 1
    done
    kill -9 "$BACKEND_PID" 2>/dev/null || true
  fi
}
trap cleanup EXIT INT TERM

# 解析 Java 与 jar（与 e2e-reset.sh 同口径）
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
  JAVA_BIN="$JAVA_HOME/bin/java"
elif command -v java >/dev/null 2>&1; then
  JAVA_BIN="$(command -v java)"
else
  echo "[e2e-run] ERROR: java not found" >&2; exit 1
fi
JAR="$(ls -1 "$SERVICE_DIR"/target/project-scoring-system-service-*.jar 2>/dev/null | grep -v '/original-' | head -1 || true)"
[ -z "$JAR" ] && { echo "[e2e-run] ERROR: no built jar, run 'mvn package -DskipTests' first" >&2; exit 1; }

echo "[e2e-run] 1/4 prepare test instance"
PREPARE_ONLY=1 bash "$SCRIPT_DIR/e2e-reset.sh" "$PORT"

echo "[e2e-run] 2/4 start backend as managed child process"
cd "$SERVICE_DIR"
export APP_JWT_SECRET="${E2E_JWT_SECRET:-ci-e2e-fixed-secret-for-tests-only-32bytes}"
"$JAVA_BIN" -jar "$JAR" \
  --server.port="$PORT" \
  --spring.datasource.url="jdbc:h2:file:./data/scoring-e2e" \
  --app.run.data-dir=./data/projects-e2e \
  --app.run.container-prefix=scoring-e2e-p \
  --app.seed.demo=false \
  > data/e2e-server.log 2>&1 &
BACKEND_PID=$!
echo "[e2e-run] backend pid=$BACKEND_PID"

# 就绪判定：等管理员账号落库（登录 200）
READY=0
for i in $(seq 1 60); do
  sleep 1
  code=$(curl -s -o /dev/null -w "%{http_code}" -X POST "http://127.0.0.1:$PORT/api/login" \
    -H 'Content-Type: application/json' -d '{"username":"lht","password":"123456"}' 2>/dev/null || true)
  if [ "$code" = "200" ]; then
    echo "[e2e-run] backend ready after ${i}s"; READY=1; break
  fi
  if ! kill -0 "$BACKEND_PID" 2>/dev/null; then
    echo "[e2e-run] ERROR: backend process exited during startup" >&2
    tail -50 data/e2e-server.log >&2 || true
    exit 1
  fi
done
if [ "$READY" -ne 1 ]; then
  echo "[e2e-run] ERROR: backend not ready in 60s" >&2
  tail -50 data/e2e-server.log >&2 || true
  exit 1
fi

echo "[e2e-run] 3/4 smoke test"
set +e
BASE="http://127.0.0.1:$PORT" bash "$SCRIPT_DIR/e2e-smoke.sh"
SMOKE_RC=$?
set -e

echo "[e2e-run] 4/4 done (smoke exit=$SMOKE_RC)"
exit "$SMOKE_RC"
