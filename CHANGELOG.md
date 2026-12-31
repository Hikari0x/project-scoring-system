# 变更记录（CHANGELOG）

版本约定：**一天一个版本，取当天最高版号**；同一天的多轮迭代并入该版本条目，在开头列出迭代链，保留可追溯性。本文件按时间倒序排列。事实锚点以最新条目（v1.32）为准，与 `docs/08-开发指南.md` 一致。

## v1.32 · 任务制改造：教师发布任务 → 学生按任务提交 → 提交截止后统一开评（2026-12-31）

> 迭代链：① 业务模型批判与方案设计 → ② 后端任务制落地（本次）→ ③ 文档同步（本次）；前端与鸿蒙端页面改造待后续版本。
> 口径：**① 提交截止后统一开评；② 任务内全员互评（排除本人）；③ 内置图书系统转成内置任务**。

| 项 | 内容 |
|---|---|
| 新增领域模型 | `Task`（status：`DRAFT/PUBLISHED/SUBMIT_CLOSED/SCORING/FINISHED`）、`TaskDeadlineHistory`（改期审计）、`TaskStatus`、`TaskRepository`、`TaskDeadlineHistoryRepository`；`Project` 降级为提交物：新增 `task`/`submittedAt`/`late`，删除 `reviewScore`/`reviewNote`/`scoringDeadline`；`ProjectStatus` 收敛为 `SUBMITTED/SCORING/FINISHED`（由任务派生） |
| 新增接口 | 教师：`POST/GET /api/teacher/tasks`、`PATCH /api/teacher/tasks/{id}`、`POST .../publish`、`POST .../close-scoring`、`POST .../reopen`、`GET .../submissions`；通用：`GET /api/tasks`、`GET /api/tasks/{id}`；学生：`POST /api/student/tasks/{taskId}/submissions`。新增 DTO：`CreateTaskRequest`/`UpdateTaskRequest`/`ReopenTaskRequest`/`SubmitProjectRequest`/`TaskView`/`DeadlineChangeView` |
| 删除接口与 DTO | 删除 `POST /api/teacher/projects/import`、`POST /api/student/projects/import`、`PATCH /api/teacher/projects/{id}`、`POST /api/teacher/projects/{id}/review`、`POST /api/projects/{id}/open`、`POST /api/projects/{id}/close` 及 `CreateProjectRequest`/`ImportProjectRequest`/`UpdateProjectRequest`/`ReviewRequest`/`OpenScoringRequest` |
| 任务生命周期 | `TaskService`：创建（校验教师角色、模板存在、时间顺序与未来时间、`maxSubmissions` 1~10）、发布、关闭评分、重开评分、定时推进（`@Scheduled` 每 30s）+ 各读写入口 `advanceIfNeeded` 兜底（幂等）；`derivedStatus` 派生提交物状态并同步 |
| 改期规则与审计 | 草稿/无提交自由；已有提交只能延长不能提前；评分中只能延长 `scoringDeadline`；已结束不可改期（409 须重开）；每次时间变更写 `task_deadline_history`（字段/旧值/新值/原因/操作人/时间）；先判改期约束再判时间顺序 |
| 评分规则 | 冻结只由到达 `scoringDeadline` 或教师 `close-scoring` 触发，删除 `finishIfAllJudged`/`allEligibleJudgesScored`；禁止自评保留；缺评 u=0 保留；教师评分计入 F 不参与缺评判定 |
| 提交与删除 | 提交窗口：`DRAFT` 409；`now < submitDeadline` 正常；否则 `allowLate` 且任务 `SUBMIT_CLOSED/SCORING` 且未到 `scoringDeadline` 可迟交（`late=true`）；超 `maxSubmissions` 409；clone 失败回滚不占额度；删除：内置 403、任务发布教师/管理员可删任意、学生本人仅评分开始前可删（评分中/已结束 409） |
| 种子与迁移 | 内置图书系统改为**内置任务**「内置体验任务（图书管理系统）」（`SCORING`，评分截止 10 年后）+ 内置提交物；旧库 `IMPORTED/IN_REVIEW/PENDING` 启动时迁移为 `SUBMITTED`；`application.yml` 删除 `app.scoring.default-duration-hours`，新增 `app.task.sweep-interval-ms` |
| 测试 | 重写 `TaskLifecycleTest`（13 用例：创建校验/发布/推进/关闭重开/改期约束与审计/学生可见性）、`ScoringRulesTest`、`OwnershipPermissionTest`、`ProjectImportServiceFlowTest`、`ProjectServiceEdgeTest`；删除 `ApiIntegrationTest` 与 `DataInitializerSeedTest`（待按新模型重写）；`mvn test` **108/108 全绿** |
| 文档 | `docs/01-需求文档.md`、`docs/server/01-开发文档.md`、`docs/server/02-API文档.md`、`docs/server/03-数据库设计.md`、`docs/server/06-高并发演进方案.md`、`docs/08-开发指南.md`、`docs/07-测试体系对标与优化决策.md`、`README.md` 同步 v1.32；`docs/web/01-前端开发文档.md` 与 `docs/harmony/01-移动端开发文档.md` 标注页面待按任务接口改造 |
| 未完成 | Web 端与鸿蒙端页面仍调用旧接口；门禁脚本（`server/scripts/api-check.sh`、`scripts/v122-e2e.sh`、`server/scripts/e2e-smoke.sh`、`scripts/consistency-check.mjs`）仍引用旧接口/旧枚举；`ApiIntegrationTest`/`DataInitializerSeedTest` 待重写 |

## v1.31 · 删除学生提交审核功能，提交即评分（2026-12-26）

> 学生提交审核链路报错，按需求彻底删除审核功能：学生提交 Git 项目 clone 成功后直接 `SCORING`，无需审核与手动开启评分。教师内部评测与归属人删除权限保持不变。

| 项 | 内容 |
|---|---|
| 后端 | `ProjectImportService.submitStudentProject` 恢复 `SCORING` + 默认 168h 截止时间；删除 `audit-score`/`approve`/`reject`/`resubmit` 4 个接口与 `ProjectService` 审核方法，删除 `ProjectStatus.AWAITING_REVIEW`/`REJECTED`、`Project.reviewer`、`ProjectView.reviewerName`、`RejectRequest` |
| Web 端 | 删除 `/teacher/review` 路由与 `ReviewQueue.vue`、4 处「待审核」菜单、审核 API 封装与状态标签；提交按钮改为「提交项目」，提示改为提交即评分 |
| 鸿蒙端 | 删除 `TeacherAuditPage` 与 `main_pages.json` 注册、工作台「待审核」入口、审核 API/模型与「重新提交/驳回原因」UI；提交按钮与提示同步 |
| 测试与文档 | 后端单测、`v122-e2e.sh`（新增审核接口 404 断言）、一致性向量与需求/API/数据库/开发指南/CHANGELOG 同步 |
| 验证 | 后端 110/110、api-check 91/91、E2E 62/0、v122 专项 19/0、Web 19/19 + build、鸿蒙 BUILD SUCCESSFUL、一致性 55/55 |

## v1.30 · 上线收口：门禁 7 接口契约接入 + 文档漂移清理（2026-12-25）

> 目标：把长期 SKIP 的门禁 7 真正接入（api-check 更新到 v1.27 口径），清理 v1.29 遗留的文档漂移，九项门禁 0 FAIL 0 SKIP。

| 项 | 内容 |
|---|---|
| 门禁 7 接入 | `scripts/gate-check.sh` 门禁 7 从永久 SKIP 改为真跑：`server/scripts/e2e-reset.sh 8181` 起独立实例（`scoring-e2e` 库）→ `BASE=http://127.0.0.1:8181 bash server/scripts/api-check.sh` 覆盖 19 接口 + 沙箱代理；`--quick` 跳过。门禁 7 从此参与 PASS/FAIL 判定 |
| api-check 口径更新 | `server/scripts/api-check.sh` 适配 v1.15/v1.27：Git 导入项目 `runCommand` 为空（`runnable=false`，v1.15 起只走远端仓库）；提前注册第二位学生作「未评分应评评委」，避免首评即触发全员评完自动冻结；新增「全员评完自动冻结 FINISHED」断言；「关闭评分 200」改为「已冻结重复关闭 409」 |
| 文档漂移清理 | `docs/01-需求文档.md` §9.3 删除「移动端 3 页占位待接入」过时边界（鸿蒙 15 页已实现）；§9.2 IMPORT-02 注明「学生调用教师导入接口 403（学生提交走自己的接口）」；`ProjectScore_test/README.md` 一致性项数 42/46 → 54、门禁 7 状态与覆盖率数字同步；`CHANGELOG`/`docs/08` 账号漂移反例 `lht/123456` vs `lht/123456` 笔误 |
| 验证 | 启用 colima Docker 后九项门禁真跑 **9 PASS / 0 FAIL / 0 SKIP**：门禁 1 后端 116 测试 + 覆盖率 73.5%（1261/1716）；门禁 2 前端 19/19 + build；门禁 3 鸿蒙真编译 BUILD SUCCESSFUL；门禁 4 一致性 54/54；门禁 7 api-check 91/91；门禁 8 console error=0；门禁 9 E2E 62/0 + v1.27 专项 19/0 |
| 缺陷修复（同日迭代） | ① `ProjectImportService.submitStudentProject` 恢复 `AWAITING_REVIEW`，学生提交不再跳过审核直接 `SCORING`（含审核把关单测与 E2E）；② 鸿蒙教师工作台补齐「参与评分」入口（与 Web 端一致，教师/管理员评分计入 F）+ 教师/学生列表 10s 轮询同步；③ 修复鸿蒙端教师工作台工具栏、学生项目列表页头及 F/提示行的窄屏越界，所有按钮可点击；一致性校验新增入口与轮询守卫（57 项） |

## v1.29 · 约束反金字塔：文档瘦身 + 鸿蒙端核心功能补齐（2026-12-17）

> 迭代链：① 文档分诊瘦身 → ② 四核心功能核验 + 鸿蒙端补齐。同日并入。
> 第一轮目标：把「能由测试 / 配置守卫的约束」从文字层上移到检查层，删除已固化的过程文档，消除多源漂移。文档总量 3913 → 3105 行（-21%）。
> 第二轮目标：保证评分正常的前提下，补齐鸿蒙端对核心功能的入口支持（禁止自评 / 归属人删除 / 管理员删除），按「测试守卫先行 → 实现 → 真跑验证」落地。

| 项 | 内容 |
|---|---|
| 硬约束上移 | `docs/08-开发指南.md` §4 的 8 条硬约束（其中 7 条已有测试 / `.gitignore` 守卫）改为「约束→检查」映射表，指向 `ProjectScore_test/README.md` §5；仅保留 2 条需工程判断的约束（需求先行、单一事实源） |
| 重复文档归一 | API 三套表述归一：内部权威 `docs/server/02-API文档.md`，对外交付根目录 `.docx`，删除 `docs/server/05-API接口文档-企业版.md`（该文账号口径 `lht/123456` 与权威 `lht/123456` 漂移，已作为反例写入指南 §4） |
| 已固化笔记删除 | 删除 `learned/` 中 6 篇做法已进脚本 / 测试的笔记（002 Java 版本、004 冒烟与覆盖率、005 夹具归档、006 截止绕过、007 hvigorw 吞输出、008 全员冻结），仅留 003 单一事实源原则 |
| 内容迁移 | `server/04` 压测方案并入 `server/06` 附录 B；`web/02` 排障表并入 `web/01` §10；`05-运维手册` 与 `00-架构设计` 的旧引用同步改指新落点 |
| 引用同步 | README 导航、`docs/00`、`docs/05`、`docs/07`、`docs/08`、`docs/harmony/01`、`ProjectScore_test/README` 的失效引用全部清理；CHANGELOG 中的历史引用按约定保留 |
| 验证 | 文档级变更，不触碰业务代码；九项门禁实测 **6 PASS / 2 FAIL / 1 SKIP**：门禁 1~7 全绿（后端 116 测试 + 覆盖率 73.5%、前端 19/19 + build、鸿蒙静态校验、三端一致性 46 项、红线、无 Critical）；门禁 8/9 FAIL 为环境前置——本机 Docker 未运行（沙箱启动返回 400）且 fixture 清理触发大批量删除保护（count=50/threshold=50），与本次纯 `.md` 变更无因果关系。启动 Docker 后重跑门禁 8/9 即可恢复；接口契约（门禁 7）按约定 SKIP |

### 第二轮：鸿蒙端核心功能补齐（同日迭代）

| 项 | 内容 |
|---|---|
| 核心功能核验 | 后端四项均已正确实现：教师/学生上传（`ProjectController` 双入口 + `@PreAuthorize`）、禁止自评（`ScoreService.submitScore` 归属人 403）、归属人删除（`ProjectCleanupService.deleteProject` 本人/管理员判定）、管理员全权（`AdminPolicy`）。缺口全在鸿蒙端 |
| L2 守卫先行 | `Format.ets` 新增两个纯函数 `canShowScoreEntry` / `canShowDeleteEntry`（单一事实源，权限判定复用后端下发的 `publisherId`/`admin`/`builtin`，前端只做入口显隐、403 仍是安全边界）；`Format.test.ets` 加 9 条单测；`consistency-check.mjs` 加 8 条静态守卫（函数定义 + 页面接线 + 后端 403 锚点）；一致性 46 → 54 项 |
| L1 实现 | ① 详情页：`canShowScoreEntry` 控制"前往打分"，自己的项目显示"不能自评"（后端仍 403 兜底）；② `ApiService.deleteTeacherProject` 接通教师删除接口；③ 教师工作台卡片加"删除"入口（`canShowDeleteEntry` 控制）；④ 学生"我的项目"删除按钮改用共享函数守卫 |
| 关键约束 | 鸿蒙端不重复实现权限判定，只消费后端下发字段；任何入口显隐改动都必须过 `consistency-check` 静态守卫 + ohosTest 单测，防止改回散落判断 |
| 验证 | 一致性静态守卫 54/54 PASS；后端测试见本轮实测；鸿蒙真编译受环境大批量删除保护干扰（缓存目录清理被拦截），已归档缓存目录后重编译，结果见工作日志 |

## v1.28 · 交付整理：文档体系收敛（2026-12-09）

> 目标：面向交付收敛文档体系，权威信息统一由 `docs/` 与 `CHANGELOG.md` 承载，移除开发过程中的辅助性文件。

| 项 | 内容 |
|---|---|
| 开发指南 | 新建 `docs/08-开发指南.md`：目录风险分级、按需文件路由、精确命令、8 条硬约束、核心机制、代码规范、验证要求、禁区，作为开发与验证的统一入口（事实锚点 v1.28） |
| 过程文档收敛 | 移除开发过程产生的交接 / 速览类文件（根目录 2 份、Web 子项目 1 份）与 `ProjectScore_test/learned/001`；README / `docs/01` / `docs/07` / `ProjectScore_test/README` 引用同步 |
| 课程案例手册 | 根目录《项目评分系统实操手册.docx》为外部课程教学案例，移出仓库 |
| 验证 | 文档级变更，不触碰代码；基线实测全绿：后端 116/116、前端 19/19 + build、三端一致性 46 项 |

## v1.27 · 评分规则变更：提交即评分 / 全员评完冻结 / 缺评扣分 / 禁止自评（2026-12-05）

> 需求：老师发布项目后学生即可提交项目地址，其余同学立刻评分；成绩按各评委评分自动形成，全员评完即出最终成绩；截止到期仍有评委未评时按已评算出最终成绩，未评者扣分；全体本班同学都是评委，禁止自评。口径经确认：提交即自动开启评分（默认截止 168h）、全员评完即冻结 + 截止兜底、缺评 u=0、全体 STUDENT 即本班、教师项目保持手动开启但用新冻结规则。

| 项 | 内容 |
|---|---|
| 需求先行 | `docs/01` §2.1/3.2.1/3.3.4/5.4/7.2/9.1 标注 v1.27；`docs/server/02`、`05` 接口规则同步（提交即评分、禁止自评 403、全员冻结、缺评扣分） |
| 提交即评分 | `ProjectImportService.submitStudentProject` clone 成功后状态改 `SCORING`，`scoringDeadline = now + app.scoring.default-duration-hours`（默认 168h，可配）；`AWAITING_REVIEW/REJECTED` 保留为可选审核质量标记，不再阻断评分 |
| 全员评完冻结 | `ProjectService` 新增 `eligibleJudgeIds`（全体 STUDENT 排除归属人）/ `allEligibleJudgesScored` / `finishIfAllJudged`；`ScoreService.submitScore` 提交后触发，最后一名评委提交即转 `FINISHED` 冻结 F。教师评分计入 F 但不参与全员判定 |
| 缺评扣分 | `ScoreCalculator.unscoredAccuracy()`=0 为唯一权威；到期未评分的应评评委在 `getMyScore` / `RankingService` 记 u=0 并入累计（拉低排名） |
| 禁止自评 | `ScoreService.submitScore` 归属人校验返回 403，推翻 v1.22「自评允许」 |
| 三端 | Web `score.js` 对照副本 + `Mine.vue` 缺评标注；鸿蒙 `MinePage.ets` 缺评标注；一致性 42 → 46 项 |
| 测试计划 | `ProjectScore_test` 新增 v1.27 专项用例（TC-F-SCR-003~006、TC-SEC-SCR-001/002、TC-ALG-ALG-002）+ 综合测试报告；`README.md` 红线映射与门禁状态同步 |
| 验证 | 后端 116/116 全绿（`V127ScoringRuleTest` 10 项 + 提交即评分 1 项 + 审核解耦 1 项）、覆盖率 73.5%（1261/1716）、Web 19/19 + build、一致性 46 项、鸿蒙 `BUILD SUCCESSFUL`；九项门禁结果见测试报告 |

## v1.26 · 账号与权限定稿（2026-11-30）

> 当日迭代：v1.23 代码审查缺陷修复 → v1.24 鸿蒙编译修复 → v1.25 体验账号定稿 → v1.26 教师账号权限收紧。

| 项 | 内容 |
|---|---|
| 缺陷修复 | 截止后打分先 `expireIfNeeded` 再校验状态（409 拒收）；重提交清空旧 `reviewScore`；`UserView.admin` 由配置下发替代硬编码 `lht`；参考分默认值不再误填权重；`AdminPolicy.canDelete` 补判空 |
| 鸿蒙修复 | 48 个 ArkTS 错误被 `hvigorw` wrapper 吞掉且以 0 退出——真因不是环境；新增 `scripts/harmony-build.sh`（内置 hvigor.js + `DEVECO_SDK_HOME` + `--no-daemon`），实测 BUILD SUCCESSFUL，沉淀 `learned/007` |
| 账号体系 | 管理员 `lht/123456`（仅数据库与文档，UI 不展示）；体验教师 `teacher01~03`、体验学生 `student01~03`（均 123456）；`DataInitializer` 改为幂等播种 6 账号，受 `app.seed.demo` 控制 |
| 权限收紧 | 教师账号由管理员开设，普通教师只管学生；`GET/POST /api/teacher/accounts` 仅管理员可用（普通教师 403）；Web 菜单/路由、鸿蒙工作台按 `user.admin` 显隐，后端 `requireAdmin` 为唯一权威 |
| 验证 | 后端 104/104、覆盖率 72.8%（1217/1672）、Web 17/17 + build、鸿蒙 BUILD SUCCESSFUL、一致性 42 项；运行中的后端需重启才加载新权限 |

## v1.22 · 学生提交项目与归属人权限分级（2026-11-29）

> 需求：原先只有教师能上传 Git 项目；本轮开放学生提交进入待审核，标注归属人，删除按归属人分级；审核采用「打分 + 独立通过/驳回按钮」，分数不阻断发布；允许自评。

| 项 | 内容 |
|---|---|
| 管理员 | 不新增角色：配置项 `app.admin.username`（默认 `lht`）指定教师为管理员，`AdminPolicy` 统一判定；常规鉴权仍走 `hasRole('TEACHER')` |
| 状态机 | 新增 `AWAITING_REVIEW` / `REJECTED`：学生提交 → 待审核 → 教师通过 → PENDING / 驳回 → REJECTED → 重新提交；三端状态标签同步 |
| 归属与删除 | `Project.publisher` 语义扩展为归属人（教师或学生），`ProjectView` 增 `publisherId`/`reviewerName`；删除统一由 `ProjectCleanupService.deleteProject(id, userId, admin)` 判定，本人或管理员可删，内置项目谁都不能删 |
| 审核接口 | 新增学生提交 / 教师审核打分（参考分不阻断）/ 通过 / 驳回 / 重新提交 5 接口，驳回原因落 `reviewNote`；学生可见范围 = 已发布 + 自己提交的待审核/驳回 |
| 三端 | Web 新增 `/student/projects`（我的项目）与 `/teacher/review`（待审核）；鸿蒙新增 `StudentSubmitPage` / `MyProjectsPage` / `TeacherAuditPage`，ApiService 补 6 方法（驳回原因固定文案，自定义走 Web） |
| 验证 | 后端 97 测试全绿、覆盖率 71.2%；`OwnershipPermissionTest` 14 项红线；一致性 42 项；`scripts/v122-e2e.sh` 真实链路 13 项全绿并入门禁 9；完整门禁 8 PASS / 0 FAIL / 1 SKIP |

## v1.21 · 质量体系工程化：门禁真跑达标（2026-11-28）

> 当日迭代：v1.19 开发规约/CI/九项门禁 → v1.20 ohosTest 与三端一致性 → v1.21 浏览器冒烟与覆盖率。不动业务功能，把门禁从「写在文档里」变成「真能跑且达标」。

| 项 | 内容 |
|---|---|
| 规约与 CI | 新建仓库开发规约（9 节：风险分级/按需路由/精确命令/硬约束/核心机制/代码规范/验证/禁区/提交约定）；新建 `ProjectScore_test/` 资产与 `docs/07-测试体系对标与优化决策.md`；cnb.cool `.cnb.yml` 分 PR 快速门禁 / push 完整门禁，Java 锁 21 |
| 门禁入口 | `scripts/gate-check.sh` 统一九项门禁，输出 PASS/FAIL/SKIP，`--quick` 跳 E2E；`e2e-run.sh` 同进程启动 + trap 清理解决后台进程失联 |
| 设备级与一致性 | 新建 `harmony/entry/src/ohosTest/`（Hypium：格式/状态标签/入口）；`consistency-vectors.json` + `consistency-check.mjs`（42 项）：单一事实源，鸿蒙不算 F/u 而是校验同份 API 响应在三端解析/展示口径一致 |
| 门禁 8 与覆盖率 | `browser-smoke.mjs`（puppeteer-core 驱动本机 Chrome）+ `coverage-check.sh`；后端 JaCoCo 56.2% → 70.8%，`score.js` 100%；剩余未覆盖集中在真实 Docker 路径，禁止 mock 补数 |
| 文档同步 | 鸿蒙功能状态修正为「学生 5 页 + 教师 6 页已实现」，消除文档落后代码的误导 |

## v1.18 · 移动端列表刷新修复（2026-11-23）

> 导入项目完成内部评测后教师工作台卡片仍显示旧操作，下拉刷新无效。根因：`ForEach` 用固定 `item.id` 作键，数据变了键没变，ArkUI 复用旧组件不重渲染。

| 项 | 内容 |
|---|---|
| 修复 | `common/Format.ets` 新增 `contentKey()`：序列化完整数据项作键，任一字段变化即触发该项重建 |
| 范围 | 6 处可刷新列表全部替换：教师工作台 / 学生项目列表 / 我的得分 / 学生得分排名 / 评分明细 / 教师账号 |
| 验证 | `devecocli check arkts` 无 error，`devecocli build` BUILD SUCCESSFUL |

## v1.17 · 结构规范化与移动端学生端（2026-11-21）

> 当日迭代：v1.13 学生端补齐 + 容器回收 → v1.14 前端红线 → v1.15 精简本地运行 → v1.16 目录更名 → v1.17 工程结构规范化。

| 项 | 内容 |
|---|---|
| 移动端学生端 | 实装 `ProjectDetailPage`（评分材料分层 / README 折叠 / 沙箱启停 / demoUrl）/ `ScorePage`（滑块+输入双通道、预填更新）/ `MinePage`（累计概览 + 项目行卡），ApiService 补 4 接口，TODO 清零 |
| 前端红线 | 7 视图补 loading/空态/错误重试，异步按钮 busy 防连点；全表单内联校验；≤1024px 侧栏转抽屉、宽表横向滚动；消除 unhandled rejection 与 favicon 404 |
| 容器回收 | `@Scheduled` 空闲回收：30 分钟滑动窗口 + 240 分钟硬上限 + 僵尸纠正；`portOwners` 防误释放他人端口，新增 `RunEnvServiceRecycleTest` 8 用例 |
| 运行职责收缩 | Git 导入项目 `runnable=false` 跳远程仓库在线运行，本地只保留内置图书系统沙箱；前端/移动端新增「远程仓库 ↗」入口 |
| 结构更名 | `service/` → `server/`、`web/client/` → `web/`、`mobile/` → `harmony/`，`docs/{前端,后端,移动端}` → `docs/{web,server,harmony}`，全仓库引用同步 |
| 验证 | 后端 54/54、Web 17/17 + build、鸿蒙 check 无 error + build SUCCESSFUL；puppeteer 冒烟 16/16 × 3 |

## v1.11 · 容器化与全类型导入（2026-11-20）

> 当日迭代：v1.8 移动端组件抽取 → v1.9 多类型项目需求设计 → v1.10 Docker 容器化 → v1.11 Python 识别增强。

| 项 | 内容 |
|---|---|
| Docker 沙箱 | `DockerContainerRunner` + `DockerfileGenerator` + `RunEnvService` 重写，替代进程池：镜像即缓存、`--memory/--cpus` 限资源、仅 `127.0.0.1` 回环、僵尸 RUNNING 自动纠正；新增项目删除（容器/镜像/目录/DB 级联） |
| 技术栈识别 | 集中到 `DockerfileGenerator` 唯一权威（导入与构建共用）；Python 扩展标志文件、入口优先级、Django/Streamlit/Gradio 框架感知、清华源；空仓库 400 明确报错 |
| 全类型导入 | 识别不出技术栈不再拒绝，`runnable=false` 入库走评分材料（README 全文 + `demoUrl` + ApiTester + 源码）；新增 `GET /api/projects/{id}/readme`、`PATCH /api/teacher/projects/{id}` |
| 健壮性修复 | H2 id 复用撞目录、colima 端口探测失真（HTTP 兜底）、端口归属误释放三项修复 |
| 移动端组件 | 抽取 `PageLoad` / `PageHeader` / `ListStateView` 收敛 7 页重复模板；`ProjectScoresPage` 补竞态守卫与下拉刷新 |
| 多类型设计 | 需求 §4.5 定义项目类型 + 体验通道 + 体验凭证（P0~P3，**未实装**）；明确 macOS 应用不代跑 |
| 验证 | 后端 44/44，运行时实测 Python(Django/Streamlit/自定义入口)/静态站/内置图书系统全链路、镜像缓存、僵尸纠正、删除级联 |

## v1.7 · 移动端教师端与企业级文档（2026-11-19）

> 当日迭代：v1.6 导入选填 + 教师端 → v1.7 企业级文档升级。

| 项 | 内容 |
|---|---|
| 移动端教师端 | 6 页实装：工作台（状态机操作）/ 导入（模板+权重）/ 内部评测（≥60 发布）/ 学生排名 / 教师账号 / 评分明细；`Index.ets` 按角色路由 |
| 导入优化 | 标题/简介改选填，留空从 URL 取仓库名、从 README 首段取简介；新增 `ProjectImportServiceTest` 5 用例 |
| 文档体系 | 新增 `docs/00-系统架构设计.md`（容量推演 + 5 条 ADR）、`docs/server/06-高并发演进方案.md`（9 项 P0~P2）、`docs/05-运维手册.md`（告警分级 + 10 条 SOP + 备份恢复）；API 文档补错误码总表/分页/幂等，数据库设计补索引与容量 |
| 验证 | 后端 30/30、Web 17/17 + build、鸿蒙 check 无 error + build SUCCESSFUL |

## v1.5 · 工程结构整理与入库口径（2026-11-14）

| 项 | 内容 |
|---|---|
| 结构 | `sandbox-apps/` 从 `server/` 内外移到根目录，避免被识别为第二个 Maven 根；`RunEnvService` 拆出 `SandboxWorkspaceManager` / `SandboxProcessRunner` / `SandboxPortPool`；内置项目目录改为 `app.run.builtin-dir` 可配 |
| 入库 | `.gitignore` 重写：源码 + 全部文档 + 主库 `scoring.mv.db` 入库，依赖/构建产物/日志/沙箱工作目录/临时文件排除；`.gitattributes` 统一行尾与二进制标记 |
| 验证 | 25 用例全绿；隔离实例端到端实测（登录 → 沙箱 RUNNING → 代理 → 回收 → 一次性库重置） |

## v1.4 · 角色口径改为教师 / 学生（2026-11-07）

> 当日迭代：v1.3 对齐实操手册（演示数据 + 提交后实时 F）→ v1.4 角色口径改为教师/学生。

| 项 | 内容 |
|---|---|
| 角色迁移 | `ADMIN/USER` → `TEACHER/STUDENT`，历史库启动自动迁移；登录新增可选 `role` 参数，错选 403；接口前缀 `/api/admin/*` → `/api/teacher/*`，`AdminUserController` → `TeacherAccountController` |
| F 可见性 | `FINISHED` 公布冻结；`SCORING` 教师始终可见、学生仅本人已提交后可见（防照抄）；`PENDING` 不可见；排名纳入 SCORING 项目实时更新 |
| 演示数据 | `DataInitializer.seedDemoData()` 播种 10 学生 + 2 项目，幂等，受 `app.seed.demo` 控制；`ProjectView.runnable` 区分可运行与演示项目 |
| 前端 | 登录页双身份卡片；路由 `/admin/*` → `/teacher/*`、`/user/*` → `/student/*`，全局文案改为教师/学生 |
| 验证 | 后端 25 用例、Web 17 + build、api-check 86 断言、E2E 61 断言、6 页浏览器实测零 console error |

## v1.2 · 用户功能实测完善 + 测试体系（2026-11-04）

| 项 | 内容 |
|---|---|
| 缺陷修复 | 学生列表彻底隐藏 `reviewScore/reviewNote/runCommand`；沙箱代理 3xx `Location` 重写回代理前缀；代理路径放行（未运行返回 409 而非 401）；剥离 `;jsessionid`；维度顺序用 `LinkedHashMap` 保持文档序 |
| 测试体系 | 新增 `ApiIntegrationTest` 7 用例、`e2e-smoke.sh` 12 场景 61 断言；`e2e-reset.sh` 增加孤儿沙箱进程清理 |
| 验证 | 后端 24 用例、前端 17 + build 全绿 |

## v1.1 · 仓库统一与 M1~M7 里程碑（2026-11-03）

> 当日迭代：v1.0 仓库统一 → v1.1 M1~M7 全量完成。

| 项 | 内容 |
|---|---|
| 仓库统一 | web / service / harmony 三端合并为单一仓库，删除三个子仓库 `.git`；文档重构为 `docs/` 统一结构；根目录 `.docx` 为本地交付物不入库 |
| 里程碑 | M1~M7 全量完成：账号体系 / 导入与内部评测 / 沙箱 / 维度评分与 F 保密 / 内置图书系统 / 两端管理 / 文档验证；后端 17 + 前端 17 单测通过 |
| 关键修复 | 登录角色大小写不统一导致不跳转、沙箱 jenv shim 命中、关闭评分按钮无效、评分开关来回切换 + 10s 轮询同步、前后端文档分离 |
| 新增 | 开启评分二选一（限时 / 不限时）、数据库设计 / 测试运维 / 前端测试构建文档、企业版 API 接口文档 |
