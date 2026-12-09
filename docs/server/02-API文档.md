# 项目评分系统 · API 接口文档

| 文档版本 | v1.6 | 编写日期 | 2026-11-03（v1.6 补全局错误码/分页/幂等章节） |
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
- 错误示例：`{ "code": 409, "message": "当前项目「评分中」，不可打分", "data": null }`。

### 0.3 数据类型

- `LocalDateTime` 序列化为 `"2026-11-05T18:00:00"`（无时区，本地时区）；
- 分值一律整数 0~100；总分/F/u 为 1 位小数（HALF_UP）。

### 0.4 全局状态码与业务错误码总表

通用状态码（HTTP 与信封 `code` 一致）：

| code | 语义 | 触发条件 |
|---|---|---|
| 0 | 成功 | — |
| 400 | 参数/业务校验失败 | 字段校验、权重合计、状态前置条件不满足（部分场景用 409 区分） |
| 401 | 未认证 | 未带 token / token 失效 / 账号密码错误 |
| 403 | 无权限 / 身份错配 | 学生访问教师接口；登录身份与账号角色不符 |
| 404 | 资源不存在 | 项目、模板等 id 无效；未知路径 |
| 405 | 方法不支持 | 非 REST 方法命中已知路径 |
| 409 | 状态冲突 | 重复注册、项目状态机不允许的操作 |
| 500 | 服务端内部错误 | 沙箱启动失败、模板数据损坏等不可预期异常 |
| 429 | 限流（规划） | 网关限流触发，见《06-高并发演进方案》P0-4 |
| 503 | 服务降级（规划） | 熔断/维护窗口 |

高频业务错误码（按接口，全量以代码 `BusinessException` 为准）：

| 接口 | code | message（节选） |
|---|---|---|
| login | 401 | 账号或密码错误 |
| login | 403 | 该账号是教师/学生账号，请选择「…」身份登录 |
| register | 409 | 账号已存在，请更换账号 |
| import | 400 | 权重合计必须等于 100%（当前 N%）；Git 仓库克隆失败：…；无法识别项目技术栈… |
| review | 400 | 评分模板不存在；权重需在 0~100 之间 |
| delete | 403 | 只能删除自己上传的项目；内置演示项目不可删除 |
| audit/approve/reject | 409 | 仅「待审核」项目可操作 |
| reject | 400 | 驳回原因不能为空 |
| resubmit | 403 | 只能重新提交自己的项目 |
| open | 409 | 仅「待评分/已结束」项目可开启评分 |
| open | 400 | 登录身份仅支持 TEACHER（教师）或 STUDENT（学生） |
| scores | 400 | 维度 id 与分值不能为空；维度「X」不在该项目维度快照中 |
| scores | 409 | 当前项目「评分中/待评分…」，不可打分 |
| run | 403 | 项目未发布，不可运行 |
| run | 500 | 项目未配置启动命令；沙箱启动失败：… |

> 前端/移动端处理约定：**优先透传 `message` 展示**，不本地覆盖文案（401 例外：自动清登录态回登录页）。

### 0.5 分页规范

**现状**：列表接口（`GET /api/projects`、`GET /api/users/ranking`、`GET /api/teacher/accounts`）为全量返回，无分页——项目/账号规模小（课程场景）时可行。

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
| `POST /api/projects/{id}/open` / `close` / `run` / `stop` | 状态机幂等 | 非法状态返回 409，重复调用同一合法操作结果一致 |
| `POST /api/teacher/projects/import` | **非幂等**（现状） | 重复导入产生重复项目；规划：任务 ID 去重（P1-6） |
| `POST /api/teacher/accounts` | 非幂等 | 重复创建撞 `username` 唯一约束返回 409（可安全重试） |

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

**错误**：`401` 账号不存在/密码错误；`400` 密码校验不通过或 role 取值非法；`403` 身份与账号不匹配（如教师账号选了“学生”身份）。

### 1.2 POST /api/auth/register（公开）

学生自助注册（登录页“学生”身份下可见“立即注册”），**注册即登录**（直接返回 token）；教师账号只能由教师端创建。

**请求体**

| 字段 | 类型 | 必填 | 校验 |
|---|---|---|---|
| username | string | 是 | ≤20 字符、唯一 |
| password | string | 是 | 4~20 字符 |
| name | string | 是 | 展示名，≤50 字符 |

```json
{ "username": "student01", "password": "1234", "name": "学生一" }
```

**成功 200**：同 1.1 的 `data`（role 为 `STUDENT`）。

**错误**：`400` 用户名已存在 / 校验不通过。

---

## 2. 项目

### 2.1 GET /api/projects（登录）

项目列表。**可见性（v1.22 调整）**：教师/管理员见全部项目；学生见已发布项目（`PENDING/SCORING/FINISHED`）**+ 自己提交的项目**（`AWAITING_REVIEW/REJECTED`，其他学生不可见）。**F 可见性**：`FINISHED` 全员公布并冻结；`SCORING` 时 TEACHER 始终可见、STUDENT 仅本人已提交该项目评分后可见（未提交为 null，防照抄）；`PENDING` 为 null。教师额外返回评测分/启动命令/截止时间。

**响应 `data`：`Project[]`**

| 字段 | 类型 | 说明 |
|---|---|---|
| id | long | 项目 id |
| title / description / repoUrl | string | 标题 / 描述 / Git 地址（内置为 `builtin://library-system`） |
| demoUrl | string? | 演示材料链接（视频/截图页/发布页）；不可运行项目（移动端/桌面/游戏源码等）的核心评分证据 |
| status | string | `IMPORTED/IN_REVIEW/AWAITING_REVIEW/REJECTED/PENDING/SCORING/FINISHED`（后两者 v1.22 新增） |
| publisherName | string | 归属人展示名（添加项目的教师或提交项目的学生） |
| publisherId | long | 归属人用户 id（v1.22，前端据此判断删除/重新提交权限） |
| reviewerName | string? | 审核人展示名（学生项目被审核后；v1.22） |
| createdAt / closedAt | datetime? | 创建 / 关闭评分时间（可空） |
| scoringDeadline | datetime? | 评分截止时间（SCORING 时有值） |
| n | long | 评分人数 |
| F | double? | 最终成绩（实时计算，不落库）：FINISHED 全员可见；SCORING 下 TEACHER 可见、USER 需本人已打分；PENDING 为 null |
| runStatus | string | `NOT_STARTED/STARTING/RUNNING/STOPPED/FAILED` |
| runPort | int? | 沙箱端口（RUNNING 时有值） |
| templateId | long? | 所选模板 id |
| templateItems | array | 项目维度快照：`{id, dimensionName, weight}` |
| reviewScore / reviewNote / runCommand | mixed? | **仅教师可见**；用户端为 null |
| builtin | boolean | 是否内置项目 |
| runnable | boolean | 是否支持在线运行：`builtin` 或 `runCommand` 非空（识别出可监听端口的启动命令）。移动端/桌面/游戏源码等不可运行项目为 false，前端隐藏「运行测试」并展示 README + 演示链接 + 接口测试面板 |

```json
{ "code": 0, "message": "success", "data": [ {
  "id": 1, "title": "交互式图书管理系统（内置测试项目）", "description": "…",
  "repoUrl": "builtin://library-system", "status": "SCORING",
  "publisherName": "lht", "createdAt": "2026-11-03T10:00:00",
  "scoringDeadline": "2026-11-05T18:00:00", "closedAt": null,
  "n": 0, "F": null, "runStatus": "STOPPED", "runPort": null,
  "templateId": 1,
  "templateItems": [ { "id": 11, "dimensionName": "功能完整度", "weight": 30 } ],
  "reviewScore": 92.0, "reviewNote": null, "runCommand": "java -jar target/…", "builtin": true, "runnable": true
} ] }
```

### 2.2 POST /api/teacher/projects/import（TEACHER）

添加 Git 项目：clone 源码 → 识别技术栈 → 生成维度快照 → 入库（status=IMPORTED）。

**请求体**

| 字段 | 类型 | 必填 | 校验 |
|---|---|---|---|
| repoUrl | string | 是 | Git 地址，全局唯一 |
| title | string | 否 | 项目标题；留空自动取仓库地址末段（去 `.git`） |
| description | string | 否 | 项目描述；留空自动读仓库 README 首段 |
| demoUrl | string? | 否 | 演示材料链接（视频/截图页/发布页），须 `http(s)://` 开头，≤500 字符 |
| templateId | long | 是 | 评分模板 id（见 2.5） |
| weights | array? | 否 | 权重微调；缺省用模板默认 |

`weights[].templateItemId`（long，模板维度 id）+ `weights[].weight`（int）；非空时必须覆盖**全部**维度且合计 = 100。

```json
{
  "repoUrl": "https://github.com/xxx/library.git",
  "title": "XX 图书管理",
  "description": "…",
  "templateId": 1,
  "weights": [ { "templateItemId": 101, "weight": 35 }, { "templateItemId": 102, "weight": 20 } ]
}
```

**成功 200**：`Project`（status=IMPORTED）。识别出可运行技术栈时 `runCommand` 非空、`runnable=true`；**未识别出（移动端/桌面/游戏源码等）不报错**，`runCommand=null`、`runnable=false`，建议补充 `demoUrl` 演示材料。

**错误**：`400` clone 失败 / **仓库为空（无任何提交或文件）** / 权重合计 ≠ 100 / 仓库地址重复；`409` 校验不通过。

### 2.2.1 PATCH /api/teacher/projects/{id}（TEACHER）

编辑项目元信息（标题 / 描述 / 演示链接），全类型项目均可随时修改。

**请求体**（三字段均可选，至少传一个）

| 字段 | 类型 | 必填 | 校验 |
|---|---|---|---|
| title | string | 否 | 非空时 1~128 字符 |
| description | string? | 否 | ≤2000 字符，可置空 |
| demoUrl | string? | 否 | 非空时须 `http(s)://` 开头且 ≤500 字符，可置空 |

**成功 200**：`Project`（更新后的元信息）。

**错误**：`400` 参数校验失败；`404` 项目不存在。

### 2.2.2 GET /api/projects/{id}/readme（登录）

获取项目 README 全文（Markdown 原文），供前端渲染。查找顺序：`README.md` → `readme.md` → `README.rst` → `README.txt` → `README`，大小 ≤256KB。

**可见性**：TEACHER 任意状态可读；STUDENT 仅已发布（SCORING/FINISHED）项目可读。

**成功 200**：

```json
{ "code": 0, "message": "success", "data": { "content": "# 项目标题\n\nREADME 正文（Markdown 原文）…" } }
```

**错误**：`404` 项目不存在 / 未发布（学生）/ 项目没有 README（message：`该项目没有 README`）。

### 2.3 POST /api/teacher/projects/{id}/review（TEACHER）

教师内部评测：按项目维度快照打分，≥60 发布（PENDING），<60 驳回（回 IMPORTED，可重评）。评测分**仅教师可见、不计入 F**。

**请求体**

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| items | array | 是 | 覆盖全部维度快照 |
| note | string? | 否 | 评测意见（驳回时建议填） |

`items[].projectTemplateItemId`（long）+ `items[].value`（int 0~100）。

```json
{ "items": [ { "projectTemplateItemId": 11, "value": 95 } ], "note": "功能完整，通过" }
```

**成功 200**：`Project`（status=PENDING 或 IMPORTED）。

**错误**：`409` 仅「已导入/评测中」可评测；`400` 维度未覆盖/分值越界。

### 2.2.2 POST /api/student/projects/import（STUDENT，v1.22 / v1.27 变更）

学生提交自己的 Git 项目：与教师导入同流程（clone → 识别 → 维度快照），`publisher` = 当前学生。**v1.27 变更**：clone 成功后 `status=SCORING`，**立即进入评分列表、其他同学可立刻打分**；`scoringDeadline = now + app.scoring.default-duration-hours`（默认 168h，教师可后续修改）。审核动作从评分主链路解耦，不再阻断。请求体与 [2.2](#22-post-apiteacherprojectsimportteacher) 相同（repoUrl / title / description / demoUrl / templateId / weights）。

**成功 200**：`Project`（status=SCORING，含 scoringDeadline）。**错误**：`400` 权重/克隆失败；`404` 模板不存在。

### 2.3.1 POST /api/projects/{id}/audit-score（TEACHER，v1.22）

对待审核项目逐维度打分（参考分，**不阻断发布、不计 F**）。请求体同 2.3 的 `{items, note}`。**前置**：项目状态须为 `AWAITING_REVIEW`。**成功 200**：`Project`（status 不变，reviewScore/reviewNote 落库）。

### 2.3.2 POST /api/projects/{id}/approve（TEACHER，v1.22）

审核通过：`AWAITING_REVIEW` → `PENDING`，进入正式评分列表。记录审核人为 `reviewer`。**前置**：仅 `AWAITING_REVIEW`。**成功 200**：`Project`（status=PENDING）。**错误**：`409` 状态不允许。

### 2.3.3 POST /api/projects/{id}/reject（TEACHER，v1.22）

审核驳回：`AWAITING_REVIEW` → `REJECTED`，须填原因。**请求体**：`{ "reason": string(必填, ≤500) }`。**成功 200**：`Project`（status=REJECTED，reviewNote=原因）。

### 2.3.4 POST /api/student/projects/{id}/resubmit（STUDENT，v1.22）

学生重新提交被驳回的项目：`REJECTED` → `AWAITING_REVIEW`，清空审核人与驳回原因。**前置**：仅 `REJECTED`，且当前用户是归属人。**成功 200**：`Project`（status=AWAITING_REVIEW）。**错误**：`403` 非归属人；`409` 状态不允许。

### 2.4 POST /api/projects/{id}/open（TEACHER）

开启评分（`PENDING` 或 `FINISHED` → `SCORING`）。**截止方式二选一**：`deadline` 非空 = 限时（到期自动结束，F 冻结公布）；`deadline` 为 null / 缺省 = 不限时（持续评分，手动关闭才结束）。

**请求体**

| 字段 | 类型 | 必填 | 校验 |
|---|---|---|---|
| deadline | datetime? | 否 | 非空时须晚于当前时间；缺省/null = 不限时 |

```json
{ "deadline": "2026-11-05T18:00:00" }   // 限时
{ }                                      // 不限时（或 {"deadline": null}）
```

**成功 200**：`Project`（status=SCORING；scoringDeadline 为 null 表示不限时；closedAt 清空）。

**错误**：`400` 截止时间非空但不晚于当前；`409` 仅「待评分/已结束」可开启。

### 2.5 POST /api/projects/{id}/close（TEACHER）

关闭评分（`SCORING` → `FINISHED`）：F 冻结并公布，重新计算各评委准确度 u。

**请求体**：无。

**成功 200**：`Project`（status=FINISHED、closedAt 落库）。

**错误**：`409` 仅「评分中」可关闭。

### 2.6 POST /api/projects/{id}/run（登录）

启动运行环境（Docker 容器）。教师任意项目；学生仅已发布（PENDING/SCORING/FINISHED）。

**请求体**：无。**同步返回**（首次启动含镜像构建，最长约 10 分钟；镜像已缓存时秒级启动 + 健康探测）。

**成功 200**：`Project`（runStatus=RUNNING + runPort）。

**错误**：`400` 该项目不支持在线运行（移动端/桌面应用等，message 提示改用 README 与演示材料评分）；`403` 用户访问未发布项目；`500` 构建/启动失败（看运行日志）；`503` Docker 未启动（提示 `colima start` / 启动 Docker Engine）。

### 2.7 POST /api/projects/{id}/stop（登录）

回收运行环境：容器日志留档 → 删除容器 → 释放端口；镜像保留作下次启动缓存（容器文件系统随删除清空，内置项目一次性数据自动重置）。

**请求体**：无。

**成功 200**：`Project`（runStatus=STOPPED）。

### 2.7.1 DELETE /api/teacher/projects/{id}（TEACHER）· DELETE /api/student/projects/{id}（STUDENT）

删除项目及其全部关联资源。**权限红线（v1.22）**：仅**归属人本人**或**管理员**可删；教师也**只能删自己上传的**，不能动其他教师/学生的项目；学生只能删自己提交的；内置演示项目任何人都不可删。越权一律 **403**。

级联清理：运行容器（日志先留档）→ 镜像 → 本地源码 `data/projects/{id}` → 评分明细 → 评分 → 维度快照 → 项目记录。Docker 不可用时容器/镜像清理静默跳过，不阻断删除。

**请求体**：无。**成功 200**：`data` 为 null。**错误**：`403` 非归属人且非管理员 / 内置项目；`404` 项目不存在。

### 2.8 GET /api/projects/{id}/run/**（公开*）

反向代理到沙箱实例。**浏览器新窗口直访**（无 token 也可；被测项目有自己的登录）。

- 仅 RUNNING 时转发到 `127.0.0.1:{runPort}/**`；未运行返回 `409`；
- 透传 HTTP 请求/响应；**WebSocket 本期不支持**。

### 2.9 GET /api/templates（登录）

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

## 3. 评分

### 3.1 POST /api/scores（登录）

提交/更新维度打分（教师与学生均可，**计入 F**）。仅限 SCORING 项目；同一用户对同一项目唯一，重复提交 = 更新。

**v1.27 规则**：
- **禁止自评**：当前用户是项目归属人（`publisher_id`）时返回 `403「不能给自己的项目打分」`；
- **全员评完自动冻结**：本次提交后若全体应评评委（全部 STUDENT，排除归属人）均已评分，项目立即转 `FINISHED`、F 冻结公布（响应仍返回本次 Score，项目状态可在下一次列表/详情看到）；
- **缺评扣分**：截止到期仍有未评评委时，按已收到评分算 F 冻结，未评分的应评评委该项目 u 记 0 分（在「我的得分」与全员排名体现）。

**请求体**

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| projectId | long | 是 | 项目 id |
| items | array | 是 | 覆盖项目全部维度快照 |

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

**错误**：`403` 自评（当前用户 = 归属人，v1.27）；`409` 项目非「评分中」不可打分；`400` 维度未覆盖/分值 0~100 越界；`404` 项目不存在。

### 3.2 GET /api/projects/{projectId}/scores（TEACHER）

项目评分明细（项目结果页）：所有评委 + 加权总分 + 各维度分。

**响应 `data`**：`ScoreView[]`（同 3.1 的 data 元素）。

### 3.3 GET /api/projects/{projectId}/my-score（登录）

我在此项目的评分行（打分表单预填用）。未打分返回 `data: null`。

**响应 `data`**：

| 字段 | 类型 | 说明 |
|---|---|---|
| projectId / title / status | - | 项目信息 |
| myTotal | double? | 我的加权总分（未打 null） |
| items | array? | `{dimensionName, value}` |
| F | double? | 项目最终成绩（非 FINISHED 为 null） |
| u | double? | 我的准确度（仅 FINISHED 可算） |

---

## 4. 用户与排名

### 4.1 GET /api/users/me/score（登录）

我的得分页：全部历史评分行 + 累计概览。

**响应 `data`**：

| 字段 | 类型 | 说明 |
|---|---|---|
| rows | array | `UserProjectRow[]`（同 3.3 的 data 元素） |
| summary | object | `{count: 已结束项目数, accuracy: 累计准确度(null=暂无)}` |

### 4.2 GET /api/users/ranking（TEACHER）

全员累计准确度排名（用户 403）。按 accuracy 降序，并列时参与项目多者靠前。

**响应 `data`**：`[{id, name, count, accuracy}]`

```json
{ "code": 0, "message": "success", "data": [
  { "id": 2, "name": "student01", "count": 1, "accuracy": 95.0 }
] }
```

### 4.3 GET /api/teacher/accounts（管理员）

教师账号列表，**仅管理员可用**（v1.26；普通教师返回 403 "只有管理员可以管理教师账号"）。**响应 `data`**：`[{id, username, name, role, createdAt}]`（不含密码）。

### 4.4 POST /api/teacher/accounts（管理员）

创建教师账号，**仅管理员可用**（v1.26；普通教师返回 403，越权创建不会生效）。教师账号由管理员开设，普通教师只管理学生。

**请求体**：同 1.2 注册体（username ≤20 唯一、password 4~20、name）。

```json
{ "username": "admin2", "password": "123456", "name": "教师二" }
```

**成功 200**：`{id, username, name, role: "TEACHER", createdAt}`。

**错误**：`400` 用户名已存在 / 校验不通过。

---

## 5. 校验规则汇总（前后端一致）

| 项 | 规则 |
|---|---|
| username | ≤20 字符、唯一（注册/建教师时校验） |
| password | 4~20 字符 |
| 维度分值 | 整数 0~100 |
| 权重 | 覆盖全部维度且合计 = 100% |
| 评测分 | ≥60 发布 / <60 驳回 |
| 打分资格 | 仅 SCORING 项目；教师与用户均可 |
| 开启评分 | 须设未来截止时间；PENDING/FINISHED 可开启 |
| 排名 | 仅 TEACHER 可查 |
| F | 仅 FINISHED 公布 |
