# 项目评分系统 · API 接口文档

| 文档版本 | v1.32 | 编写日期 | 2026-12-31（v1.32 任务制接口：新增任务与按任务提交，删除旧导入/评审/开放评分接口） |
|---|---|---|---|
| Base URL | `http://<host>:8180` | 移动端 | 复用全部接口，不新增 |
| 开发期前端代理 | Vite `/api` → `http://localhost:8180` | Swagger | `http://localhost:8180/swagger-ui.html`（自测用） |

## 0. 通用约定

### 0.1 鉴权

- 除标注「公开」外，所有接口需请求头：`Authorization: Bearer <token>`；
- token 由 `POST /api/login`、`POST /api/auth/register` 签发，有效期 24h；
- 未带/失效 token → `401`。

### 0.2 统一响应包裹

```json
{ "code": 0, "message": "success", "data": { } }
```

- `code = 0` 成功；非 0 为业务错误码（常用：`400` 参数错误、`401` 未认证、`403` 无权限、`404` 不存在、`409` 状态冲突）；
- HTTP 状态码与 `code` 一致；业务校验失败时 `data` 为 `null`；
- 错误示例：`{ "code": 409, "message": "任务提交已截止", "data": null }`。

### 0.3 数据类型

- `LocalDateTime` 序列化为 `"2026-11-05T18:00:00"`（无时区，本地时区）；
- 分值一律整数 0~100；总分/F/u 为 1 位小数（HALF_UP）；
- 视图对象使用 `@JsonInclude(NON_NULL)`：值为 null 的字段不出现在响应中（如 `runCommand` 仅教师可见）。

### 0.4 全局状态码与业务错误码总表

通用状态码（HTTP 与信封 `code` 一致）：

| code | 语义 | 触发条件 |
|---|---|---|
| 0 | 成功 | — |
| 400 | 参数/业务校验失败 | 字段校验、时间顺序非法、改期缩短、状态前置条件不满足（部分场景用 409 区分） |
| 401 | 未认证 | 未带 token / token 失效 / 账号密码错误 |
| 403 | 无权限 / 身份错配 | 学生访问教师接口；登录身份与账号角色不符；非任务发布教师管理他人任务；自评 |
| 404 | 资源不存在 | 任务、提交物、模板等 id 无效；未知路径 |
| 405 | 方法不支持 | 非 REST 方法命中已知路径 |
| 409 | 状态冲突 | 重复注册、任务/提交物状态机不允许的操作（未发布提交、提交截止、超提交数、不可改期、非评分中打分、评分已开始删除等） |
| 500 | 服务端内部错误 | 沙箱启动失败、模板数据损坏等不可预期异常 |
| 429 | 限流（规划） | 网关限流触发，见《06-高并发演进方案》P0-4 |
| 503 | 服务降级（规划） | 熔断/维护窗口 |

高频业务错误码（按接口，全量以代码 `BusinessException` 为准）：

| 接口 | code | message（节选） |
|---|---|---|
| login | 401 | 账号或密码错误 |
| login | 403 | 该账号是教师/学生账号，请选择「…」身份登录 |
| register / 建教师 | 409 | 账号已存在，请更换账号 |
| 创建任务 | 400 | 评分模板不存在；评分开始时间不得早于提交截止时间；评分截止时间必须晚于评分开始时间；可见时间不得晚于提交截止时间；提交截止时间/评分截止时间必须晚于当前时间；每位学生最多提交数需在 1~10 之间 |
| 创建任务 | 403 | 仅教师可发布任务 |
| 管理任务 | 403 | 只能管理自己发布的任务 |
| 改期 | 400 | 已有提交，截止时间只能延长不能提前；评分中只能延长评分截止时间；提交截止时间/评分截止时间必须晚于当前时间 |
| 改期 | 409 | 已结束任务不可改期，请先重开评分；评分中仅可调整评分截止时间；仅草稿任务可发布；仅评分中任务可关闭评分；仅已结束任务可重新开启评分 |
| 重开评分 | 400 | 评分截止时间必须晚于当前时间；评分截止时间必须晚于评分开始时间 |
| 按任务提交 | 403 | 仅学生可提交任务项目 |
| 按任务提交 | 409 | 任务尚未发布，暂不能提交；任务提交已截止；该任务最多提交 N 个项目，可先删除已有提交再重新提交 |
| 按任务提交 | 400 | Git 仓库克隆失败：…；仓库为空（没有任何提交或文件），请先推送代码到仓库后再提交；任务未配置评分模板 |
| 提交物访问 | 403 | 提交物尚未进入评分阶段，不可访问 |
| delete | 403 | 内置演示项目不可删除；只能删除自己的提交物 |
| delete | 409 | 评分已开始，不能删除提交物 |
| scores | 400 | 维度 id 与分值不能为空；维度分值需在 0~100 之间；维度「X」未打分 |
| scores | 409 | 当前项目「已提交待评分/评分中/已结束」，不可打分 |
| scores | 403 | 不能给自己的项目打分 |
| run | 400 | 该项目不支持在线运行（未识别出启动命令） |
| run | 403 | 提交物尚未进入评分阶段，不可访问 |
| run | 500 | 项目未配置启动命令；沙箱启动失败：… |

> 前端/移动端处理约定：**优先透传 `message` 展示**，不本地覆盖文案（401 例外：自动清空登录态并回登录页）。

### 0.5 分页规范

**现状**：列表接口（`GET /api/tasks`、`GET /api/teacher/tasks`、`GET /api/projects`、`GET /api/users/ranking`、`GET /api/teacher/accounts`）为全量返回，无分页——课程场景数据规模小（单班 ≤120 人、任务与提交物百级）时可行。

**规划**（10 万用户演进，见《06-高并发演进方案》P0-3）：

```json
{ "code": 0, "message": "success",
  "data": { "list": [ ], "page": 1, "pageSize": 20, "total": 137 } }
```

- 请求参数：`page`（从 1 起）、`pageSize`（默认 20，上限 100，`pageSize=0` 为兼容期全量逃生口）；
- 深度翻页（page > 100）改游标：`cursor=<lastId>&limit=N`；
- 排序参数白名单校验（防任意字段排序打爆索引）。

### 0.6 幂等与并发控制

| 接口 | 幂等性 | 机制 |
|---|---|---|
| `POST /api/scores` | **天然幂等（upsert）** | `scores` 表 `uk(project_id, user_id)` 唯一约束，重复提交 = 覆盖更新（`updated_at` 刷新） |
| `POST /api/teacher/tasks/{id}/publish` / `close-scoring` / `PATCH /api/teacher/tasks/{id}` | 状态机幂等 | 非法状态返回 409；重复调用同一合法操作结果一致 |
| `POST /api/projects/{id}/run` / `stop` | 状态机幂等 | 非法/未知状态按运行环境既有规则处理，重复调用结果一致 |
| `POST /api/student/tasks/{taskId}/submissions` | **非幂等** | 每次成功提交新增一条提交物并占用一次提交额度（`maxSubmissions` 限制）；失败（clone 失败/空仓库）回滚且不占额度 |
| `POST /api/teacher/accounts` | 非幂等 | 重复创建撞 `username` 唯一约束返回 409（可安全重试） |
| 任务时间推进 | **幂等** | `advanceAll`/`advanceIfNeeded` 基于当前时间计算目标状态，状态已到位时不重复写 |

- 并发冲突：同一评分并发提交由唯一约束兜底（后写覆盖，最后提交胜出，符合业务语义"以最后一次为准"）；
- 客户端重试约定：5xx 与网络超时可安全重试的接口 = 上表"幂等"行；4xx 不重试。

### 0.7 限流与降级响应（规划）

- 限流响应：HTTP 429 + `{ "code": 429, "message": "请求过于频繁，请稍后重试" }`，响应头 `Retry-After`；
- 客户端退避：指数退避（1s/2s/4s），移动端列表页已有请求序号守卫防旧响应覆盖；
- 降级（排名/明细只读接口）：HTTP 200 + `data.stale=true` + 缓存数据（见《05-运维手册》P1-7）。

---

## 1. 认证

### 1.1 POST /api/login（公开）

登录，签发 JWT。登录页先选身份（教师 / 学生），前端把所选身份一并提交，后端校验其与账号真实角色一致。

**请求体**

| 字段 | 类型 | 必填 | 校验 |
|---|---|---|---|
| username | string | 是 | ≤20 字符 |
| password | string | 是 | 4~20 字符 |
| role | string | 否 | `TEACHER` / `STUDENT`；不传则按账号真实角色登录（兼容脚本）。与账号角色不一致 → 403 |

```json
{ "username": "lht", "password": "123456", "role": "TEACHER" }
```

**成功 200**

```json
{
  "code": 0, "message": "success",
  "data": {
    "token": "eyJhbGciOiJIUzUxMiJ9...",
    "user": { "id": 1, "username": "lht", "name": "教师", "role": "TEACHER", "admin": true }
  }
}
```

`user.admin`（v1.23）：后端按 `app.admin.username` 判定的管理员标识，仅用于前端按钮显隐；**权限权威仍在后端 `AdminPolicy`**，前端不可据此放行操作。

**错误**：`401` 账号不存在/密码错误；`400` 密码校验不通过或 role 取值非法；`403` 身份与账号不匹配（如教师账号选了"学生"身份）。

### 1.2 POST /api/auth/register（公开）

学生自助注册（登录页"学生"身份下可见"立即注册"），**注册即登录**（直接返回 token）；教师账号只能由管理员在教师端创建。

**请求体**

| 字段 | 类型 | 必填 | 校验 |
|---|---|---|---|
| username | string | 是 | ≤20 字符、唯一（账号即展示名） |
| password | string | 是 | 4~20 字符 |

```json
{ "username": "student01", "password": "1234" }
```

**成功 200**：同 1.1 的 `data`（role 为 `STUDENT`）。

**错误**：`409` 账号已存在；`400` 校验不通过。

---

## 2. 任务（v1.32 任务制）

任务由**教师**创建与发布：任务书 + 评分模板 + 三个时间（`submitDeadline` 提交截止 / `scoringStart` 评分开始 / `scoringDeadline` 评分截止）。时间推进由后端定时（默认每 30s）+ 各读写入口兜底完成，**任务时间只能由教师设置与调整，学生端只读**。

**TaskView 字段**

| 字段 | 类型 | 说明 |
|---|---|---|
| id | long | 任务 id |
| title / description | string | 任务标题 / 任务要求（任务书） |
| status | string | `DRAFT` / `PUBLISHED` / `SUBMIT_CLOSED` / `SCORING` / `FINISHED` |
| publisherId / publisherName | long / string | 发布教师 |
| templateId / templateName | long / string | 评分模板 |
| templateItems | array | 任务模板维度：`{id, dimensionName, weight}`（提交物快照来源） |
| visibleAt | datetime? | 学生可见时间（空=发布即可见） |
| submitDeadline / scoringStart / scoringDeadline | datetime | 提交截止 / 评分开始 / 评分截止 |
| allowLate | boolean | 是否允许迟交 |
| maxSubmissions | int | 每位学生最大提交数（1~10） |
| createdAt / closedAt | datetime? | 创建时间 / 冻结时间 |
| submissionCount | long | 任务下提交物数量 |
| mySubmissionId | long? | 当前学生在本任务下的提交物 id（未提交或教师视角不返回） |
| deadlineHistory | array | 改期审计：`{field, oldValue, newValue, reason, operatorName, changedAt}` |

### 2.1 POST /api/teacher/tasks（TEACHER）

创建任务（草稿 `DRAFT`）。

**请求体**

| 字段 | 类型 | 必填 | 校验 |
|---|---|---|---|
| title | string | 是 | 非空，≤128 字符 |
| description | string | 是 | 非空（任务要求），≤2000 字符 |
| templateId | long | 是 | 存在的评分模板 id（不存在 400） |
| visibleAt | datetime? | 否 | 学生可见时间；非空时不得晚于 `submitDeadline`（400） |
| submitDeadline | datetime | 是 | 必须晚于当前时间（400） |
| scoringStart | datetime | 是 | 不得早于 `submitDeadline`（400） |
| scoringDeadline | datetime | 是 | 必须晚于 `scoringStart` 且晚于当前时间（400） |
| allowLate | boolean? | 否 | 默认 `false` |
| maxSubmissions | int? | 否 | 默认 `1`，范围 1~10（400） |

```json
{
  "title": "期末项目评分",
  "description": "提交本学期课程项目仓库，包含 README 与部署说明",
  "templateId": 1,
  "visibleAt": "2026-12-31T12:00:00",
  "submitDeadline": "2027-01-07T23:59:00",
  "scoringStart": "2027-01-08T00:00:00",
  "scoringDeadline": "2027-01-15T23:59:00",
  "allowLate": false,
  "maxSubmissions": 1
}
```

**成功 200**：`TaskView`（status=`DRAFT`，`submissionCount=0`）。**错误**：`400` 时间顺序/截止未来/模板不存在/标题与要求校验；`403` 非教师。

### 2.2 GET /api/teacher/tasks（TEACHER）

教师任务列表：**全部状态**（含草稿），按 id 升序；返回 `TaskView[]`。

### 2.3 PATCH /api/teacher/tasks/{id}（TEACHER）

编辑任务元信息 / 改期。**仅任务发布教师或管理员**（否则 403「只能管理自己发布的任务」）。

**请求体**（全部可选，未传字段保持原值）

| 字段 | 类型 | 说明 |
|---|---|---|
| title / description | string | 标题 / 任务要求（已结束任务也可改元数据） |
| visibleAt | datetime? | 可见时间 |
| submitDeadline / scoringStart / scoringDeadline | datetime? | 改期字段 |
| allowLate / maxSubmissions | boolean / int | 迟交开关 / 最大提交数（1~10） |
| reason | string? | 改期原因（写入审计，可空） |

**改期约束（时间变更时校验，先判约束再判时间顺序）**

| 当前状态 | 规则 | 违规返回 |
|---|---|---|
| `DRAFT` / 无提交 | 可自由调整（须满足时间顺序与未来时间） | 400；草稿变更不写审计 |
| `PUBLISHED` / `SUBMIT_CLOSED` 且**已有提交** | 提交截止、评分开始、评分截止**只能延长不能提前**；提交截止与评分截止仍须晚于当前时间 | 400「已有提交，截止时间只能延长不能提前」/「…必须晚于当前时间」 |
| `SCORING` | 只能修改 `scoringDeadline`，且只能延长、且须晚于当前时间；修改 `submitDeadline`/`scoringStart` 一律拒绝 | 409「评分中仅可调整评分截止时间」；400「评分中只能延长评分截止时间」 |
| `FINISHED` | 不可改期，仅可改元数据；重开请调用 2.6 | 409「已结束任务不可改期，请先重开评分」 |

**时间顺序校验**：`submitDeadline`/`scoringStart`/`scoringDeadline` 必填；`scoringStart >= submitDeadline`；`scoringDeadline > scoringStart`；`visibleAt <= submitDeadline`（400）。

**审计**：非草稿任务的时间变更写入 `task_deadline_history`（每个变更字段一条：`field` / `oldValue` / `newValue` / `reason` / 操作人 / 时间），随 `TaskView.deadlineHistory` 返回。

**成功 200**：`TaskView`。**错误**：`400` 上述校验；`403` 非发布教师且非管理员；`404` 任务不存在；`409` 改期约束。

### 2.4 POST /api/teacher/tasks/{id}/publish（TEACHER）

发布任务：`DRAFT → PUBLISHED`。要求提交截止与评分截止均仍在未来（400），仅草稿可发布（409），仅发布教师/管理员（403）。

**请求体**：无。**成功 200**：`TaskView`（status=`PUBLISHED`）。

### 2.5 POST /api/teacher/tasks/{id}/close-scoring（TEACHER）

教师提前关闭评分：`SCORING → FINISHED`，F 冻结公布，缺评应评评委 u 记 0 分。

**请求体**：无。**成功 200**：`TaskView`（status=`FINISHED`、`closedAt` 落库）。**错误**：`409`「仅评分中任务可关闭评分」；`403` 越权；`404` 任务不存在。

### 2.6 POST /api/teacher/tasks/{id}/reopen（TEACHER）

已结束任务重新开启评分：`FINISHED → SCORING`，须提供**新的评分截止时间**（晚于当前时间且晚于 `scoringStart`），提交物同步回到 `SCORING`（`closedAt` 清空）。若截止时间有变化，写一条 `scoringDeadline` 审计（原因固定「重开评分」）。

**请求体**

| 字段 | 类型 | 必填 | 校验 |
|---|---|---|---|
| scoringDeadline | datetime | 是 | 晚于当前时间且晚于 `scoringStart`（400） |

```json
{ "scoringDeadline": "2027-01-20T23:59:00" }
```

**成功 200**：`TaskView`（status=`SCORING`）。**错误**：`400` 截止时间非法；`409`「仅已结束任务可重新开启评分」；`403` 越权。

### 2.7 GET /api/teacher/tasks/{id}/submissions（TEACHER）

任务下全部提交物（含尚未进入评分阶段的提交）。仅发布教师/管理员（403）。

**成功 200**：`ProjectView[]`（见 §3.1），教师视角（含 `runCommand`，F 实时可见）。

### 2.8 GET /api/tasks（登录）

任务列表：**教师**见全部（含草稿）；**学生**仅见非草稿且到达可见时间的任务（`visibleAt` 为空视为发布即可见）。返回 `TaskView[]`。

### 2.9 GET /api/tasks/{id}（登录）

任务详情（含 `submissionCount`、学生视角 `mySubmissionId`、`deadlineHistory`）。学生访问草稿/未到可见时间的任务 → `403`「任务未发布，不可访问」；不存在 → `404`。

### 2.10 POST /api/student/tasks/{taskId}/submissions（STUDENT）

学生在任务下提交自己的 Git 项目：校验角色/提交窗口/提交上限 → `git clone --depth 1` → 生成维度快照（权重取任务模板默认值，合计须 = 100）→ 入库。**模板由任务决定，学生不可自选模板**。

**请求体**

| 字段 | 类型 | 必填 | 校验 |
|---|---|---|---|
| repoUrl | string | 是 | Git 地址（公开仓库） |
| title | string | 否 | 留空自动取仓库地址末段（去 `.git`，≤128） |
| description | string | 否 | 留空自动读仓库 README 首段摘要 |
| demoUrl | string? | 否 | 演示材料链接 |

```json
{ "repoUrl": "https://github.com/xxx/library.git", "title": "XX 图书管理", "demoUrl": "https://demo.example.com" }
```

**提交窗口判定**

| 条件 | 结果 |
|---|---|
| 任务状态 `DRAFT` | `409` 任务尚未发布，暂不能提交 |
| `now < submitDeadline` | 正常提交，`late=false` |
| 已过 `submitDeadline` 且 `allowLate=true` 且任务为 `SUBMIT_CLOSED`/`SCORING` 且 `now < scoringDeadline` | 迟交允许，`late=true`（任务已 `SCORING` 时提交物直接为 `SCORING`） |
| 其他已过截止情形 | `409` 任务提交已截止 |
| 本人在该任务下已有提交数 ≥ `maxSubmissions` | `409` 该任务最多提交 N 个项目，可先删除已有提交再重新提交 |
| 非 STUDENT | `403` 仅学生可提交任务项目 |

**成功 200**：`ProjectView`（`status=SUBMITTED` 或迟交 `SCORING`，`taskId`/`submittedAt`/`late` 有值）。**错误**：`400` clone 失败 / 空仓库 / 任务未配置评分模板；`403` 非学生；`404` 任务或用户不存在；`409` 上述窗口与上限。

---

## 3. 提交物与沙箱

### 3.1 GET /api/projects（登录）

提交物列表。**可见性**：教师/管理员见全部；学生仅见已进入评分阶段（`SCORING`/`FINISHED`）的提交物，以及自己提交的任意状态提交物。**F 可见性**：`FINISHED` 全员公布并冻结；`SCORING` 时 TEACHER 始终可见、STUDENT 仅本人已提交该提交物评分后可见（未提交为 null，防照抄）；`SUBMITTED` 为 null。

**响应 `data`：`ProjectView[]`**

| 字段 | 类型 | 说明 |
|---|---|---|
| id | long | 提交物 id |
| title / description / repoUrl | string | 标题 / 描述 / Git 地址（内置为 `builtin://library-system`） |
| demoUrl | string? | 演示材料链接（视频/截图页/发布页），不可运行项目的核心评分证据 |
| status | string | `SUBMITTED`（已提交待评分）/ `SCORING`（评分中）/ `FINISHED`（已结束）——由所属任务派生 |
| taskId / taskTitle | long / string | 所属任务 |
| publisherName / publisherId | string / long | 归属人（提交学生；内置提交物为管理员） |
| createdAt / submittedAt / closedAt | datetime? | 创建 / 提交 / 冻结时间 |
| late | boolean | 是否迟交（超过提交截止但允许迟交） |
| n | long | 评分人数 |
| F | double? | 最终成绩（实时计算，不落库）：FINISHED 全员可见；SCORING 下 TEACHER 可见、STUDENT 需本人已打分；SUBMITTED 为 null |
| runStatus | string | `NOT_STARTED/STARTING/RUNNING/STOPPED/FAILED` |
| runPort | int? | 沙箱端口（RUNNING 时有值） |
| templateId | long? | 模板 id（来自任务） |
| templateItems | array | 提交物维度快照：`{id, dimensionName, weight}` |
| runCommand | string? | **仅教师可见**；用户端不返回 |
| runnable | boolean | 是否支持在线运行：`builtin` 或 `runCommand` 非空 |
| builtin | boolean | 是否内置提交物（不可删除） |

```json
{ "code": 0, "message": "success", "data": [ {
  "id": 1, "title": "交互式图书管理系统（内置测试项目）", "description": "…",
  "repoUrl": "builtin://library-system", "status": "SCORING",
  "taskId": 1, "taskTitle": "内置体验任务（图书管理系统）",
  "publisherName": "lht", "publisherId": 1,
  "createdAt": "2026-11-03T10:00:00", "submittedAt": "2026-11-03T10:00:00",
  "late": false, "closedAt": null,
  "n": 0, "F": null, "runStatus": "STOPPED", "runPort": null,
  "templateId": 1,
  "templateItems": [ { "id": 11, "dimensionName": "功能完整度", "weight": 30 } ],
  "runCommand": "java -jar target/…", "runnable": true, "builtin": true
} ] }
```

### 3.2 GET /api/projects/{id}/readme（登录）

获取提交物 README 全文（Markdown 原文）。查找顺序：`README.md` → `readme.md` → `README.rst` → `README.txt` → `README`，大小 ≤256KB。

**可见性**：TEACHER 任意状态可读；STUDENT 仅提交物处于 `SCORING`/`FINISHED` 可读（否则 403「提交物尚未进入评分阶段，不可访问」）。

**成功 200**：`data` 为 README 字符串（`ApiResponse<String>`）。

```json
{ "code": 0, "message": "success", "data": "# 项目标题\n\nREADME 正文（Markdown 原文）…" }
```

**错误**：`404` 提交物不存在 / 没有 README（「该项目没有 README」）；`403` 学生访问未进入评分阶段的提交物。

### 3.3 POST /api/projects/{id}/run（登录）

启动运行环境（Docker 容器）。教师任意提交物；学生仅 `SCORING`/`FINISHED` 提交物。

**请求体**：无。**同步返回**（首次启动含镜像构建，最长约 10 分钟；镜像已缓存时秒级启动 + 健康探测）。

**成功 200**：`ProjectView`（`runStatus=RUNNING` + `runPort`）。

**错误**：`400` 不支持在线运行（未识别出启动命令）；`403` 学生访问未进入评分阶段的提交物；`500` 构建/启动失败；`503` Docker 未启动（提示 `colima start` / 启动 Docker Engine）。

### 3.4 POST /api/projects/{id}/stop（登录）

回收运行环境：容器日志留档 → 删除容器 → 释放端口；镜像保留作下次启动缓存（容器文件系统随删除清空，内置项目一次性数据自动重置）。

**请求体**：无。**成功 200**：`ProjectView`（`runStatus=STOPPED`）。

### 3.5 DELETE /api/teacher/projects/{id}（TEACHER）· DELETE /api/student/projects/{id}（STUDENT）

删除提交物及其全部关联资源。**权限规则（v1.32）**：

- 内置提交物（`builtin=true`）任何人都不可删 → `403`「内置演示项目不可删除」；
- 任务发布教师或管理员可删除该任务下任意提交物；
- 非归属人且非任务发布教师/管理员 → `403`「只能删除自己的提交物」；
- 归属学生本人：任务处于 `SCORING`/`FINISHED` 时不可删 → `409`「评分已开始，不能删除提交物」；`DRAFT`/`PUBLISHED`/`SUBMIT_CLOSED` 可删。

级联清理：运行容器（日志先留档）→ 镜像 → 本地源码 `data/projects/{id}` → 评分明细 → 评分 → 维度快照 → 提交物记录。Docker 不可用时容器/镜像清理静默跳过，不阻断删除。

**请求体**：无。**成功 200**：`data` 为 null。**错误**：`403` / `409` / `404` 同上。

### 3.6 GET /api/projects/{id}/run/**（公开*）

反向代理到沙箱实例。**浏览器新窗口直访**（无 token 也可；被测项目有自己的登录）。

- 仅 RUNNING 时转发到 `127.0.0.1:{runPort}/**`；未运行返回 `409`；
- 透传 HTTP 请求/响应；**WebSocket 本期不支持**。

### 3.7 GET /api/templates（登录）

评分模板列表（含维度与默认权重）。

**响应 `data`**：`[{id, name, items: [{id, dimensionName, weight}]}]`

```json
{ "code": 0, "message": "success", "data": [ {
  "id": 1, "name": "通用Web",
  "items": [ { "id": 101, "dimensionName": "功能完整度", "weight": 30 },
              { "id": 102, "dimensionName": "界面与交互", "weight": 20 } ]
} ] }
```

---

## 4. 评分

### 4.1 POST /api/scores（登录）

提交/更新维度打分（教师与学生均可，**计入 F**）。仅限 `SCORING` 提交物（`SUBMITTED` / `FINISHED` 返回 409）；同一用户对同一提交物唯一，重复提交 = 更新。

**v1.32 规则**：
- **禁止自评**：当前用户是提交物归属人（`publisher_id`）时返回 `403「不能给自己的项目打分」`；
- **评分冻结只由任务触发**：到达任务 `scoringDeadline` 或教师 `close-scoring` 时任务与提交物一起转 `FINISHED`；**学生评完全部应评评委不会提前冻结**（提交评分后仍为 `SCORING`）；
- **缺评扣分**：冻结时仍有未评的应评评委（全部 STUDENT，排除归属人），按已收到评分算 F，未评分的应评评委该项目 u 记 0 分（在「我的得分」与全员排名体现）；教师未评不扣分。

**请求体**

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| projectId | long | 是 | 提交物 id |
| items | array | 是 | 覆盖提交物全部维度快照 |

```json
{ "projectId": 1, "items": [ { "projectTemplateItemId": 11, "value": 90 } ] }
```

**成功 200**

```json
{ "code": 0, "message": "success",
  "data": { "projectId": 1, "userId": 2, "userName": "student01",
            "totalScore": 90.0, "items": [ { "dimensionName": "功能完整度", "value": 90 } ],
            "updatedAt": "2026-11-03T12:00:00" } }
```

**错误**：`403` 自评；`409` 提交物非「评分中」不可打分（message 形如「当前项目「已提交待评分」，不可打分」）；`400` 维度未覆盖/分值 0~100 越界；`404` 提交物不存在。

### 4.2 GET /api/projects/{projectId}/scores（TEACHER）

提交物评分明细（项目结果页）：所有评委 + 加权总分 + 各维度分。

**响应 `data`**：`ScoreView[]`（同 4.1 的 data 元素）。

### 4.3 GET /api/projects/{projectId}/my-score（登录）

我在此提交物的评分行（打分表单预填用）。未打分返回 `data: null`。

**响应 `data`**：

| 字段 | 类型 | 说明 |
|---|---|---|
| projectId / title / status | - | 提交物信息 |
| myTotal | double? | 我的加权总分（未打 null） |
| items | array? | `{dimensionName, value}` |
| F | double? | 提交物最终成绩（非 FINISHED 为 null） |
| u | double? | 我的准确度（仅 FINISHED 可算） |

---

## 5. 用户与排名

### 5.1 GET /api/users/me/score（登录）

我的得分页：全部历史评分行 + 累计概览。

**响应 `data`**：

| 字段 | 类型 | 说明 |
|---|---|---|
| rows | array | `UserProjectRow[]`（同 4.3 的 data 元素） |
| summary | object | `{count: 已结束提交物数, accuracy: 累计准确度(null=暂无)}` |

### 5.2 GET /api/users/ranking（TEACHER）

全员累计准确度排名（用户 403）。按 accuracy 降序，并列时参与项目多者靠前。

**响应 `data`**：`[{id, name, count, accuracy}]`

```json
{ "code": 0, "message": "success", "data": [
  { "id": 2, "name": "student01", "count": 1, "accuracy": 95.0 }
] }
```

### 5.3 GET /api/teacher/accounts（管理员）

教师账号列表，**仅管理员可用**（v1.26；普通教师返回 403 "只有管理员可以管理教师账号"）。**响应 `data`**：`[{id, username, name, role, createdAt}]`（不含密码）。

### 5.4 POST /api/teacher/accounts（管理员）

创建教师账号，**仅管理员可用**（v1.26；普通教师返回 403，越权创建不会生效）。教师账号由管理员开设，普通教师只管理学生。

**请求体**：同 1.2 注册体（username ≤20 唯一、password 4~20，展示名默认等于账号）。

```json
{ "username": "admin2", "password": "123456" }
```

**成功 200**：`{id, username, name, role: "TEACHER", createdAt}`。

**错误**：`409` 账号已存在；`400` 校验不通过。

---

## 6. 校验规则汇总（前后端一致）

| 项 | 规则 |
|---|---|
| username | ≤20 字符、唯一（注册/建教师时校验） |
| password | 4~20 字符 |
| 任务标题 / 任务要求 | 1~128 字符 / 1~2000 字符 |
| 任务时间 | 三者必填且均晚于当前时间；`scoringStart >= submitDeadline`；`scoringDeadline > scoringStart`；`visibleAt <= submitDeadline` |
| 任务改期 | 有提交只能延长；评分中只能延长 `scoringDeadline`；已结束不可改期（须重开）；每次变更写审计 |
| 最大提交数 | 1~10，默认 1 |
| 任务提交 | 仅已发布任务；超提交截止 409（`allowLate` 且未到评分截止可迟交）；超 `maxSubmissions` 409；模板由任务决定 |
| 维度分值 | 整数 0~100，覆盖提交物全部维度快照 |
| 打分资格 | 仅 `SCORING` 提交物；教师与全体学生（排除归属人）均可；禁止自评 |
| 评分冻结 | 仅到达任务 `scoringDeadline` 或教师 `close-scoring`；不再全员评完即冻结 |
| 排名 | 仅 TEACHER 可查 |
| F | 仅 FINISHED 公布（SCORING 时教师可见、已打分学生可见） |
