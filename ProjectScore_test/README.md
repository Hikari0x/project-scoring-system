# ProjectScore_test · 测试资产与质量门禁

> 本目录是三端（Web / 后端 / 鸿蒙）统一的测试资产中心，借鉴课程实操手册的「四层脚手架 + 九项硬门禁」体系，适配本项目 v1.26 现状。
> 目标：把测试从「收尾动作」变成贯穿需求→开发→验收的质量机制，让交付质量可量化、可追溯、可验收。
> 状态说明（v1.32 后端任务制改造）：单测已按任务制重写并通过 108/108；`ApiIntegrationTest`、`DataInitializerSeedTest` 与门禁脚本（api-check / v122-e2e / e2e-smoke / consistency）仍按 v1.31 旧接口编写，待同步重写后再对外声称门禁全绿。历史：**v1.30 上线收口（门禁 7 接口契约接入 + 文档漂移清理），九项门禁 9 PASS / 0 FAIL / 0 SKIP**；v1.29 约束反金字塔落地（文档瘦身 + 鸿蒙端权限入口补齐），后端全量 116/116 全绿、一致性 54 项全绿；v1.27 评分规则变更（提交即评分 / 全员评完冻结 / 缺评扣分 / 禁止自评）；v1.26 教师账号管理权限收紧，覆盖率 72.8%（1217/1672）；v1.25 体验账号体系定稿（账号 lht / teacher01~03 / student01~03）；v1.24 已修复鸿蒙端 48 个 ArkTS 编译错误，`scripts/harmony-build.sh` 命令行出包 BUILD SUCCESSFUL（0 error）；v1.23 补截止后打分 / 管理员标识 / 重新提交参考分 3 项回归测试；v1.22 接入学生提交项目与归属人权限专项；v1.20 接入 ohosTest（鸿蒙设备级）与三端一致性执行器；v1.19 接入 CI（cnb.cool `.cnb.yml`）与统一门禁脚本 `scripts/gate-check.sh`。
> 一致性 **54 项**（v1.29 新增 8 项权限入口守卫），`scripts/v122-e2e.sh` 真实链路 **13 项全绿**；接口契约自动化（门禁 7）v1.30 接入：`server/scripts/api-check.sh` 独立实例 91/91。门禁 7/9 依赖 Docker，未启动时会明确 FAIL。

## 1. 目录结构

```
ProjectScore_test/
├── docs/                 # 需求审计报告、可测试性审查报告
├── Test_Cases/
│   ├── Functional/       # 功能用例 TC-F-*
│   ├── API/              # 接口契约用例 TC-API-*
│   ├── Exception/        # 异常 / 边界用例 TC-EX-*
│   ├── Integration/      # 集成用例 TC-INT-*
│   ├── Security/         # 权限 / 安全用例 TC-SEC-*
│   ├── Adaptation/       # 响应式 / 适配用例 TC-ADPT-*
│   ├── Harmony/          # 鸿蒙端用例 TC-HM-*
│   └── Consistency/      # 三端一致性用例 TC-CONS-*
├── Reviews/              # 用例评审报告（五维度）
├── Reports/              # 综合测试报告（含九项门禁结论）
└── learned/              # 无法自动化的工程判断（可自动化的已写成测试 / 脚本）
```

## 2. 用例编号规范

格式：`TC-{类型}-{模块缩写}-{三位序号}`

| 类型码 | 含义 | 类型码 | 含义 |
|---|---|---|---|
| `F` | 功能 | `API` | 接口契约 |
| `EX` | 异常 | `INT` | 集成 |
| `SEC` | 安全 / 权限 | `ADPT` | 适配 |
| `HM` | 鸿蒙端 | `CONS` | 三端一致性 |

模块缩写：`ALG` 算法 · `AUTH` 权限 · `PRJ` 项目 · `SCR` 评分 · `MINE` 我的得分 · `ALL` 全员得分 · `LAY` 布局 · `DATA` 数据层 · `HMLOG/HMLST/HMSCR/HMMINE/HMALL` 鸿蒙各页 · `CONS` 一致性。

## 3. 单条用例模板

| 字段 | 要求 |
|---|---|
| 用例编号 | 全局唯一，符合 §2 编号规则 |
| 用例名称 | 动词开头，简洁描述测试目标 |
| 前置条件 | 明确、可达成（账号 / 项目状态 / 数据） |
| 测试步骤 | 编号步骤，每步一个明确操作 |
| 预期结果 | **可量化可断言**，禁止「正常显示」等模糊描述 |
| 优先级 | 高（核心 / 高风险）· 中（常用）· 低（边缘） |
| 执行方式 | 单元 / 集成 / E2E / 手工 |
| 对应实现 | 指向自动化脚本或手工执行记录 |

## 4. 九项硬门禁（适配本项目）

| # | 检查项 | 标准 | 当前状态（2026-12-25 本地实测） |
|---|---|---|---|
| 1 | 后端测试通过率 | 100% 通过 + 行覆盖率 ≥70% | ⚠️ 部分：v1.32 单测 108/108 全绿；覆盖率待重跑（集成测试重写后） |
| 2 | 前端测试通过率 | 100% 通过（test:score，当前 19 用例）+ build 通过 | ✅ PASS |
| 3 | 鸿蒙端 P0 用例 | ohosTest 断言与鸿蒙口径一致 + 编译出包通过 | ✅ PASS（分层：`scripts/harmony-build.sh` 真编译 BUILD SUCCESSFUL / 0 error，v1.24 修复 48 个 ArkTS 错误；静态一致性 54 项；**设备级 hypium 与签名安装需在 DevEco/模拟器跑**，见 §7） |
| 4 | 三端一致性用例 | F / u / 状态三处一致，差异数 = 0 | ✅ PASS（`consistency-check.mjs` 54 项全绿，含 v1.27 缺评 u=0 三端同源 + v1.29 权限入口守卫 8 项；CI 可跑） |
| 5 | 核心红线 P0 用例 | §5 红线映射表全部通过（u 下限、权限 403、归属人删除权限） | ✅ PASS（14 项 `OwnershipPermissionTest` + 13 项真实 E2E 链路佐证） |
| 6 | 严重缺陷（Critical） | 0 个 | ✅ PASS |
| 7 | 接口契约符合率 | 100%（字段名 / 类型 / 错误码，对齐 `docs/server/02-API文档.md`） | ⚠️ 待更新：脚本仍按 v1.31 旧接口（已从 v1.32 API 文档删除）编写 |
| 8 | 线上日志 console error | 0（真实 Chrome 遍历 6 页） | ✅ PASS（puppeteer-core，console error=0 + pageerror=0） |
| 9 | 破坏性改动 E2E 冒烟 | `e2e-run.sh` + `scripts/v122-e2e.sh` 全绿 | ✅ PASS（v1.30 实测 62 项 E2E + 19 项 v1.27 评分/权限专项全绿；CI 已配 `services: - docker`） |

**门禁判定**：九项全部满足 = PASS；任一不满足 = FAIL，修复后重跑，禁止跳过；SKIP 项计入 PARTIAL，不冒充 PASS。

**覆盖率（已接入并达标）**：
- 后端 JaCoCo 0.8.13：行覆盖率 **1217/1672 ≈ 72.8%**（目标 ≥70%，✅ 达标；`scripts/coverage-check.sh` 已接入门禁 1）
- 前端 Node 原生 `--experimental-test-coverage`：`score.js` **100%**（目标 ≥70%，达标）
- ⚠️ JaCoCo 必须用 Java 21 运行；本地默认 Java 25 会导致 `Unsupported class file major version 71` 插桩失败（CI 已锁定 `maven:3.9-eclipse-temurin-21`）。

## 5. 业务红线 → P0 用例映射（必须全部通过）

| 红线（源自 `docs/08-开发指南.md` §4） | 用例编号 | 预期结果 |
|---|---|---|
| 权限只在后端判定 | TC-SEC-AUTH-001/002 | 学生越权访问教师接口返回 403 |
| 教师账号仅管理员可管（v1.26） | TC-SEC-AUTH-003 · `ApiIntegrationTest.teacherAccountsRequireAdmin` | 普通教师列表/创建教师账号均 403，越权创建不生效；管理员可用 |
| 删除权限按归属人判定（v1.22） | TC-SEC-PRJ-003/004 · `OwnershipPermissionTest` · `scripts/v122-e2e.sh` | 教师/学生仅删自己项目；他人项目与内置项目返回 403，管理员可删任意 |
| 评分公式两侧同改 | TC-CONS-ALG-001 | 三端 F 一致，无浮点误差 |
| F 可见性不可绕过 | TC-F-SCR-001/002 | SCORING 未提交学生看不到 F |
| 维度快照不可变 | TC-INT-PRJ-001 | 改模板后已发布项目权重不变 |
| u 下限保护 | TC-ALG-ALG-001 | u = max(0, 100−\|S−F\|)，不为负 |
| 空评分边界 | TC-EX-ALG-001 | 0 人评分 F = 0，不出现 NaN |
| 已结束项目禁止评分 | TC-EX-PRJ-001 | 提交被拒，入口关闭 |
| 重复提交为更新 | TC-EX-SCR-001 | 更新原评分，不产生重复记录 |
| **提交截止后统一开评（v1.32）** | TC-F-SCR-003 · `TaskLifecycleTest.advanceThroughLifecycle` · `ProjectImportServiceFlowTest` | 提交在窗口内 → SUBMITTED；到 scoringStart → 任务与全部提交物 SCORING |
| **禁止自评（v1.27 保留）** | TC-SEC-SCR-001 · `ScoringRulesTest` | 归属人给提交物打分 403，不落库 |
| **评分冻结仅由评分截止/教师关闭触发（v1.32）** | TC-F-SCR-004 · `ScoringRulesTest` · `TaskLifecycleTest.closeScoring` | 学生评分不提前冻结；到 scoringDeadline 或教师 close-scoring → FINISHED |
| **缺评扣分（v1.27 保留）** | TC-ALG-ALG-002 · `ScoringRulesTest` | 冻结时未评分应评评委 u=0 计入累计 |
| **教师评分不参与缺评判定（v1.27 保留）** | TC-SEC-SCR-002 · `ScoringRulesTest` | 教师评分计入 F，未评不扣分 |
| 评分输入范围 | TC-EX-SCR-002 | 0~100 整数，越界内联拦截 |
| 响应式 ≤1024px | TC-ADPT-LAY-001 | 侧栏转抽屉，无横向溢出 |
| 无 console error | TC-F-DATA-001 | 全程 0 条 error 日志 |

## 6. 禁止 mock（测试真实性约束）

为保证测试结果反映真实质量，测试代码禁止：

| 禁止项 | 替代做法 |
|---|---|
| `vi.mock` / `jest.mock` / 桩函数伪造返回 | 真实模块 + 真实数据层 |
| 本地写死 F / u 值冒充接口数据 | 断言接口返回值与界面展示值一致 |
| stub `ApiClient.ets` | 启动真实 server，用真实 HTTP 验证 |
| 假时间 / 假定时器绕过逻辑 | 直接验证真实计算逻辑 |

> 注：项目自带的 H2 测试库、内置图书系统、演示账号是**业务数据源**，不属于测试 mock，可正常使用。

## 7. 执行方式

```bash
# 一键跑全部九项门禁（本地 / CI 共用，输出结构化 PASS/FAIL/SKIP 汇总）
bash scripts/gate-check.sh              # 完整门禁
bash scripts/gate-check.sh --quick      # 快速门禁（跳过 E2E / 契约 / console）

# 单独执行（源码旁路，就近维护）
cd server && mvn test                   # Java 21；JaCoCo 报告 target/site/jacoco/jacoco.xml
bash scripts/coverage-check.sh          # 后端行覆盖率 ≥70% 硬门槛（当前 72.8%）
cd web && npm run test:score && npm run build
cd web && npm run test:coverage         # Node 22 原生覆盖率，限定 src/**

# E2E（一站式：准备 → 起后端 → 冒烟 → 清理，不用手工起服务）
bash server/scripts/e2e-run.sh 8181
bash scripts/v122-e2e.sh 8181                # 提交即评分/权限链路专项，真实后端 + 本地 git，禁止 mock
# 注：e2e-reset.sh 用「重命名归档旧夹具」替代 rm -rf，避免环境的大批量删除保护误伤

# 浏览器冒烟（门禁 8：真实 Chrome 遍历教师 4 页 + 学生 2 页，捕获 console error）
# 需本机 Chrome；puppeteer-core 不下载 Chromium。CI 只校验脚本语法+依赖锁定。
bash scripts/browser-smoke-run.sh 8181

# 三端一致性（CI 可跑，不依赖 DevEco SDK；读 fixtures/consistency-vectors.json）
node scripts/consistency-check.mjs          # 当前 54 项全绿（含 v1.22 两状态标签 + v1.27 缺评 u=0 + v1.29 权限入口 8 项）

# 鸿蒙编译出包（命令行可跑，v1.24 起稳定；真实错误可见，产物未签名）
bash scripts/harmony-build.sh              # assembleHap，期望 BUILD SUCCESSFUL / 0 error

# 鸿蒙设备级测试（需 DevEco Studio / 模拟器；CI 无 SDK 时由静态校验回退）
cd harmony && devecocli test --module entry  # 若 devecocli 在 PATH；否则 DevEco Studio 中右键 entry/src/ohosTest → Run
```

**ohosTest 覆盖**（`harmony/entry/src/ohosTest/ets/test/`）：
- `Format.test.ets`：`parseScoreInput` 8 个边界、`fHintOf` 5 个状态、`fmtScore` 4 个展示值、时间格式化 4 项
- `StatusTag.test.ets`：10 个项目/运行状态标签 + 未知状态 + 配色非空
- `List.test.ets`：Hypium 测试套注册入口

被测逻辑已从页面私有方法抽为 `Format.ets` 的纯函数（`fHintOf` / `fmtScore`），列表页与详情页共用——既消除重复，也使无 UI 上下文时可断言。

**CI 配置**（`.cnb.yml`，cnb.cool 云原生构建）：
- `main` 分支 PR → 快速门禁（后端测试 + 前端测试/构建 + **三端一致性**）
- `main` 分支 push → 完整门禁（含覆盖率 + **三端一致性** + Docker 服务下的 E2E）
- Java 锁定 `maven:3.9-eclipse-temurin-21`（避免本地默认 Java 25 的 JaCoCo 插桩失败）
- E2E stage 开启 `services: - docker`（dind），满足沙箱用例需求
- **CI 不跑设备级 hypium**：cnb 云端无 DevEco SDK / 模拟器，门禁 3 由一致性静态校验回退；设备级用例在本地 DevEco 执行

## 8. 报告与缺陷闭环

- 综合测试报告写入 `Reports/`，必须包含：测试概要、九项门禁逐项对照、按类型统计、红线用例结果、失败详情、缺陷汇总、风险评估、验收结论。
- 验收结论：**通过**（全绿）/ **有条件通过**（无严重缺陷、已知问题有临时方案）/ **不通过**（严重缺陷或一致性差异）。
- 缺陷修复闭环：读报告 Issue → 定位**代码**（不得只改测试让它通过）→ 重跑对应测试 → 门禁全绿后更新状态。
- 踩坑优先固化为测试 / Lint / 脚本；仅无法自动化的工程判断沉淀到 `learned/`，每条含：现象 / 根因 / 标准做法 / 关联用例。

## 9. 迭代路线（下一步）

1. ✅ CI 接入（cnb.cool `.cnb.yml`）+ 统一门禁脚本（v1.19 已完成）
2. ✅ 覆盖率工具接入 + 补测达标（后端 71.2%、前端 score.js 100%；coverage-check.sh 硬门槛 ≥70%）
3. ✅ 补 `ohosTest` 鸿蒙自动化测试 + 三端一致性执行器（v1.20 完成，v1.22 扩至 42 项断言：门禁 3/4 转 PASS；fixture 单一事实源）
4. 把 §5 红线映射表中的用例逐条实现为自动化脚本
5. ✅ 补 puppeteer 浏览器冒烟（门禁 8 转 PASS；`scripts/browser-smoke-run.sh` + `web/test/browser-smoke.mjs`）
6. 补 `docs/` 需求审计报告与可测试性审查报告
7. ✅ 后端覆盖率提升至 71.2%（v1.21 新增 5 个测试类：异常处理器/模板/导入流程/项目边界/沙箱支撑；v1.22 新增 `OwnershipPermissionTest` 14 项）
8. ✅ 归属人权限与提交即评分链路纳入门禁（`scripts/v122-e2e.sh` 真实链路，门禁 9 联动）
