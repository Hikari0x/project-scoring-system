# 项目评分系统

高校课程项目评审系统：教师导入真实项目 → 学生在线运行测试并打分 → 系统算最终成绩并反向评价打分准确度。

## 项目结构

```
project-scoring-system/
├── web/            # 前端（Vue 3 + Vite，端口 5173）
├── server/        # 后端（Spring Boot + H2，端口 8180）
├── sandbox-apps/   # 内置示例项目源码（独立 Maven 工程，被沙箱启动，不参与后端构建）
├── harmony/         # 移动端（鸿蒙 ArkTS，学生评委端 + 教师轻管理端，11 页已实现，见 harmony/README.md）
└── docs/           # 文档（三端统一管理）
```

## 文档导航

| 文档 | 内容 |
|---|---|
| [docs/01-需求文档.md](docs/01-需求文档.md) | **三端共用需求**：产品概述、账号体系、功能需求、移动端需求、Git 导入与沙箱、**多类型项目支持（v1.9 设计：体验通道/体验凭证，§4.5）**、评分明细与权重、数据字典、算法、验收清单 |
| [HANDOVER.md](HANDOVER.md) | **项目交接文档**（接手人第一入口）：是什么/怎么跑/核心机制/v1.21 快照/已知坑/下一步 |
| [AGENTS.md](AGENTS.md) | **给编码 Agent 的仓库约定**：目录风险分级、按需文件路由、精确命令、7 条硬约束、禁区、验证要求（事实锚点 v1.22） |
| [ProjectScore_test/README.md](ProjectScore_test/README.md) | **测试资产中心**：用例编号、九项质量门禁、红线→P0 映射、禁止 mock、单一事实源 fixture、learned 踩坑沉淀 |
| [docs/00-系统架构设计.md](docs/00-系统架构设计.md) | 现状单机架构与目标集群拓扑、容量推演、ADR、架构风险登记册 |
| [docs/03-部署与公网发布.md](docs/03-部署与公网发布.md) | 成品发布规划：轻量云 + 端口转发 + Nginx 反代三端 + 成本与风险 |
| [docs/05-运维手册.md](docs/05-运维手册.md) | 监控指标、告警分级、故障处置 SOP、备份恢复、发布回滚、JWT 轮换 |
| [web/Agent.md](web/Agent.md) | **工作交接文档**（新会话/新成员第一入口）：三端结构、核心机制、红线规则、常用命令 |
| [docs/web/01-前端开发文档.md](docs/web/01-前端开发文档.md) | 前端设计思路：路由守卫、状态管理、页面设计、关键交互、构建测试、演示脚本 |
| [docs/web/02-测试与构建.md](docs/web/02-测试与构建.md) | 前端测试（17 单测）、构建、Vite 代理、排障速查 |
| [docs/server/01-开发文档.md](docs/server/01-开发文档.md) | 后端设计思路：架构分层、领域模型与状态机、认证权限、评分算法、沙箱方案、DDL、运行测试、多类型项目支持后端设计（§14） |
| [docs/server/02-API文档.md](docs/server/02-API文档.md) | **全部 19 个接口详细参数**：路径/权限/请求体/响应/错误码/校验 |
| [docs/server/03-数据库设计.md](docs/server/03-数据库设计.md) | 7 张表字段字典、关系、种子数据 |
| [docs/server/04-测试与运维.md](docs/server/04-测试与运维.md) | 后端测试、E2E 冒烟、启动运维、已知坑 |
| [docs/server/05-API接口文档-企业版.md](docs/server/05-API接口文档-企业版.md) | 企业版 API 文档（封面/版本历史/接口码表/加解密规范；Word 版见根目录 docx） |
| [docs/server/06-高并发演进方案.md](docs/server/06-高并发演进方案.md) | 9 个演进项分 P0~P2：MySQL 主从、预聚合、分页治理、沙箱容器化、蓝绿发布等 |
| [docs/harmony/01-移动端开发文档.md](docs/harmony/01-移动端开发文档.md) | 移动端：工程、页面（学生端 + 教师端）、公共组件、联调 |
| [CHANGELOG.md](CHANGELOG.md) | 全项目变更记录 |

> **入库口径**（规则见 `.gitignore` 与 `.gitattributes`）：
> - **入库**：全部源码；全部文档，含根目录两份 `.docx` 与 `docs/` 下所有文档；内嵌主库 `server/data/scoring.mv.db`（clone 即带演示数据）。
> - **丢弃**：依赖与构建产物（`node_modules/`、`dist/`、`target/`、`.hvigor/`）、运行日志、锁/追踪文件、沙箱工作目录（`server/data/projects*`、`sandbox-apps/library-system/data/`）、IDE 与 Office 临时文件（`.idea/`、`.DS_Store`、`~$*`）。
> - `scoring.mv.db` 每次运行都会变化（二进制 diff，约 80 KB），属预期；要"零数据"启动就删掉它再重启，会自动重建 + 写入种子数据。

## 快速开始

### 后端（:8180）

```bash
cd server
mvn spring-boot:run          # 或 IDEA 运行 ScoringApplication
```

### 前端（:5173）

```bash
cd web
npm install
npm run dev                  # /api 代理到 http://localhost:8180
```

### 账号

- 登录页先选身份（教师 / 学生），身份与账号不符会提示改用正确入口
- 管理员 / 初始教师：`lht / 123456`（教师端全权限，含教师账号管理；账号不在登录页展示，仅存于数据库与开发文档）
- **教师账号由管理员开设**：普通教师只管理学生（审核学生项目 / 查看学生得分），无法创建或查看教师账号（v1.26）
- 体验教师（3 位，密码均 `123456`）：`teacher01` ~ `teacher03`（教师端全流程，普通教师权限）
- 体验学生（3 位，密码均 `123456`）：`student01` ~ `student03`（学生端：评分/我的得分/提交项目）
- 演示账号由 `app.seed.demo=true` 播种（可用 `APP_SEED_DEMO=false` 关闭）；项目仅内置图书系统一个，其余由教师导入 Git 仓库
- 演示数据开关：`app.seed.demo` / 环境变量 `APP_SEED_DEMO`（默认 true）。正式使用时设为 false 即可只保留内置项目
- 内置图书系统演示：该项目自带的教师 `admin/admin123`、读者 `reader/123456`（沙箱每次运行重置）

## 版本约定

一天一个版本（v1.0 → v1.1 → v1.2…），同一天的多轮迭代并入当天最高版号，迭代链在 CHANGELOG 条目开头列明。**当前版本 v1.27（2026-12-05）**。需求变更先改 `docs/01-需求文档.md`，再改代码，最后更新 CHANGELOG；每轮收尾同步 `AGENTS.md` 事实锚点与 `HANDOVER.md` 快照，避免文档落后代码。

质量门禁：`bash scripts/gate-check.sh`（九项统一入口）；CI 配置见 [.cnb.yml](.cnb.yml)（cnb.cool，main PR 快速门禁 / push 完整门禁）。
