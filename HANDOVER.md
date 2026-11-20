# HANDOVER · 项目交接文档

> 交接快照：**v1.12（2026-11-21）**。本文档面向接手人，给出「这是什么 → 怎么跑起来 → 代码在哪 → 刚做完什么 → 接下来做什么」的最短路径；细节以 `docs/` 各文档为权威，本文档只做导览与快照。

## 1. 这是什么项目

**高校课程项目评审平台**（三端）：Web 学生端 + Spring Boot 后端 + 鸿蒙移动端（规划中，见 `docs/移动端/`）。

- 教师从 Git 仓库导入真实项目 → 内部评测（≥60 分才可发布）→ 发布评分；
- 学生在线运行项目（Docker 沙箱）→ 按维度打分 → 系统计算最终成绩 F（全员加权平均）与每位评委准确度 u（`max(0, 100−|S−F|)`），双向评分；
- 评分材料分层（v1.12）：在线运行（最强证据）/ 接口测试面板（ApiTester）/ README 全文渲染 / demoUrl 演示链接 / 代码本身——**不可运行项目（移动端/桌面/游戏源码）同样可导入可评分**。

## 2. 目录导览

```
service/            Spring Boot 3 后端（Java 21，H2 文件库，Maven）
web/client/         Vue 3 + Vite 前端（教师端 + 学生端同构，路由按角色裁剪）
sandbox-apps/       内置示例项目 library-system（独立 Maven 工程，被沙箱启动，不参与主构建）
docs/               权威文档：00-架构 / 01-需求 / 03-部署 / 05-运维 / 后端(01-开发 02-API 06-高并发) / 前端 / 移动端
CHANGELOG.md        版本变更记录（倒序，每轮迭代一节）
web/Agent.md        Web 前端子项目速览（给 AI 助手/新人）
```

## 3. 怎么跑起来（本地开发）

| 步骤 | 命令 | 说明 |
|---|---|---|
| ① Docker | `colima start`（macOS） | 仅「运行测试」需要；后端启动不依赖它（未启动时报 503） |
| ② 后端 | `cd service && mvn spring-boot:run` | 8180 端口；H2 数据库 `service/data/scoring.mv.db`（**同时只能跑一个后端进程**，锁库） |
| ③ 前端 | `cd web/client && npm i && npm run dev` | Vite 代理 `/api` → 8180 |
| ④ 登录 | 教师 `lht/123456`；学生 `demo01~demo10/123456` | 注册接口开放 |

测试：后端 `cd service && mvn test`（v1.12：**46/46**）；前端 `npm run test:score`（纯函数）+ `npm run build`。

## 4. 核心机制速记（5 条）

1. **维度快照**：导入时从模板复制维度+权重固化到项目，后续改模板不影响已发布项目；F 权威算法在 `service/.../algorithm/ScoreCalculator.java`，前端 `web/client/src/lib/score.js` 是对照副本，**改公式两侧同改**。
2. **F 可见性**：FINISHED 公布冻结；SCORING 教师实时可见、学生仅本人已提交后可见（防照抄）；PENDING 不可见。
3. **运行环境（Docker，v1.10）**：按技术栈生成 `scoring.Dockerfile` → `docker build`（镜像即缓存）→ `docker run`（`--memory 1g --cpus 1.5`，端口 `127.0.0.1:{port}`）→ 端口池 18000~18100 → `/api/projects/{id}/run/**` 反代（浏览器可无 token 直访，仅 RUNNING 转发）。打分与容器回收解耦。
4. **技术栈识别（唯一权威 `DockerfileGenerator`）**：package.json / pom.xml / build.gradle / Python（Django·Streamlit·Gradio·自定义入口）/ 静态子目录（dist·build·public·docs·web 含 index.html）/ 根 index.html；导入与构建共用同一份逻辑。识别失败 → `runnable=false` 导入成功（v1.12），仅**空仓库**拒绝导入。
5. **权限**：后端 `@PreAuthorize` 是唯一权威；前端/移动端拦截只做体验。

## 5. v1.12 刚做完什么（2026-11-21）

**全类型项目评分**——背景：鸿蒙 ArkTS 项目（mark-reading）等无法在 HTTP 沙箱运行的移动端/桌面/游戏项目，此前导入直接 400。

| 模块 | 内容 |
|---|---|
| 后端 | `tryDetectRunCommand`（识别失败→runnable=false 不拒导入）；`demoUrl` 演示材料字段（导入可填 + `PATCH /api/teacher/projects/{id}` 可改）；`GET /api/projects/{id}/readme`（README 全文，≤256KB，学生仅已发布可读）；静态子目录识别（`python3 -m http.server {port} -d {dir}`）；run 接口对不可运行项目 400 拦截 |
| 前端 | 学生 `Score.vue` 重写（runnable 提示 / demoUrl「观看演示↗」/ README marked+DOMPurify 渲染防 XSS）；新组件 `ApiTester.vue`（mini-Postman，经沙箱代理测接口）；教师 `Projects.vue`（导入 demoUrl、编辑弹窗、演示链接列）；新增依赖 `marked` `dompurify` |
| 修复 | ① H2 回滚 id 复用 + 残留 workspace 导致 `git clone` 128 → clone 前强制清目录；② colima 端口转发不绑宿主端口致 `docker run` 125 → 端口池加 HTTP isOpen 探测；③ 僵尸纠正误释放他人端口 → `portOwners`（port→projectId）归属表 |
| 验证 | mvn 46/46；cnb 真实项目实测（TwineGame 浏览器可玩、NFA-Minimal/bbmv/hua-xiao-ma runnable=false 导入、mark-reading 全链路、三端结构 fixture web/ 在线运行 200）；详见 `CHANGELOG.md` v1.12 |

## 6. 已知边界与坑

- **H2 单进程锁库**：同时只能跑一个后端；测试中重启用 SIGTERM（`kill`，不加 `-9`），让 `@PreDestroy` 清理沙箱容器，否则残留容器占端口。
- **cnb.cool 匿名 API 不可用**（errcode 5 / 搜索需登录），测试仓库用 explore 页公开仓库或直接 git 地址。
- **端口转发**：colima 场景宿主 `bind` 测试看不见容器占用（已用 HTTP 探测兜底，但根因是 colima 的 VM 端口转发行为）。
- **后端重启使 JWT 失效**（未设 `APP_JWT_SECRET`），重启后需重新登录；生产部署建议设该环境变量。
- **WebSocket 未透传**：沙箱代理仅 HTTP(S)。
- 鸿蒙移动端（`docs/移动端/`）仍是规划态，未实装。

## 7. 接下来可以做什么（按优先级）

1. **v1.9 多类型项目支持**（设计已写，未实现）：体验通道（SANDBOX/ARTIFACT/MEDIA/CODE/TERMINAL）+ 体验凭证（防「只看简介打分」）——`docs/01-需求文档.md` §4.5、`docs/后端/01-开发文档.md` §14。
2. **空闲容器自动回收**（超时释放端口，防长期占用 18000~18100 段）。
3. **沙箱代理 WebSocket 透传**（在线 IDE 类项目需要）。
4. **高并发演进**：`docs/后端/06-高并发演进方案.md`（K8s 进阶保留）。
5. 移动端（鸿蒙 ArkTS）实装：`docs/移动端/`。

## 8. 交接确认清单

- [ ] `cd service && mvn test` → 46/46 绿
- [ ] `cd web/client && npm run build` → 通过
- [ ] `colima start` + 起后端 + 起前端 → lht 登录 → 内置图书系统「运行测试」可跑通
- [ ] 导入一个不可运行仓库（如鸿蒙项目）→ runnable=false、README/演示链接正常展示
- [ ] 阅读顺序建议：`README.md` → `docs/00-系统架构设计.md` → `docs/后端/01-开发文档.md` → `CHANGELOG.md`（近三版）
