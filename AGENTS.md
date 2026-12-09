# AGENTS.md — 项目评分系统（给 AI 编码助手的项目级指令）

> 本文件面向 AI 编码助手（Claude Code / Cursor / Copilot / Codex / WorkBuddy 等），不是 README 的复制版。
> 目标读者是「会动手改代码、跑命令的 Agent」：告诉你在哪改、怎么验证、哪些红线不能碰。
> 事实锚点：**v1.27（2026-12-05）**。项目快照与交接见 `HANDOVER.md`，权威设计见 `docs/`。
> 维护约定：每轮迭代结束同步本文件；发现 Agent 反复踩的坑就往「禁区」加一条并写原因。

---

## 1. 项目一句话 + 目录职责（改前先看风险等级）

**高校课程项目评审平台**：教师导入 Git 项目 → 内部评测（≥60 分才可发布）→ 开启评分；学生按维度打分 → 系统算最终成绩 F（全员加权平均）与每位评委准确度 u（`max(0, 100−|S−F|)`），双向评分。三端同仓。

| 目录 | 职责 | 改动风险 |
|---|---|---|
| `server/` | Spring Boot 3.5.6 + Java 21 + JPA + H2 + JWT，:8180 | 高：F/u 权威算法、权限、状态机都在此 |
| `web/` | Vue 3 + Vite 5 + Pinia + Vue Router，:5173，`/api` 代理到 8180 | 中：F 展示有对照副本，见 §5 |
| `harmony/` | 鸿蒙 ArkTS + ArkUI（Stage 模型），学生评委端 + 教师轻管理端，**学生 5 页 + 教师 6 页已实现**（v1.13/v1.18）；`ohosTest/` 已建（v1.20，Hypium 设备级用例） | 中：ArkTS 严格模式，见 §6 |
| `sandbox-apps/` | 内置示例项目 library-system，独立 Maven 工程，被沙箱启动 | 低：不参与主构建 |
| `docs/` | 三端唯一权威文档（需求 / 架构 / API / 运维） | 需求变更先改这里再动代码 |
| `server/data/scoring.mv.db` | 内嵌 H2 主库，演示数据随库入库 | 高：二进制文件，勿手改；运行会变化属预期 |

## 2. 先看这些文件（按需打开，不要一次全读）

| 你要做的事 | 打开 |
|---|---|
| 动需求 / 加字段 / 改规则 | `docs/01-需求文档.md`（三端唯一需求来源） |
| 改后端接口 | `docs/server/02-API文档.md`（19 个接口）+ `docs/server/03-数据库设计.md` |
| 改评分算法 / 权重 | `docs/01-需求文档.md` 算法章节 + `server/.../algorithm/ScoreCalculator.java` |
| 改前端页面 / 交互 | `docs/web/01-前端开发文档.md` + `docs/web/02-测试与构建.md` |
| 改移动端 | `docs/harmony/01-移动端开发文档.md`（§3.5 严格模式）+ `harmony/README.md` |
| 排查运行故障 / 值班 | `docs/05-运维手册.md`（Runbook / 值班红线）+ `HANDOVER.md` §6 |
| 架构 / 容量 / 高并发 | `docs/00-系统架构设计.md`、`docs/server/06-高并发演进方案.md` |
| 查历史决策 | `CHANGELOG.md`（倒序，每轮一节） |
| 写 / 跑测试用例、查质量门禁 | `ProjectScore_test/README.md`（用例编号、红线映射、九项门禁、禁止 mock） |
| 改评分/展示口径或加一致性用例 | `ProjectScore_test/fixtures/consistency-vectors.json`（三端单一事实源）+ `scripts/consistency-check.mjs`（46 项校验） |
| 为什么这样优化、哪些没采纳 | `docs/07-测试体系对标与优化决策.md` |
| ⚠️ 遇到 `web/Agent.md` | 它是 v1.8 旧版速览，可能与本文冲突——**以本文 + `docs/` + `CHANGELOG.md` 为准** |

## 3. 环境与精确命令（原样执行，注意目录与符号）

```bash
# 后端（:8180）；必须在 server/ 目录执行，spring-boot:run 是冒号
cd server && mvn spring-boot:run
cd server && mvn test                 # 单元测试，期望 116/116 绿；不需要独立端口

# 前端（:5173）；/api 代理到 8180
cd web && npm install && npm run dev
cd web && npm run test:score          # 纯函数单测，期望 17/17
cd web && npm run build

# 移动端：命令行可直接出包（v1.24 修复，无需 IDE；build 输出不再被吞）
bash scripts/harmony-build.sh          # assembleHap 出包，真实编译错误可见；产物 entry-default-unsigned.hap
bash scripts/harmony-build.sh clean    # 仅清理构建缓存
# 设备级 ohosTest 与签名安装仍需在 DevEco Studio / 模拟器内执行（命令行产物未签名）
cd harmony && devecocli test --module entry   # 若 devecocli 在 PATH 中；否则在 IDE 内跑

# 三端一致性（CI 可跑，不依赖 DevEco SDK；改评分/展示口径后必跑）
node scripts/consistency-check.mjs     # 读 fixtures/consistency-vectors.json，当前 46 项全绿

# 九项门禁统一入口（本地 / CI 共用，输出 PASS/FAIL/SKIP 汇总）
bash scripts/gate-check.sh              # 完整门禁
bash scripts/gate-check.sh --quick      # 快速门禁（跳过 E2E / 契约 / console）

# E2E 一站式（准备 → 起后端 → 冒烟 → 清理，同进程 + trap，不残留）
bash server/scripts/e2e-run.sh 8181     # 需先 mvn package 出 jar；沙箱用例需 Docker
bash scripts/v122-e2e.sh 8181           # v1.22 权限/审核专项（真实后端 + 本地 git，13 项）

# 浏览器冒烟（门禁 8：真实 Chrome 遍历 6 页，console error 必须为 0）
bash scripts/browser-smoke-run.sh 8181  # 需本机 Chrome + puppeteer-core（不下载 Chromium）

# 覆盖率（Java 必须用 21；本地默认 25 会导致 JaCoCo 插桩失败）
cd server && mvn test                   # JaCoCo 报告 target/site/jacoco/jacoco.xml
bash scripts/coverage-check.sh          # 后端行覆盖率 ≥70% 硬门槛（当前 73.5%）
cd web && npm run test:coverage         # Node 22 原生，限定 src/**
```

CI 配置见 `.cnb.yml`（cnb.cool）：main PR 快速门禁、push 完整门禁（含 Docker E2E）；Java 锁定 `maven:3.9-eclipse-temurin-21`。

- 运行测试（沙箱）需 Docker：macOS 先 `colima start`；未启动时后端照常起，仅「运行测试」报 503。
- 账号体系（v1.26）：管理员/初始教师 `lht / 123456`（`app.admin.username` 指定，权限最大，账号只存数据库与文档、**不在登录页展示**）；体验教师 `teacher01`~`teacher03 / 123456`（普通 TEACHER，非管理员）；体验学生 `student01`~`student03 / 123456`。**教师账号由管理员开设**：普通教师只管理学生（审核学生项目/查看学生得分），`GET/POST /api/teacher/accounts` 仅管理员可用，普通教师 403；前端菜单/路由/工作台入口仅按 `user.admin` 显隐，后端 `requireAdmin` 是唯一权威。演示账号由 `app.seed.demo` 控制（E2E/单测设 false）。旧 `demo01`~`demo10` 不再新增、旧库保留。内置图书系统沙箱账号 `admin/admin123`、`reader/123456`。
- 演示数据开关：`app.seed.demo` / 环境变量 `APP_SEED_DEMO`（默认 true）。

**禁止执行的命令（写了也不许跑）：**

| 命令 | 为什么禁止 |
|---|---|
| 对生产库跑 `server/scripts/e2e-reset.sh` / `api-check.sh` | 脚本会写入测试数据并重置演示库 |
| 同时起两个后端进程 | H2 单进程锁库，第二个会因锁冲突启动失败 |
| `kill -9` 强杀后端 | 绕过 `@PreDestroy`，残留沙箱容器占端口；用普通 `kill`（SIGTERM） |

## 4. 硬约束（可机械判定，违反即视为缺陷）

1. **权限只在后端判定**：一切鉴权以 `@PreAuthorize` 为唯一权威；前端 / 移动端拦截只做体验。原因：前端可被绕过，后端必须强制。
2. **改评分公式必须两侧同改**：权威在 `server/.../algorithm/ScoreCalculator.java`，前端 `web/src/lib/score.js` 是对照副本。原因：两侧口径漂移会导致展示分与实际分不一致。
3. **F 可见性不可绕过**：FINISHED 公布冻结；SCORING 教师实时可见、学生仅本人已提交后可见；PENDING 不可见。原因：防学生照抄。
4. **维度快照不可变**：导入时从模板复制维度 + 权重固化到项目；改模板不得影响已发布项目。原因：保证历史成绩可复算。
5. **需求先行**：需求变更先改 `docs/01-需求文档.md`，再改代码，最后更新 `CHANGELOG.md`。版本按天递增（**一天一个版本，同日迭代并入当天最高版号**，当前 v1.27）；每轮收尾同步 `AGENTS.md` 事实锚点与 `HANDOVER.md` 快照，避免文档落后代码。
6. **入库口径**：源码 + 全部文档（含根目录两份 `.docx`）+ 主库 `server/data/scoring.mv.db` 入库；依赖、构建产物（`node_modules/`、`dist/`、`target/`、`.hvigor/`）、日志、沙箱工作目录（`server/data/projects*`）、IDE / Office 临时文件一律不入库。原因见 `.gitignore`。
7. **真实密钥不入库**：`.env`、`.env.*` 被忽略；用环境变量注入（如 `APP_JWT_SECRET`）。原因：生产 JWT 密钥泄露 / 重启失效。
8. **删除权限按归属人判定（v1.22）**：教师**只能删自己上传的**，学生**只能删自己提交的**，仅管理员可删任意归属人；内置项目谁都不能删。判定统一在 `ProjectCleanupService.deleteProject(id, currentUserId, admin)`，前端按钮显隐只做体验。原因：越权删除是数据安全事故。管理员由 `app.admin.username`（默认 `lht`）指定，**不新增角色**。

## 5. 核心机制（理解这些才不会改错地方）

- **双向评分**：F = 全员加权总分平均；u = `max(0, 100−|S−F|)`；前端 `score.js` 只是展示副本。
- **v1.27 评分规则**：学生提交项目 clone 成功即 `SCORING`（截止 = now + `app.scoring.default-duration-hours`，默认 168h），审核动作解耦不阻断；**全体应评评委（全体 STUDENT，排除归属人）评完即冻结 F**；到期仍有未评者按已评算 F 并冻结，**未评分评委该项目 u=0**（`ScoreCalculator.unscoredAccuracy()`）；**禁止自评**（归属人打分 403）。教师评分计入 F 但不参与全员判定、不因缺评扣分。权威判定在 `ProjectService.finishIfAllJudged/allEligibleJudgesScored` + `ScoreService.submitScore`。
- **项目归属与审核（v1.22）**：每个项目有归属人 `publisher`（教师或学生）；学生提交进入 `AWAITING_REVIEW`，教师审核打分（参考分、不阻断发布）+ 通过/驳回。审核通过后学生可自评（计入 F）。状态机见 `docs/01-需求文档.md` §7.2。
- **管理员（v1.22）**：`app.admin.username` 指定的教师，权限最大（删任意项目、审核学生项目）；判定用 `AdminPolicy`，常规鉴权仍走 `hasRole('TEACHER')`。
- **运行环境（v1.15 起）**：仅内置项目走本地 Docker 沙箱（端口池 18000~18100，仅 `127.0.0.1`）；Git 导入项目 `runnable=false`，前端跳远程仓库在线运行。技术栈识别的唯一权威是 `DockerfileGenerator`。原因：避免本地重复建设容器。
- **评分材料分层**：在线运行 / ApiTester 接口面板 / README 全文（`marked` + DOMPurify）/ `demoUrl` 演示链接 / 源码——不可运行项目同样可导入可评分。
- **容器回收**：代理 `touch` 滑动 30 分钟 + 240 分钟硬上限 + 僵尸纠正，`@Scheduled` 自动回收；打分与容器回收解耦。
- **v1.9 多类型项目（设计中，未实现）**：体验通道 + 体验凭证，见 `docs/01-需求文档.md` §4.5；不要当成已实现功能来改。

## 6. 代码规范（写完对照检查）

- **后端**：Controller → Service → Repository 分层，业务全在 Service，算法写纯函数；Java 包名 `com.example.scoring.*`；测试放 `src/test/java`。
- **前端**：文件 `kebab-case`、组件 `PascalCase`；API 统一封装 `web/src/api/index.js`（fetch + JWT，解包 `{code,message,data}`）；`<script setup>` + Composition API；JSON 响应式 `{code,message,data}` 契约勿改。
- **移动端**：ArkTS 严格模式（见 `docs/harmony/01-移动端开发文档.md` §3.5）：`catch` 不裸写、回调显式类型、字面量绑 interface、`onRefreshing`、规避废弃路由 API；可刷新列表的 `ForEach` 键值用 `contentKey()`（v1.18 修复：固定 `item.id` 键刷新后不重渲染）。
- **红线（页面级，测试失败标准）**：角色权限混乱、≤1024px 布局崩溃、表单无内联校验、无加载 / 空状态、路由报错或 console error、F 保密被绕过——出现任一即不通过。

## 7. 验证要求（改完必做，全绿才算完成）

| 改动范围 | 必跑 |
|---|---|
| 后端 | `cd server && mvn test`（116/116，Java 21） |
| 前端 | `cd web && npm run test:score`（17/17）+ `npm run build` |
| 移动端 | `bash scripts/harmony-build.sh` 出包成功（0 error）；设备级 ohosTest / 签名安装另在 DevEco Studio 内跑 |
| 跨端 / 破坏性 / 权限与评分相关 | 上述全部 + `bash scripts/gate-check.sh`（九项门禁，见 §3）|

禁止在测试未通过时提交；测试失败先修到全绿，不要跳过。

**质量门禁（`ProjectScore_test/README.md` §4）**：涉及红线 / 权限 / 评分 / 跨端的改动，除上述测试外还须核对九项门禁；可自动化项必须全部满足，SKIP 项必须如实标注原因，不冒充 PASS；测试代码禁止 mock（禁止桩函数伪造接口返回、禁止写死 F/u、禁止 stub `ApiClient.ets`），用真实实例与真实 HTTP 验证。用例按 `TC-{类型}-{模块}-{编号}` 编号并归档到 `ProjectScore_test/Test_Cases/`。

## 8. 禁区（Never：踩坑沉淀，含原因）

- 不要提交真实密钥 / 令牌 / 个人数据；不要改动或绕过 `@PreAuthorize`。
- 不要用 `kill -9`、不要对生产库跑 E2E 脚本、不要起第二个后端实例（见 §3）。
- 不要手改 `server/data/scoring.mv.db` 或把 `server/data/projects*` 入库。
- 不要同时改评分公式只改一端（见 §4.2）。
- 不要在报告里假装测试通过：失败就如实写失败项与原因。
- **`hvigorw` 返回码不可信**：项目自带 `harmony/hvigorw` 是 wrapper，会吞掉编译错误与 SDK 缺失、以 0 退出（v1.22/v1.23 的 48 个 ArkTS 错误因此漏过）；鸿蒙编译一律用 `bash scripts/harmony-build.sh`（内置 hvigor.js + `DEVECO_SDK_HOME` + `--no-daemon`），以日志里 `BUILD SUCCESSFUL` 为准，见 `ProjectScore_test/learned/007`。
- 已知环境坑（诊断时先排查，勿当代码 bug）：cnb.cool 匿名 API 不可用（errcode 5）；colima 端口转发下宿主 `bind` 探测失真（已用 HTTP 探测兜底）；沙箱代理仅 HTTP(S)，WebSocket 不透传；headless Chromium 缩小 viewport 后 CDP 输入静默丢失（自动化测试须每个视口独立开页、viewport 先于导航设置）；E2E 夹具一次留下近百文件，`rm -rf data/projects-e2e` 会触发环境大批量删除保护——`e2e-reset.sh` 已改为重命名归档，勿改回 `rm -rf`（见 `ProjectScore_test/learned/005`）。

## 9. 提交与迭代约定

- Commit 信息按 `type(scope): 描述`（仓库现有风格：`feat:` / `fix:` / `refactor:` / `docs:`，scope 如 `web` / `service` / `harmony`）。
- 一天一个版本（同日多轮并入当天最高版号，迭代链在条目开头列明）并写 `CHANGELOG.md`；交接快照同步 `HANDOVER.md`；本文件随结构 / 命令 / 红线变化同步更新。
- 不确定的规则先读 `docs/` 权威文档，不要凭猜测改代码。
