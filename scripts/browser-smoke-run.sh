#!/usr/bin/env bash
# browser-smoke-run.sh —— 浏览器冒烟一站式（门禁 8）
# 前台完成：准备 E2E fixture → 起后端 → 跑 puppeteer 遍历 → 清理。
# 后端作为本脚本子进程，避免 nohup 进程在 Bash 工具/CI stage 结束时失联。
# 用法：bash scripts/browser-smoke-run.sh [port]   默认 8181
set -uo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PORT="${1:-8181}"
cd "$ROOT/server"

# 需要 jar；没有则先 package
JAR=$(ls -1 target/*.jar 2>/dev/null | head -1)
if [ -z "$JAR" ]; then
  echo "[smoke] 未找到 jar，先 mvn package..."
  mvn -B -q package -DskipTests > /tmp/smoke-package.log 2>&1 || { tail -30 /tmp/smoke-package.log; exit 1; }
  JAR=$(ls -1 target/*.jar 2>/dev/null | head -1)
fi

echo "[smoke] 准备 E2E fixture（不动开发实例）..."
PREPARE_ONLY=1 bash scripts/e2e-reset.sh "$PORT" > /tmp/smoke-prep.log 2>&1 || { tail -20 /tmp/smoke-prep.log; exit 1; }

echo "[smoke] 启动后端 :$PORT ..."
APP_JWT_SECRET="${E2E_JWT_SECRET:-ci-e2e-fixed-secret-for-tests-only-32bytes}" \
  java -jar "$JAR" \
  --server.port="$PORT" \
  --spring.datasource.url="jdbc:h2:file:./data/scoring-e2e" \
  --app.run.data-dir=./data/projects-e2e \
  --app.run.container-prefix=scoring-e2e-p \
  --app.seed.demo=false \
  > data/browser-smoke-server.log 2>&1 &
BPID=$!
cleanup() {
  kill "$BPID" 2>/dev/null || true
  wait "$BPID" 2>/dev/null || true
}
trap cleanup EXIT INT TERM

READY=0
for i in $(seq 1 60); do
  code=$(curl -s -o /dev/null -w "%{http_code}" -X POST "http://127.0.0.1:$PORT/api/login" \
    -H 'Content-Type: application/json' \
    -d '{"username":"lht","password":"123456","role":"TEACHER"}' 2>/dev/null || true)
  if [ "$code" = "200" ]; then echo "[smoke] 后端就绪 (${i}s)"; READY=1; break; fi
  sleep 1
done
if [ "$READY" -ne 1 ]; then
  echo "[smoke] 后端未就绪，日志尾部：" >&2; tail -30 data/browser-smoke-server.log >&2; exit 1
fi

cd "$ROOT"
echo "[smoke] 浏览器遍历（console error 门禁）..."
BASE_URL="http://127.0.0.1:$PORT" node web/test/browser-smoke.mjs
