# 项目评分系统 API 接口文档

> 封面
>
> 接口文档名称：项目评分系统 API 接口文档
>
> 接口版本号：v1.0.0
>
> 版权说明：© 2026 项目评分系统开发组。未经书面许可，任何单位和个人不得复制、分发或用于商业用途。

---

## 文档信息

| 项目 | 内容 |
|---|---|
| 标题 | 项目评分系统 API 接口文档 |
| 创建时间 | 2026-11-03 |
| 打印时间 | 按打印时填写 |
| 文件名 | 项目评分系统API接口文档_v1.0.docx |
| 存放目录 | server/docs/ |
| 所有者 | lht（项目负责人） |
| 作用 | 前端（Vue）/移动端（鸿蒙）/后续对接方调用后端全部接口的唯一技术依据 |

> 版权声明：本文档版权归项目评分系统开发组所有。未经许可不得复制、分发或用于商业用途。

## 版本历史

| 版本号 | 日期 | 修改者 | 描述 |
|---|---|---|---|
| v1.0.0 | 2026-11-03 | lht | 初版：收录全部 19 个接口；开启评分支持「限时 / 不限时」二选一 |

## 目录

[TOC]

---

# 1. 编写目的

本文档为项目评分系统后端全部接口的对接规范，供 Web 前端、鸿蒙移动端及后续对接方使用。内容包括：接口路径、鉴权方式、请求/响应字段、错误码、调用案例，以及对接准备与上线注意事项。建议与《需求文档》《数据库设计》配合阅读。

# 2. 对接准备事项

## 2.1 测试联调

- 后端本地运行端口 **8180**；前端 Vite 开发代理 `/api` → `http://localhost:8180`；
- 初始教师账号 **lht / 123456**；学生通过注册接口自助注册即登录；
- 调试数据查看：后端启动后访问 `http://localhost:8180/h2-console`（JDBC URL `jdbc:h2:file:./data/scoring`，用户 `sa`，密码空）；
- 内置图书系统项目（`builtin://library-system`）可直接跑通「运行沙箱 → 打分 → 关闭评分」全流程，无需外部 Git 仓库。

## 2.2 上线

- 部署方案见《03-部署与公网发布.md》（`docs/` 根目录；轻量云服务器 + Nginx 反代）；
- 生产环境必须：启用 HTTPS、通过环境变量注入 JWT 密钥（`APP_JWT_SECRET`）、修改默认密码、安全组最小放行。

# 3. 使用协议与规范

- 传输协议：HTTP/1.1，请求/响应体均为 JSON（UTF-8），RESTful 风格；
- 鉴权方式：除标注「公开」外，请求头携带 `Authorization: Bearer <token>`；
- 统一响应包裹：`{"code": 0, "message": "success", "data": {...}}`；
- 错误码约定：`400` 参数错误、`401` 未认证、`403` 无权限、`404` 不存在、`409` 状态冲突、`500` 服务端异常。

# 4. 报文规范

## 4.1 请求报文规范

- `Content-Type: application/json; charset=UTF-8`；
- 时间字段格式：`yyyy-MM-ddTHH:mm:ss`（如 `2026-11-05T18:00:00`）；
- 数值、布尔按 JSON 原生类型传递；空值用 `null`（勿传空字符串代替）。

## 4.2 响应报文规范

- 全部接口返回统一包裹 `{code, message, data}`；
- `data` 为业务数据对象/数组；无业务数据时返回 `null`；
- 列表接口当前为全量返回，不分页。

# 5. 接口描述

## 5.1 报文规范

### 5.1.1 请求报文

同第 4.1 节：JSON 请求体 + 公共报文头；GET 类接口无请求体。

### 5.1.2 响应报文

同第 4.2 节：统一包裹；各接口响应字段见第 6 章业务接口。

### 5.1.3 公共报文头

| 报文头 | 必填 | 说明 |
|---|---|---|
| Content-Type | 是（有请求体时） | `application/json; charset=UTF-8` |
| Authorization | 是（除公开接口） | `Bearer <JWT token>`，24h 有效 |

### 5.1.4 接口码说明

| 接口码 | 接口 | 类型 |
|---|---|---|
| AUTH-001 | POST /api/login | 业务接口（公开） |
| AUTH-002 | POST /api/auth/register | 业务接口（公开） |
| PROJ-001 | GET /api/projects | 查询接口 |
| PROJ-002 | POST /api/teacher/projects/import | 业务接口 |
| PROJ-003 | POST /api/teacher/projects/{id}/review | 业务接口 |
| PROJ-004 | POST /api/projects/{id}/open | 业务接口 |
| PROJ-005 | POST /api/projects/{id}/close | 业务接口 |
| PROJ-006 | POST /api/projects/{id}/run | 业务接口 |
| PROJ-007 | POST /api/projects/{id}/stop | 业务接口 |
| PROJ-008 | GET /api/projects/{id}/run/** | 查询接口（公开） |
| PROJ-009 | GET /api/templates | 查询接口 |
| SCORE-001 | POST /api/scores | 业务接口（v1.27：禁止自评 403；全员评完自动冻结；缺评到期 u=0） |
| SCORE-002 | GET /api/projects/{projectId}/scores | 查询接口 |
| SCORE-003 | GET /api/projects/{projectId}/my-score | 查询接口 |
| USER-001 | GET /api/users/me/score | 查询接口 |
| USER-002 | GET /api/users/ranking | 查询接口 |
| USER-003 | GET /api/teacher/accounts | 查询接口 |
| USER-004 | POST /api/teacher/accounts | 业务接口 |

### 5.1.5 业务接口（写操作类）

AUTH-001、AUTH-002、PROJ-002、PROJ-003、PROJ-004、PROJ-005、PROJ-006、PROJ-007、SCORE-001、USER-004。均为 POST，包含状态变更或数据写入，调用后需刷新本地缓存（前端 10s 轮询同步）。

### 5.1.6 查询接口（读操作类）

PROJ-001、PROJ-008、PROJ-009、SCORE-002、SCORE-003、USER-001、USER-002、USER-003。只读不产生副作用，可安全轮询。

## 5.2 加解密规范

### 5.2.1 原则

本系统**不做业务报文加解密**，传输安全依赖 HTTPS（生产环境强制）；本地开发（HTTP）仅限内网联调。

### 5.2.2 令牌信息

- 令牌类型：JWT（HS512 签名）；
- 有效期：24 小时，过期后需重新登录；
- 传递方式：`Authorization: Bearer <token>`。

### 5.2.3 加密规范

- 服务端使用密钥（`APP_JWT_SECRET`）对 token 签名，密钥仅存服务端；
- 请求体明文传输（HTTPS 保护），无二次加密字段。

### 5.2.4 解密规范

- 服务端验签并解析 token 得到用户 id、角色；
- 客户端不解析 token 内容，仅原样回传；收到 401 即引导重新登录。

# 6. 业务接口

## 6.1 AUTH-001 用户登录

- 说明：账号密码登录，签发 JWT；初始教师 lht/123456。
- 使用方式：POST `/api/login`（公开）
- 请求字段：

| 字段 | 类型 | 必填 | 校验 |
|---|---|---|---|
| username | string | 是 | ≤20 字符 |
| password | string | 是 | 4~20 字符 |

- 响应字段：`token`（string，JWT）、`user`（id/username/name/role）。
- 案例：

```json
请求：{"username":"lht","password":"123456"}
响应：{"code":0,"message":"success","data":{"token":"eyJhbGciOiJIUzUxMiJ9...","user":{"id":1,"username":"lht","name":"教师","role":"TEACHER"}}}
错误：{"code":400,"message":"账号或密码错误","data":null}
```

## 6.2 AUTH-002 用户注册

- 说明：用户自助注册，注册即登录（返回 token）。
- 使用方式：POST `/api/auth/register`（公开）
- 请求字段：

| 字段 | 类型 | 必填 | 校验 |
|---|---|---|---|
| username | string | 是 | ≤20 字符、唯一 |
| password | string | 是 | 4~20 字符 |
| name | string | 是 | ≤50 字符 |

- 响应字段：同 AUTH-001（role 为 `STUDENT`）。
- 案例：

```json
请求：{"username":"student01","password":"1234","name":"学生一"}
响应：{"code":0,"message":"success","data":{"token":"...","user":{"id":2,"username":"student01","name":"学生一","role":"STUDENT"}}}
错误：{"code":400,"message":"用户名已存在","data":null}
```

## 6.3 PROJ-001 项目列表

- 说明：项目列表；**F 仅 FINISHED 公布**，其余状态为 null；教师多返回评测分/启动命令/截止时间。
- 使用方式：GET `/api/projects`
- 请求字段：无。
- 响应字段（数组元素）：`id`、`title`、`description`、`repoUrl`、`status`（IMPORTED/IN_REVIEW/PENDING/SCORING/FINISHED）、`publisherName`、`createdAt`、`closedAt?`、`scoringDeadline?`（null=不限时）、`n`（评分人数）、`F?`、`runStatus`、`runPort?`、`templateId?`、`templateItems[]`（维度快照）、`reviewScore?/reviewNote?/runCommand?`（仅教师）、`builtin`。
- 案例：

```json
响应：{"code":0,"message":"success","data":[{"id":1,"title":"交互式图书管理系统（内置测试项目）","status":"SCORING","scoringDeadline":null,"n":0,"F":null,"builtin":true}]}
```

## 6.4 PROJ-002 添加 Git 项目

- 说明：clone 源码 → 识别技术栈 → 生成维度快照 → 入库（IMPORTED）。
- 使用方式：POST `/api/teacher/projects/import`（TEACHER）
- 请求字段：

| 字段 | 类型 | 必填 | 校验 |
|---|---|---|---|
| repoUrl | string | 是 | Git 地址，全局唯一 |
| title | string | 否 | 项目标题；留空自动取仓库地址末段（去 `.git`） |
| description | string | 否 | 项目描述；留空自动读仓库 README 首段 |
| templateId | long | 是 | 评分模板 id |
| weights | array? | 否 | 覆盖全部维度且合计 100 |

- 响应字段：Project（status=IMPORTED）。
- 案例：

```json
请求：{"repoUrl":"https://github.com/xxx/library.git","title":"XX 图书管理","description":"…","templateId":1}
响应：{"code":0,"message":"success","data":{"id":2,"title":"XX 图书管理","status":"IMPORTED","runCommand":"java -jar target/app.jar --server.port={port}"}}
错误：{"code":400,"message":"仓库地址已存在","data":null}
```

## 6.5 PROJ-003 内部评测

- 说明：教师按维度快照评测打分；≥60 发布（PENDING），<60 驳回（回 IMPORTED 可重评）；评测分仅教师可见、不计入 F。
- 使用方式：POST `/api/teacher/projects/{id}/review`（TEACHER）
- 请求字段：

| 字段 | 类型 | 必填 | 校验 |
|---|---|---|---|
| items | array | 是 | 覆盖全部维度快照，`{projectTemplateItemId, value 0~100}` |
| note | string? | 否 | 评测意见/驳回原因 |

- 响应字段：Project（status=PENDING 或 IMPORTED）。
- 案例：

```json
请求：{"items":[{"projectTemplateItemId":11,"value":95}],"note":"功能完整，通过"}
响应：{"code":0,"message":"success","data":{"id":1,"status":"PENDING"}}
```

## 6.6 PROJ-004 开启评分

- 说明：开启评分（PENDING 或 FINISHED → SCORING）。**截止方式二选一**：deadline 非空=限时（到期自动结束、F 冻结公布）；deadline 为 null 或缺省=不限时（持续评分，手动关闭才结束）。
- 使用方式：POST `/api/projects/{id}/open`（TEACHER）
- 请求字段：

| 字段 | 类型 | 必填 | 校验 |
|---|---|---|---|
| deadline | datetime? | 否 | 非空时须晚于当前时间；缺省/null=不限时 |

- 响应字段：Project（status=SCORING；scoringDeadline=null 表示不限时）。
- 案例：

```json
请求A（限时）：{"deadline":"2026-11-05T18:00:00"}
请求B（不限时）：{}
响应：{"code":0,"message":"success","data":{"id":1,"status":"SCORING","scoringDeadline":null}}
错误：{"code":400,"message":"评分截止时间必须晚于当前时间","data":null}
```

## 6.7 PROJ-005 关闭评分

- 说明：SCORING → FINISHED：F 冻结并公布，重算各评委准确度 u。
- 使用方式：POST `/api/projects/{id}/close`（TEACHER）
- 请求字段：无。
- 响应字段：Project（status=FINISHED、closedAt 落库）。
- 案例：

```json
响应：{"code":0,"message":"success","data":{"id":1,"status":"FINISHED","closedAt":"2026-11-03T16:00:00"}}
错误：{"code":409,"message":"仅「评分中」项目可关闭评分","data":null}
```

## 6.8 PROJ-006 运行沙箱

- 说明：启动沙箱；教师任意项目，学生仅已发布项目。同步等待启动（约数秒~2 分钟）。
- 使用方式：POST `/api/projects/{id}/run`（登录）
- 请求字段：无。
- 响应字段：Project（runStatus=RUNNING + runPort，或 STARTING）。
- 案例：

```json
响应：{"code":0,"message":"success","data":{"id":1,"runStatus":"RUNNING","runPort":18000}}
错误：{"code":409,"message":"项目未运行/已运行","data":null}
```

## 6.9 PROJ-007 回收沙箱

- 说明：杀进程树 + 释放端口；**内置项目额外删除一次性库**，下次启动重置初始账号。
- 使用方式：POST `/api/projects/{id}/stop`（登录）
- 请求字段：无。
- 响应字段：Project（runStatus=STOPPED）。
- 案例：

```json
响应：{"code":0,"message":"success","data":{"id":1,"runStatus":"STOPPED","runPort":null}}
```

## 6.10 PROJ-008 沙箱代理

- 说明：反向代理到沙箱实例（被测项目自带登录，可浏览器新窗口直访）。
- 使用方式：GET `/api/projects/{id}/run/**`（公开*，仅 RUNNING 转发否则 409）
- 请求字段：无（透传被测应用请求）。
- 响应字段：透传被测应用 HTTP 响应；WebSocket 本期不支持。

## 6.11 PROJ-009 模板列表

- 说明：评分模板（含维度与默认权重）。
- 使用方式：GET `/api/templates`（登录）
- 请求字段：无。
- 响应字段：`[{id, name, items: [{id, dimensionName, weight}]}]`
- 案例：

```json
响应：{"code":0,"message":"success","data":[{"id":1,"name":"通用Web","items":[{"id":101,"dimensionName":"功能完整度","weight":30}]}]}
```

## 6.12 SCORE-001 提交评分

- 说明：提交/更新维度打分（教师与用户均可，**计入 F**）；仅 SCORING 项目；一人一项目一条，重复提交=更新。
- 使用方式：POST `/api/scores`（登录）
- 请求字段：

| 字段 | 类型 | 必填 | 校验 |
|---|---|---|---|
| projectId | long | 是 | 项目 id |
| items | array | 是 | 覆盖全部维度快照，`{projectTemplateItemId, value 0~100}` |

- 响应字段：`projectId`、`userId`、`userName`、`totalScore`（加权总分）、`items[]`、`updatedAt`。
- 案例：

```json
请求：{"projectId":1,"items":[{"projectTemplateItemId":11,"value":90}]}
响应：{"code":0,"message":"success","data":{"projectId":1,"userId":2,"userName":"student01","totalScore":90.0,"updatedAt":"2026-11-03T12:00:00"}}
错误：{"code":409,"message":"当前项目「评分中」才可打分","data":null}
```

## 6.13 SCORE-002 项目评分明细

- 说明：项目结果页数据：全部评委 + 加权总分 + 各维度分。
- 使用方式：GET `/api/projects/{projectId}/scores`（TEACHER）
- 请求字段：无。
- 响应字段：ScoreView[]（同 SCORE-001 响应元素）。

## 6.14 SCORE-003 我的评分

- 说明：我在该项目的评分行（打分表单预填用）；未打分返回 data=null。
- 使用方式：GET `/api/projects/{projectId}/my-score`（登录）
- 请求字段：无。
- 响应字段：`projectId/title/status`、`myTotal?`、`items?`、`F?`（非 FINISHED 为 null）、`u?`。

## 6.15 USER-001 我的得分

- 说明：全部历史评分行 + 累计概览。
- 使用方式：GET `/api/users/me/score`（登录）
- 请求字段：无。
- 响应字段：`rows[]`（同 SCORE-003 元素）、`summary`（count、accuracy?）。

## 6.16 USER-002 全员排名

- 说明：全员累计准确度排名（仅教师）；按 accuracy 降序，并列时参与项目多者靠前。
- 使用方式：GET `/api/users/ranking`（TEACHER）
- 请求字段：无。
- 响应字段：`[{id, name, count, accuracy}]`
- 案例：

```json
响应：{"code":0,"message":"success","data":[{"id":2,"name":"student01","count":1,"accuracy":95.0}]}
错误：{"code":403,"message":"无权限访问","data":null}
```

## 6.17 USER-003 教师列表

- 说明：教师账号列表，仅管理员可用（v1.26；普通教师 403）。
- 使用方式：GET `/api/teacher/accounts`（管理员 / TEACHER）
- 请求字段：无。
- 响应字段：`[{id, username, name, role, createdAt}]`（不含密码）。

## 6.18 USER-004 创建教师

- 说明：创建教师账号，仅管理员可用（v1.26；普通教师 403）。
- 使用方式：POST `/api/teacher/accounts`（管理员 / TEACHER）
- 请求字段：同 AUTH-002（username 唯一、password 4~20、name）。
- 响应字段：`{id, username, name, role:"TEACHER", createdAt}`。
- 案例：

```json
请求：{"username":"admin2","password":"123456","name":"教师二"}
响应：{"code":0,"message":"success","data":{"id":3,"username":"admin2","name":"教师二","role":"TEACHER"}}
```

# 7. 附录

- 参考资料 1：《01-需求文档.md》（产品与验收口径）
- 参考资料 2：《03-数据库设计.md》（表结构/字段字典）
- 参考资料 3：《02-前端开发文档.md》《04-测试与构建.md》（前端对接）
- 参考资料 4：《04-测试与运维.md》（后端联调与排障）

# 8. 其他

- 接口变更流程：先更新本文档「版本历史」与对应接口章节，再修改实现并提交；涉及破坏性变更（字段删除/路径修改）必须同步所有对接方；
- 本文档与代码以 git 提交为准，接口实现以 `server/` 模块代码为最终权威。
