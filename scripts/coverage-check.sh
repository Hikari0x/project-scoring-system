#!/usr/bin/env bash
# coverage-check.sh —— 后端 JaCoCo 行覆盖率门禁（≥70%）
# 前置：先跑 mvn test 生成 server/target/site/jacoco/jacoco.xml
# 退出码：0 = 达标；1 = 未达标或报告缺失
set -uo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
REPORT="$ROOT/server/target/site/jacoco/jacoco.xml"
THRESHOLD="${COVERAGE_MIN:-70}"

if [ ! -f "$REPORT" ]; then
  echo "✗ JaCoCo 报告不存在：$REPORT（先跑 mvn test）" >&2
  exit 1
fi

# 从 jacoco.xml 根 <counter type="LINE"> 提取 missed/covered，用 python 做精确整数运算
read -r MISSED COVERED PCT < <(python3 - "$REPORT" <<'PY'
import sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
c = root.find("counter[@type='LINE']")
m, cov = int(c.get('missed')), int(c.get('covered'))
total = m + cov
print(m, cov, f"{cov/total*100:.1f}" if total else "0.0")
PY
)

TOTAL=$((MISSED + COVERED))
echo "后端行覆盖率：$COVERED/$TOTAL = ${PCT}%（门槛 ${THRESHOLD}%）"
# 用 python 比较浮点，避免 bash 浮点限制
python3 -c "import sys; sys.exit(0 if float('$PCT') >= float('$THRESHOLD') else 1)" \
  && echo "✓ 覆盖率达标" \
  || { echo "✗ 覆盖率未达标（差 $(python3 -c "print(f'{float('$THRESHOLD')-float('$PCT'):.1f}')") 个百分点）" >&2; exit 1; }
