# HANDOVER · 项目交接文档

> 交接快照：**v1.17（2026-11-21）**。本文档面向接手人，给出「这是什么 → 怎么跑起来 → 代码在哪 → 刚做完什么 → 接下来做什么」的最短路径；细节以 `docs/` 各文档为权威，本文档只做导览与快照。

## 1. 这是什么项目

**高校课程项目评审平台**（三端）：Web 学生端 + Spring Boot 后端 + 鸿蒙移动端（`harmony/`，学生评委端 + 教师轻管理端，v1.13 学生端 5 页与教师端 6 页均已实现）。

- 教师从 Git 仓库导入真实项目 → 内部评测（≥60 分才可发布）→ 发布评分；
- 学生在线运行项目（Docker 沙箱）→ 按维度打分 → 系统计算最终成绩 F（全员加权平均）与每位评委准确度 u（`max(0, 100−|S−F|)`），双向评分；
- 评分材料分层（v1.12）：在线运行（最强证据）/ 接口测试面板（ApiTester）/ README 全文渲染 / demoUrl 演示链接 / 代码本身——**不可运行项目（移动端/桌面/游戏源码）同样可导入可评分**。

## 2. 目录导览

```
server/            Spring Boot 3 后端（Java 21，H2 文件库，Maven）
web/               Vue 3 + Vite 前端（教师端 + 学生端同构，路由按角色裁剪）
harmony/           鸿蒙 ArkTS 移动端（学生评委端 + 教师轻管理端，见 harmony/README.md）
sandbox-apps/      内置示例项目 library-system（独立 Maven 工程，被沙箱启动，不参与主构建）
docs/              权威文档：00-架构 / 01-需求 / 03-部署 / 05-运维 / server(01-开发 02-API 06-高并发) / web / harmony
CHANGELOG.md       版本变更记录（倒序，每轮迭代一节）
web/Agent.md       Web 前端子项目速览（给 AI 助手/新人）
```

## 3. 怎么跑起来（本地开发）

| 步骤 | 命令 | 说明 |
|---|---|---|
| ① Docker | `colima start`（macOS） | 仅「运行测试」需要；后端启动不依赖它（未启动时报 503） |
| ② 后端 | `cd server && mvn spring-boot:run` | 8180 端口；H2 数据库 `server/data/scoring.mv.db`（**同时只能跑一个后端进程**，锁库） |
| ③ 前端 | `cd web && npm i && npm run dev` | Vite 代理 `/api` → 8180 |
| ④ 登录 | 教师 `lht/123456`；学生 `demo01~demo10/123456` | 注册接口开放 |

测试：后端 `cd server && mvn test`（v1.13：**54/54**）；前端 `npm run test:score`（纯函数）+ `npm run build`。

## 4. 核心机制速记（5 条）

1. **维度快照**：导入时从模板复制维度+权重固化到项目，后续改模板不影响已发布项目；F 权威算法在 `server/.../algorithm/ScoreCalculator.java`，前端 `web/src/lib/score.js` 是对照副本，**改公式两侧同改**。
2. **F 可见性**：FINISHED 公布冻结；SCORING 教师实时可见、学生仅本人已提交后可见（防照抄）；PENDING 不可见。
3. **运行环境（Docker，v1.10；v1.15 起仅内置项目）**：按技术栈生成 `scoring.Dockerfile` → `docker build`（镜像即缓存）→ `docker run`（`--memory 1g --cpus 1.5`，端口 `127.0.0.1:{port}`）→ 端口池 18000~18100 → `/api/projects/{id}/run/**` 反代（浏览器可无 token 直访，仅 RUNNING 转发）。Git 导入项目 `runnable=false` 不做本地容器，前端跳转远程仓库在线浏览/运行；打分与容器回收解耦。
4. **技术栈识别（唯一权威 `DockerfileGenerator`）**：package.json / pom.xml / build.gradle / Python（Django·Streamlit·Gradio·自定义入口）/ 静态子目录（dist·build·public·docs·web 含 index.html）/ 根 index.html；导入与构建共用同一份逻辑。识别失败 → `runnable=false` 导入成功（v1.12），仅**空仓库**拒绝导入。
5. **权限**：后端 `@PreAuthorize` 是唯一权威；前端/移动端拦截只做体验。

## 5. v1.17 刚做完什么（2026-11-21）

**项目初始结构规范化**——工程目录 `web` / `server` / `harmony`，文档目录 `docs/web` / `docs/server` / `docs/harmony`：

| 项 | 内容 |
|---|---|
| 工程 | `service/` → `server/`；前端 `web/client/` 扁平化为 `web/`（package.json/src 直挂 web 下，与 v1.12 导入约定"web/ 直含 package.json"对齐）；`harmony/` 沿用 v1.16 |
| 文档 | `docs/前端` → `docs/web`、`docs/后端` → `docs/server`、`docs/移动端` → `docs/harmony`（文件名不变） |
| 引用 | 全仓库 md/sh 路径引用与 `.gitignore` 同步；Java 包名 `com.example.scoring.service` 不受影响 |
| 验证 | `server/` mvn test **54/54**；`web/` npm run build + test:score **17/17** |

## 5.1 v1.16 上一轮（2026-11-21）

**移动端工程目录更名 `mobile/` → `harmony/`**——与应用技术栈对齐；全仓库文档引用同步；导入项目"web/server/mobile 三端仓库约定"识别口径不变。验证：harmony/ 下 check 无 error + build SUCCESS。详见 `CHANGELOG.md` v1.16。

## 5.1 v1.15 上一轮（2026-11-21）

**精简本地运行**——本地只管评分，Git 项目在线运行交给远程仓库（cnb 自带 Linux 容器在线 Web 服务）：

| 项 | 内容 |
|---|---|
| 内置项目 | 只保留图书系统一个；`DataInitializer` 移除演示项目播种（10 位演示学生账号保留），存量库 2 个演示项目已删除 |
| Git 导入 | 不再识别技术栈/生成启动命令：`runCommand=null` → `runnable=false`，本地拒绝启动容器；clone/README/维度快照不变；识别逻辑保留在 `DockerfileGenerator`，恢复仅需改 `ProjectImportService` 一处 |
| 三端 | Web 学生页「远程仓库 ↗」跳转行 + 教师列表「仓库↗」链接；移动端 `ProjectDetailPage`「远程仓库 ↗」chip；不可运行提示文案同步 |
| 验证 | mvn 54/54；前端 build + 17/17；移动端 check 无 error + build SUCCESS；详见 `CHANGELOG.md` v1.15 |

## 5.1 v1.14 上一轮（2026-11-21）

**前端红线修复（web）**——背景：对照外部 Vue 工程规范体检出三项红线缺陷：全项目 0 处 loading（且初始加载误闪"暂无数据"空状态）、0 处响应式、表单仅 toast 校验；另发现两处 console error 来源（onMounted 未捕获 rejection、favicon 404）。

| 项 | 内容 |
|---|---|
| loading | 新增 `LoadingState`/`ErrorState` 组件；7 视图初始加载门控；异步操作全量 busy 防连点；`ConfirmDialog` 加 `busy` prop |
| 表单校验 | 登录/创建教师/导入项目/编辑资料/评测/打分全部内联错误（红框 + 字段提示，输入即清除） |
| 响应式 | ≤1024px 侧栏转抽屉（汉堡+遮罩）；宽表格 `.table-wrap` 横向滚动；弹窗/维度行窄屏适配；900px 实测无溢出 |
| 验证 | build ✓；单测 17/17；puppeteer 浏览器冒烟 16/16 ×3（校验触发/登录流转/抽屉开合/路由守卫/console error 捕获）；详见 `CHANGELOG.md` v1.14 |

> 排查备注：冒烟中"遮罩点击关不掉抽屉"偶发，定位为 **headless Chromium 已知 bug（模拟 viewport 缩小后 CDP 输入静默丢失）**，与应用无关；浏览器自动化测试须每个视口独立开页（viewport 先于导航设置）。

## 5.1 v1.13 上一轮（2026-11-21）

**移动端学生端补齐 + 空闲容器自动回收**——移动端学生端 3 页实装（`ProjectDetailPage` 评分材料分层 + 沙箱 `Web` 内嵌、`ScorePage` 双通道打分 + my-score 预填、`MinePage` F/u 实时口径）；后端 `@Scheduled` 空闲回收（代理 `touch` 滑窗 30 分钟、240 分钟硬上限、僵尸纠正）。验证 mvn 54/54 + 移动端 build SUCCESS。

## 6. 已知边界与坑

- **H2 单进程锁库**：同时只能跑一个后端；测试中重启用 SIGTERM（`kill`，不加 `-9`），让 `@PreDestroy` 清理沙箱容器，否则残留容器占端口。
- **cnb.cool 匿名 API 不可用**（errcode 5 / 搜索需登录），测试仓库用 explore 页公开仓库或直接 git 地址。
- **端口转发**：colima 场景宿主 `bind` 测试看不见容器占用（已用 HTTP 探测兜底，但根因是 colima 的 VM 端口转发行为）。
- **后端重启使 JWT 失效**（未设 `APP_JWT_SECRET`），重启后需重新登录；生产部署建议设该环境变量。
- **WebSocket 未透传**：沙箱代理仅 HTTP(S)。
- **headless 浏览器测试坑**：Chromium headless 在模拟 viewport 缩小后会静默丢弃 CDP 鼠标输入（放大正常、缩小 0 送达）；自动化测试须每个视口独立开新页且 viewport 先于导航设置。
- 移动端 `ohosTest` 单测未建；`assembleHap` 出包需在 DevEco Studio 内完成（命令行受 all-in-one SDK 目录布局限制）。

## 7. 接下来可以做什么（按优先级）

1. **v1.9 多类型项目支持**（设计已写，未实现）：体验通道（SANDBOX/ARTIFACT/MEDIA/CODE/TERMINAL）+ 体验凭证（防「只看简介打分」）——`docs/01-需求文档.md` §4.5、`docs/server/01-开发文档.md` §14。v1.13 已完成评估：P0（通道+凭证两表与提交二次校验）约一轮，`SANDBOX_OPEN` 埋点建议前端登录态方案。
2. **沙箱代理 WebSocket 透传**（在线 IDE 类项目需要）。
3. **移动端收尾**：`ohosTest` 单测（hypium）、README Markdown 渲染、Web 内嵌加载进度与错误兜底。
4. **前端 TS 化 / api 分域 / kebab-case 命名**（规范差异，非红线，优先级低）。
5. **高并发演进**：`docs/server/06-高并发演进方案.md`（K8s 进阶保留）。

## 8. 交接确认清单

- [ ] `cd server && mvn test` → 54/54 绿
- [ ] `cd web && npm run build` → 通过
- [ ] `cd harmony && devecocli build`（或 DevEco Studio 内出包 `assembleHap`）→ 通过
- [ ] `colima start` + 起后端 + 起前端 → lht 登录 → 内置图书系统「运行测试」可跑通
- [ ] 导入一个不可运行仓库（如鸿蒙项目）→ runnable=false、README/演示链接正常展示
- [ ] 阅读顺序建议：`README.md` → `docs/00-系统架构设计.md` → `docs/server/01-开发文档.md` → `CHANGELOG.md`（近三版）
