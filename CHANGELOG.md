# 变更记录（CHANGELOG）

版本约定：每轮迭代递增版本号（v1.0 → v1.1 → v1.2…），本文件按时间倒序排列。

## v1.22 · 学生提交项目与归属人权限分级（2026-11-29）

> 需求：原先只有教师能上传 Git 项目；本轮开放学生提交，进入待审核，并标注归属人；删除权限按归属人分级（本人或管理员可删），教师也只能删自己的，管理员权限最大；审核采用「打分 + 独立通过/驳回按钮」，分数不阻断发布；允许自评。

| 项 | 内容 |
|---|---|
| 管理员 | **不新增角色**：配置项 `app.admin.username`（环境变量 `APP_ADMIN_USERNAME`，默认 `lht`）指定教师为管理员。`AdminPolicy` 统一判定，仅用于删除/管理越权放行，常规鉴权仍用 `hasRole('TEACHER')` |
| 状态机 | 新增 `AWAITING_REVIEW`（待审核）与 `REJECTED`（已驳回）；学生提交 → 待审核 → 教师通过 → PENDING / 驳回 → REJECTED → 学生重新提交。`ProjectStatus` 与三端状态标签同步 |
| 归属人 | 复用 `Project.publisher`（字段语义从"发布教师"扩展为"归属人：教师或学生"），`ProjectView` 增 `publisherId` / `reviewerName`；`reviewer_id` 落库（DDL 文档已登记） |
| 删除权限 | `ProjectCleanupService.deleteProject(id, currentUserId, admin)` 后端统一校验：归属人本人或管理员可删，其余 403；内置项目谁都不能删。教师/学生各有删除接口 |
| 审核流程 | 新增 4 接口：学生提交 / 教师审核打分（参考分不阻断）/ 通过 / 驳回 / 重新提交；审核打分落 `reviewScore` 但不改变状态 |
| 可见性 | 学生列表 = 已发布项目 + 自己提交的待审核/驳回项目（其他学生不可见）；`view` / `readme` 同步放行归属人 |
| 自评 | 允许学生对自己的项目打分（现状服务层本无归属拦截，显式写入需求文档与验收） |
| Web | 新增 `/student/projects`（我的项目：提交/状态/驳回原因/重新提交/删除）与 `/teacher/review`（待审核列表：打分/通过/驳回）；教师项目列表加归属人列、删除按钮按权限显隐；菜单同步 |
| 鸿蒙 | 新增 `StudentSubmitPage` / `MyProjectsPage` / `TeacherAuditPage`，ApiService 补 6 方法，状态标签与类型同步；教师工作台/学生列表加入口。**限制**：鸿蒙驳回原因用固定文案（ArkTS 无内置输入弹窗），自定义原因走 Web 端 |
| 验证 | 后端 97 测试全绿、覆盖率 **71.2%**；新增 `OwnershipPermissionTest` 14 项红线用例；一致性校验 **42 项**（新增 2 状态）；`scripts/v122-e2e.sh` 真实链路 **13 项全绿**（提交/可见性/审核/删除权限/自评），已并入门禁 9 |
| 完整门禁 | 启用 Docker 后实测 **8 PASS / 0 FAIL / 1 SKIP**（唯一 SKIP 为门禁 7 接口契约自动化）；门禁 8 console error=0，门禁 9 = 61 项传统 E2E + 13 项 v1.22 专项全绿 |
| 工程化修复 | `e2e-reset.sh` 旧夹具由 `rm -rf` 改为重命名归档，规避环境大批量删除保护导致的门禁 8/9 误失败；沉淀 `ProjectScore_test/learned/005` |

## v1.21 · 浏览器冒烟与后端覆盖率达标：九项门禁只剩 Docker 相关 FAIL（2026-11-28）

> 本轮不动业务功能，专注把 v1.19 建立的门禁从「写在文档里」变成「真能跑且达标」。两个目标：解锁门禁 8（console error）、后端覆盖率补到 70%。

| 项 | 内容 |
|---|---|
| 门禁 8 | 新增 `web/test/browser-smoke.mjs`（puppeteer-core 驱动本机 Chrome，不下载 Chromium）+ `scripts/browser-smoke-run.sh`（准备 fixture → 同进程起后端 → 遍历 → trap 清理）。真实登录教师 4 页 + 学生 2 页，`console error = 0`、`pageerror = 0` |
| 覆盖率 | 后端 JaCoCo 行覆盖率 **56.2% → 70.8%**（1118/1579）。新增 5 个测试类：`GlobalExceptionHandlerTest` / `TemplateServiceTest` / `ProjectImportServiceFlowTest`（真实本地 git clone）/ `ProjectServiceEdgeTest`（含 F 可见性红线）/ `SandboxSupportTest`（真实 ServerSocket + Mockito） |
| 硬门槛 | 新增 `scripts/coverage-check.sh`（`COVERAGE_MIN` 可覆盖），并入门禁 1（后端测试 + 覆盖率 ≥70%）与 cnb push 流水线 |
| 诚实边界 | 剩余 29.2% 未覆盖集中在 `RunEnvService.doStart` / `RunProxyController.proxy` / `DockerContainerRunner.*`——需真实 Docker，mock 违反「禁止 mock」红线，E2E 已在真实环境覆盖 |
| 验证 | 完整门禁 **8 PASS / 1 FAIL / 0 缺口**；唯一 FAIL 是本地 Docker 未启动导致 E2E 6 项沙箱链路失败，CI 已配 `services: - docker` |

> 坑：学生页必须用**全新 page**（原 page 残留教师 token 导致跳回 login 并产生 3 条 401 error）；后端必须同进程子进程，否则命令结束后失联。JaCoCo 报告会被 `-Dtest=X` 单类运行覆盖，判断真实覆盖率必须 `mvn clean test` 全量。

## v1.20 · ohosTest 与三端一致性：门禁 3/4 从 SKIP 转真跑（2026-11-28）

> 关键判断：鸿蒙端**不算 F/u**（后端算完下发），它不是第四份算法实现。因此「三端一致性」的正确形态是「同一份 API 响应在三端解析/展示口径一致」，按职责分三层，而不是让三端各算一遍比数。

| 项 | 内容 |
|---|---|
| 设备级 | 新建 `harmony/entry/src/ohosTest/`（Hypium）：`Format.test.ets`（parseScoreInput 8 边界 / fHintOf 5 状态 / fmtScore 4 值 / 时间格式化）、`StatusTag.test.ets`（10 状态标签）、`List.test.ets` 入口；补 `harmony/.npmrc`（`hvigorw` 强制要求，缺失会静默退出） |
| 生产重构 | 两页重复的私有 `fHint()` 抽为 `Format.ets` 的共享纯函数 `fHintOf` / `fmtScore`，列表页 + 详情页共用；`StatusTag.ets` 导出 `statusMeta` 供测试 |
| 单一事实源 | `ProjectScore_test/fixtures/consistency-vectors.json`（8 算法向量 + 4 展示用例 + 10 状态标签 + 8 输入边界）+ `scripts/consistency-check.mjs`（40 项，CI 无 DevEco SDK 可跑） |
| 门禁 | 门禁 4 直跑一致性校验；门禁 3 有 `devecocli` 跑设备级、无 SDK 回退静态校验并如实标注「设备级需在 DevEco 跑」，不冒充设备测试通过 |
| 文档同步 | 鸿蒙功能状态修正：`README.md` / `docs/01-需求文档.md` 三处「规划中 / 最后开发 / 仅学生登录」改为「学生 5 页 + 教师 6 页已实现」，消除文档落后代码的误导 |

## v1.19 · 测试体系工程化：AGENTS.md + CI + 九项门禁（2026-11-28）

> 对标外部教学手册的结论：**其业务架构落后本项目一代**（FastAPI + mock 数据层 + 简单平均 F），唯一领先的是测试自动化体系。因此只采纳测试体系，功能架构不动。

| 项 | 内容 |
|---|---|
| AGENTS.md | 逆向生成根目录 `AGENTS.md`（9 节：风险分级 / 按需路由 / 精确命令 / 硬约束 / 核心机制 / 代码规范 / 验证 / 禁区 / 提交约定），按官方规范审核并修正 3 处事实错误 |
| 测试资产 | 新建 `ProjectScore_test/`（八类用例目录 + docs/Reviews/Reports/learned）、`ProjectScore_test/README.md`（编号规范 / 用例模板 / 九项门禁 / 红线映射 / 禁止 mock / 缺陷闭环）、`docs/07-测试体系对标与优化决策.md`（含「哪些没采纳、为什么」） |
| CI | 项目托管在 cnb.cool（非 GitHub），新建 `.cnb.yml`：main PR 跑快速门禁、main push 跑完整门禁（覆盖率 + Docker E2E）；Java 锁 `maven:3.9-eclipse-temurin-21`（本地默认 25 会让 JaCoCo 插桩失败） |
| 门禁 | 新建 `scripts/gate-check.sh`，九项门禁统一入口，输出 PASS / FAIL / SKIP，`--quick` 跳 E2E；本地与 CI 共用 |
| E2E 可移植性 | `e2e-reset.sh` 去掉 macOS 硬编码 `JAVA_HOME` / `lsof`；新增 `server/scripts/e2e-run.sh`（同进程启动 + trap 清理，解决后台进程失联）；修正过时断言（v1.15 起 Git 导入 `runnable=false`，不再断言 `http.server`） |
| 覆盖率接入 | 后端 JaCoCo 0.8.13、前端 Node 原生 `--experimental-test-coverage`（零新依赖，score.js 100%） |

## v1.18 · 移动端列表刷新修复：ForEach 固定 id 键导致内容更新后界面不刷新（2026-11-23）

> 现象：导入 Git 项目完成内部评测（≥60 → PENDING）后，教师工作台卡片仍显示「内部评测」操作，未刷新为「开启评分」，下拉刷新亦无效。根因：列表 `ForEach` 用固定 `item.id` 作键值，刷新后数据内容已变但键未变，ArkUI 复用旧组件不重渲染（对应官方 FAQ「更改数据源时界面不刷新」同类问题）。

| 项 | 内容 |
|---|---|
| 修复 | `common/Format.ets` 新增 `contentKey()`：序列化完整数据项作 ForEach 键，任一字段变化即键值变化、触发该项重建；内容不变则键不变、组件照常复用 |
| 替换范围 | 6 处可刷新列表键值全部替换：教师工作台（本次问题页）/ 学生项目列表 / 我的得分 / 学生得分排名 / 评分明细 / 教师账号 |
| 文档 | 《docs/harmony/01-移动端开发文档.md》3.4 列表健壮性、《harmony/README.md》健壮性约定补 ForEach 键值规则 |
| 验证 | `devecocli check arkts`（7 个改动文件）无 error，告警与基线一致；`devecocli build` BUILD SUCCESSFUL |

## v1.17 · 项目初始结构规范化：web / server / harmony（2026-11-21）

> 统一工程与文档目录命名——根目录工程文件夹：前端 `web`、后端 `server`、鸿蒙移动端 `harmony`；`docs/` 下文档文件夹：`web` / `server` / `harmony`。

| 项 | 内容 |
|---|---|
| 工程目录 | `service/` → `server/`（git mv）；前端 `web/client/` 扁平化为 `web/`（package.json / src / vite.config 直挂 web 下，与 v1.12 导入约定"`web/` 直含 package.json"对齐）；`harmony/` 沿用 v1.16 |
| 文档目录 | `docs/前端` → `docs/web`、`docs/后端` → `docs/server`、`docs/移动端` → `docs/harmony`（内部文件名不变） |
| 引用同步 | 全仓库 md/sh 路径引用与根 `.gitignore`（`server/data/...` 忽略规则）同步；Java 包名 `com.example.scoring.service` 与 Maven artifactId 不受影响 |
| 验证 | `server/` mvn test **54/54**；`web/` npm run build + test:score **17/17** |

## v1.16 · 移动端工程目录更名 mobile → harmony（2026-11-21）

> 移动端子工程目录 `mobile/` 更名为 `harmony/`（与应用技术栈 HarmonyOS 对齐），全仓库文档引用同步；导入项目"web/server/mobile 三端仓库结构约定"（`DockerfileGenerator` 识别口径）与历史条目中的该约定**不变**。

- `git mv mobile harmony`（工程内容不变，应用显示名仍为「项目评分系统」）
- 同步引用：`README.md` / `HANDOVER.md` / `web/Agent.md` / `docs/harmony/01-移动端开发文档.md` / `docs/web/01-前端开发文档.md` / `harmony/README.md` / `CHANGELOG.md` 路径引用
- 验证：`harmony/` 下 `devecocli check arkts` 无 error + `devecocli build` SUCCESS

## v1.15 · 精简本地运行：Git 项目跳转远程仓库，仅内置项目保留沙箱（2026-11-21）

> 背景：cnb.cool 远程仓库自带 Linux 容器在线 Web 服务（在线浏览/云原生运行），本地再为每个 Git 项目构建 Linux 容器与 Web IDE 属重复建设。本轮收缩本地职责——**本地只管评分**，在线运行交给远程仓库；内置项目只保留图书系统一个。

| 项 | 内容 |
|---|---|
| 内置项目 | 只保留「交互式图书管理系统」；移除 `DataInitializer` 演示项目播种（校园二手交易/在线课程预约 2 个演示项目及配套演示评分不再生成，10 位演示学生账号保留），并删除存量库中的 2 个演示项目 |
| Git 导入 | 导入不再识别技术栈、不再生成启动命令：`runCommand` 置空 → `runnable=false`，后端拒绝本地启动容器；clone/README 提取/维度快照流程不变。技术栈识别逻辑保留在 `DockerfileGenerator`（内置项目构建仍在用，恢复本地运行仅需改 `ProjectImportService` 一处） |
| 前端 | 学生评分页新增「远程仓库 ↗」跳转行（https 地址才可点）；教师项目列表项目名旁新增「仓库↗」链接；不可运行提示文案改为"本地暂不提供运行容器——请前往远程仓库在线浏览与运行" |
| 移动端 | `ProjectDetailPage` 新增「远程仓库 ↗」ActionChip（Web 内嵌打开），不可运行提示同步更新 |
| 验证 | 后端 `mvn test` **54/54**；前端 `npm run build` + `test:score` **17/17**；移动端 `devecocli check arkts` 无 error + `devecocli build` SUCCESS |

## v1.14 · 前端红线修复：加载状态 / 表单内联校验 / 1024px 响应式（2026-11-21）

> 背景：对照外部 Vue 工程规范文档做红线体检，`web` 存在三项真实红线缺陷——全项目 0 处 loading 状态（接口调用无反馈，且**初始加载中会误闪"暂无数据"空状态**）、0 处响应式适配（1024px 以下布局无保护）、表单只有 toast 校验无内联错误（另发现 `onMounted` 未捕获 rejection 会在后端未启动时打 console error）。本轮全部修复。

| 项 | 内容 |
|---|---|
| loading | 新增 `LoadingState`（spinner+文案）与 `ErrorState`（错误+重试）组件；7 个视图初始加载门控（`store.initializing` / `listLoading`，修复空状态误闪）；全部异步按钮补 busy 防连点锁；`ConfirmDialog` 新增 `busy` prop 防重复确认 |
| 表单校验 | 登录（账号/密码/确认密码）、创建教师、导入项目（repoUrl 必填+格式、模板必选、权重 0~100 数字且合计 100、demoUrl 格式）、编辑资料（标题必填、demoUrl 格式）、内部评测、教师/学生打分——全部内联错误（`input-error` 红框 + `field-error` 字段提示，输入即清除），toast 保留为汇总提示 |
| 响应式 | `AppLayout` ≤1024px 侧栏转抽屉（汉堡按钮 + 遮罩，路由切换/点击遮罩自动收起）；宽表格统一 `.table-wrap` 横向滚动容器；弹窗 `max-width: calc(100vw-*)`、权重编辑单列、维度行/操作行换行等窄屏适配；900px 实测无横向溢出 |
| console error | 视图 `onMounted` 的 `store.load()` 失败统一 try/catch → `ErrorState` + 重试（消除 unhandled rejection）；内联 SVG favicon 消除 `/favicon.ico` 404 |
| 验证 | `npm run build` 通过；单测 17/17；puppeteer 浏览器级冒烟 **16/16 × 3 次**（空提交触发内联校验、短密码格式错误、教师/学生登录流转、1024px 抽屉开合、900px 无溢出、路由守卫重定向、全程 console error 捕获） |

排查备注：冒烟中曾遇"遮罩点击关不掉抽屉"偶发，定位为 **headless Chromium 已知 bug——模拟 viewport 缩小后 CDP 鼠标输入静默丢失**（缩小后 0/6 送达、放大 5/6，裸 DOM 对照复现），与应用无关；测试脚本改为每个视口独立新页面（viewport 先于导航设置）规避。

## v1.13 · 移动端学生端补齐 + 空闲容器自动回收（2026-11-21）

> 背景：移动端教师端已齐而学生端详情/打分/我的得分 3 页长期占位（`harmony/README.md` 下一轮待接入）；后端沙箱端口段 18000~18100 缺空闲回收，长期 RUNNING 会阻塞其他项目启动（`HANDOVER.md` 待办第 2 项）。本轮一并落地。

### 1. 移动端（harmony）：学生端 3 页实装

| 页面 | 内容 |
|---|---|
| `ProjectDetailPage`（重写） | 评分材料分层展示（v1.12 口径）：项目元信息（状态/F+提示/截止/沙箱状态/发布者）、维度与权重卡、README 折叠区（`GET /api/projects/{id}/readme`，404 归一为"该项目没有 README"）、不可运行项目（`runnable=false`）提示用 README+演示材料评分；沙箱启动/回收（busy 锁 + 回收二次确认）成功后 `Web` 组件内嵌 `API_BASE + /api/projects/{id}/run/` 在线体验（独立 webMode 视图，`webview.WebviewController`）；`demoUrl`「观看演示 ↗」内嵌打开；SCORING 显示「前往打分」入口 |
| `ScorePage`（重写） | 按项目维度快照渲染打分表单：滑块 + 数字输入双通道（0~100 整数，`parseScoreInput` 校验）；进入即拉 `GET /api/projects/{id}/my-score` 预填（重复提交为更新，已提交显示加权总分提示）；提交 `POST /api/scores`，成功 toast 加权总分并返回；仅 SCORING 可提交（前后端双重校验）；已提交者显示实时 F |
| `MinePage`（重写） | `GET /api/users/me/score`：累计概览卡（参与已结束项目数 + 累计准确度）+ 项目行卡（我的加权总分 / F + 状态提示 / 我的准确度 u，评分中实时口径）；下拉刷新 + 竞态守卫 + 四分支列表态；点行卡进项目详情 |
| 类型/接口层 | `Types.ets` 新增 `SubmitScoreRequest` / `UserProjectRow` / `MyDimensionItem` / `MySummary` / `MyScoreResponse`，`ProjectView` 补 `demoUrl`；`ApiService.ets` 新增 `getProjectReadme` / `getMyScoreOfProject` / `submitScore` / `getMyScore` 四接口封装，TODO 清零 |
| 健壮性沿用 | LoadGuard 竞态守卫、401 自动登出、`errText` 透传后端文案、`onPageShow` 返回刷新（打分/回收后列表自动更新） |

### 2. 后端（service）：空闲容器自动回收（HANDOVER 待办第 2 项）

| 内容 | 说明 |
|---|---|
| 定时清扫 | `@EnableScheduling` + `RunEnvService.recycleIdleContainers()`（`@Scheduled` 默认 60s，`app.run.sweep-interval-ms`）：扫 `findByRunStatus(RUNNING)`，逐项目持生命周期锁判定 |
| 空闲回收 | `RunProxyController` 每次转发调 `RunEnvService.touch(id)` 滑动空闲窗口；距最近一次代理访问超过 `app.run.idle-timeout-min`（默认 30 分钟）→ 日志留档 + 删容器 + 按归属释放端口 + 置 STOPPED |
| 硬上限 | 单次连续运行超过 `app.run.max-runtime-min`（默认 240 分钟）即使持续活跃也回收，保证端口段最终可用 |
| 僵尸纠正增强 | 清扫发现 DB 为 RUNNING 但容器不存在 → 重置 NOT_STARTED + 归属释放端口，不再等下一次启动请求；后端重启遗留的运行中容器（无计时基线）以首轮为基线给满窗口后再判 |
| stop 重构 | 手动回收与自动回收共用 `recycleInternal(p, reason)`（日志/删容器/释放端口/STOPPED/清理计时 Map），`portOwners` 归属保护逻辑不变 |
| 配置 | `app.run.idle-recycle-enabled`（默认 true，可整体关闭）/ `idle-timeout-min` / `max-runtime-min` / `sweep-interval-ms`，均支持环境变量覆盖 |

### 3. 验证

- 后端：`mvn test` **54/54**（新增 `RunEnvServiceRecycleTest` 8 用例：空闲超时回收 / 活跃保活 / 硬上限 / 僵尸纠正 / 重启遗留给满窗口 / touch 滑窗 / 开关关闭 / 端口归属保护）；
- 移动端：`devecocli check arkts` 无 error（告警与基线一致：`showToast`/`showDialog` 废弃提示、"Function may throw" 建议），`devecocli build` BUILD SUCCESSFUL；
- 环境：交接清单走查通过——后端 8180 / 前端 5173 / colima 健康，`lht` + `demo01` 登录、项目列表（含 mark-reading `runnable=false` + demoUrl）、内置图书系统运行测试（RUNNING → 代理 302→/login 200）→ 停止回收全链路 OK。

### 4. v1.9 体验通道评估结论（未实装，待专项）

设计已完备（需求 §4.5 / 后端 §14），实现顺序 P0（`project_channels` + `experience_records` 两表 + 凭证解锁二次校验）→ P1（ARTIFACT 上传下载 + MEDIA）→ P2（识别扩展 go/cargo/compose）→ P3（Web 终端）。本轮不动评分状态机与 F/u 算法；`SANDBOX_OPEN` 埋点建议采用"前端登录态调埋点接口"方案（代理层保持零鉴权）。工作量估计：P0 约 1 轮（表 + 服务 + 打分提交校验 + 三端表单联动），P1 再 1 轮（上传/下载/媒体库），建议单独排期。

## v1.12 · 全类型项目导入：不可运行项目可评分（2026-11-21）

> 背景：鸿蒙 ArkTS 项目（如 mark-reading）等移动端/桌面/游戏项目无法在 HTTP 沙箱中运行，此前导入直接 400 拒绝。本轮确立「评分证据分层」模型：在线运行只是证据来源之一，README + 演示链接 + 接口测试 + 代码本身同为合法评分依据。

### 1. 后端：全类型导入与评分材料

| 内容 | 说明 |
|---|---|
| `tryDetectRunCommand`（新） | 识别失败返回 null 不抛错（供导入用）；原 `detectRunCommand` 保留抛 400 版本作构建兜底 |
| 全类型导入 | 识别不出技术栈 → `runCommand=null` 导入成功（`runnable=false`）；**仅空仓库才 400 拒绝**。`runnable` 语义改为 `builtin \|\| runCommand 非空` |
| `demoUrl` 演示材料字段 | `Project`/`ProjectView`/`ImportProjectRequest` 新增；导入可填，`PATCH /api/teacher/projects/{id}`（新，title/description/demoUrl）可改（demoUrl 须 http(s):// ≤500） |
| README 接口 | `GET /api/projects/{id}/readme`（新）：README.md/readme.md/README.rst/README.txt/README 顺序查找，≤256KB；学生仅已发布可读，无 README 404「该项目没有 README」 |
| 静态子目录识别 | `dist`/`build`/`public`/`docs`/`web` 之一含 `index.html` → `python3 -m http.server {port} -d {子目录}`；覆盖游戏构建产物与三端仓库（web/server/mobile）约定 |
| run 拦截 | `doStart` 发现 runCommand 空白 → 400「该项目类型不支持在线运行（如移动端/桌面应用），请通过项目 README 与演示材料评分」 |

### 2. 后端：导入与端口健壮性修复

| 内容 | 说明 |
|---|---|
| H2 自增 id 复用撞目录（修复） | 导入失败回滚后 id 被下个导入复用，残留 `data/projects/{id}/workspace` 让 `git clone` 报 128「目标已存在」；现 clone 前强制 `deleteDirectoryTree` 清空目标目录，所有失败路径统一回滚 DB + 清理工作区 |
| 端口池 isOpen 探测（修复） | colima 端口转发不绑宿主端口，纯 `ServerSocket` bind 测试误判空闲 → `docker run` 125；`allocate` 内加 HTTP `isOpen` 探测兜底 |
| 端口归属表（修复） | `RunEnvService.portOwners`（port→projectId）：僵尸纠正/回收仅 `remove(port, projectId)` 成功才释放，防止误释放其他项目在池内的端口 |

### 3. 前端：评分材料展示与编辑

| 内容 | 说明 |
|---|---|
| `Score.vue` 重写（学生） | `!runnable` 显示提示文案并隐藏运行入口；demoUrl「观看演示 ↗」；README 折叠区（marked 解析 + DOMPurify 消毒 + v-html，防 XSS）；RUNNING 时「接口测试」开关 |
| `ApiTester.vue`（新） | mini-Postman：method + path + body → fetch `/api/projects/{id}/run${path}` 沙箱代理，显示 status/耗时/响应体；后端项目评分证据 |
| `Projects.vue`（教师） | 导入表单加 demoUrl；toast 适配（runCommand null → 提示补充演示材料）；行内「编辑」弹窗（title/description/demoUrl → PATCH）；标题列「演示↗」链接 |
| 依赖 | 新增 `marked` + `dompurify` |

### 验证

- `mvn test`：46/46 通过（静态子目录 dist/web 两测例）；前端 `test:score` 通过、`npm run build` 通过；
- 运行时实测（cnb 真实项目）：TwineGame（dist 游戏构建产物，runnable=true，`-d dist`，浏览器可玩，18001 端口与三端 fixture 18000 并存）；NFA-Minimal / bbmv / hua-xiao-ma（识别不出 → runnable=false 导入成功）；mark-reading 鸿蒙旧结构 runnable=false、run 400 拦截、PATCH demoUrl、readme 404 均正确；
- 三端结构 fixture（web/+server/+mobile/+docs/）：`web/` 识别 → RUNNING → 代理返回 Web 首页 200，readme 接口返回根 README；
- 端口修复验证：18000 被运行中项目占用时新项目自动分到 18001（isOpen 探测生效）；旧实例僵尸纠正不再释放他人端口（portOwners 生效）。

## v1.11 · Python 项目导入识别增强 + 空仓库明确报错（2026-11-20）

### 1. 技术栈识别集中化（导入与构建共用唯一权威）

`DockerfileGenerator` 新增 `detectRunCommand`/`pythonEntry`/`isPythonProject` 公开方法；`ProjectImportService` 注入并委托（原 `detectRunCommand` 中的重复映射删除），识别规则改一处即两端生效。

### 2. Python 识别扩展（用户实际仓库 news-text-classifier 导入失败驱动）

| 内容 | 说明 |
|---|---|
| 标志文件 | `requirements.txt`/`pyproject.toml`/`setup.py`/`Pipfile`/`poetry.lock`（原来仅 requirements.txt） |
| 入口识别 | 优先级：`manage.py`（Django）→ `app.py`/`main.py`/`server.py`/`run.py`/`wsgi.py`/`asgi.py` → 根目录唯一 `.py` 文件兜底（原来仅写死 app.py） |
| 框架感知 | 依赖声明（requirements.txt/pyproject.toml 内容）含 `streamlit` → `streamlit run {入口} --server.port`；含 `gradio` → `GRADIO_SERVER_PORT={port}`；Django → `manage.py runserver 0.0.0.0:{port}`；否则 `python3 {入口} --port {port}` |
| 依赖安装 | 有 `requirements.txt` 清华源 `pip install -r`；仅 `pyproject.toml` 时 `pip install .` |
| 明确报错 | 有 Python 标志但找不到入口 → 400「检测到 Python 项目但未找到可运行入口」；无法识别报错补充 `build.gradle` 与 Python 标志提示 |

### 3. 空仓库明确报错

`git clone` 对空仓库会"成功"但目录无内容，此前落入"无法识别技术栈"误导用户；现 clone 后检查工作区（除 `.git` 外无任何内容）→ 400「仓库为空（没有任何提交或文件），请先推送代码到仓库后再导入」，并回滚项目记录与工作区目录。

### 验证

- `mvn test`：44/44 通过（`ProjectImportServiceTest` 7→19：Django/Streamlit/Gradio/自定义入口 server.py/单文件 py/pyproject-only/无入口报错/各栈 Dockerfile 内容）；
- 运行时实测（macOS + colima + Docker 29）：
  - 空仓库（用户仓库 news-text-classifier，尚无任何提交）导入 → 400「仓库为空…」明确报错；
  - Python fixture（自定义入口 `server.py` + requirements.txt）导入（run_command=`python3 server.py --port {port}`）→ Docker 构建 → RUNNING → 代理 200 → 删除级联清理（容器/镜像/工作区）全部通过。

## v1.10 · 运行环境容器化（Docker）+ 项目删除 + 打分输入钳位（2026-11-20）

### 1. 沙箱进程池 → Docker 容器（核心）

| 内容 | 说明 |
|---|---|
| `DockerContainerRunner`（新） | docker CLI 统一封装：镜像/容器命名 `scoring-p{id}`（前缀可配 `app.run.container-prefix`，E2E 用 `scoring-e2e-p` 隔离）、构建/启停/静默清理、输出统一追加 `run.log`、`dockerAvailable()` 探测（未启动返回 503 提示 `colima start`） |
| `DockerfileGenerator`（新） | 按技术栈生成 `scoring.Dockerfile`（产物在 `data/projects/{id}/`，不在源码目录）：Node 分层缓存 / Maven·Gradle 多阶段构建（jar 排除 sources·plain）/ Python slim / 静态站 alpine；首次构建前写 `.dockerignore` |
| `RunEnvService`（重写） | 编排：镜像即缓存（`docker image inspect` 判断，重复启动跳过构建）→ `docker run -d`（`--memory 1g --cpus 1.5` 可配，端口 `127.0.0.1:{port}` 仅回环防公网暴露）→ 健康探测 → RUNNING；**僵尸 RUNNING 自动纠正**（后端重启后 DB 与容器不一致时重置重启动） |
| `SandboxProcessRunner`（删除） | 进程池方案整体移除；`SandboxWorkspaceManager` 同步精简（依赖准备/一次性库重置由容器文件系统一次性天然取代），目录定位/clone 职责保留 |
| 配置 | `app.run.build-timeout-ms`（默认 10 分钟）替代 `prepare-timeout-ms`；新增 `container-memory/container-cpus/container-prefix/docker-info-timeout-ms` |

代理模型不变：`RunProxyController` + 端口池 + `127.0.0.1:{port}` 转发；`run_command` 字段保留为导入时的技术栈识别元数据。

### 2. 项目删除（教师，非内置）

| 内容 | 说明 |
|---|---|
| `ProjectCleanupService`（新） | `DELETE /api/teacher/projects/{id}`（仅教师，内置 403）：容器日志留档 → 删容器/镜像 → 删本地 `data/projects/{id}` → DB 级联（评分明细→评分→维度快照→项目）；Docker 不可用时清理静默跳过，不阻断删除 |
| 前端 | 教师项目列表行内"删除"按钮（内置不显示）+ ConfirmDialog 展示级联范围（含 N 条评分记录）；`api.deleteProject` / `store.deleteProject` |

### 3. 打分输入钳位（修复 >100 可输入的体验问题）

学生打分、教师参与评分、教师内部评测三处数字输入框 `@input` 即时钳位 0~100（`min/max` 属性只约束步进按钮，手输超界此前可放行）；提交前校验保留兜底，后端 `computeWeightedTotal` 校验不变。

### 4. E2E 与文档

- `e2e-reset.sh`：清理 `scoring-e2e-p*` 容器/镜像（替代原孤儿进程清理）；E2E 实例启动加 `--app.run.container-prefix` 隔离；
- `docs/01-需求文档.md` §4.3 重写为容器方案（数据一次性/僵尸纠正/依赖环境/项目删除）；`docs/server/01-开发文档.md` §7 重写（Dockerfile 模板表、新组件树、排障表）；`docs/server/02-API文档.md` 新增 DELETE 接口、run/stop 描述更新；`docs/00-系统架构设计.md` ADR-003 重写 + 风险登记册更新；`docs/server/06-高并发演进方案.md` P1-5 标记基础版落地（单机 Docker），K8s 进阶保留；`docs/03-部署与公网发布.md` 服务器 4核4G 起步 + 预装 Docker Engine；`web/Agent.md` 核心机制 #4 更新。

### 验证

- `mvn test`：30/30 通过；`npm run build`：通过；
- 运行时全链路实测（macOS + colima 0.10.3 + Docker 29）：
  - 内置图书系统：Docker 构建（阿里云 Maven 镜像源）→ 容器启动 → 健康探测（HTTP 首字节）→ RUNNING → 代理访问登录页 200；
  - 镜像缓存：二次启动 9.7s（跳过构建，等应用真实就绪）；僵尸 RUNNING：外部强删容器后再次运行自动纠正（6.7s 恢复 RUNNING）；
  - 静态站项目（python:3.12-alpine）：导入 → 运行 23s → 代理 200；
  - 项目删除：容器/镜像/本地目录/DB 记录全部清理 ✓，代理返回 409 ✓；内置项目删除 403 ✓；学生删除 403 ✓；
  - 停止：容器日志留档 run.log ✓，容器删除 ✓。

## v1.9 · 需求设计：多类型项目支持（体验通道 + 体验凭证）+ 文档体系整理（2026-11-20）

### 背景

现有沙箱模型隐含假设"项目 = 一个 HTTP 服务"（`run_command` + `{port}` + 代理），只覆盖 Web 类课程项目；移动应用、桌面应用（含 macOS SwiftUI 等苹果平台应用）、库/CLI 等类型无法在线运行，学生退化为"只看简介打分"。本轮完成需求设计（**不写代码**），并同步整理文档体系。

### 设计（需求权威：`docs/01-需求文档.md` §4.5）

| 内容 | 说明 |
|---|---|
| 项目类型 `project_type` | WEB_SERVICE（默认/现状）、MOBILE_APP、DESKTOP_APP（含 macOS）、LIBRARY_CLI、OTHER；类型决定可用通道，不改评分状态机与 F/u 算法 |
| 体验通道 ExperienceChannel | 一项目多通道：SANDBOX（✅现有沙箱收敛为通道之一，零迁移）/ ARTIFACT 构建产物下载（P1）/ MEDIA 演示视频与截图（P1）/ CODE 源码走查（P2）/ TERMINAL Web 终端（P3）；新表 `project_channels`，现有 run_* 字段保留为 SANDBOX 通道运行态 |
| 体验凭证 ExperienceCredential | 防只看简介打分：埋点事件（SANDBOX_OPEN≥30s / ARTIFACT_DOWNLOAD / MEDIA_WATCH / FEEDBACK 运行反馈）记入 `experience_records`；`requires_experience` 维度未体验前前端置灰 + **后端提交二次校验拒绝**；凭证记录教师可见、不参与 F/u 计算；项目级开关默认开启 |
| 苹果桌面应用路径 | 硬边界：服务器不代跑 macOS 应用（需 macOS+Xcode，不做 Mac 构建农场）；路径 = DESKTOP_APP → 教师上传 dmg/zip → 学生下载本地运行（iOS 课程学生自带 Mac 为基本盘）→ 运行反馈解锁打分 |
| 技术栈识别扩展（P2） | go.mod / Cargo.toml / docker-compose.yml（compose 优先级最高，覆盖 90% 服务端栈的兜底）；与 06-高并发演进沙箱容器化（P1-5）衔接 |
| 优先级 | P0 凭证机制 + 通道抽象 → P1 产物/媒体 → P2 识别扩展 + 容器化 → P3 Web 终端 |

### 文档整理

| 文档 | 改动 |
|---|---|
| `docs/01-需求文档.md` | 版本 v1.9：§1.2 补第 5 问题、§1.4 版本范围刷新、**新增 §4.5 多类型项目支持（4 小节）**、§6.6 新增规划表（project_channels / experience_records / requires_experience 等）、§9.2.1 验收清单（规划）、§9.3 已知边界更新 |
| `docs/server/01-开发文档.md` | 版本 v1.9：识别映射标注规划扩展、**新增 §14 多类型项目支持后端设计**（通道/凭证/埋点方案/与既有机制关系）、变更记录 |
| `docs/web/01-前端开发文档.md` | 版本 v1.9：§9 移动端章节改为现状（不再是"只规划"）、§9.1 新增 v1.9 对前端的影响（规划）、变更记录 |
| `docs/harmony/01-移动端开发文档.md` | 版本头对齐 v1.8（正文 v1.8 内容此前已同步，仅版本行滞后） |
| `web/Agent.md` | **重写为工作交接文档**：对齐教师/学生角色口径、v1.8 移动端现状、核心机制（F 可见性/维度快照/沙箱坑）、红线规则、三端开发验证命令、v1.9 设计指引、文档导航 |
| `harmony/README.md` | 教师端 6 页 + 公共组件（PageLoad/Format/PageHeader/ListStateView）对齐 v1.8；目录结构、下一轮待接入刷新 |
| `README.md` | 文档导航补 00-架构设计 / 05-运维手册 / web/Agent.md（交接入口）三行，需求/后端文档描述带出 v1.9 设计 |
| **删除** `docs/02-任务规格与详细提示词.md` | v1.0 历史任务规格（提示词与回归记录），内容已被 CHANGELOG v1.2、后端/04-测试与运维.md 覆盖，保留误导新会话 |

### 验证

- 文档一致性自查：版本号（需求/后端/前端 v1.9、移动端 v1.8）、文档导航链接、CHANGELOG 条目与正文互引全部对齐；
- 无代码改动，不涉及构建；实现轮（P0 起步：通道抽象 + 凭证机制）按本设计推进。

## v1.8 · 移动端代码质量优化：抽取公共加载/页头/状态组件（2026-11-20）

### 背景
移动端 7 个页面（2943 行）存在五类重复模板：`load()` 请求序号守卫 ~28 行 × 5、401 判断与错误文案归一 catch 模板 × 7、返回页头 12 行 × 5、列表四分支（加载/错误/空态/内容）~30 行 × 5。本轮抽公共组件收敛，且顺带修复 `ProjectScoresPage` 缺失的竞态守卫与下拉刷新。

### 新增公共组件
| 文件 | 内容 |
|---|---|
| `common/PageLoad.ets` | `LoadGuard` 请求竞态守卫（begin/isStale）、`errText()` 错误文案归一、`isUnauthorized()` 401 判定 |
| `components/PageHeader.ets` | 子页面标准页头（返回 + 标题，`onGoBack` 回调），5 个子页面复用 |
| `components/ListStateView.ets` | 列表四分支统一视图：首屏加载 / 错误重试 / 空态 / 内容（尾随闭包传内容，`@Prop` 驱动状态分支） |

### 页面重构（7 页）
| 页面 | 改动 |
|---|---|
| TeacherRankingPage / TeacherAccountsPage | 页头、四分支、守卫、catch 模板全部换公共组件 |
| **ProjectScoresPage** | 换公共组件外**补齐竞态守卫与下拉刷新**（原实现缺失：快速操作可能旧响应覆盖、只能退出重进刷新） |
| TeacherWorkbenchPage / ProjectListPage | 四分支与守卫换公共组件；操作 catch 模板统一 `errText`/`isUnauthorized` |
| TeacherReviewPage | 页头换组件；加载/错误分支收敛进 `ListStateView` |
| TeacherImportPage | 页头换组件；catch 模板统一 |

### 验证
- `devecocli check arkts` 10 文件零错误（仅既有废弃 API / may-throw 告警）；
- `devecocli build` BUILD SUCCESSFUL；
- 行为兼容性确认：`@BuilderParam` 尾随闭包内引用页面 `@State` 状态变化自动刷新（官方 FAQ faqs-arkui-826），四分支展示语义与原实现逐页对齐。

## v1.7 · 开发文档企业级升级：补齐架构/容量/运维体系（2026-11-19）

### 背景
按 10 万用户高并发假设审视文档体系，发现结构性缺失：全部为功能性文档（是什么/怎么用），缺企业级三要素——非功能规格（架构/容量/演进）、运维生命周期（监控/故障/回滚）、接口全局规范（错误码/分页/幂等）。本轮补齐骨架，不推倒现有文档。

### 新增文档
| 文档 | 内容 |
|---|---|
| `docs/00-系统架构设计.md` | 现状单机架构与目标集群拓扑、容量推演（读 1000 QPS/写 100 QPS/存储 5 年模型）、5 条 ADR（H2/JWT/沙箱/维度快照/实时 F）、架构风险登记册 |
| `docs/server/06-高并发演进方案.md` | 9 个演进项分 P0~P2：MySQL 主从、F/排名预聚合+Redis、分页与轮询治理、网关限流、沙箱容器化、导入异步化、熔断降级、蓝绿发布、评分分区归档；每项含现状→量化瓶颈→方案→迁移步骤→回滚 |
| `docs/05-运维手册.md` | 监控指标清单（现状/集群两档）、P1~P3 告警分级、10 条故障处置 SOP、备份恢复（RPO 24h→15min）、发布回滚检查单、JWT 密钥轮换流程、季度恢复演练制度 |

### 文档改造
| 文档 | 改动 |
|---|---|
| `docs/server/02-API文档.md` | 补 §0.4 全局错误码总表（按代码 BusinessException 实际枚举）、§0.5 分页规范、§0.6 幂等与并发控制表、§0.7 限流降级响应 |
| `docs/server/03-数据库设计.md` | 补 §6 索引清单（8 条，标明现状仅有主键+唯一约束）、§7 容量估算（score_items 5 年 1250 万行接近健康线）、§8 分区/分片取舍与 Flyway 化要求 |
| `docs/server/04-测试与运维.md` | 补 §1.4 性能压测方案：5 场景（登录/轮询/打分/排名/F 热点聚合）× 基线目标，实测值回填架构推演表 |

### 验证
- 错误码总表逐条对照代码 `BusinessException` 枚举值，索引清单对照实际表结构与查询路径；
- 所有规划内容显式标注「现状/规划」，未将目标架构写成已实现；
- 与既有遗留待办对齐：M7→P0-2、H4→P1-5、M3→P0-4。

## v1.6 · 导入项目选填自动获取 + 移动端教师端（2026-11-19）

### 后端（service）：导入项目标题/简介改选填，留空自动获取
| 内容 | 说明 |
|---|---|
| `ImportProjectRequest` | `title`/`description` 移除 `@NotBlank`，改选填 |
| `repoNameFromUrl()` | 留空时从仓库 URL 末段取项目名（去 `.git`，兼容 `git@host:path` 形式），超 128 字符截断，解析失败返回 400 |
| `readReadmeSummary()` | 留空时读取仓库 README 首段作为简介（跳过标题/图片/HTML/装饰行，超 200 字符截断，超 512KB 跳过），取不到回退"（暂无简介，可查看仓库 README）" |
| 单元测试 | 新增 `ProjectImportServiceTest` 5 用例（URL 解析/截断/README 提取/回退/失败分支） |

### 前端（web）：导入弹窗选填提示
- `teacher/Projects.vue` 导入弹窗标题/描述标注"（选填）"+ 占位提示"留空自动获取仓库名与 README 简介"；`doImport` 校验只保留 `repoUrl` + `templateId` 必填。

### 移动端（harmony）：教师端工作台
| 内容 | 说明 |
|---|---|
| 教师工作台 `TeacherWorkbenchPage` | 全状态项目卡片（状态 / F / 评测分 / 沙箱）+ 按状态操作（内部评测 / 开启评分 / 关闭评分 / 运行 / 回收 / 评分明细）；开启评分弹层支持不限时与限时 1~720 小时；下拉刷新 + 请求序号守卫 + 401 自动登出 |
| 项目导入 `TeacherImportPage` | 仓库地址必填、标题/描述选填、模板选择 + 权重微调（合计须 100%，始终发送 weights） |
| 内部评测 `TeacherReviewPage` | 逐维度打分（0~100 整数校验）+ 评测意见；≥60 发布 PENDING，<60 驳回可重评 |
| 学生排名 `TeacherRankingPage` | 按累计准确度降序（对齐 Web 端 fmtAcc：null→"暂无数据"，toFixed(1) 不乘 100） |
| 教师账号 `TeacherAccountsPage` | 账号列表 + 创建（前端校验账号 ≤20、密码 4~20） |
| 评分明细 `ProjectScoresPage` | 每位评委加权总分 + 各维度分值 + 更新时间 |
| 基础改造 | 新增 `common/Format.ets`（日期/分数工具）与 `components/ActionChip.ets`；`ApiService` 新增 11 个教师/通用接口；`Index.ets` 按角色路由：教师 → 工作台，学生 → 项目列表；`LoginPage` 移除教师登录拦截提示 |

### 文档
- `docs/server/02-API文档.md`、`docs/server/05-API接口文档-企业版.md`：导入接口 `title`/`description` 改"否（留空自动获取）"；
- `docs/harmony/01-移动端开发文档.md`：版本 v1.6，页面表补 6 个教师页面，目录树/登录路由/待接入清单同步。

### 验证
- 后端 `mvn test` **30/30 全绿**（算法 17 + 集成 8 + 导入 5）；
- 前端 `npm run test:score` **17/17**，`npm run build` 通过；
- 移动端 `devecocli check arkts` 13 文件零错误（仅既有废弃 API 告警），`devecocli build` BUILD SUCCESSFUL。

## v1.5 · 工程结构整理与入库口径调整（2026-11-14）

### 背景
代码已完整可跑，但存在两处结构问题与一处仓库管理问题：内置示例项目以第二个 Maven 工程的身份嵌在后端模块里；`RunEnvService` 一个类承担了目录、进程、端口等七件事；`.gitignore` 把文档与内嵌主库一并排除，导致 clone 后拿不到文档与演示数据。

### 结构
| 内容 | 说明 |
|---|---|
| 内置示例项目外移 | `server/sandbox-apps/` → 仓库根目录 `sandbox-apps/`。不再嵌套在 `service` 模块内，IDEA 不会再把它识别成第二个 Maven 根，`mvn` 也不会误扫 |
| 目录解析去魔法 | `builtinWorkspace()` 原来"向上爬 5 层 + 两种命名猜测"，改为 `app.run.builtin-dir`（环境变量 `RUN_BUILTIN_DIR`）可配，缺省从工作目录向上最多 3 层找 `sandbox-apps/library-system`；找不到时给出明确提示，不再返回幽灵路径 |
| `RunEnvService` 拆分 | 只保留启动/停止/状态落库的编排（约 200 行），拆出 `SandboxWorkspaceManager`（目录/clone/依赖/一次性库重置）、`SandboxProcessRunner`（进程、JAVA_HOME、超时、进程树回收）、`SandboxPortPool`（端口分配+健康探测） |
| 前端算法副本 | 暂留（打分过程需要本地实时预览 S），已在文档标注为"与后端 `ScoreCalculator` 对齐的第二实现"，后续如改公式需两侧同改 |

### 仓库
| 内容 | 说明 |
|---|---|
| `.gitignore` 重写 | 入库：全部源码、全部文档（含 `.docx`/`.pdf` 等二进制）、内嵌主库 `server/data/scoring.mv.db`；丢弃：依赖与构建产物、日志、锁/追踪文件、沙箱工作目录、IDE 与 Office 临时文件（`~$*`） |
| `.gitattributes` | `* text=auto eol=lf`；`*.sh` 保持 LF、`*.bat`/`*.cmd` 保持 CRLF；`docx/pdf/png/jar/mv.db` 标为 binary，避免行尾与编码被改写 |

### 验证
- `mvn -q test` 全绿（25 用例）；
- 隔离实例（临时库 + 8199 端口）端到端实测：教师登录 → 启动内置沙箱（RUNNING / 18000）→ 代理访问返回 302（跳登录页）→ 回收 STOPPED → `sandbox-apps/library-system/data` 已删除（一次性库重置生效）；
- 说明：验证用短密钥启动会触发 jjwt 的 `WeakKeyException`（HMAC 要求 ≥256 位），`APP_JWT_SECRET` 需 ≥32 字节。

## v1.4 · 角色口径改为教师 / 学生，登录页双身份选择（2026-11-07）

### 背景
系统面向高校课程项目评审，原"管理员 / 普通用户"的叫法不符合课堂场景。本轮把角色语义改为**教师 / 学生**，
并在登录页提供身份选择（教师 / 学生），由后端校验所选身份与账号真实角色是否一致。

### 后端
| 内容 | 说明 |
|---|---|
| `UserRole` | `ADMIN/USER` → **`TEACHER/STUDENT`**；历史库旧值由 `DataInitializer#migrateLegacyRoles` 启动时自动迁移（H2 原生 ENUM 列先放宽为 VARCHAR 再更新，实测 1 教师 + 11 学生迁移成功） |
| 登录 | `POST /api/login` 新增可选 `role`（TEACHER/STUDENT）：与账号角色不一致返回 403 并提示"该账号是教师/学生账号，请选择…身份登录"；取值非法 400；不传则按账号角色登录（兼容脚本） |
| 接口前缀 | `/api/admin/projects/import`、`/api/admin/projects/{id}/review` → `/api/teacher/...`；教师账号管理 `/api/teacher/accounts`（原 `/api/admin/users`），`AdminUserController` → `TeacherAccountController` |
| 鉴权 | `hasRole('TEACHER')` 统一替换原 ADMIN；学生导入/关闭评分/排名仍 403 |
| 注册 | 学生自助注册（角色 STUDENT）；教师账号只能由教师端创建 |

### 前端
| 内容 | 说明 |
|---|---|
| 登录页 | 顶部两个身份卡片（教师：发布项目 · 开启评分 · 查看结果 / 学生：参与评分 · 查看我的得分），选中即切换入口；学生身份下才显示"立即注册"，教师身份提示联系任课教师；底部给出体验账号 |
| 路由与目录 | `/admin/*` → `/teacher/projects|result|students|teachers`，`/user/*` → `/student/score|mine`；`views/admin`、`views/user` 目录相应改名 |
| 文案 | 全局"管理员 / 普通用户 / 用户" → "教师 / 学生"；菜单"全员得分" → "学生得分"、"管理员账号" → "教师账号"；顶栏角色显示教师/学生 |

### 测试
- 后端 `mvn test` **25 用例**（新增"教师账号选学生身份 403 / 选教师身份 200 / 非法身份 400"）；
- 前端 `npm run test:score` 17 通过，`npm run build` 通过；
- 接口逐项 `api-check.sh` 全绿（新增 4 条身份选择断言）；E2E 冒烟 61 全绿；
- 浏览器实测：教师与学生分别登录、身份错选提示、两套工作台页面均正常、控制台零报错。

### 文档
`docs/01-需求文档.md`、`docs/server/01-开发文档.md`、`docs/server/02-API文档.md`、`docs/server/03-数据库设计.md`、`docs/server/04-测试与运维.md`、`docs/server/05-API接口文档-企业版.md`、`docs/web/01-前端开发文档.md`、`docs/harmony/01-移动端开发文档.md`、README 同步角色口径、登录参数与路由。

## v1.3 · 对齐《项目评分系统实操手册》：演示数据 + 提交后实时 F（2026-11-07）

### 背景
以手册 7 阶段实操流程（6 个页面 / 双向评分算法 / Mock 数据要求）为口径复核项目，确认两处真实差距并修复：
Mock 演示数据缺失（页面空态无法演示）、"提交后实时显示当前 F"被做成了评分中全程保密。

### 功能（service）
| 内容 | 说明 |
|---|---|
| F 实时可见性新口径 | `FINISHED` 全员公布并冻结；`SCORING` 时 ADMIN 始终可见、普通用户仅本人已提交该项目评分后可见（未提交仍为 null，防照抄）；`PENDING` 为 null |
| `ScoreService.getMyScore` | 评分中实时计算 F/u（原仅 FINISHED），"我的得分"随他人打分变化 |
| `RankingService` | 累计准确度纳入 SCORING 项目（关闭后冻结），排名实时 |
| 演示数据 `DataInitializer.seedDemoData()` | 10 位用户 demo01~demo10（密码 123456）+ 2 个演示项目（已结束 10 人评分 / 评分中 6 人评分），幂等；开关 `app.seed.demo`（默认 true） |
| `ProjectView.runnable` | 是否存在可运行源码；演示项目为 false，前端据此隐藏「运行测试」 |
| 全球异常处理 | 未知路径返回 404、方法不支持返回 405（原先被兜底成 500） |

### 前端（web）
| 内容 | 说明 |
|---|---|
| `user/Score.vue` | 提交后显示"我的加权总分 / 与当前 F 相差 / 实时 u"，F 提示按状态切换：待开启 / 提交后可看实时 F / 实时更新 / 已冻结 |
| `user/Mine.vue` | 修复"直接进我的得分页空白"（`store.myScoreRows` 未用 computed 包裹导致响应式丢失）；F/u 实时口径 |
| `admin/Result.vue` `/Users` `Projects` | F 文案改为实时口径；`canRun` 依据 `runnable` 屏蔽演示项目运行入口；截止时间只显示到分钟 |

### 测试与验证
- 后端：`mvn test` **24 用例全绿**（算法 17 + 集成 7，新增"提交后实时 F / 管理员与未打分用户差异 / runnable"断言）；
- 前端：`npm run test:score` **17 全绿**，`npm run build` 通过；
- 接口级：新增 `server/scripts/api-check.sh`（**86 断言 / 16 组**），覆盖 19 个接口 + 沙箱代理的鉴权/角色/边界/状态流转/实时 F/排名/404-405；
- E2E：`e2e-reset.sh 8181` + `e2e-smoke.sh` **61 断言全绿**（不受演示数据影响，reset 已加 `--app.seed.demo=false`）；
- 页面级（浏览器实测）：6 个页面全部渲染正常、控制台零报错，提交打分后 F 由 — 变为实时 85.0。

### 文档
- `docs/01-需求文档.md`、`docs/server/01-开发文档.md`、`docs/server/02-API文档.md`、`docs/web/01-前端开发文档.md` 同步 F 可见性新口径与 `runnable` 字段。

## v1.2 · 用户功能实测完善 + 测试体系补强（2026-11-04）

### 结论
经逐行通读 + E2E 实测确认：**用户功能并非缺失**（前端用户页/store/api、后端用户/评分/项目链路完整），
真实差距为一组真 Bug 与一致性缺口，本轮全部修复，并以"后端集成测试 + E2E 冒烟"固化。

### 修复（service）
| 内容 | 回归验证 |
|---|---|
| 普通用户项目列表 JSON 彻底隐藏 `reviewScore/reviewNote/runCommand`（`ProjectView` 加 `@JsonInclude(NON_NULL)` + 服务层角色置空） | 集成测试 `userListHidesReviewFields` + E2E |
| 沙箱代理 3xx `Location` 重写回 `/api/projects/{id}/run/` 前缀，图书系统 302 不再跳出沙箱域 | E2E 跟随重定向断言 |
| `SecurityConfig` 放行 `/api/projects/*/run/**`，未运行时代理返回业务 409 而非 401 | E2E "回收后代理 409" |
| 代理 URL 剥离 `;jsessionid`，避免带会话路径 401 | E2E 代理用例 |
| 模板/项目维度顺序用 `LinkedHashMap` 保持文档语义序（原 `Map.of` 哈希序随机） | E2E + 集成测试总分断言 |

### 测试体系（本轮新增）
- 后端接口集成测试 `ApiIntegrationTest`（7 用例：角色裁剪 / F 保密 / 打分计算与校验 / 权限 403 / 重新开启 / 截止校验）——后端合计 **24 用例**（算法 17 + 集成 7）全绿；
- E2E 冒烟脚本 `server/scripts/e2e-smoke.sh`（12 场景 **61 断言**）全绿；
- 环境重置脚本 `server/scripts/e2e-reset.sh` 增加孤儿沙箱进程清理（PPID=1），解决 SIGKILL 后沙箱端口/H2 锁污染导致的"端口探测超时"（500 被映射为 400）；
- 前端 17 单测 + `npm run build` 通过（未改动前端代码）。

### 文档
- 新增 `docs/02-任务规格与详细提示词.md`（任务规格、分步提示词、验收清单、问题回归记录、测试资产）。

## v1.1 · 里程碑：M1~M7 全量完成（2026-11-03）

### 里程碑
- M1~M7 全量完成：账号体系 / 项目导入与内部评测 / 沙箱运行 / 维度评分与 F 保密 / 内置图书系统 / 管理端与用户端 / 文档与验证
- 后端 17 单测 + 前端 17 单测 + vite build 通过；端到端冒烟通过

### 修复（按时间）
| 提交（web/service） | 内容 |
|---|---|
| `7367f81` | 修复登录成功不跳转：后端返回大写角色，前端统一 `toLowerCase()` 比较 |
| `45355b2` | 右上角显示账号名（username）而非"管理员"，多账号切换可识别 |
| `ae3d971` | 修复沙箱"启动中"失败：jenv shim 命中问题，resolveJava + JAVA_HOME 注入 |
| `8b12258` | 修复关闭评分按钮无效（补确认弹窗）；新增管理端参与评分（计入 F） |
| `84664a2` / `aa037aa` | 评分开关改造：可来回切换、开启须设截止时间+确认、关闭二次确认、两端 10s 轮询实时同步、沙箱列状态与链接分行 |
| `c5fb1aa` / `411b97c` | 前后端文档分离：web=需求+前端开发+部署；service=后端开发+API 文档 |

### 新增功能
- **开启评分二选一**（service `b65d1b4` / web `227c1a8`）：限时（设截止时间，到期自动结束）或不限时（手动关闭才结束）
- 数据库设计文档 `03-数据库设计.md`、后端测试运维 `04-测试与运维.md`、前端测试构建 `04-测试与构建.md`、企业版 API 接口文档（Word 版）

## v1.0 · 仓库统一（2026-11-03）

- **三端合并统一管理**：web / service / harmony（原 mobile）合并为单一仓库 `project-scoring-system`（根目录 `git init`）；
- 删除原三个子仓库 `.git`（历史提交已备份至 `/tmp/project-git-backup/`）；
- 文档重构为 `docs/` 统一结构：根目录放三端共用（需求、部署），`docs/web`、`docs/server`、`docs/harmony` 放各自专属；
- 新增 `docs/harmony/01-移动端开发文档.md`、`harmony/README.md`；
- 根目录 `.docx`（企业版 API 文档 / 实操手册）为本地交付物，`.gitignore` 排除不入库。
