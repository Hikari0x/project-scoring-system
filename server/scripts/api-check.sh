#!/usr/bin/env bash
# =============================================================================
# 项目评分系统 · 接口逐项检查（API Check）
# -----------------------------------------------------------------------------
# 前置：独立测试实例（建议空库），例如先执行：
#   bash scripts/e2e-reset.sh 8181          # 重建空库并在 8181 启动
# 用法：BASE=http://127.0.0.1:8181 bash scripts/api-check.sh
# 依赖：curl / jq / git / awk
# 覆盖：19 个 REST 接口 + 沙箱代理；鉴权/角色裁剪、参数校验、状态流转、
#       实时 F 可见性、u 与排名、404/405 边界。
# 说明：脚本会创建本地 git 仓库做导入用例，并写入测试项目与账号；请勿对生产库执行。
# =============================================================================
set -u
BASE="${BASE:-http://127.0.0.1:8181}"
PASS=0; FAIL=0
ok(){ PASS=$((PASS+1)); printf '  ✓ %s\n' "$*"; }
bad(){ FAIL=$((FAIL+1)); printf '  ✗ %s\n' "$*"; }
check(){ [ "$2" = "$3" ] && ok "$1" || bad "$1（实际=$2 期望=$3）"; }
check_ne(){ [ "$2" != "$3" ] && ok "$1" || bad "$1（不应等于 $3）"; }
say(){ printf '\n== %s\n' "$*"; }
jqr(){ jq -r "$1" /tmp/api-body.json 2>/dev/null; }
req(){ # req <token|-> <METHOD> <PATH> <BODY|->
  local tk="$1" m="$2" p="$3" b="$4" h=()
  [ "$tk" != "-" ] && h=(-H "Authorization: Bearer $tk")
  if [ "$b" = "-" ]; then
    curl -s -o /tmp/api-body.json -w "%{http_code}" -X "$m" "${h[@]+"${h[@]}"}" "$BASE$p"
  else
    curl -s -o /tmp/api-body.json -w "%{http_code}" -X "$m" "${h[@]+"${h[@]}"}" -H 'Content-Type: application/json' -d "$b" "$BASE$p"
  fi
}
weighted(){ # weighted <v1..vN> 按当前项目 DIM_IDS 顺序、WEIGHTS
  awk -v w="$WEIGHTS" -v v="$*" 'BEGIN{
    split(w,wa,","); split(v,va," "); s=0;
    for(i=1;i<=length(wa);i++) s+=va[i]*wa[i];
    printf "%.1f", int(s/100*10+0.5)/10 }'
}

# 等待引导数据就绪（应用启动完成与首个教师落库之间存在短暂窗口）
for i in $(seq 1 30); do
  code=$(curl -s -o /dev/null -w "%{http_code}" -X POST "$BASE/api/login" \
    -H 'Content-Type: application/json' -d '{"username":"lht","password":"123456"}')
  [ "$code" = "200" ] && break
  sleep 1
done

say "0. 登录 / 注册校验"
code=$(req - POST /api/login '{"username":"lht","password":"123456","role":"TEACHER"}')
check "教师登录（教师身份）" "$code" "200"
TEACHER=$(jqr '.data.token'); check "教师角色" "$(jqr '.data.user.role')" "TEACHER"
code=$(req - POST /api/login '{"username":"lht","password":"123456","role":"STUDENT"}')
check "教师账号选学生身份 403" "$code" "403"
code=$(req - POST /api/login '{"username":"lht","password":"123456","role":"BOSS"}')
check "非法登录身份 400" "$code" "400"
code=$(req - POST /api/login '{"username":"lht","password":"bad123"}')
check "错误密码 401" "$code" "401"
code=$(req - POST /api/login '{"username":"lht","password":"12"}')
check "密码过短 400" "$code" "400"
code=$(req - POST /api/auth/register '{"username":"avatarmanualname123456","password":"1234"}')
check "账号超 20 字符 400" "$code" "400"
code=$(req - POST /api/auth/register '{"username":"apitester","password":"1234"}')
check "用户注册" "$code" "200"
STU=$(jqr '.data.token'); check "注册角色 STUDENT" "$(jqr '.data.user.role')" "STUDENT"
code=$(req - POST /api/login '{"username":"apitester","password":"1234","role":"TEACHER"}')
check "学生账号选教师身份 403" "$code" "403"
code=$(req - POST /api/login '{"username":"apitester","password":"1234","role":"STUDENT"}')
check "学生按学生身份登录 200" "$code" "200"
code=$(req - POST /api/auth/register '{"username":"apitester","password":"1234"}')
check "重复注册 409" "$code" "409"

say "1. 鉴权与模板"
code=$(req - GET /api/templates -)
check "未登录访问模板 401" "$code" "401"
code=$(req "$STU" GET /api/templates -)
check "模板列表 200" "$code" "200"
check "模板数量 5" "$(jqr '.data | length')" "5"
TPL_SUM=$(jq -r '[.data[] | ([.items[].weight] | add)] | unique | join(",")' /tmp/api-body.json)
check "每套模板权重合计 100" "$TPL_SUM" "100"
TPL_ID=$(jqr '.data[] | select(.name=="通用Web") | .id')

say "2. 项目列表（角色裁剪 / runnable）"
code=$(req "$TEACHER" GET /api/projects -)
check "教师项目列表 200" "$code" "200"
TEACHER_CNT=$(jqr '.data | length'); [ "$TEACHER_CNT" -ge 1 ] && ok "教师可见项目数 $TEACHER_CNT" || bad "教师至少可见 1 个项目"
code=$(req "$STU" GET /api/projects -)
check "用户项目列表 200" "$code" "200"
check "用户看不到 reviewScore" "$(jq '[.data[] | has("reviewScore")] | any' /tmp/api-body.json)" "false"
check "用户看不到 runCommand" "$(jq '[.data[] | has("runCommand")] | any' /tmp/api-body.json)" "false"
check "内置项目 runnable=true" "$(jqr '.data[] | select(.repoUrl=="builtin://library-system") | .runnable')" "true"

say "3. 添加 Git 项目（仅教师）"
code=$(req "$STU" POST /api/teacher/projects/import "{\"repoUrl\":\"https://example.com/x.git\",\"title\":\"t\",\"description\":\"d\",\"templateId\":$TPL_ID}")
check "学生导入 403" "$code" "403"
code=$(req "$TEACHER" POST /api/teacher/projects/import "{\"repoUrl\":\"https://example.invalid/not-exist.git\",\"title\":\"坏地址\",\"description\":\"d\",\"templateId\":$TPL_ID}")
check_ne "无效仓库地址非 200" "$code" "200"
# 本地 git 仓库做导入源
REPO=/tmp/api-git-fixture
rm -rf "$REPO"; mkdir -p "$REPO"; cd "$REPO"
git init -q -b main . 2>/dev/null || git init -q .
printf '<!DOCTYPE html><html><body><h1>API Fixture</h1></body></html>' > index.html
git add index.html; git -c user.email=a@b -c user.name=a commit -qm init 2>/dev/null || true
cd - >/dev/null
code=$(req "$TEACHER" POST /api/teacher/projects/import "{\"repoUrl\":\"$REPO\",\"title\":\"API 校验项目\",\"description\":\"接口自动化校验用静态站\",\"templateId\":$TPL_ID}")
check "导入本地仓库 200" "$code" "200"
FIX_ID=$(jqr '.data.id'); check "导入后状态 IMPORTED" "$(jqr '.data.status')" "IMPORTED"
check "Git 导入项目 runnable=false（v1.15 仅远程运行）" "$(jqr '.data.runnable')" "false"
check "Git 导入项目 runCommand 为空" "$(jqr '.data.runCommand')" "null"
check "维度快照 5 个" "$(jqr '.data.templateItems | length')" "5"
DIM_IDS=$(jq -r '[.data.templateItems[].id] | join(",")' /tmp/api-body.json)
WEIGHTS=$(jq -r '[.data.templateItems[].weight] | join(",")' /tmp/api-body.json)
# 权重合计不为 100 → 400
BADW=$(jq -r '.data.templateItems[0].id' /tmp/api-body.json)
code=$(req "$TEACHER" POST /api/teacher/projects/import "{\"repoUrl\":\"$REPO\",\"title\":\"权重非法\",\"description\":\"d\",\"templateId\":$TPL_ID,\"weights\":[{\"templateItemId\":$BADW,\"weight\":10}]}")
check "权重合计≠100 被拒 400" "$code" "400"

say "4. 内部评测与发布门槛"
mk_review(){ local i=0 j="["; for v in "$@"; do local id=$(cut -d, -f$((i+1)) <<<"$DIM_IDS"); i=$((i+1)); j+="{\"projectTemplateItemId\":$id,\"value\":$v},"; done; echo "${j%,}]"; }
code=$(req "$TEACHER" POST "/api/teacher/projects/$FIX_ID/review" "{\"items\":$(mk_review 50 50 50 50 50),\"note\":\"不达标\"}")
check "评测 50 分 200" "$code" "200"
check "低于 60 驳回回 IMPORTED" "$(jqr '.data.status')" "IMPORTED"
code=$(req "$TEACHER" POST "/api/teacher/projects/$FIX_ID/review" "{\"items\":$(mk_review 80 75 70 85 80),\"note\":\"通过\"}")
check "评测 ≥60 发布 200" "$code" "200"
check "发布后 PENDING" "$(jqr '.data.status')" "PENDING"
code=$(req "$TEACHER" POST "/api/teacher/projects/$FIX_ID/review" "{\"items\":$(mk_review 80)}")
check "已发布项目重复评测 409" "$code" "409"
code=$(req "$STU" POST /api/scores "{\"projectId\":$FIX_ID,\"items\":[]}")
check "未开启评分不可打分 409" "$code" "409"

say "6. 开启评分"
code=$(req "$STU" POST "/api/projects/$FIX_ID/open" '{"deadline":null}')
check "用户开启 403" "$code" "403"
code=$(req "$TEACHER" POST "/api/projects/$FIX_ID/open" '{"deadline":"2000-01-01T00:00:00"}')
check "过去截止时间 400" "$code" "400"
code=$(req "$TEACHER" POST "/api/projects/$FIX_ID/open" '{"deadline":null}')
check "不限时开启 200" "$code" "200"
check "状态 SCORING" "$(jqr '.data.status')" "SCORING"

say "7. 打分前 F 不可见 → 提交后实时可见"
# 先注册第二位学生：作为「尚未评分」的应评评委，避免首位提交即触发全员评完自动冻结（v1.27）
code=$(req - POST /api/auth/register '{"username":"apitester2","password":"1234"}')
STU2=$(jqr '.data.token')
code=$(req "$STU" GET /api/projects -)
check "未提交用户看不到 F" "$(jq "[.data[] | select(.id==$FIX_ID) | has(\"F\")] | any" /tmp/api-body.json)" "false"
S1=$(weighted 90 80 70 85 75)
code=$(req "$STU" POST /api/scores "{\"projectId\":$FIX_ID,\"items\":$(mk_review 90 80 70 85 75)}")
check "提交打分 200" "$code" "200"
check "总分按权重计算 S=$S1" "$(jqr '.data.totalScore')" "$S1"
code=$(req "$STU" GET /api/projects -)
check "提交后可见实时 F" "$(jqr ".data[] | select(.id==$FIX_ID) | .F")" "$S1"
code=$(req "$STU" POST /api/scores "{\"projectId\":$FIX_ID,\"items\":$(mk_review 95 90 85 80 80)}")
S1B=$(weighted 95 90 85 80 80)
check "更新打分 200" "$code" "200"
check "更新后总分 $S1B" "$(jqr '.data.totalScore')" "$S1B"
code=$(req "$STU" POST /api/scores "{\"projectId\":$FIX_ID,\"items\":[]}")
check "空维度 400" "$code" "400"
code=$(req "$STU" POST /api/scores "{\"projectId\":$FIX_ID,\"items\":$(mk_review 101 80 80 80 80)}")
check "分值越界 400" "$code" "400"
code=$(req "$STU" POST /api/scores "{\"projectId\":$FIX_ID,\"items\":[{\"projectTemplateItemId\":999999,\"value\":80}]}")
check "未知维度 400" "$code" "400"

say "8. 第二位用户打分 → 全员评完自动冻结（v1.27）"
S2=$(weighted 60 60 60 60 60)
code=$(req "$STU2" POST /api/scores "{\"projectId\":$FIX_ID,\"items\":$(mk_review 60 60 60 60 60)}")
check "第二位打分 200" "$code" "200"
code=$(req "$STU2" GET /api/projects -)
F_LIVE=$(jqr ".data[] | select(.id==$FIX_ID) | .F")
F_EXPECT=$(awk -v a="$S1B" -v b="$S2" 'BEGIN{printf "%.1f", int((a+b)/2*10+0.5)/10}')
check "实时 F=均分 $F_EXPECT" "$F_LIVE" "$F_EXPECT"
check "全员评完自动冻结 FINISHED" "$(jqr ".data[] | select(.id==$FIX_ID) | .status")" "FINISHED"

say "9. 评分明细权限"
code=$(req "$TEACHER" GET "/api/projects/$FIX_ID/scores" -)
check "教师看明细 200" "$code" "200"
check "明细含 2 位用户" "$(jqr '.data | length')" "2"
code=$(req "$STU" GET "/api/projects/$FIX_ID/scores" -)
check "用户看明细 403" "$code" "403"
code=$(req "$STU" GET "/api/projects/$FIX_ID/my-score" -)
check "我的评分 200" "$code" "200"
check "我的维度 5 项" "$(jqr '.data.items | length')" "5"
check "我的总分 $S1B" "$(jqr '.data.myTotal')" "$S1B"

say "10. 我的得分（含实时 F/u）"
code=$(req "$STU" GET /api/users/me/score -)
check "我的得分 200" "$code" "200"
MY_ROW=$(jq -c ".data.rows[] | select(.projectId==$FIX_ID)" /tmp/api-body.json)
U1=$(awk -v s="$S1B" -v f="$F_EXPECT" 'BEGIN{d=s-f; if(d<0)d=-d; printf "%.1f", 100-d}')
check "实时 F=$F_EXPECT" "$(jq -r '.F' <<<"$MY_ROW")" "$F_EXPECT"
check "实时 u=$U1" "$(jq -r '.u' <<<"$MY_ROW")" "$U1"
check "累计准确度 $U1" "$(jqr '.data.summary.accuracy')" "$U1"

say "11. 全员得分（仅教师）"
code=$(req "$STU" GET /api/users/ranking -)
check "用户看排名 403" "$code" "403"
code=$(req "$TEACHER" GET /api/users/ranking -)
check "教师看排名 200" "$code" "200"
check "排名含全部打分用户（≥2）" "$(jq '[.data[] | select(.accuracy != null)] | length >= 2' /tmp/api-body.json)" "true"
check "apitester2 准确度 86.2" "$(jqr '.data[] | select(.name=="apitester2") | .accuracy')" "86.2"
check "apitester 准确度 86.3" "$(jqr '.data[] | select(.name=="apitester") | .accuracy')" "86.3"

say "12. 自动冻结后：重复关闭 409 / 结束后可见性 / 已结束不可打分"
code=$(req "$TEACHER" GET /api/projects -)
check "冻结后状态 FINISHED" "$(jqr ".data[] | select(.id==$FIX_ID) | .status")" "FINISHED"
check "冻结后 F=$F_EXPECT" "$(jqr ".data[] | select(.id==$FIX_ID) | .F")" "$F_EXPECT"
code=$(req "$TEACHER" POST "/api/projects/$FIX_ID/close" -)
check "已冻结重复关闭 409" "$code" "409"
code=$(req "$STU2" GET /api/projects -)
check "结束后所有人可见 F" "$(jqr ".data[] | select(.id==$FIX_ID) | .F")" "$F_EXPECT"
code=$(req "$STU" POST /api/scores "{\"projectId\":$FIX_ID,\"items\":$(mk_review 80 80 80 80 80)}")
check "已结束不可打分 409" "$code" "409"

say "13. 重新开启（可来回切换）"
code=$(req "$TEACHER" POST "/api/projects/$FIX_ID/open" '{"deadline":null}')
check "重新开启 200" "$code" "200"
check "状态回到 SCORING" "$(jqr '.data.status')" "SCORING"
check "教师可见评分中实时 F" "$(jqr '.data.F')" "$F_EXPECT"
code=$(req - POST /api/auth/register '{"username":"apitester3","password":"1234"}')
STU3=$(jqr '.data.token')
code=$(req "$STU3" GET /api/projects -)
check "未打分新用户看不到 F" "$(jq "[.data[] | select(.id==$FIX_ID) | has(\"F\")] | any" /tmp/api-body.json)" "false"

say "14. 教师账号管理"
code=$(req "$STU" GET /api/teacher/accounts -)
check "用户看教师列表 403" "$code" "403"
code=$(req "$TEACHER" GET /api/teacher/accounts -)
check "教师列表 200" "$code" "200"
code=$(req "$TEACHER" POST /api/teacher/accounts '{"username":"apiadmin","password":"1234"}')
check "创建教师 200" "$code" "200"
check "新账号角色 TEACHER" "$(jqr '.data.role')" "TEACHER"
code=$(req "$TEACHER" POST /api/teacher/accounts '{"username":"apiadmin","password":"1234"}')
check "重复教师账号 409" "$code" "409"
code=$(req - POST /api/login '{"username":"apiadmin","password":"1234"}')
check "新教师可登录" "$code" "200"

say "15. 沙箱运行 / 代理 / 回收"
BUILTIN_ID=$(req "$TEACHER" GET /api/projects - >/dev/null; jq -r '.data[] | select(.repoUrl=="builtin://library-system") | .id' /tmp/api-body.json)
code=$(req "$TEACHER" POST "/api/projects/$BUILTIN_ID/run" -)
check "启动内置项目 200" "$code" "200"
check "运行状态 RUNNING" "$(jqr '.data.runStatus')" "RUNNING"
check "代理首页 302" "$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/projects/$BUILTIN_ID/run/")" "302"
code=$(req "$STU" POST "/api/projects/$BUILTIN_ID/stop" -)
check "学生回收环境 200" "$code" "200"
check "回收后代理 409" "$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/projects/$BUILTIN_ID/run/")" "409"

say "16. 接口文档与错误处理"
check "OpenAPI 文档 200" "$(curl -s -o /dev/null -w '%{http_code}' "$BASE/v3/api-docs")" "200"
code=$(req "$STU" GET "/api/projects/999999" -)
check "不存在项目 404" "$code" "404"
code=$(req "$STU" PUT /api/projects -)
check "不支持的方法 405" "$code" "405"
code=$(req - GET /api/projects -)
check "未登录访问项目 401" "$code" "401"

printf '\n============ 接口检查结果：通过 %d / 失败 %d ============\n' "$PASS" "$FAIL"
[ "$FAIL" = "0" ]
