# 007 · hvigorw 吞输出导致 ArkTS 编译失败被误判为通过（v1.24）

## 现象

用户反馈「移动端还是无法运行」。此前 v1.22 / v1.23 的交接文档一直写「鸿蒙设备级需在 DevEco Studio 手工确认，命令行环境无法可靠输出」，看起来像环境限制。

真实情况：**从 v1.22 起鸿蒙端就是编译失败的**（`COMPILE RESULT:FAIL {ERROR:48}`），只是从没被发现。

## 根因链

1. **项目自带 `harmony/hvigorw` 是 wrapper**：启动时打印 `Hvigor cleaning... / Hvigor installing... / Hvigor cleaning...` 三行后，以 **exit code 0** 退出。它尝试在线安装 hvigor 引擎，`DEVECO_SDK_HOME` 缺失、编译错误全部不打印到 stdout。所以 `bash hvigorw assembleHap` 看起来「成功」，实际什么都没验证。
2. **真实错误藏在 `.hvigor/report/report-*.json` 的事件流里**：从 `stacktrace` 事件能提取到完整的 ArkTS 编译器报错；`build.log` 在 `.hvigor/outputs/build-logs/`。
3. **daemon 模式还会内存溢出**：`Specification Limit Violation`（nodeOptions.maxOldSpaceSize），进一步干扰判断。

## 实测的 48 个错误（三类）

| 类别 | 文件 | 错误 |
|---|---|---|
| 无类型对象字面量 | `ApiService.ets:112` | `body: { reason: reason }` 触发 `arkts-no-untyped-obj-literals`；`RequestBody` 联合类型也没有 `reason` 字段 |
| UI 写成普通方法 | `MyProjectsPage.ets:101`、`TeacherAuditPage.ets:149` | `private projectCard(): void` / `private auditCard(): void` 内含 UI 组件 → `UI component 'Column' cannot be used in this place`、`';' expected`、`this.projectCard(item) does not meet UI component syntax` |
| 连带 | 上述两页 | 40+ 行 UI 链式调用被误判为非法语句 |

对应 `ProjectListPage.ets:149` 的正确写法是 `@Builder ProjectCard(item: ProjectView) { ... }`（无 `private`、无返回类型注解）。

## 修复

1. `Types.ets` 新增 `RejectRequest { reason: string }` 并加入 `RequestBody` 联合类型；`ApiService.rejectProject` 改用 `const body: RejectRequest = { reason: reason }`。
2. `MyProjectsPage.ets` / `TeacherAuditPage.ets` 的卡片方法从 `private xxx(): void` 改为 `@Builder xxx(item: ProjectView)`。
3. 新增 `scripts/harmony-build.sh`：直接调用 DevEco Studio 内置 `tools/hvigor/hvigor/bin/hvigor.js`，注入 `DEVECO_SDK_HOME=DevEco-Studio.app/Contents/sdk`，加 `--no-daemon`，真实输出直接可见。

## 验证

```
bash scripts/harmony-build.sh
# → COMPILE RESULT 0 ERROR，BUILD SUCCESSFUL in 785 ms
# → entry/build/default/outputs/default/entry-default-unsigned.hap
```

## 教训（写入门禁意识）

- **`hvigorw` 的 exit code 不可信**：判断鸿蒙编译是否通过，必须看输出里的 `BUILD SUCCESSFUL` / `COMPILE RESULT` 或 `.hvigor/report/` 报告，不能只看返回码。
- 命令行产物是**未签名 HAP**，只能证明编译正确；真机 / 模拟器安装与设备级 `ohosTest` 仍需 DevEco Studio 配签名后执行。
- 模拟器状态用 `hdc list targets` 确认；为空说明没有在线设备，此时「运行到设备」必然失败，与编译是否通过是两件事。
- 禁止 mock 掩盖跨端问题：本次是真编译器 + 真构建暴露的缺陷，没有用静态 grep 糊弄过去。
