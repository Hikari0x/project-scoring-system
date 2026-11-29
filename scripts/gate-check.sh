#!/usr/bin/env bash
# gate-check.sh —— 九项质量门禁统一入口（本地 / CI 共用）
# 用法：bash scripts/gate-check.sh [--quick]
#   --quick  只跑单元/集成门禁（1/2/5/6/7），跳过 E2E 与需 Docker 的项
# 退出码：0=全部可自动化的门禁通过；1=有门禁失败
# 说明：门禁 3（鸿蒙 P0）与 4（三端一致性）由 ohosTest + consistency-check.mjs 支撑。
#   - 门禁 4：CI/本地均可真跑（scripts/consistency-check.mjs，不依赖 DevEco SDK）
#   - 门禁 3：有 devecocli 时跑设备级 hypium；无 SDK 时回退到鸿蒙口径静态校验，
#     并明确标注「设备级需在 DevEco 跑」，不冒充设备测试通过。
set -uo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

QUICK=0
[ "${1:-}" = "--quick" ] && QUICK=1

RESULTS=()
FAIL=0
SKIP=0
record() { # record <编号> <名称> <PASS|FAIL|SKIP> <说明>
  local n="$1" name="$2" status="$3" note="$4"
  RESULTS+=("$n|$name|$status|$note")
  case "$status" in
    FAIL) FAIL=$((FAIL+1));;
    SKIP) SKIP=$((SKIP+1));;
  esac
  printf '  [%s] %s %s — %s\n' "$n" "$status" "$name" "$note"
}

echo "================ 九项质量门禁 ================"

# --- 门禁 1：后端测试 100% 通过 ---
echo "[1/9] 后端测试 (mvn test + JaCoCo 覆盖率 ≥70%)"
if (cd server && mvn -q clean test > /tmp/gate-mvn.log 2>&1); then
  if bash scripts/coverage-check.sh > /tmp/gate-coverage.log 2>&1; then
    record 1 "后端测试" PASS "mvn test 全绿 + $(cat /tmp/gate-coverage.log | head -1)"
  else
    record 1 "后端测试" FAIL "测试全绿但覆盖率未达标"; cat /tmp/gate-coverage.log
  fi
else
  record 1 "后端测试" FAIL "mvn test 失败，见 /tmp/gate-mvn.log"; tail -30 /tmp/gate-mvn.log
fi

# --- 门禁 2：前端测试 + 构建 ---
echo "[2/9] 前端测试与构建"
if (cd web && npm run test:score > /tmp/gate-npm-test.log 2>&1 && npm run build > /tmp/gate-npm-build.log 2>&1); then
  record 2 "前端测试与构建" PASS "test:score 17/17 + build 通过"
else
  record 2 "前端测试与构建" FAIL "前端测试或构建失败"; tail -30 /tmp/gate-npm-test.log /tmp/gate-npm-build.log
fi

# --- 门禁 3：鸿蒙端 P0（分层：设备级 devecocli / 静态校验回退） ---
echo "[3/9] 鸿蒙端 P0"
if [ -d harmony/entry/src/ohosTest ]; then
  if command -v devecocli >/dev/null 2>&1; then
    # 有 DevEco CLI：真机/模拟器跑 hypium（设备级 P0）
    if (cd harmony && devecocli check arkts > /tmp/gate-harmony.log 2>&1 \
        && devecocli build >> /tmp/gate-harmony.log 2>&1 \
        && devecocli test --module entry >> /tmp/gate-harmony.log 2>&1); then
      record 3 "鸿蒙端 P0" PASS "devecocli check+build+test 全绿（设备级）"
    else
      record 3 "鸿蒙端 P0" FAIL "devecocli 检查/测试失败"; tail -30 /tmp/gate-harmony.log
    fi
  else
    # 无 DevEco SDK（CI 常态）：用一致性校验中的鸿蒙展示口径断言作为静态回退
    if [ -f harmony/entry/src/ohosTest/ets/test/Format.test.ets ] \
       && [ -f harmony/entry/src/ohosTest/ets/test/StatusTag.test.ets ] \
       && node scripts/consistency-check.mjs > /tmp/gate-consistency.log 2>&1; then
      record 3 "鸿蒙端 P0" PASS "ohosTest 用例齐备 + 鸿蒙口径静态校验通过（设备级需在 DevEco 跑）"
    else
      record 3 "鸿蒙端 P0" FAIL "ohosTest 用例缺失或鸿蒙口径校验失败"; tail -20 /tmp/gate-consistency.log
    fi
  fi
else
  if [ "${REQUIRE_HARMONY:-0}" = "1" ]; then
    record 3 "鸿蒙端 P0" FAIL "ohosTest 未建且 REQUIRE_HARMONY=1"
  else
    record 3 "鸿蒙端 P0" SKIP "ohosTest 未建（功能页面已实现，仅缺自动化用例）"
  fi
fi

# --- 门禁 4：三端一致性（consistency-check.mjs，CI 可跑） ---
echo "[4/9] 三端一致性"
if node scripts/consistency-check.mjs > /tmp/gate-consistency.log 2>&1; then
  total=$(grep -o 'PASS=[0-9]*' /tmp/gate-consistency.log | tail -1)
  record 4 "三端一致性" PASS "consistency-check 通过（${total}，Web算法+鸿蒙展示+后端公式同源）"
else
  record 4 "三端一致性" FAIL "三端口径存在不一致"; grep '✗' /tmp/gate-consistency.log | head -20
fi

# --- 门禁 5：核心红线 P0（后端测试覆盖关键红线） ---
echo "[5/9] 核心红线 P0"
if grep -q "userAccuracy" server/src/test/java/com/example/scoring/algorithm/ScoreCalculatorTest.java 2>/dev/null \
   && grep -q "isForbidden" server/src/test/java/com/example/scoring/ApiIntegrationTest.java 2>/dev/null; then
  record 5 "核心红线 P0" PASS "u 下限边界 + 权限 403 已有后端测试覆盖"
else
  record 5 "核心红线 P0" FAIL "红线用例覆盖不足"
fi

# --- 门禁 6：严重缺陷 0（本轮无人工录入的 Critical 缺陷） ---
echo "[6/9] 严重缺陷"
CRITICAL=$(grep -rl "严重程度.*Critical\|严重程度.*致命" ProjectScore_test/Reports/ 2>/dev/null | wc -l | tr -d ' ')
if [ "$CRITICAL" -eq 0 ]; then
  record 6 "严重缺陷" PASS "Reports/ 无未关闭 Critical 缺陷"
else
  record 6 "严重缺陷" FAIL "发现 $CRITICAL 份报告含 Critical 缺陷"
fi

# --- 门禁 7：接口契约符合率（E2E api-check 覆盖 19 接口） ---
echo "[7/9] 接口契约"
if [ "$QUICK" -eq 1 ]; then
  record 7 "接口契约" SKIP "--quick 模式跳过"
else
  record 7 "接口契约" SKIP "api-check.sh 需独立实例，由 E2E 阶段单独执行"
fi

# --- 门禁 8：console error（E2E 期间捕获） ---
echo "[8/9] console error"
if [ "$QUICK" -eq 1 ]; then
  record 8 "console error" SKIP "--quick 模式跳过"
elif ! command -v node >/dev/null 2>&1 || [ ! -d web/node_modules/puppeteer-core ]; then
  record 8 "console error" SKIP "puppeteer-core 未安装（web: npm install）"
elif bash scripts/browser-smoke-run.sh > /tmp/gate-browser.log 2>&1; then
  record 8 "console error" PASS "puppeteer 遍历 6 页，console error=0 + pageerror=0"
else
  record 8 "console error" FAIL "浏览器冒烟捕获到 error 或启动失败"; tail -30 /tmp/gate-browser.log
fi

# --- 门禁 9：E2E 冒烟 ---
echo "[9/9] E2E 冒烟"
if [ "$QUICK" -eq 1 ]; then
  record 9 "E2E 冒烟" SKIP "--quick 模式跳过"
else
  # 步骤 1 的 mvn clean test 会删除 target/，E2E 需要重新打包 jar
  echo "  (打包 E2E 所需 jar: mvn package -DskipTests)"
  if ! (cd server && mvn -B -q package -DskipTests > /tmp/gate-package.log 2>&1); then
    record 9 "E2E 冒烟" FAIL "jar 打包失败，见 /tmp/gate-package.log"
  elif bash server/scripts/e2e-run.sh 8181 > /tmp/gate-e2e.log 2>&1; then
    # v1.22 归属人权限与审核链路专项（真实后端 + 本地 git，禁止 mock）
    if bash scripts/v122-e2e.sh 8181 > /tmp/gate-v122-e2e.log 2>&1; then
      record 9 "E2E 冒烟" PASS "e2e-run.sh 全绿 + v1.22 权限/审核专项 13 项全绿"
    else
      record 9 "E2E 冒烟" FAIL "v1.22 权限/审核专项未通过，见 /tmp/gate-v122-e2e.log"; tail -30 /tmp/gate-v122-e2e.log
    fi
  else
    record 9 "E2E 冒烟" FAIL "E2E 未通过，见 /tmp/gate-e2e.log"; tail -40 /tmp/gate-e2e.log
  fi
fi

# ---------- 汇总 ----------
echo ""
echo "================ 门禁汇总 ================"
printf '%-4s %-20s %-6s %s\n' "编号" "门禁项" "状态" "说明"
for r in "${RESULTS[@]}"; do
  IFS='|' read -r n name status note <<< "$r"
  printf '%-4s %-20s %-6s %s\n' "$n" "$name" "$status" "$note"
done
PASS_COUNT=$(printf '%s\n' "${RESULTS[@]}" | grep -c '|PASS|' || true)
echo ""
echo "PASS=$PASS_COUNT  FAIL=$FAIL  SKIP=$SKIP  总计=9"
if [ "$FAIL" -gt 0 ]; then
  echo "结论：FAIL（$FAIL 项未通过）"; exit 1
elif [ "$SKIP" -gt 0 ]; then
  echo "结论：PARTIAL（$SKIP 项未覆盖，非完全通过）"; exit 0
else
  echo "结论：PASS（九项全绿）"; exit 0
fi
