#!/usr/bin/env node
/**
 * 三端一致性校验（CI 可跑，不依赖 DevEco SDK / 模拟器）。
 *
 * 职责边界：
 *   1. 读 ProjectScore_test/fixtures/consistency-vectors.json（单一事实源）
 *   2. 用同一组向量跑 Web 端 score.js，断言算法输出
 *   3. 静态核验鸿蒙端展示口径（fHint / statusMeta / parseScoreInput）与 fixture 一致
 *   4. 静态核验后端 ScoreCalculator 与 Web 公式同源（四个函数名 + max(0,...) 红线）
 *
 * 设备级断言（真实 UI / hypium）由 harmony/entry/src/ohosTest 覆盖，本脚本不冒充那部分。
 * 退出码：0 = 全通过；1 = 有差异。
 */
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  weightedTotal, finalScore, userAccuracy, cumulativeAccuracy, unscoredAccuracy, round,
} from '../web/src/lib/score.js';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const FIXTURE = path.join(ROOT, 'ProjectScore_test/fixtures/consistency-vectors.json');
const HM = path.join(ROOT, 'harmony/entry/src/main/ets');

const fx = JSON.parse(fs.readFileSync(FIXTURE, 'utf8'));
let pass = 0, fail = 0;
const ok = (id, cond, detail = '') => {
  if (cond) { pass++; console.log(`  ✓ ${id} ${detail}`); }
  else { fail++; console.error(`  ✗ ${id} ${detail}`); }
};
const read = (p) => { try { return fs.readFileSync(p, 'utf8'); } catch { return ''; } };

// ---- 1. Web 算法 vs fixture ----
console.log('\n[1] Web score.js vs fixture');
for (const v of fx.vectors) {
  let actual, expected;
  // 用 key 是否存在判定，不能用 ??（expectedF=null 是合法期望值）
  if ('expectedS' in v) {
    actual = weightedTotal(v.items); expected = v.expectedS;
  } else if ('expectedF' in v) {
    actual = finalScore(v.scores); expected = v.expectedF;
  } else if ('expectedU' in v) {
    actual = userAccuracy(v.myScore, v.f); expected = v.expectedU;
  } else if ('expectedCumulativeU' in v) {
    actual = cumulativeAccuracy(v.uList); expected = v.expectedCumulativeU;
  } else if ('expectedUnscoredU' in v) {
    actual = unscoredAccuracy(); expected = v.expectedUnscoredU;
  }
  ok(v.id, Object.is(actual, expected), `expected=${expected} actual=${actual}`);
}
ok('TC-CONS-ALG-ROUND', Object.is(round(0.1 + 0.2, 1), 0.3), '0.1+0.2 → 0.3');

// ---- 2. 鸿蒙展示口径 vs fixture（静态核验源码锚点）----
console.log('\n[2] 鸿蒙展示口径 vs fixture');
const listPage = read(path.join(HM, 'pages/ProjectListPage.ets'));
const detailPage = read(path.join(HM, 'pages/ProjectDetailPage.ets'));
const statusTag = read(path.join(HM, 'components/StatusTag.ets'));
const format = read(path.join(HM, 'common/Format.ets'));

// fHint 文案：单一事实源是 Format.fHintOf（页面已重构为调用它，不再散落字面量）
for (const d of fx.display) {
  ok(d.id + '-hint', format.includes(d.expectedHint), `Format.fHintOf: ${d.expectedHint}`);
}
// 列表页与详情页必须调用共享函数（防止有人改回私有副本导致口径漂移）
ok('TC-CONS-CALL-list', /fHintOf\(item\.status/.test(listPage), '列表页调用 fHintOf');
ok('TC-CONS-CALL-detail', /fHintOf\(p\.status/.test(detailPage), '详情页调用 fHintOf');
// Web 端 fHint 也必须逐字同源（防止只改移动端导致两端漂移）
const webScore = read(path.join(ROOT, 'web/src/views/student/Score.vue'));
for (const d of fx.display) {
  ok(d.id + '-web', webScore.includes(d.expectedHint), `Web fHint 一致: ${d.expectedHint}`);
}
// 状态标签：fixture 中每个 label 必须在 StatusTag.ets 出现
for (const [status, label] of Object.entries(fx.statusLabels)) {
  ok(`TC-CONS-DISP-ST-${status}`, statusTag.includes(`'${label}'`), `statusMeta ${status}: ${label}`);
}
// parseScoreInput 关键边界：逻辑锚点存在（正则 + 上限 + trim）
ok('TC-EX-SCR-002-regex', /test\(t\)/.test(format) && format.includes('n > 100'), '0~100 整数拦截逻辑');
// 所有展示页对 F 统一走 fmtScore（内部 toFixed(1)），不得裸显浮点。
// 列表页/详情页已重构为 fmtScore；MinePage 等仍就地 toFixed(1)，两者都接受。
const pages = ['ProjectListPage.ets', 'ProjectDetailPage.ets', 'MinePage.ets'];
for (const f of pages) {
  const src = read(path.join(HM, 'pages', f));
  const hasF = /\bF\b/.test(src);
  const fmtOk = src.includes('fmtScore(') || src.includes('toFixed(1)');
  ok(`TC-CONS-DISP-FMT-${f}`, !hasF || fmtOk, `${f} F 保留 1 位小数`);
}
// fmtScore 本身必须存在且用 toFixed(1)
ok('TC-CONS-FMTSCORE', format.includes('v.toFixed(1)'), 'Format.fmtScore 用 toFixed(1)');

// ---- 2b. 核心权限入口显隐（v1.29：纯函数单一事实源 + 页面接线静态守卫）----
console.log('\n[2b] 核心权限：禁止自评 / 归属人删除入口');
const scorePage = read(path.join(HM, 'pages/ScorePage.ets'));
const myProjects = read(path.join(HM, 'pages/student/MyProjectsPage.ets'));
const workbench = read(path.join(HM, 'pages/teacher/TeacherWorkbenchPage.ets'));
const scoreService = read(path.join(ROOT, 'server/src/main/java/com/example/scoring/service/ScoreService.java'));
const cleanup = read(path.join(ROOT, 'server/src/main/java/com/example/scoring/service/ProjectCleanupService.java'));

// 纯函数定义必须存在且含边界（单一事实源）
ok('TC-PERM-FN-score', format.includes('export function canShowScoreEntry') && /publisherId !== currentUserId/.test(format),
  'Format.canShowScoreEntry 存在且含自评判定');
ok('TC-PERM-FN-delete', format.includes('export function canShowDeleteEntry') && /builtin/.test(format) && /publisherId === currentUserId/.test(format),
  'Format.canShowDeleteEntry 存在且含归属判定');
// 页面必须调用共享纯函数（防止改回散落判断导致口径漂移）
ok('TC-PERM-CALL-detail-score', detailPage.includes('canShowScoreEntry'), '详情页用 canShowScoreEntry 控制打分入口');
ok('TC-PERM-CALL-workbench-score', workbench.includes('canShowScoreEntry') && workbench.includes('参与评分'),
  '教师工作台对齐 Web 端「参与评分」入口（教师/管理员计入 F）');
ok('TC-PERM-CALL-workbench-delete', workbench.includes('canShowDeleteEntry'), '教师工作台用 canShowDeleteEntry 控制删除入口');
ok('TC-PERM-CALL-myproj-delete', myProjects.includes('canShowDeleteEntry'), '学生我的项目用 canShowDeleteEntry 控制删除入口');
// 与 Web 端 10s 轮询同步（开关评分/截止冻结/评分数据及时反映到移动端）
ok('TC-SYNC-POLL-workbench', workbench.includes('setInterval') && workbench.includes('POLL_INTERVAL_MS'),
  '教师工作台 10s 轮询与 Web 端同步');
ok('TC-SYNC-POLL-list', listPage.includes('setInterval') && listPage.includes('POLL_INTERVAL_MS'),
  '学生项目列表 10s 轮询与 Web 端同步');
// ApiService 必须提供教师删除方法（后端接口已存在）
ok('TC-PERM-API-teacher-delete', read(path.join(HM, 'service/ApiService.ets')).includes('deleteTeacherProject'),
  'ApiService 提供 deleteTeacherProject');
// 后端权威规则仍在（前端显隐只是体验，403 才是安全边界）
ok('TC-PERM-BACKEND-selfscore', /不能给自己的项目打分/.test(scoreService), '后端禁止自评 403 规则在');
ok('TC-PERM-BACKEND-delete', /只能删除自己上传的项目/.test(cleanup) && /内置演示项目不可删除/.test(cleanup),
  '后端归属人删除 + 内置保护规则在');

// ---- 3. 后端与 Web 公式同源（静态锚点）----
console.log('\n[3] 后端 ScoreCalculator 与 Web 公式同源');
const javaCalc = read(path.join(ROOT, 'server/src/main/java/com/example/scoring/algorithm/ScoreCalculator.java'));
for (const fn of ['weightedTotal', 'finalScore', 'userAccuracy', 'unscoredAccuracy', 'cumulativeAccuracy']) {
  ok(`TC-CONS-JAVA-${fn}`, javaCalc.includes(fn), `后端存在 ${fn}`);
}
ok('TC-CONS-V127-UNSCORED', javaCalc.includes('unscoredAccuracy')
  && read(path.join(ROOT, 'web/src/lib/score.js')).includes('unscoredAccuracy'),
  'v1.27 缺评 u=0 三端口径同源（后端纯函数 + Web 对照副本）');
ok('TC-ALG-ALG-001-java', /Math\.max\(0\.0/.test(javaCalc), 'u 下限 max(0,·)');
ok('TC-CONS-FORMULA', read(path.join(ROOT, 'web/src/lib/score.js')).includes('Math.max(0, 100 - Math.abs'), 'Web u 下限');

// ---- 汇总 ----
console.log(`\n一致性校验：PASS=${pass} FAIL=${fail}`);
if (fail > 0) {
  console.error('结论：FAIL — 三端口径存在不一致，修复后重跑');
  process.exit(1);
}
console.log('结论：PASS — Web 算法 / 鸿蒙展示 / 后端公式口径一致');
