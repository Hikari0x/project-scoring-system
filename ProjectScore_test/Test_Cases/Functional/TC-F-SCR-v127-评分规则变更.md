# v1.27 评分规则变更 · 功能测试用例

> 需求来源：`docs/01-需求文档.md` §2.1 / §3.2.1 / §3.3.4 / §5.4 / §7.2（v1.27 标注）
> 编号规范：`TC-{类型}-{模块}-{编号}`，见 `ProjectScore_test/README.md` §2
> 执行方式：单元 / 集成（真实 H2 + MockMvc）/ 真实 git clone，禁止 mock 算法与规则

---

## TC-F-SCR-003 学生提交项目后立即进入评分中

| 字段 | 内容 |
|---|---|
| 用例编号 | TC-F-SCR-003 |
| 用例名称 | 学生提交 Git 项目 clone 成功后立即进入 SCORING 并自动设截止时间 |
| 前置条件 | 学生 `student01` 登录；本地/远程 Git 仓库可 clone；模板存在且权重合计 100 |
| 测试步骤 | 1. `POST /api/student/projects/import` 提交仓库地址 + 模板<br>2. 查询 `GET /api/projects`，找到刚提交项目<br>3. 读取 `status` 与 `scoringDeadline` |
| 预期结果 | ① `status = SCORING`（不再 AWAITING_REVIEW）<br>② `scoringDeadline` 非空且晚于当前时间（默认 `168h`，可配）<br>③ 其他学生可见该项目并可立即打分，无需教师审核/手动开启 |
| 优先级 | 高 |
| 执行方式 | 单元（`ProjectImportServiceFlowTest.submitStudentProject_autoStartScoring`，真实本地 git clone） |
| 对应实现 | `ProjectImportService.submitStudentProject` + `application.yml app.scoring.default-duration-hours` |

## TC-F-SCR-004 全体应评评委评完即冻结

| 字段 | 内容 |
|---|---|
| 用例编号 | TC-F-SCR-004 |
| 用例名称 | 最后一名应评评委提交评分后项目立即冻结为 FINISHED |
| 前置条件 | 项目 SCORING；应评评委 = 全体 STUDENT 排除归属人（如 student02/03/04 三人，归属 student01） |
| 测试步骤 | 1. student02 提交评分 → 查状态<br>2. student03 提交评分 → 查状态<br>3. student04 提交评分 → 查状态 |
| 预期结果 | ① 前两次状态仍为 `SCORING`<br>② 第三次（最后一人）提交后状态立即变 `FINISHED`，`closedAt` 落库，F 冻结公布<br>③ 教师评分不计入「全员评完」判定：即使教师未评，三人评完即冻结 |
| 优先级 | 高 |
| 执行方式 | 单元（`V127ScoringRuleTest.finishWhenAllJudged` / `stayScoringWhenNotAllJudged` / `teacherScoreNotBlockFreeze`） |
| 对应实现 | `ProjectService.finishIfAllJudged` / `allEligibleJudgesScored` / `eligibleJudgeIds`，`ScoreService.submitScore` 提交后调用 |

## TC-F-SCR-005 截止到期按已评冻结并对缺评者扣分

| 字段 | 内容 |
|---|---|
| 用例编号 | TC-F-SCR-005 |
| 用例名称 | 截止时间到仍有评委未评分时按已收到评分算 F 并冻结，缺评者 u=0 |
| 前置条件 | 项目 SCORING 且已过截止时间；应评评委 3 人，仅 2 人评分 |
| 测试步骤 | 1. 触发懒到期（访问列表/详情/直接打分）<br>2. 查项目状态与 F<br>3. 查缺评学生在「我的得分」与全员排名的 u |
| 预期结果 | ① 项目转 `FINISHED`，F = 已收到 2 条评分的均分（非 3 人均分）<br>② 缺评学生该行 `u = 0.0`，累计准确度含此 0<br>③ 已评分学生 u 照常 `max(0,100−\|S−F\|)` |
| 优先级 | 高 |
| 执行方式 | 集成（`ApiIntegrationTest.scoringFlowFAndRanking` 含缺评用户 u_no_score 断言）+ 单元（`V127ScoringRuleTest.myScoreIncludesUnscoredZero`） |
| 对应实现 | `ProjectService.expireIfNeeded` / `ScoreService.getMyScore` / `RankingService.ranking` / `ScoreCalculator.unscoredAccuracy` |

## TC-F-SCR-006 禁止自评

| 字段 | 内容 |
|---|---|
| 用例编号 | TC-F-SCR-006 |
| 用例名称 | 归属人（学生或教师）不能给自己的项目打分 |
| 前置条件 | 项目 SCORING；归属人 student01（学生项目）或 teacher01（教师项目） |
| 测试步骤 | 1. 归属人 `POST /api/scores` 提交自己项目的评分<br>2. 查数据库是否有评分记录 |
| 预期结果 | ① 返回 `403`，消息「不能给自己的项目打分」<br>② 不产生任何评分记录<br>③ 其他学生/教师评分不受影响 |
| 优先级 | 高 |
| 执行方式 | 单元（`V127ScoringRuleTest.selfScoringRejected` / `teacherSelfScoringRejected`） |
| 对应实现 | `ScoreService.submitScore` 归属人前置校验 |

---

## 红线映射

| 红线 | 对应用例 | 结果 |
|---|---|---|
| 提交即评分不被审核阻断 | TC-F-SCR-003 | PASS |
| 全员评完自动冻结 | TC-F-SCR-004 | PASS |
| 缺评扣分 u=0 | TC-F-SCR-005 | PASS |
| 禁止自评 | TC-F-SCR-006 | PASS |
| 教师不阻断冻结 | TC-F-SCR-004 第③点 | PASS |
