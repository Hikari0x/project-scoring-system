package com.example.scoring.service;

import com.example.scoring.common.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 导入项目"标题/简介自动获取 + 技术栈识别"单测：
 * 仓库名解析、README 首段提取、detectRunCommand 各栈识别（含 Python 扩展）、Dockerfile 生成。
 */
class ProjectImportServiceTest {

    // 纯函数测试：仓储依赖用不到，传 null；DockerfileGenerator 无依赖直接 new
    private final DockerfileGenerator generator = new DockerfileGenerator();
    private final ProjectImportService service =
            new ProjectImportService(null, null, null, null, null, null, generator);

    // ---- repoNameFromUrl：从仓库地址解析项目名 ----

    @Test
    @DisplayName("仓库名解析：https/git ssh/本地路径/尾斜杠 均取最后一段并去 .git")
    void repoNameFromUrl_commonFormats() {
        assertEquals("repo", service.repoNameFromUrl("https://github.com/group/repo.git"));
        assertEquals("project-scoring-system", service.repoNameFromUrl("https://cnb.cool/Hikari0x/project-scoring-system"));
        assertEquals("repo", service.repoNameFromUrl("git@github.com:group/repo.git"));
        assertEquals("repo", service.repoNameFromUrl("/local/path/repo/"));
        assertEquals("library-system", service.repoNameFromUrl("git@cnb.cool:Hikari0x/library-system.git"));
    }

    @Test
    @DisplayName("仓库名解析：解析不出时报 400 要求手动填写标题")
    void repoNameFromUrl_unparseable() {
        assertThrows(BusinessException.class, () -> service.repoNameFromUrl("https://"));
    }

    // ---- readReadmeSummary：README 首段简介提取 ----

    @Test
    @DisplayName("README 提取：跳过标题/徽章/空行，取第一行正文")
    void readmeSummary_skipsDecoration(@TempDir Path dir) throws IOException {
        Files.write(dir.resolve("README.md"), List.of(
                        "# 项目标题",
                        "",
                        "[![CI](https://img.shields.io/badge/ci-passing-green)](x)",
                        "",
                        "这是一个图书管理系统，支持借阅与归还。",
                        "更多细节……"),
                StandardCharsets.UTF_8);
        assertEquals("这是一个图书管理系统，支持借阅与归还。", service.readReadmeSummary(dir));
    }

    @Test
    @DisplayName("README 提取：无 README 或全部是装饰行时返回 null")
    void readmeSummary_missingOrEmpty(@TempDir Path dir) {
        assertNull(service.readReadmeSummary(dir));
    }

    @Test
    @DisplayName("README 提取：超长首行截断到 200 字符")
    void readmeSummary_truncates(@TempDir Path dir) throws IOException {
        String longLine = "简介".repeat(200); // 400 字符
        Files.write(dir.resolve("README.md"), List.of("# T", longLine), StandardCharsets.UTF_8);
        String summary = service.readReadmeSummary(dir);
        assertEquals(201, summary.length()); // 200 字符 + 省略号
    }

    // ---- detectRunCommand：技术栈识别（导入与构建共用的唯一权威） ----

    @Test
    @DisplayName("栈识别：Node/Maven/Gradle/静态页 分别生成对应启动命令")
    void detectRunCommand_basicStacks(@TempDir Path dir) throws IOException {
        Path node = Files.createDirectories(dir.resolve("node"));
        Files.write(node.resolve("package.json"), "{}".getBytes(StandardCharsets.UTF_8));
        assertEquals("npm run dev -- --host 0.0.0.0 --port {port}", service.detectRunCommand(node));

        Path maven = Files.createDirectories(dir.resolve("maven"));
        Files.write(maven.resolve("pom.xml"), "<project/>".getBytes(StandardCharsets.UTF_8));
        assertTrue(service.detectRunCommand(maven).startsWith("java -jar"));

        Path gradle = Files.createDirectories(dir.resolve("gradle"));
        Files.write(gradle.resolve("build.gradle"), "plugins {}".getBytes(StandardCharsets.UTF_8));
        assertTrue(service.detectRunCommand(gradle).startsWith("java -jar"));

        Path html = Files.createDirectories(dir.resolve("html"));
        Files.write(html.resolve("index.html"), "<html/>".getBytes(StandardCharsets.UTF_8));
        assertEquals("python3 -m http.server {port}", service.detectRunCommand(html));
    }

    @Test
    @DisplayName("栈识别：Django 项目（manage.py）生成 runserver 启动命令")
    void detectRunCommand_django(@TempDir Path dir) throws IOException {
        Files.write(dir.resolve("manage.py"), "# django".getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("requirements.txt"), "django==5.0\n".getBytes(StandardCharsets.UTF_8));
        assertEquals("python3 manage.py runserver 0.0.0.0:{port}", service.detectRunCommand(dir));
    }

    @Test
    @DisplayName("栈识别：依赖含 streamlit 时生成 streamlit run 启动命令")
    void detectRunCommand_streamlit(@TempDir Path dir) throws IOException {
        Files.write(dir.resolve("app.py"), "import streamlit".getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("requirements.txt"), "streamlit\npandas\n".getBytes(StandardCharsets.UTF_8));
        assertEquals("streamlit run app.py --server.port {port} --server.address 0.0.0.0",
                service.detectRunCommand(dir));
    }

    @Test
    @DisplayName("栈识别：依赖含 gradio 时以 GRADIO_SERVER_PORT 注入端口")
    void detectRunCommand_gradio(@TempDir Path dir) throws IOException {
        Files.write(dir.resolve("app.py"), "import gradio".getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("requirements.txt"), "gradio\n".getBytes(StandardCharsets.UTF_8));
        assertEquals("GRADIO_SERVER_PORT={port} python3 app.py", service.detectRunCommand(dir));
    }

    @Test
    @DisplayName("栈识别：普通 Python 脚本（server.py 等非常见入口）按普通入口启动")
    void detectRunCommand_plainPythonCustomEntry(@TempDir Path dir) throws IOException {
        Files.write(dir.resolve("server.py"), "print('hi')".getBytes(StandardCharsets.UTF_8));
        assertEquals("python3 server.py --port {port}", service.detectRunCommand(dir));
    }

    @Test
    @DisplayName("栈识别：仅 pyproject.toml（无 requirements.txt）也能识别为 Python 项目")
    void detectRunCommand_pyprojectOnly(@TempDir Path dir) throws IOException {
        Files.write(dir.resolve("pyproject.toml"), "[project]\nname='x'\n".getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("main.py"), "print('hi')".getBytes(StandardCharsets.UTF_8));
        assertEquals("python3 main.py --port {port}", service.detectRunCommand(dir));
    }

    @Test
    @DisplayName("栈识别：根目录恰好一个 .py 文件时作为入口")
    void detectRunCommand_singleRootPy(@TempDir Path dir) throws IOException {
        Files.write(dir.resolve("classifier.py"), "print('hi')".getBytes(StandardCharsets.UTF_8));
        assertEquals("python3 classifier.py --port {port}", service.detectRunCommand(dir));
    }

    @Test
    @DisplayName("栈识别：游戏/前端构建产物（dist/index.html）按静态站托管子目录")
    void detectRunCommand_distIndexHtml(@TempDir Path dir) throws IOException {
        Files.createDirectories(dir.resolve("dist"));
        Files.write(dir.resolve("dist").resolve("index.html"), "<html/>".getBytes(StandardCharsets.UTF_8));
        assertEquals("python3 -m http.server {port} -d dist", service.detectRunCommand(dir));
        String df = generator.generate(dir);
        assertTrue(df.contains("python3 -m http.server ${PORT} -d dist"));
    }

    @Test
    @DisplayName("栈识别：三端项目约定（web/server/mobile）——web/index.html 按静态站托管")
    void detectRunCommand_threeTierWebDir(@TempDir Path dir) throws IOException {
        Files.createDirectories(dir.resolve("web"));
        Files.write(dir.resolve("web").resolve("index.html"), "<html/>".getBytes(StandardCharsets.UTF_8));
        Files.createDirectories(dir.resolve("mobile"));
        Files.write(dir.resolve("mobile").resolve("oh-package.json5"), "{}".getBytes(StandardCharsets.UTF_8));
        assertEquals("python3 -m http.server {port} -d web", service.detectRunCommand(dir));
        String df = generator.generate(dir);
        assertTrue(df.contains("python3 -m http.server ${PORT} -d web"));
    }

    @Test
    @DisplayName("栈识别：有 Python 标志文件但找不到入口时 tryDetect 返回 null（不可运行）")
    void detectRunCommand_pythonMarkerNoEntry(@TempDir Path dir) throws IOException {
        Files.write(dir.resolve("requirements.txt"), "flask\n".getBytes(StandardCharsets.UTF_8));
        assertNull(generator.tryDetectRunCommand(dir));
    }

    @Test
    @DisplayName("栈识别：完全无法识别时 detectRunCommand 报 400、tryDetect 返回 null")
    void detectRunCommand_unknown(@TempDir Path dir) {
        assertNull(generator.tryDetectRunCommand(dir));
        BusinessException ex = assertThrows(BusinessException.class, () -> service.detectRunCommand(dir));
        assertTrue(ex.getMessage().contains("无法识别项目技术栈"));
    }

    // ---- DockerfileGenerator.generate：Dockerfile 内容生成 ----

    @Test
    @DisplayName("Dockerfile：Streamlit 项目 CMD 使用 streamlit run 并装 requirements 依赖")
    void dockerfile_streamlit(@TempDir Path dir) throws IOException {
        Files.write(dir.resolve("app.py"), "import streamlit".getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("requirements.txt"), "streamlit\n".getBytes(StandardCharsets.UTF_8));
        String df = generator.generate(dir);
        assertTrue(df.contains("pip install --no-cache-dir -i https://pypi.tuna.tsinghua.edu.cn/simple -r requirements.txt"));
        assertTrue(df.contains("streamlit run app.py --server.port ${PORT}"));
        assertFalse(df.contains("pip install .")); // 有 requirements 时不走 pyproject 安装
    }

    @Test
    @DisplayName("Dockerfile：Django 项目 CMD 使用 runserver")
    void dockerfile_django(@TempDir Path dir) throws IOException {
        Files.write(dir.resolve("manage.py"), "# django".getBytes(StandardCharsets.UTF_8));
        String df = generator.generate(dir);
        assertTrue(df.contains("python3 manage.py runserver 0.0.0.0:${PORT}"));
    }

    @Test
    @DisplayName("Dockerfile：仅 pyproject.toml 时用 pip install . 安装")
    void dockerfile_pyprojectInstall(@TempDir Path dir) throws IOException {
        Files.write(dir.resolve("pyproject.toml"), "[project]\n".getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("main.py"), "print('hi')".getBytes(StandardCharsets.UTF_8));
        String df = generator.generate(dir);
        assertTrue(df.contains("pip install --no-cache-dir -i https://pypi.tuna.tsinghua.edu.cn/simple ."));
        assertTrue(df.contains("python3 main.py --port ${PORT}"));
    }

    @Test
    @DisplayName("Dockerfile：Maven 模板包含阿里云镜像且使用多阶段构建")
    void dockerfile_maven(@TempDir Path dir) throws IOException {
        Files.write(dir.resolve("pom.xml"), "<project/>".getBytes(StandardCharsets.UTF_8));
        String df = generator.generate(dir);
        assertTrue(df.contains("maven.aliyun.com"));
        assertTrue(df.contains("eclipse-temurin:21-jre"));
    }

    @Test
    @DisplayName("Dockerfile：generate 对无法识别的工作区同样报 400")
    void dockerfile_unknown(@TempDir Path dir) {
        assertThrows(BusinessException.class, () -> generator.generate(dir));
    }
}
