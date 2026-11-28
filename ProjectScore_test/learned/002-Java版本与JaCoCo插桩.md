# L002 · Java 默认版本导致 JaCoCo 插桩失败

| 日期 | 2026-11-28 | 关联 | CI 接入 / 覆盖率门禁 |
|---|---|---|---|

## 现象

接入 JaCoCo 后本地 `mvn test` 报 `Unsupported class file major version 71`，覆盖率报告虽生成但数据不准。

## 根因

项目 `pom.xml` 声明 `<java.version>21</java.version>`，但本机默认 `java` 是 **OpenJDK 25**（class major 69）；JaCoCo agent 按运行 JVM 的类版本插桩，与项目目标版本不匹配。本机其实装有 Java 21（`/opt/homebrew/Cellar/openjdk@21/...`），只是 PATH 默认指向 25。

## 标准做法

- CI 锁定 `maven:3.9-eclipse-temurin-21` 镜像，不靠 runner 默认环境。
- 本地跑覆盖率前显式设 `JAVA_HOME` 到 Java 21：
  `export JAVA_HOME=/opt/homebrew/Cellar/openjdk@21/21.0.13.1/libexec/openjdk.jdk/Contents/Home`
- 验证：`java -version` 必须是 21；JaCoCo 报告无插桩异常。
- 不要在 CI 里猜 `JAVA_HOME` 绝对路径——镜像自带正确环境，显式设置反而可能指错。

## 关联用例

无（构建环境经验）。CI 配置见 `.cnb.yml`，门禁说明见 `ProjectScore_test/README.md` §4。
