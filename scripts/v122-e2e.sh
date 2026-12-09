#!/usr/bin/env bash
# v1.27 端到端验证：学生提交 → 立即 SCORING → 全员评完冻结 / 缺评扣分 → 禁止自评 → 删除权限分级
# 由 v1.22 脚本演进而来（v1.22 的待审核/审核通过/自评允许规则已被 v1.27 取代）。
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
# 从列表按 id 取状态/字段（项目无单 GET 接口，列表是权威入口）
project_field() { # project_field <list-response> <pid> <field>
  printf '%s' "${1#*|}" | python3 -c "import sys,json;d=json.load(sys.stdin)['data'];p=next((x for x in d if x['id']==$2),{});print(p.get('$3',''))" 2>/dev/null || echo ""
}

echo "=== v1.27 E2E：准备独立测试实例 :$PORT ==="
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
cleanup_master_db() { cd "$ROOT"; git checkout -- server/data/scoring.mv.db 2>/dev/null || true; }
trap 'cleanup; cleanup_master_db' EXIT

for i in $(seq 1 60); do
  c=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$BASE/api/login" -H 'Content-Type: application/json' \
    -d '{"username":"lht","password":"123456","role":"TEACHER"}' 2>/dev/null || true)
  [ "$c" = "200" ] && break
  sleep 1
done
echo "  后端就绪"

teacher=$(api POST /api/login "" '{"username":"lht","password":"123456","role":"TEACHER"}')
TTOKEN=$(printf '%s' "${teacher#*|}" | python3 -c "import sys,json;print(json.load(sys.stdin)['data']['token'])" 2>/dev/null || echo "")
[ -z "$TTOKEN" ] && { echo "教师登录失败: $teacher"; exit 1; }
ok "教师/管理员 lht 登录"

# 注册学生：v122a 提交者（归属人），v122b/c 评委学生
api POST /api/auth/register "" '{"username":"v122a","password":"1234"}' > /dev/null
api POST /api/auth/register "" '{"username":"v122b","password":"1234"}' > /dev/null
api POST /api/auth/register "" '{"username":"v122c","password":"1234"}' > /dev/null
sa=$(api POST /api/login "" '{"username":"v122a","password":"1234","role":"STUDENT"}')
sb=$(api POST /api/login "" '{"username":"v122b","password":"1234","role":"STUDENT"}')
sc=$(api POST /api/login "" '{"username":"v122c","password":"1234","role":"STUDENT"}')
STOKEN=$(printf '%s' "${sa#*|}" | python3 -c "import sys,json;print(json.load(sys.stdin)['data']['token'])" 2>/dev/null || echo "")
BTOKEN=$(printf '%s' "${sb#*|}" | python3 -c "import sys,json;print(json.load(sys.stdin)['data']['token'])" 2>/dev/null || echo "")
CTOKEN=$(printf '%s' "${sc#*|}" | python3 -c "import sys,json;print(json.load(sys.stdin)['data']['token'])" 2>/dev/null || echo "")
[ -n "$STOKEN" ] && [ -n "$BTOKEN" ] && [ -n "$CTOKEN" ] && ok "三名学生注册/登录" || { echo "学生登录失败"; exit 1; }

tpl=$(api GET /api/templates "$STOKEN")
TPLID=$(printf '%s' "${tpl#*|}" | python3 -c "import sys,json;print(json.load(sys.stdin)['data'][0]['id'])" 2>/dev/null || echo "")
[ -z "$TPLID" ] && { echo "模板加载失败"; exit 1; }

REPO=$(mktemp -d)/demo-repo
mkdir -p "$REPO" && cd "$REPO" && git init -q && echo '# Demo' > README.md && echo 'hello' > app.txt && \
  git add . && git -c user.email=test@test.com -c user.name=test commit -qm init
ok "本地 git 仓库就绪"

dims_for() { # dims_for <token-from-submit-response> <value>
  printf '%s' "${1#*|}" | python3 -c "import sys,json;d=json.load(sys.stdin)['data'];print(json.dumps([{'projectTemplateItemId':i['id'],'value':$2} for i in d['templateItems']]))" 2>/dev/null || echo "[]"
}
submit_project() { # submit_project <token> <title> → response
  api POST /api/student/projects/import "$1" "{\"repoUrl\":\"$REPO\",\"templateId\":$TPLID,\"title\":\"$2\"}"
}

# 1. 学生提交 → SCORING（v1.27：提交即评分）
echo "--- 1. 学生提交即评分 ---"
sub=$(submit_project "$STOKEN" "学生A的项目")
check "$(code_of "$sub")" "200" "学生可提交项目"
PID=$(id_of "$sub")
check "$(status_of "$sub")" "SCORING" "v1.27：提交后状态为评分中"
DL=$(printf '%s' "${sub#*|}" | python3 -c "import sys,json;print(json.load(sys.stdin)['data'].get('scoringDeadline') or '')" 2>/dev/null || echo "")
[ -n "$DL" ] && ok "v1.27：自动设置评分截止时间" || bad "v1.27：自动设置评分截止时间"

# 2. 可见性：已发布（SCORING）其他学生可见、归属学生可见
echo "--- 2. 评分中可见性 ---"
other_list=$(api GET /api/projects "$BTOKEN")
OTHER_SEES=$(printf '%s' "${other_list#*|}" | python3 -c "import sys,json;print(any(p['id']==$PID for p in json.load(sys.stdin)['data']))" 2>/dev/null || echo "")
check "$OTHER_SEES" "True" "v1.27：评分中项目其他学生可见可评"
owner_list=$(api GET /api/projects "$STOKEN")
OWNER_SEES=$(printf '%s' "${owner_list#*|}" | python3 -c "import sys,json;print(any(p['id']==$PID for p in json.load(sys.stdin)['data']))" 2>/dev/null || echo "")
check "$OWNER_SEES" "True" "归属学生本人可见"

# 3. 审核解耦：教师仍可打参考分（不改状态），不再阻断评分
echo "--- 3. 审核解耦（可选质量把关） ---"
dims=$(dims_for "$sub" 80)
sco=$(api POST "/api/projects/$PID/audit-score" "$TTOKEN" "{\"items\":$dims,\"note\":\"参考分\"}")
check "$(code_of "$sco")" "200" "v1.27：教师仍可打审核参考分"
after_audit=$(api GET "/api/projects" "$TTOKEN")
check "$(project_field "$after_audit" "$PID" status)" "SCORING" "v1.27：审核打分不改变评分状态"

# 4. 禁止自评：归属学生给自己项目打分 403
echo "--- 4. 禁止自评 ---"
self=$(api POST /api/scores "$STOKEN" "{\"projectId\":$PID,\"items\":$dims}")
check "$(code_of "$self")" "403" "v1.27：归属学生不能给自己项目打分"

# 5. 全员评完即冻结：v122b + v122c 都评分（应评评委 2 人）→ 立即 FINISHED
echo "--- 5. 全员评完冻结 ---"
score_b=$(api POST /api/scores "$BTOKEN" "{\"projectId\":$PID,\"items\":$(dims_for "$sub" 90)}")
check "$(code_of "$score_b")" "200" "评委 v122b 打分 200"
mid=$(api GET "/api/projects" "$TTOKEN")
check "$(project_field "$mid" "$PID" status)" "SCORING" "还有评委未评时保持 SCORING"
score_c=$(api POST /api/scores "$CTOKEN" "{\"projectId\":$PID,\"items\":$(dims_for "$sub" 80)}")
check "$(code_of "$score_c")" "200" "评委 v122c 打分 200"
after_all=$(api GET "/api/projects" "$TTOKEN")
check "$(project_field "$after_all" "$PID" status)" "FINISHED" "v1.27：全员评完立即冻结"
f_final=$(project_field "$after_all" "$PID" F)
[ "$f_final" != "None" ] && [ -n "$f_final" ] && ok "v1.27：冻结后 F 公布" || bad "v1.27：冻结后 F 公布"

# 6. 删除权限分级
echo "--- 6. 删除权限分级 ---"
r1=$(api DELETE "/api/student/projects/$PID" "$BTOKEN" "")
check "$(code_of "$r1")" "403" "学生不能删他人项目"
r2=$(api DELETE "/api/teacher/projects/$PID" "$TTOKEN" "")
check "$(code_of "$r2")" "200" "管理员可删任意归属人项目"
sub2=$(submit_project "$STOKEN" "学生A的项目2")
PID2=$(id_of "$sub2")
r3=$(api DELETE "/api/student/projects/$PID2" "$STOKEN" "")
check "$(code_of "$r3")" "200" "学生可删自己的项目"

echo ""
echo "=== v1.27 E2E 结果：PASS=$PASS FAIL=$FAIL ==="
[ "$FAIL" -eq 0 ] && exit 0 || exit 1
