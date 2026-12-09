#!/usr/bin/env bash
# =============================================================================
# 项目评分系统 · 端到端冒烟测试（E2E Smoke）
# -----------------------------------------------------------------------------
# 前置：后端已启动（建议独立测试库 + 独立端口，见 docs/server/04-测试与运维.md）
#   示例：mvn spring-boot:run -Dspring-boot.run.arguments="--server.port=8181 --spring.datasource.url=jdbc:h2:file:./data/scoring-test"
# 用法：BASE=http://127.0.0.1:8181 bash scripts/e2e-smoke.sh
# 依赖：curl / jq
# 覆盖：登录注册、项目导入/评测发布、开启/关闭评分、学生可见性（F 保密/无添加入口）、
#       打分/更新、我的得分、排名权限、截止自动到期。
# =============================================================================
set -u
BASE="${BASE:-http://127.0.0.1:8181}"
PASS=0; FAIL=0

say()  { printf '\n== %s\n' "$*"; }
ok()   { PASS=$((PASS+1)); printf '  ✓ %s\n' "$*"; }
bad()  { FAIL=$((FAIL+1)); printf '  ✗ %s\n' "$*"; }
check(){ # check <desc> <actual> <expect>
  local desc="$1" actual="$2" expect="$3"
  if [ "$actual" = "$expect" ]; then ok "$desc"; else bad "$desc (实际=$actual 期望=$expect)"; fi
}
check_contains(){ # check_contains <desc> <actual> <substring>
  local desc="$1" actual="$2" sub="$3"
  if printf '%s' "$actual" | grep -qF "$sub"; then
    ok "$desc"
  else
    bad "$desc: 实际不含 [$sub]: $(printf '%s' "$actual" | head -c 200)"
  fi
}
jqr(){ # jqr <filter> <json字符串|文件路径>
  if [ -f "$2" ]; then jq -r "$1" "$2" 2>/dev/null; else jq -r "$1" <<<"$2" 2>/dev/null; fi
}
# 动态计算期望值（与后端 ScoreCalculator 口径一致：HALF_UP 保留 1 位）
weighted_total(){ # weighted_total <v1..vN> 按 WEIGHTS 顺序
  local i=0 s=0
  for v in "$@"; do
    local w=$(cut -d, -f$((i+1)) <<<"$WEIGHTS")
    i=$((i+1)); s=$((s + v*w))
  done
  awk "BEGIN{printf \"%.1f\", $s/100}"
}
final_score(){ # final_score <s1> [s2 ...]  → 均值 HALF_UP
  local sum=0 n=0
  for s in "$@"; do sum=$(awk "BEGIN{print $sum + $s}"); n=$((n+1)); done
  awk "BEGIN{printf \"%.1f\", $sum/$n}"
}
accuracy(){ # accuracy <S> <F> → max(0, 100-|S-F|)
  awk -v s="$1" -v f="$2" 'BEGIN{printf "%.1f", (100 - (s>f?s-f:f-s) < 0 ? 0 : 100 - (s>f?s-f:f-s))}'
}
req(){ # req <token|-> <method> <path> [json|->]  → 输出 HTTP 状态码
  local tok="$1" method="$2" path="$3" body="${4:-}"
  [ -z "$body" ] && body="-"
  local h=()
  [ "$tok" != "-" ] && h=(-H "Authorization: Bearer $tok")
  local code
  if [ "$body" != "-" ]; then
    code=$(curl -s -o /tmp/e2e-body.json -w "%{http_code}" -X "$method" "${h[@]+"${h[@]}"}" -H 'Content-Type: application/json' -d "$body" "$BASE$path")
  else
    code=$(curl -s -o /tmp/e2e-body.json -w "%{http_code}" -X "$method" "${h[@]+"${h[@]}"}" "$BASE$path")
  fi
  echo "$code"
}

# ---------- 1. 教师登录 ----------
say "1. 教师登录 lht/123456"
code=$(req - POST /api/login '{"username":"lht","password":"123456","role":"TEACHER"}')
check "登录 200" "$code" "200"
TEACHER=$(jqr '.data.token' /tmp/e2e-body.json)
check "token 非空" "$([ -n "$TEACHER" ] && echo yes || echo no)" "yes"

# ---------- 2. 评分模板 ----------
say "2. 评分模板列表"
code=$(req "$TEACHER" GET /api/templates -)
check "模板 200" "$code" "200"
TPL_COUNT=$(jq '.data | length' /tmp/e2e-body.json)
check "模板数量 5" "$TPL_COUNT" "5"
TPL_ID=$(jqr '.data[] | select(.name=="通用Web") | .id' /tmp/e2e-body.json)

# ---------- 3. 内置图书系统已发布 ----------
say "3. 内置图书系统（PENDING，学生端可见列表）"
code=$(req "$TEACHER" GET /api/projects -)
check "列表 200" "$code" "200"
BUILTIN_ID=$(jqr '.data[] | select(.repoUrl=="builtin://library-system") | .id' /tmp/e2e-body.json)
check "内置项目存在" "$([ -n "$BUILTIN_ID" ] && echo yes || echo no)" "yes"

# ---------- 4. 教师导入 Git 项目（本地 fixture 静态站） ----------
say "4. 教师导入 Git 项目"
FIXTURE_DIR="$(cd "$(dirname "$0")/.." && pwd)/data/projects-e2e/fixture"
code=$(req "$TEACHER" POST /api/teacher/projects/import \
  "{\"title\":\"E2E静态站\",\"description\":\"自动化测试导入项目\",\"repoUrl\":\"$FIXTURE_DIR\",\"templateId\":$TPL_ID,\"weights\":null}")
check "导入 200" "$code" "200"
FIX_ID=$(jqr '.data.id' /tmp/e2e-body.json)
check "导入状态 IMPORTED" "$(jqr '.data.status' /tmp/e2e-body.json)" "IMPORTED"
# v1.15 起 Git 导入项目一律 runnable=false、runCommand=null（本地不建容器，在线运行交远程仓库）
check "Git 项目 runnable=false" "$(jqr '.data.runnable' /tmp/e2e-body.json)" "false"
# 维度 id 与权重立即取自导入响应（后续请求会覆盖 /tmp/e2e-body.json）
DIM_IDS=$(jq -r "[.data.templateItems[].id] | join(\",\")" /tmp/e2e-body.json)
WEIGHTS=$(jq -r "[.data.templateItems[].weight] | join(\",\")" /tmp/e2e-body.json)

# 学生无导入权限
say "4.1 学生调用导入接口 → 403"
code=$(req - POST /api/auth/register '{"username":"stu1","password":"1234"}')
check "注册 200" "$code" "200"
STU=$(jqr '.data.token' /tmp/e2e-body.json)
code=$(req "$STU" POST /api/teacher/projects/import \
  "{\"title\":\"X\",\"description\":\"x\",\"repoUrl\":\"$FIXTURE_DIR\",\"templateId\":$TPL_ID,\"weights\":null}")
check "学生导入 403" "$code" "403"

# ---------- 5. 内部评测：<60 驳回 → ≥60 发布 ----------
say "5. 内部评测（驳回 → 发布）"
dims_review(){ # dims_review <v1..vN> 按 DIM_IDS 顺序
  local i=0 json="["
  for v in "$@"; do
    local id=$(cut -d, -f$((i+1)) <<<"$DIM_IDS")
    i=$((i+1)); json+="{\"projectTemplateItemId\":$id,\"value\":$v},"
  done
  json="${json%,}]"; echo "$json"
}
code=$(req "$TEACHER" POST "/api/teacher/projects/$FIX_ID/review" \
  "{\"items\":$(dims_review 10 10 10 10 10),\"note\":\"不达标驳回\"}")
check "评测55分 200" "$code" "200"
check "驳回状态 IMPORTED" "$(jqr '.data.status' /tmp/e2e-body.json)" "IMPORTED"
code=$(req "$TEACHER" POST "/api/teacher/projects/$FIX_ID/review" \
  "{\"items\":$(dims_review 80 75 70 65 60),\"note\":\"通过\"}")
check "评测70+ 200" "$code" "200"
check "发布状态 PENDING" "$(jqr '.data.status' /tmp/e2e-body.json)" "PENDING"

# ---------- 6. 学生列表可见性与 F 保密 ----------
say "6. 学生端可见性"
code=$(req "$STU" GET /api/projects -)
check "学生列表 200" "$code" "200"
USER_VISIBLE=$(jq "[.data[] | select(.id==$FIX_ID)] | length" /tmp/e2e-body.json)
check "用户可见已发布项目" "$USER_VISIBLE" "1"
REVIEW_HAS=$(jq "[.data[] | select(.id==$FIX_ID) | has(\"reviewScore\")] | any" /tmp/e2e-body.json)
check "用户看不到评测分(无reviewScore字段)" "$REVIEW_HAS" "false"

# ---------- 7. 开启评分（限时）→ 打分 → 关闭 ----------
say "7. 评分全流程"
# v1.27：全员评完会自动冻结。本段要验证「手动关闭 + 更新打分 + 回收解耦」，
# 故先注册一名不评分的学生 stu4，使应评评委（4 人）不会全部评完，项目保持 SCORING。
code=$(req - POST /api/auth/register '{"username":"stu4_noscore","password":"1234"}')
check "注册不评分学生 200" "$code" "200"
DEADLINE=$(date -v+1H +%Y-%m-%dT%H:%M:%S 2>/dev/null || date -d '+1 hour' +%Y-%m-%dT%H:%M:%S)
code=$(req "$TEACHER" POST "/api/projects/$FIX_ID/open" "{\"deadline\":\"$DEADLINE\"}")
check "开启评分 200" "$code" "200"
check "评分状态 SCORING" "$(jqr '.data.status' /tmp/e2e-body.json)" "SCORING"
code=$(req "$STU" GET /api/projects -)
F_DURING=$(jqr ".data[] | select(.id==$FIX_ID) | .F" /tmp/e2e-body.json)
check "评分中 F 保密(null)" "$F_DURING" "null"

# 打分：维度按 templateItems 顺序 90 80 70 85 75 → S=81.0（通用Web权重 30/20/20/15/15）
say "7.1 用户打分与更新"
mk_items(){ # mk_items <v1..vN> 按 DIM_IDS 顺序（与 dims_review 共用）
  local i=0 json="["
  for v in "$@"; do
    local id=$(cut -d, -f$((i+1)) <<<"$DIM_IDS")
    i=$((i+1)); json+="{\"projectTemplateItemId\":$id,\"value\":$v},"
  done
  json="${json%,}]"; echo "$json"
}
S1=$(weighted_total 85 90 75 80 70)
code=$(req "$STU" POST /api/scores "{\"projectId\":$FIX_ID,\"items\":$(mk_items 85 90 75 80 70)}")
check "提交打分 200" "$code" "200"
check "总分 $S1" "$(jqr '.data.totalScore' /tmp/e2e-body.json)" "$S1"
S1B=$(weighted_total 95 90 85 80 80)
code=$(req "$STU" POST /api/scores "{\"projectId\":$FIX_ID,\"items\":$(mk_items 95 90 85 80 80)}")
check "更新打分 200" "$code" "200"
check "更新后总分 $S1B" "$(jqr '.data.totalScore' /tmp/e2e-body.json)" "$S1B"

# 第二、三个用户打分
say "7.2 其他用户打分"
code=$(req - POST /api/auth/register '{"username":"stu2","password":"1234"}')
STU2=$(jqr '.data.token' /tmp/e2e-body.json)
S2=$(weighted_total 80 80 80 80 80)
code=$(req "$STU2" POST /api/scores "{\"projectId\":$FIX_ID,\"items\":$(mk_items 80 80 80 80 80)}")
check "第二用户打分 200" "$code" "200"
check "总分 $S2" "$(jqr '.data.totalScore' /tmp/e2e-body.json)" "$S2"
code=$(req - POST /api/auth/register '{"username":"stu3","password":"1234"}')
STU3=$(jqr '.data.token' /tmp/e2e-body.json)
S3=$(weighted_total 60 60 60 60 60)
code=$(req "$STU3" POST /api/scores "{\"projectId\":$FIX_ID,\"items\":$(mk_items 60 60 60 60 60)}")
check "第三用户打分 200" "$code" "200"
check "总分 $S3" "$(jqr '.data.totalScore' /tmp/e2e-body.json)" "$S3"

# 打分与回收解耦：先回收沙箱、再提交（更新）打分仍成功
say "7.3 打分与回收解耦（先回收再打分）"
code=$(req "$STU" POST "/api/projects/$FIX_ID/stop")
check "回收沙箱 200" "$code" "200"
code=$(req "$STU" POST /api/scores "{\"projectId\":$FIX_ID,\"items\":$(mk_items 95 90 85 80 80)}")
check "回收后再打分 200" "$code" "200"

# ---------- 8. 关闭评分 → F 冻结 + 准确度 ----------
say "8. 关闭评分公布 F"
code=$(req "$TEACHER" POST "/api/projects/$FIX_ID/close")
check "关闭评分 200" "$code" "200"
check "关闭后 FINISHED" "$(jqr '.data.status' /tmp/e2e-body.json)" "FINISHED"
F_EXPECT=$(final_score "$S1B" "$S2" "$S3")
F_FINAL=$(jqr '.data.F' /tmp/e2e-body.json)
check "F=$F_EXPECT (avg of $S1B/$S2/$S3)" "$F_FINAL" "$F_EXPECT"

say "8.1 我的得分（u 计算）"
U1=$(accuracy "$S1B" "$F_EXPECT")
U2=$(accuracy "$S2" "$F_EXPECT")
U3=$(accuracy "$S3" "$F_EXPECT")
code=$(req "$STU" GET /api/users/me/score)
check "我的得分 200" "$code" "200"
MY_ROW=$(jq -c ".data.rows[] | select(.projectId==$FIX_ID)" /tmp/e2e-body.json)
check "我的总分 $S1B" "$(jqr '.myTotal' "$MY_ROW")" "$S1B"
check "我的 u=$U1" "$(jqr '.u' "$MY_ROW")" "$U1"
check "累计准确度 $U1" "$(jqr '.data.summary.accuracy' /tmp/e2e-body.json)" "$U1"

# ---------- 9. 排名权限 ----------
say "9. 全员排名（仅教师）"
code=$(req "$STU" GET /api/users/ranking)
check "用户排名 403" "$code" "403"
code=$(req "$TEACHER" GET /api/users/ranking)
check "教师排名 200" "$code" "200"
RANK_FIRST=$(jqr '.data[0].name' /tmp/e2e-body.json)
# 预期排序：u2(95.3)>u1(89.3)>u3(84.7)——动态比较后取首位
TOP_EXPECT=$(awk -v a="$U2" -v b="$U1" -v c="$U3" 'BEGIN{ if (a>=b && a>=c) print "stu2"; else if (b>=a && b>=c) print "stu1"; else print "stu3" }')
check "排名首位 $TOP_EXPECT" "$RANK_FIRST" "$TOP_EXPECT"
RANK_NAMES=$(jq -r "[.data[].name] | join(\",\")" /tmp/e2e-body.json)
check_contains "排名含 stu1" "$RANK_NAMES" "stu1"
check_contains "排名含 stu2" "$RANK_NAMES" "stu2"
check_contains "排名含 stu3" "$RANK_NAMES" "stu3"

# ---------- 10. 已结束可重新开启（不限时）+ 截止自动到期 ----------
say "10. 重新开启（不限时）→ 截止自动到期"
code=$(req "$TEACHER" POST "/api/projects/$FIX_ID/open" '{"deadline":null}')
check "重新开启不限时 200" "$code" "200"
check "状态 SCORING" "$(jqr '.data.status' /tmp/e2e-body.json)" "SCORING"
check "deadline null" "$(jqr '.data.scoringDeadline' /tmp/e2e-body.json)" "null"
SHORT_DEADLINE=$(date -v+3S +%Y-%m-%dT%H:%M:%S 2>/dev/null || date -d '+3 seconds' +%Y-%m-%dT%H:%M:%S)
code=$(req "$TEACHER" POST "/api/projects/$BUILTIN_ID/open" "{\"deadline\":\"$SHORT_DEADLINE\"}")
check "内置项目限时开启 200" "$code" "200"
sleep 5
code=$(req "$STU" GET /api/projects -)
check "截止后自动 FINISHED" "$(jqr ".data[] | select(.id==$BUILTIN_ID) | .status" /tmp/e2e-body.json)" "FINISHED"

# ---------- 11. 沙箱运行（内置图书系统）与代理 ----------
say "11. 沙箱运行与代理访问（内置图书系统）"
code=$(req "$TEACHER" POST "/api/projects/$BUILTIN_ID/run")
check "启动沙箱 200" "$code" "200"
RUN_PORT=$(jqr '.data.runPort' /tmp/e2e-body.json)
check "运行端口分配" "$([ -n "$RUN_PORT" ] && [ "$RUN_PORT" != "null" ] && echo yes || echo no)" "yes"
# 未登录首页 → 302 重定向，且 Location 必须被重写回代理前缀（否则浏览器跳出沙箱域名）
PROXY_LOC=$(curl -s -o /dev/null -D - "$BASE/api/projects/$BUILTIN_ID/run/" | grep -i '^Location:' | tr -d '\r' | awk '{print $2}')
check "代理首页 302" "$(curl -s -o /dev/null -w "%{http_code}" "$BASE/api/projects/$BUILTIN_ID/run/")" "302"
check_contains "Location 重写回代理前缀" "$PROXY_LOC" "/api/projects/$BUILTIN_ID/run/"
LOGIN_CODE=$(curl -s -o /tmp/e2e-proxy.html -w "%{http_code}" "$BASE$PROXY_LOC")
check "跟随重定向到登录页 200" "$LOGIN_CODE" "200"
check_contains "代理返回登录页" "$(head -c 200 /tmp/e2e-proxy.html)" "<html"
code=$(req "$STU" POST "/api/projects/$BUILTIN_ID/stop")
check "回收沙箱 200" "$code" "200"
code=$(curl -s -o /dev/null -w "%{http_code}" "$BASE/api/projects/$BUILTIN_ID/run/")
check "回收后代理 409" "$code" "409"

# ---------- 12. 非法/边界 ----------
say "12. 边界用例"
code=$(req "$STU" POST /api/scores "{\"projectId\":$FIX_ID,\"items\":[]}")
check "空维度打分 400" "$code" "400"
code=$(req - POST /api/login '{"username":"lht","password":"wrong"}')
check "错误密码 401" "$code" "401"
code=$(req - POST /api/auth/register '{"username":"stu1","password":"1234"}')
check "重复账号 409" "$code" "409"
code=$(req "$STU" POST "/api/projects/$FIX_ID/close")
check "用户关闭评分 403" "$code" "403"

say
echo "============ E2E 结果：通过 $PASS / 失败 $FAIL ============"
[ "$FAIL" -eq 0 ] && exit 0 || exit 1
