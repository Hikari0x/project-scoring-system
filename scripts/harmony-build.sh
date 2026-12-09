#!/usr/bin/env bash
# harmony-build.sh —— 鸿蒙 HAP 命令行出包（无头、可靠、输出不吞）
#
# 背景（v1.24 修复）：
#   项目自带 hvigorw 是 wrapper，启动时会尝试在线安装 hvigor 引擎，且把
#   DEVECO_SDK_HOME 缺失、编译错误全部吞掉（只打印 3 行后以 0 退出），导致
#   「编译失败却被误判为通过」。本脚本直接调用 DevEco Studio 内置 hvigor.js，
#   显式注入 SDK 路径 + --no-daemon（daemon 在本机曾内存溢出），真实输出直接可见。
#
# 用法：
#   bash scripts/harmony-build.sh            # assembleHap 出包
#   bash scripts/harmony-build.sh clean      # 仅清理构建缓存
#
# 前置：DevEco Studio 安装在 /Applications/DevEco-Studio.app（可用 DEVECO_STUDIO 覆盖）。
# 产物：harmony/entry/build/default/outputs/default/entry-default-unsigned.hap（未签名，
#       真机/模拟器安装需在 DevEco Studio 内配置签名；命令行出包用于验证编译正确性）。

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DEVECO_STUDIO="${DEVECO_STUDIO:-/Applications/DevEco-Studio.app}"
DEVECO_NODE="${DEVECO_STUDIO}/Contents/tools/node/bin"
HVIGOR_JS="${DEVECO_STUDIO}/Contents/tools/hvigor/hvigor/bin/hvigor.js"
SDK_HOME="${DEVECO_STUDIO}/Contents/sdk"

fail() { echo "[harmony-build] ERROR: $*" >&2; exit 1; }

[ -d "$DEVECO_STUDIO" ] || fail "DevEco Studio 不存在：$DEVECO_STUDIO（可用 DEVECO_STUDIO 环境变量指定）"
[ -x "${DEVECO_NODE}/node" ] || fail "内置 node 不存在：${DEVECO_NODE}/node"
[ -f "$HVIGOR_JS" ] || fail "内置 hvigor.js 不存在：$HVIGOR_JS"
[ -d "$SDK_HOME/default" ] || fail "SDK 不存在：$SDK_HOME/default"

export PATH="${DEVECO_NODE}:$PATH"
export DEVECO_SDK_HOME="$SDK_HOME"

ACTION="${1:-assembleHap}"
case "$ACTION" in
  clean) TASK="clean" ;;
  assembleHap) TASK="assembleHap" ;;
  *) fail "未知动作：$ACTION（仅支持 assembleHap / clean）" ;;
esac

echo "[harmony-build] DevEco=$DEVECO_STUDIO"
echo "[harmony-build] SDK=$SDK_HOME (DEVECO_SDK_HOME)"
echo "[harmony-build] task=$TASK (--no-daemon)"
echo "[harmony-build] 工作目录=$ROOT/harmony"

cd "$ROOT/harmony"
node "$HVIGOR_JS" --no-daemon "$TASK" \
  --mode module -p product=default -p module=entry@default

if [ "$TASK" = "assembleHap" ]; then
  HAP=$(find entry/build -name '*.hap' -type f 2>/dev/null | head -1)
  [ -n "$HAP" ] || fail "构建结束但未找到 HAP 产物（检查上方编译日志）"
  echo "[harmony-build] BUILD SUCCESSFUL → $HAP"
  echo "[harmony-build] 说明：此 HAP 未签名，真机/模拟器安装需在 DevEco Studio 内配置签名"
fi
