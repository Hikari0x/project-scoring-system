#!/usr/bin/env bash
# v1.22 端到端验证：学生提交 → 待审核 → 教师审核（打分+通过/驳回）→ 删除权限分级 → 自评
# 真实后端 + 本地 git 仓库，禁止 mock（对齐项目红线）。
# 用法：bash scripts/v122-e2e.sh [端口，默认 8181]
# 前置：server/target/*.jar 已 package；本地有 git；JDK 21。
set -u

PORT="${1:-8181}"
BASE="http://127.0.0.1:${PORT}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SERVER="$ROOT/server"
PASS=0
FAIL=0

ok()   { PASS=$((PASS+1)); echo "  ✓ $1"; }
bad()  { FAIL=$((FAIL+1)); echo "  ✗ $1"; }
check(){ if [ "$1" = "$2" ]; then ok "$3"; else bad "$3 (期望 $2, 实际 $1)"; fi; }

api() {
  # api METHOD PATH TOKEN [BODY] → 输出 "HTTP|body"
  local method="$1" path="$2" token="$3" body="${4:-}"
  local args=(-s -w '\n%{http_code}' -X "$method" "$BASE$path" -H 'Content-Type: application/json')
  [ -n "$token" ] && args+=(-H "Authorization: Bearer $token")
  [ -n "$body" ] && args+=(-d "$body")
  local raw; raw=$(curl "${args[@]}" 2>/dev/null || true)
  local code="${raw##*$'\n'}"
  local payload="${raw%$'\n'*}"
  printf '%s|%s' "$code" "$payload"
}

status_of() { local r="$1"; printf '%s' "${r#*|}" | python3 -c "import sys,json;print(json.load(sys.stdin).get('data',{}).get('status',''))" 2>/dev/null || echo ""; }
id_of()     { local r="$1"; printf '%s' "${r#*|}" | python3 -c "import sys,json;print(json.load(sys.stdin).get('data',{}).get('id',''))" 2>/dev/null || echo ""; }
code_of()   { printf '%s' "${1%%|*}"; }

echo "=== v1.22 E2E：准备独立测试实例 :$PORT ==="
cd "$SERVER"
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/Cellar/openjdk@21/21.0.13.1/libexec/openjdk.jdk/Contents/Home}"
PREPARE_ONLY=1 bash scripts/e2e-reset.sh "$PORT" > /tmp/v122-prep.log 2>&1 || { echo "fixture 准备失败"; exit 1; }
JAR=$(ls -1 target/*.jar 2>/dev/null | head -1)
[ -z "$JAR" ] && { echo "未找到 jar，请先 mvn package -DskipTests"; exit 1; }

APP_JWT_SECRET='ci-e2e-fixed-secret-for-tests-only-32bytes' "$JAVA_HOME/bin/java" -jar "$JAR" \
  --server.port="$PORT" \
  --spring.datasource.url="jdbc:h2:file:./data/scoring-e2e" \
  --app.run.data-dir=./data/projects-e2e \
  --app.run.container-prefix=scoring-e2e-p \
  --app.seed.demo=false > data/v122-server.log 2>&1 &
BPID=$!
cleanup() { kill "$BPID" 2>/dev/null; wait "$BPID" 2>/dev/null; }
trap cleanup EXIT

# e2e-reset 的 fixture 准备会触及主库（见 learned/001），测试结束前恢复，避免污染工作区
cleanup_master_db() {
  cd "$ROOT"
  git checkout -- server/data/scoring.mv.db 2>/dev/null || true
}
trap 'cleanup; cleanup_master_db' EXIT

for i in $(seq 1 60); do
  c=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$BASE/api/login" -H 'Content-Type: application/json' \
    -d '{"username":"lht","password":"123456","role":"TEACHER"}' 2>/dev/null || true)
  [ "$c" = "200" ] && break
  sleep 1
done
echo "  后端就绪"

# 登录
teacher=$(api POST /api/login "" '{"username":"lht","password":"123456","role":"TEACHER"}')
TTOKEN=$(printf '%s' "${teacher#*|}" | python3 -c "import sys,json;print(json.load(sys.stdin)['data']['token'])" 2>/dev/null || echo "")
[ -z "$TTOKEN" ] && { echo "教师登录失败: $teacher"; exit 1; }
ok "教师/管理员 lht 登录"

# 注册两个学生
api POST /api/auth/register "" '{"username":"v122a","password":"1234"}' > /dev/null
api POST /api/auth/register "" '{"username":"v122b","password":"1234"}' > /dev/null
sa=$(api POST /api/login "" '{"username":"v122a","password":"1234","role":"STUDENT"}')
sb=$(api POST /api/login "" '{"username":"v122b","password":"1234","role":"STUDENT"}')
STOKEN=$(printf '%s' "${sa#*|}" | python3 -c "import sys,json;print(json.load(sys.stdin)['data']['token'])" 2>/dev/null || echo "")
OTOKEN=$(printf '%s' "${sb#*|}" | python3 -c "import sys,json;print(json.load(sys.stdin)['data']['token'])" 2>/dev/null || echo "")
[ -n "$STOKEN" ] && [ -n "$OTOKEN" ] && ok "两名学生注册/登录" || { echo "学生登录失败"; exit 1; }

# 模板 id
tpl=$(api GET /api/templates "$STOKEN")
TPLID=$(printf '%s' "${tpl#*|}" | python3 -c "import sys,json;print(json.load(sys.stdin)['data'][0]['id'])" 2>/dev/null || echo "")
[ -z "$TPLID" ] && { echo "模板加载失败"; exit 1; }

# 本地 git 仓库
REPO=$(mktemp -d)/demo-repo
mkdir -p "$REPO" && cd "$REPO" && git init -q && echo '# Demo' > README.md && echo 'hello' > app.txt && \
  git add . && git -c user.email=test@test.com -c user.name=test commit -qm init
ok "本地 git 仓库就绪"

# 1. 学生提交 → AWAITING_REVIEW
echo "--- 1. 学生提交项目 ---"
sub=$(api POST /api/student/projects/import "$STOKEN" \
  "{\"repoUrl\":\"$REPO\",\"templateId\":$TPLID,\"title\":\"学生A的项目\"}")
check "$(code_of "$sub")" "200" "学生可提交项目"
PID=$(id_of "$sub")
check "$(status_of "$sub")" "AWAITING_REVIEW" "提交后状态为待审核"

# 2. 可见性：其他学生看不到，教师看得到
echo "--- 2. 待审核可见性 ---"
other_list=$(api GET /api/projects "$OTOKEN")
OTHER_SEES=$(printf '%s' "${other_list#*|}" | python3 -c "import sys,json;print(any(p['id']==$PID for p in json.load(sys.stdin)['data']))" 2>/dev/null || echo "")
check "$OTHER_SEES" "False" "其他学生看不到待审核项目"
owner_list=$(api GET /api/projects "$STOKEN")
OWNER_SEES=$(printf '%s' "${owner_list#*|}" | python3 -c "import sys,json;print(any(p['id']==$PID for p in json.load(sys.stdin)['data']))" 2>/dev/null || echo "")
check "$OWNER_SEES" "True" "归属学生本人可见"

# 3. 审核打分（不阻断）+ 通过
echo "--- 3. 审核流程 ---"
dims=$(printf '%s' "${sub#*|}" | python3 -c "import sys,json;d=json.load(sys.stdin)['data'];print(json.dumps([{'projectTemplateItemId':i['id'],'value':80} for i in d['templateItems']]))" 2>/dev/null || echo "[]")
sc=$(api POST "/api/projects/$PID/audit-score" "$TTOKEN" "{\"items\":$dims,\"note\":\"参考分\"}")
check "$(status_of "$sc")" "AWAITING_REVIEW" "参考分打分不阻断发布"
ap=$(api POST "/api/projects/$PID/approve" "$TTOKEN" "")
check "$(status_of "$ap")" "PENDING" "审核通过后进入 PENDING"

# 4. 删除权限分级
echo "--- 4. 删除权限分级 ---"
r1=$(api DELETE "/api/student/projects/$PID" "$OTOKEN" "")
check "$(code_of "$r1")" "403" "学生不能删他人项目"
r2=$(api DELETE "/api/teacher/projects/$PID" "$TTOKEN" "")
# lht 是管理员 → 可删任意（含学生提交）；这里验证管理员放行
check "$(code_of "$r2")" "200" "管理员可删任意归属人项目"

# 学生删自己的（再提交一个）
sub2=$(api POST /api/student/projects/import "$STOKEN" "{\"repoUrl\":\"$REPO\",\"templateId\":$TPLID,\"title\":\"学生A的项目2\"}")
PID2=$(id_of "$sub2")
r3=$(api DELETE "/api/student/projects/$PID2" "$STOKEN" "")
check "$(code_of "$r3")" "200" "学生可删自己的项目"

# 5. 自评允许（审核通过后学生可打分）
echo "--- 5. 自评允许 ---"
sub3=$(api POST /api/student/projects/import "$STOKEN" "{\"repoUrl\":\"$REPO\",\"templateId\":$TPLID,\"title\":\"自评项目\"}")
PID3=$(id_of "$sub3")
api POST "/api/projects/$PID3/approve" "$TTOKEN" "" > /dev/null
api POST "/api/projects/$PID3/open" "$TTOKEN" '{"deadline":null}' > /dev/null
dims3=$(printf '%s' "${sub3#*|}" | python3 -c "import sys,json;d=json.load(sys.stdin)['data'];print(json.dumps([{'projectTemplateItemId':i['id'],'value':90} for i in d['templateItems']]))" 2>/dev/null || echo "[]")
sc3=$(api POST /api/scores "$STOKEN" "{\"projectId\":$PID3,\"items\":$dims3}")
check "$(code_of "$sc3")" "200" "归属学生可给自己的项目打分（自评允许）"

echo ""
echo "=== v1.22 E2E 结果：PASS=$PASS FAIL=$FAIL ==="
[ "$FAIL" -eq 0 ] && exit 0 || exit 1
