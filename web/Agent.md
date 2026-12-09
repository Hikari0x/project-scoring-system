# 项目评分系统 · 工作交接文档

> 本文是新会话/新成员的**第一入口**：先读本文，再按需深入 `docs/` 各文档。
> 更新约定：每轮迭代结束同步本文（角色/结构/进度/命令），详细变更一律记 `CHANGELOG.md`。

## 项目简介

- **name**: 项目评分系统
- **description**: 高校课程项目评审平台（三端：Web + Spring Boot 后端 + 鸿蒙移动端）。教师导入真实项目并内部评测发布，学生在线运行测试并按维度打分，系统计算最终成绩 F 与每位评委的准确度 u，双向评分。
- **version**: v1.8（v1.9 多类型项目支持设计中）

## 三端结构

```
project-scoring-system/
├── web/     # 前端：Vue 3 + Vite 5 + Pinia + Vue Router 4，端口 5173
├── server/        # 后端：Spring Boot 3.5 + Java 21 + JPA + H2 + JWT，端口 8180
├── harmony/         # 移动端：鸿蒙 ArkTS + ArkUI（Stage 模型，HarmonyOS NEXT）
├── sandbox-apps/   # 内置示例项目（独立 Maven 工程，被沙箱启动，不参与后端构建）
└── docs/           # 文档（三端统一管理，见下方文档导航）
```

## 技术栈

| 端 | 技术 |
|---|---|
| Web | Vue 3（Composition API，`<script setup>`，JavaScript）+ Vite 5 + Vue Router 4 + Pinia；`/api` 经 Vite 代理直连后端（无 Mock） |
| 后端 | Spring Boot 3.5 + Java 21 + JPA + H2（`MODE=MySQL`）+ Spring Security + JWT（jjwt 0.12）+ BCrypt |
| 移动端 | ArkTS + ArkUI（Stage 模型），DevEco Studio 5.x，SDK 26.0.0，HarmonyOS NEXT |

## 角色与账号

| 角色 | 职责 | 使用端 | 演示账号 |
|---|---|---|---|
| 教师 TEACHER | 导入项目、内部评测发布、开关评分、查看结果/排名/明细、建教师账号 | Web + 移动端（轻管理） | `lht / 123456` |
| 学生 STUDENT | 浏览已发布项目、运行测试、按维度打分、看我的得分 | Web + 移动端 | `demo01`~`demo10 / 123456` |

- 登录页双身份选择（教师/学生），身份与账号不符由后端校验提示（403）；
- 学生自助注册（注册即登录）；教师只能由教师创建；
- 演示数据开关：`app.seed.demo` / 环境变量 `APP_SEED_DEMO`（默认 true，随启动生成 2 个演示项目）。

## 核心机制（必须了解）

1. **双向评分**：项目最终成绩 F = 全员加权总分平均；评委准确度 u = `max(0, 100−|S−F|)`；公式权威在 `server/.../algorithm/ScoreCalculator.java`（纯函数可单测），前端 `web/src/lib/score.js` 为展示对照副本——**改公式两侧同改**。
2. **维度快照**：导入时从模板复制维度+权重固化到项目，后续改模板不影响已发布项目。
3. **F 可见性**：FINISHED 公布冻结；SCORING 教师实时可见、学生仅本人已提交后可见（防照抄）；PENDING 不可见。
4. **运行环境（Docker 容器，v1.10）**：按技术栈生成 `scoring.Dockerfile` → `docker build`（镜像即缓存）→ `docker run`（`--memory/--cpus` 限额，端口 `127.0.0.1:{port}` 仅回环）→ 端口池 18000~18100 → `/api/projects/{id}/run/**` 反代；打分与容器回收解耦；宿主机需 Docker（macOS：`colima start`；未启动时后端正常，仅运行测试报 503）。项目删除（`ProjectCleanupService`）级联清理容器/镜像/源码/评分。
5. **全类型项目（v1.12）**：识别不出技术栈（移动端/桌面/游戏）→ `runnable=false` 导入成功，run 接口 400 拦截；评分材料 = README 全文接口（`GET /api/projects/{id}/readme`，前端 marked+DOMPurify 渲染）+ `demoUrl` 演示链接（教师 PATCH 可编辑）+ ApiTester 接口测试面板（`/api/projects/{id}/run${path}` 代理）。静态子目录 dist/build/public/docs/web 含 index.html 即在线运行（三端仓库 web/ 约定）。
6. **权限**：后端 `@PreAuthorize` 是唯一权威，前端/移动端拦截只做体验。
7. **v1.9 设计中（未实现）**：多类型项目支持——项目类型分类（Web/移动/桌面/CLI/其他）、体验通道（沙箱/构建产物/演示媒体/源码走查/Web 终端）、体验凭证（未体验锁定实际维度，防只看简介打分）。设计见 `docs/01-需求文档.md` §4.5。

## 红线规则（测试失败标准）

- ❌ 角色权限混乱：学生看到教师功能，或接口 403 缺失
- ❌ 页面无响应式：1024px 以下布局崩溃
- ❌ 表单无验证：空提交、格式错误直接发请求
- ❌ 无空状态 / 无加载状态
- ❌ 路由跳转报错 / Console 有 error 级别日志
- ❌ 评分互可见、F 保密规则被绕过（后端必须强制）

## 代码规范

- 前端文件 `kebab-case`（`student-dashboard.vue`）、组件 `PascalCase`；API 统一封装 `src/api/index.js`（fetch + JWT，`{code,message,data}` 解包）；
- 后端分层 Controller → Service → Repository，业务全在 Service，算法纯函数；
- 移动端遵守 ArkTS 严格模式约定（见 `docs/harmony/01-移动端开发文档.md` §3.5：catch 裸写、回调显式类型、字面量绑 interface、`onRefreshing`、废弃路由 API 规避）。

## 开发与验证命令

| 端 | 启动 | 测试 / 检查 |
|---|---|---|
| 后端 | `cd server && mvn spring-boot:run`（:8180，**注意在 server/ 目录执行，`spring-boot:run` 是冒号**） | `mvn test`（30 用例） |
| Web | `cd web && npm run dev`（:5173，/api 代理 8180） | `npm run test:score`（17 用例）、`npm run build` |
| 移动端 | DevEco Studio 打开 `harmony/`；`devecocli run --skip-build` | `devecocli check arkts`、`devecocli build` |
| E2E | — | `server/scripts/e2e-smoke.sh`（配 `e2e-reset.sh`，独立端口/库/容器前缀，**不动开发实例**） |

常见坑：后端 8180 未启动 → Vite 代理报 `ECONNREFUSED`；H2 锁库 → 只保留一个后端进程；容器启动失败看 `data/projects/{id}/run.log`；运行测试报 503 → Docker 未启动（macOS `colima start`）。

## 文档导航

| 文档 | 内容 |
|---|---|
| `docs/01-需求文档.md` | **三端唯一需求来源**（含 v1.9 多类型项目设计 §4.5、数据字典、算法、验收清单） |
| `docs/00-系统架构设计.md` | 架构现状/目标拓扑、容量推演、ADR、风险登记册 |
| `docs/03-部署与公网发布.md`、`docs/05-运维手册.md` | 发布规划、监控告警、故障 SOP、备份恢复 |
| `docs/web/` | 前端设计思路、测试与构建 |
| `docs/server/` | 开发文档、API 文档（19 接口）、数据库设计、测试运维、高并发演进 |
| `docs/harmony/01-移动端开发文档.md` | 移动端工程/页面/联调（学生端 + 教师端） |
| `harmony/README.md` | 移动端工程速览（DevEco 打开方式、联调地址） |
| `CHANGELOG.md` | 全项目变更记录（v1.0~v1.8，倒序） |

## 开发流程约定

1. **需求先行**：需求变更先改 `docs/01-需求文档.md`，再改代码，最后更新 CHANGELOG；
2. **版本号**：一天一个版本（v1.0 → v1.1 → …），同日迭代并入当天最高版号；
3. **测试驱动验收**：改完必跑对应端测试 + 构建；破坏性改动跑 E2E 冒烟；
4. **入库口径**：见 `README.md`（源码/文档/演示库入库；依赖产物/日志/沙箱工作目录不入库）。
