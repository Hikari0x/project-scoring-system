# 移动端（harmony）

鸿蒙 ArkTS 学生评委端 + 教师轻管理端（DevEco Studio，Stage 模型，SDK 26.0.0，HarmonyOS NEXT）。

> 移动端 = **学生评委端 + 教师轻管理端**：学生看项目 → 运行测试 → 维度打分 → 看成绩；教师可导入项目、内部评测、开关评分、沙箱启停、查看排名与明细、管理教师账号（v1.6 起支持）。重度管理操作仍以 Web 端为主。详细设计见《docs/harmony/01-移动端开发文档.md》。

## 当前进度（v1.18）

### 已实现

- 工程壳：AppScope + entry 模块、路由登记、`ohos.permission.INTERNET` 权限、备份 Ability；
- 类型层 `model/Types.ets` / 网络层 `server/HttpUtil.ets` / 登录态 `store/AuthStore.ets` / 接口层 `server/ApiService.ets`（学生 + 教师/通用共 18 接口：登录注册/项目列表/README/my-score/提交打分/我的得分/模板/导入/评测/开关评分/运行/回收/明细/排名/账号）；
- 公共层（v1.8 抽取）：`common/PageLoad.ets`（LoadGuard 请求竞态守卫 + errText/isUnauthorized）、`common/Format.ets`（日期/分数工具）、`components/PageHeader.ets`（标准页头）、`components/ListStateView.ets`（列表四分支：加载/错误/空态/内容）、`components/ActionChip.ets`、`components/StatusTag.ets`；
- 学生端（v1.13 补齐）：`LoginPage`（双身份卡片 + 登录/注册）、`ProjectListPage`（下拉刷新 + 卡片 + 我的得分入口）、`ProjectDetailPage`（评分材料分层 + README + `Web` 组件内嵌沙箱/演示链接 + 沙箱启停）、`ScorePage`（维度滑块+输入双通道打分，my-score 预填，重复提交为更新）、`MinePage`（累计概览 + 各项目 F/u 实时口径）；
- 教师端（已实现）：`TeacherWorkbenchPage`（工作台：全状态项目卡片 + 按状态操作）、`TeacherImportPage`（导入 + 模板权重微调）、`TeacherReviewPage`（内部评测 ≥60 发布）、`TeacherRankingPage`（学生排名）、`TeacherAccountsPage`（教师账号）、`ProjectScoresPage`（评分明细，v1.8 补齐竞态守卫与下拉刷新）。

### 健壮性约定（历史轮次沉淀，新页面必须遵守）

- **401 文案保真**：优先展示后端 `message`（如"账号或密码错误"），不再被前端统一覆盖成"登录已过期"；
- **登录过期联动登出**：列表页遇 401 自动清登录态并回登录页，不会卡在内页；
- **前端输入校验**：账号 ≤20、密码 4~20 字符，无效不发网络请求；输入框限长；修改输入即清错误提示；
- **列表竞态守卫**：请求序号机制，快速下拉刷新时旧响应不覆盖新列表；
- **ForEach 键值须含数据内容**（v1.18）：可刷新列表键值统一用 `common/Format.ets` 的 `contentKey()`（序列化完整数据项）——固定 id 键在刷新后内容变化但键不变，ForEach 复用旧组件导致界面停留在旧数据；
- **状态分支完备**：首屏加载指示、错误态可重试、空态文案；刷新失败给提示；
- **退出二次确认**：退出登录弹原生对话框，避免误触；
- **本地缓存容错**：Preferences 中用户信息损坏 / 类型不符时回退未登录，不崩；落盘失败仅告警；
- **规范抽离**：`common/Logger`（hilog，不记 token / 密码）、`common/Constants`（角色 / 长度 / 超时 / 键名）、`common/Theme`（色板对齐 Web 端）；
- **备份 Ability**：`EntryBackupAbility` + `backup_config.json`，支持应用数据备份恢复；
- **构建脚本**：根目录 `hvigorw` / `hvigorw.bat` / `hvigor/hvigor-wrapper.js`，两个 hvigorfile.ts（根 + entry）齐备。

### 自测记录（隔离后端实例实测）

用临时 H2 库 + 隔离端口实例跑通登录 / 列表 / 错误分支，信封与字段名与 `Types.ets` 一致：

| 用例 | 结果 |
|---|---|
| 学生登录 `demo01/123456` | 200，返回 `token` + `user{id,username,name,role}` |
| 教师登录 `lht/123456` 选 TEACHER | 200，返回 `role=TEACHER`；移动端登录后提示去 Web 端管理 |
| `GET /api/projects` | 200，字段齐全；`F` 缺省不下发 |
| 错密码 / 无 token / 伪造 token | 401，后端文案正确透传 |
| 空账号 / 密码过短 | 400，后端校验文案 |
| 学生账号选教师身份 | 403，身份错配提示 |
| 重复注册 | 409，账号已存在提示 |

> 编译验证：已用 DevEco 内置 hvigor 无头跑通 `PreviewBuild`（`PreviewArkTS` 任务 BUILD SUCCESSFUL，无报错无告警）。`assembleHap` 出包受 all-in-one SDK 目录布局限制命令行跑不通，需在 DevEco Studio 内出包。

### ArkTS 严格模式约定（本轮踩坑记录）

- **`try/catch` 子句变量不允许类型标注**：`catch (e)` 保持裸写，内部用 `instanceof` / `as` 收窄；给 catch 参数写 `: Error` 会触发 `arkts-no-types-in-catch`；
- **箭头回调参数必须显式类型**：Promise `.catch((err: Error) => ...)`、事件回调 `(v: string) => ...` 不能省略类型；
- **对象字面量必须绑定显式 interface**：请求体先声明 `LoginRequest` / `RegisterRequest` 并组 typed const 再传入，不能直接内联字面量；路由参数同理用 `ProjectRouteParams`；
- **Refresh 下拉刷新事件**：`onRefreshing(callback: () => void)`，不是 `onRefresh`；
- **Web 组件内嵌网页**（v1.13）：`import { webview } from '@kit.ArkWeb'` + `Web({ src: this.webSrc, controller: this.webCtrl })`，`@State` 的 `src` 变化触发重新加载；沙箱代理公开放行，无需注入 token；
- **废弃路由 API**：全局 `router.back()` / `router.getParams()` / `router.pushUrl()` / `router.replaceUrl()` 已废弃，改用 `this.getUIContext().getRouter()` 对应方法。

> 剩余两类告警不阻塞编译，且与参考工程 MoodMuse 基线一致：`getContext(this)`、`promptAction.showDialog` 的废弃提示；以及 Preferences / 路由等"Function may throw exceptions"的异常处理建议提示。

## 目录结构

```
entry/src/main/ets/
├── entryability/EntryAbility.ets
├── entrybackupability/EntryBackupAbility.ets   # 备份恢复
├── config/ApiConfig.ets        # 后端地址（联调唯一改动点）
├── common/
│   ├── Logger.ets              # hilog 封装（禁记敏感信息）
│   ├── Constants.ets           # 角色 / 长度 / 超时 / 键名
│   ├── Theme.ets               # 色板（对齐 Web 端 theme.css）
│   ├── Format.ets              # 日期时间格式化 / 分数工具
│   └── PageLoad.ets            # LoadGuard 请求竞态守卫 + errText / isUnauthorized
├── model/Types.ets
├── store/AuthStore.ets
├── server/HttpUtil.ets
├── server/ApiService.ets      # 学生 + 教师/通用接口封装
├── components/
│   ├── StatusTag.ets           # 状态标签（配色对齐 Web 端）
│   ├── ActionChip.ets          # 轻量操作按钮
│   ├── PageHeader.ets          # 子页面标准页头：返回 + 标题
│   └── ListStateView.ets       # 列表四分支：加载 / 错误重试 / 空态 / 内容
└── pages/
    ├── Index.ets               # 按角色路由：教师 → 工作台，学生 → 项目列表
    ├── LoginPage.ets
    ├── ProjectListPage.ets
    ├── ProjectDetailPage.ets   # 详情 + README + Web 内嵌沙箱/演示（v1.13）
    ├── ScorePage.ets           # 维度打分：滑块+输入，my-score 预填（v1.13）
    ├── MinePage.ets            # 我的得分：累计概览 + F/u（v1.13）
    └── teacher/                # 教师端 6 页：工作台 / 导入 / 内部评测 / 排名 / 账号 / 评分明细
```

## 在 DevEco Studio 中打开

1. DevEco Studio → **Open** → 选择本目录 `harmony/`（仓库根下的 `harmony`）；
2. 等待 Sync（oh-package 依赖下载）；首次打开若提示 SDK / 签名，按向导配置；
3. **本地预览**：先在左侧双击打开一个 `.ets` 页面（如 `entry/src/main/ets/pages/LoginPage.ets`），再点编辑器预览按钮；预览器不支持 Markdown 等非模块文件，打开 `README.md` 时预览会前置检查失败；
4. **运行到设备**：顶部设备下拉选择已启动的模拟器/真机后，点绿色运行按钮（本地预览不需要选设备）。

> 本仓库不提交 `oh_modules/`、`build/`、`.hvigor/`、`local.properties`（构建后自动生成，见根 `.gitignore`）。

## 联调后端

- 后端默认 `http://<后端IP>:8180`；改 `entry/src/main/ets/config/ApiConfig.ets` 里的 `API_BASE`：
  - **真机**：填后端电脑局域网 IP（如 `http://192.168.31.10:8180`），手机与电脑同网段；
  - **模拟器**：填 `http://10.0.2.2:8180`（QEMU 宿主回环别名，指向电脑本机；`127.0.0.1` 是模拟器自身，连不上会报「网络请求失败」）；
- 演示账号：教师 `lht/123456`；学生 `demo01` ~ `demo10`，密码均 `123456`；
- 接口完全复用后端 REST，**不新增业务接口**（见《docs/server/02-API文档.md》）。

## 已知限制与注意事项

- **明文 HTTP**：当前为局域网联调，`API_BASE` 是 `http://`；debug 包可直连。release 包若被系统拦截明文流量，需在 `module.json5` 补网络安全配置；
- **登录态存储**：Preferences 明文存 JWT，骨架阶段可接受；后续如需更高安全等级，再接入加密存储；
- **深色模式**：色板在代码中固定为浅色，未做深色适配；
- **单元测试**：`ohosTest` 目录与 hypium 用例下一轮补。

## 图标说明

App 图标为本地参考工程复制的占位图（background / foreground / startIcon / layered_image），正式出包前在 DevEco 里替换：

- `AppScope/resources/base/media/`（应用图标）
- `entry/src/main/resources/base/media/`（启动图标）

## 下一轮待接入

- `ohosTest` 单元测试（hypium 用例，含 HttpUtil 信封解析 / parseScoreInput 边界）；
- README Markdown 渲染（当前纯文本展示，可评估轻量 MD 渲染库或 `RichText`）;
- `Web` 内嵌视图增加加载进度条与错误兜底页（当前最小实现）。
