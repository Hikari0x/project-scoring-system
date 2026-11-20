package com.example.scoring.service;

import com.example.scoring.common.BusinessException;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 技术栈识别 + 容器化 scoring.Dockerfile 生成（应用统一监听环境变量 PORT，
 * 由 DockerContainerRunner 以 -e PORT={port} 注入，宿主端口=容器端口）。
 *
 * <p>识别规则是导入（run_command 元数据）与构建（Dockerfile CMD）的唯一权威：
 * Node（package.json）/ Maven（pom.xml）/ Gradle（build.gradle）/ Python / 静态页（index.html，
 * 根目录或 dist/build/public/docs/web 子目录）/ 其他（null，不可运行仅评分）。
 * 三端项目约定（web/server/mobile）：web/ 挂 index.html 即可在线运行，mobile/ 等不支持运行。
 * Python 识别（v1.11 扩展）：
 * <ul>
 *   <li>标志文件：requirements.txt / pyproject.toml / setup.py / Pipfile / poetry.lock / manage.py；</li>
 *   <li>入口优先级：manage.py（Django）→ app.py/main.py/server.py/run.py/wsgi.py/asgi.py → 根目录唯一 .py；</li>
 *   <li>框架感知：依赖声明含 streamlit/gradio 时生成对应启动方式；Django 用 runserver。</li>
 * </ul>
 */
@Component
public class DockerfileGenerator {

    /** Python 常见入口，按惯例优先级排列。 */
    private static final List<String> PYTHON_COMMON_ENTRIES =
            List.of("app.py", "main.py", "server.py", "run.py", "wsgi.py", "asgi.py");

    /**
     * 静态站识别目录：根目录无 index.html 时按序查找（游戏/前端构建产物的典型形态）。
     * web 用于三端项目约定（web/server/mobile）——纯静态 Web 端挂 web/index.html 即可在线运行。
     */
    private static final List<String> STATIC_INDEX_DIRS = List.of("dist", "build", "public", "docs", "web");

    /** .dockerignore 内容：排除依赖产物与本地数据，避免拷贝进镜像、拖慢构建。 */
    static final String DOCKERIGNORE = """
            node_modules
            target
            build
            .git
            .idea
            *.log
            data
            __pycache__
            .venv
            """;

    /** Python 依赖安装源（清华 PyPI）。 */
    private static final String PIP_INDEX = "https://pypi.tuna.tsinghua.edu.cn/simple";

    // ==================== 技术栈识别（导入与构建共用） ====================

    /**
     * 识别技术栈并生成启动命令（{port} 占位符，导入时存为 run_command 元数据）。
     * 无法识别抛 400。
     */
    public String detectRunCommand(Path workspace) {
        String cmd = tryDetectRunCommand(workspace);
        if (cmd == null) {
            throw new BusinessException(400,
                    "无法识别项目技术栈（未发现 package.json/pom.xml/build.gradle/Python 标志文件/index.html）");
        }
        return cmd;
    }

    /**
     * 同 {@link #detectRunCommand}，但无法识别时返回 null 而非抛错：
     * v1.12 起移动端/桌面/游戏等不可运行项目也允许导入（runnable=false，仅评分不运行），
     * 由导入流程用本方法判断可运行性。
     */
    public String tryDetectRunCommand(Path workspace) {
        if (Files.exists(workspace.resolve("package.json"))) {
            return "npm run dev -- --host 0.0.0.0 --port {port}";
        }
        if (Files.exists(workspace.resolve("pom.xml"))
                || Files.exists(workspace.resolve("build.gradle"))) {
            return "java -jar $(ls target/*.jar | head -1) --server.port={port}";
        }
        String entry = pythonEntry(workspace);
        if (entry != null) {
            return switch (pythonRunMode(workspace, entry)) {
                case DJANGO -> "python3 manage.py runserver 0.0.0.0:{port}";
                case STREAMLIT -> "streamlit run " + entry + " --server.port {port} --server.address 0.0.0.0";
                case GRADIO -> "GRADIO_SERVER_PORT={port} python3 " + entry;
                case PLAIN -> "python3 " + entry + " --port {port}";
            };
        }
        if (Files.exists(workspace.resolve("index.html"))) {
            return "python3 -m http.server {port}";
        }
        // 游戏/前端构建产物：根目录无 index.html 但 dist/build/public/docs 里有 → 托管该子目录
        for (String dir : STATIC_INDEX_DIRS) {
            if (Files.isRegularFile(workspace.resolve(dir).resolve("index.html"))) {
                return "python3 -m http.server {port} -d " + dir;
            }
        }
        return null; // 鸿蒙/桌面/游戏等不可运行项目
    }

    /** Python 入口识别：Django 优先，其次常见入口名，最后根目录唯一 .py 兜底；非 Python 项目返回 null。 */
    public String pythonEntry(Path workspace) {
        if (Files.exists(workspace.resolve("manage.py"))) {
            return "manage.py"; // Django 项目结构
        }
        for (String name : PYTHON_COMMON_ENTRIES) {
            if (Files.exists(workspace.resolve(name))) {
                return name;
            }
        }
        List<String> rootPy = rootPythonFiles(workspace);
        if (rootPy.size() == 1) {
            return rootPy.get(0); // 单文件脚本项目：唯一 .py 即入口
        }
        return null;
    }

    /** 是否 Python 项目：有标志文件（入口可能缺失，由调用方给出明确报错）。 */
    public boolean isPythonProject(Path workspace) {
        if (Files.exists(workspace.resolve("requirements.txt"))
                || Files.exists(workspace.resolve("pyproject.toml"))
                || Files.exists(workspace.resolve("setup.py"))
                || Files.exists(workspace.resolve("Pipfile"))
                || Files.exists(workspace.resolve("poetry.lock"))) {
            return true;
        }
        return !rootPythonFiles(workspace).isEmpty();
    }

    /** Python 运行模式：Django（manage.py）→ 依赖声明中的框架线索（streamlit/gradio）→ 普通脚本。 */
    private PythonRunMode pythonRunMode(Path workspace, String entry) {
        if ("manage.py".equals(entry)) {
            return PythonRunMode.DJANGO;
        }
        String deps = readText(workspace.resolve("requirements.txt"))
                + "\n" + readText(workspace.resolve("pyproject.toml"));
        String lower = deps.toLowerCase();
        if (lower.contains("streamlit")) {
            return PythonRunMode.STREAMLIT;
        }
        if (lower.contains("gradio")) {
            return PythonRunMode.GRADIO;
        }
        return PythonRunMode.PLAIN;
    }

    private enum PythonRunMode { PLAIN, DJANGO, STREAMLIT, GRADIO }

    // ==================== Dockerfile 生成 ====================

    /** 生成 Dockerfile 内容；无法识别技术栈抛 400（导入时已拦截，此处兜底）。 */
    public String generate(Path workspace) {
        if (Files.exists(workspace.resolve("package.json"))) {
            return nodeDockerfile();
        }
        if (Files.exists(workspace.resolve("pom.xml"))) {
            return mavenDockerfile();
        }
        if (Files.exists(workspace.resolve("build.gradle"))) {
            return gradleDockerfile();
        }
        String entry = pythonEntry(workspace);
        if (entry != null) {
            return pythonDockerfile(workspace, entry);
        }
        if (Files.exists(workspace.resolve("index.html"))) {
            return staticDockerfile(null);
        }
        // 游戏/前端构建产物：托管 dist/build/public/docs 子目录
        for (String dir : STATIC_INDEX_DIRS) {
            if (Files.isRegularFile(workspace.resolve(dir).resolve("index.html"))) {
                return staticDockerfile(dir);
            }
        }
        throw new BusinessException(400,
                "无法识别项目技术栈（未发现 package.json/pom.xml/build.gradle/Python 标志文件/index.html）");
    }

    /** Node：npmmirror 源 + npm install 分层缓存，npm run dev 起开发服务并监听 PORT。 */
    private String nodeDockerfile() {
        return """
                FROM node:20-alpine
                WORKDIR /app
                RUN npm config set registry https://registry.npmmirror.com
                COPY package*.json ./
                RUN npm install --no-audit --no-fund
                COPY . .
                ENV PORT=3000 HOST=0.0.0.0
                CMD ["sh", "-c", "npm run dev -- --host 0.0.0.0 --port ${PORT}"]
                """;
    }

    /** Maven：阿里云镜像源加速依赖拉取，多阶段构建，jar 复制为 app.jar（grep -v 排除 sources 包），运行阶段仅含 JRE。 */
    private String mavenDockerfile() {
        return """
                FROM maven:3.9-eclipse-temurin-21 AS build
                WORKDIR /app
                RUN mkdir -p /root/.m2 \\
                    && printf '<settings><mirrors><mirror><id>aliyun</id><mirrorOf>central</mirrorOf><url>https://maven.aliyun.com/repository/public</url></mirror></mirrors></settings>' > /root/.m2/settings.xml
                COPY pom.xml ./
                RUN mvn -q -B dependency:go-offline
                COPY src ./src
                RUN mvn -q -B package -DskipTests \\
                    && cp "$(ls target/*.jar | grep -v sources | head -1)" app.jar
                FROM eclipse-temurin:21-jre
                WORKDIR /app
                COPY --from=build /app/app.jar app.jar
                ENV PORT=8080
                CMD ["sh", "-c", "java -jar app.jar --server.port=${PORT}"]
                """;
    }

    /** Gradle：腾讯云镜像源加速依赖拉取，多阶段构建，产物取 build/libs 下第一个非 plain jar。 */
    private String gradleDockerfile() {
        return """
                FROM gradle:8-jdk21 AS build
                WORKDIR /app
                RUN mkdir -p /root/.gradle \\
                    && printf 'allprojects { repositories { maven { url "https://mirrors.cloud.tencent.com/nexus/repository/maven-public/" } } }' > /root/.gradle/init.gradle
                COPY . .
                RUN gradle build -x test --no-daemon -I /root/.gradle/init.gradle \\
                    && cp "$(ls build/libs/*.jar | grep -v plain | head -1)" app.jar
                FROM eclipse-temurin:21-jre
                WORKDIR /app
                COPY --from=build /app/app.jar app.jar
                ENV PORT=8080
                CMD ["sh", "-c", "java -jar app.jar --server.port=${PORT}"]
                """;
    }

    /**
     * Python：requirements.txt 装依赖（清华源）；pyproject.toml 项目用 pip install . 装包及依赖。
     * 启动方式按运行模式：Django runserver / streamlit run / GRADIO_SERVER_PORT 环境注入 / 普通 python 入口。
     */
    private String pythonDockerfile(Path workspace, String entry) {
        boolean hasRequirements = Files.exists(workspace.resolve("requirements.txt"));
        boolean hasPyproject = Files.exists(workspace.resolve("pyproject.toml"));
        PythonRunMode mode = pythonRunMode(workspace, entry);
        StringBuilder sb = new StringBuilder();
        sb.append("FROM python:3.12-slim\n")
                .append("WORKDIR /app\n");
        if (hasRequirements) {
            sb.append("COPY requirements.txt ./\n")
                    .append("RUN pip install --no-cache-dir -i ").append(PIP_INDEX)
                    .append(" -r requirements.txt\n");
        }
        sb.append("COPY . .\n");
        if (!hasRequirements && hasPyproject) {
            sb.append("RUN pip install --no-cache-dir -i ").append(PIP_INDEX).append(" .\n");
        }
        sb.append("ENV PORT=5000\n")
                .append("CMD [\"sh\", \"-c\", \"");
        switch (mode) {
            case DJANGO -> sb.append("python3 manage.py runserver 0.0.0.0:${PORT}");
            case STREAMLIT -> sb.append("streamlit run ").append(entry)
                    .append(" --server.port ${PORT} --server.address 0.0.0.0");
            case GRADIO -> sb.append("GRADIO_SERVER_PORT=${PORT} python3 ").append(entry);
            case PLAIN -> sb.append("python3 ").append(entry).append(" --port ${PORT}");
        }
        sb.append("\"]\n");
        return sb.toString();
    }

    /** 静态页：python http.server 托管当前目录（subdir 非空时托管构建产物子目录，如游戏 dist/）。 */
    private String staticDockerfile(String subdir) {
        String serve = subdir == null
                ? "python3 -m http.server ${PORT}"
                : "python3 -m http.server ${PORT} -d " + subdir;
        return "FROM python:3.12-alpine\n"
                + "WORKDIR /app\n"
                + "COPY . .\n"
                + "ENV PORT=8080\n"
                + "CMD [\"sh\", \"-c\", \"" + serve + "\"]\n";
    }

    // ==================== 工具 ====================

    /** 根目录下所有 .py 文件名（排序保证选择稳定；流式读取完毕即关闭）。 */
    private List<String> rootPythonFiles(Path workspace) {
        try (var stream = Files.list(workspace)) {
            List<String> names = new ArrayList<>();
            stream.forEach(p -> {
                String n = p.getFileName().toString();
                if (n.endsWith(".py")) {
                    names.add(n);
                }
            });
            names.sort(String::compareTo);
            return names;
        } catch (IOException e) {
            return List.of();
        }
    }

    /** 读文本文件内容（>2MB 或不存在返回空串，识别用途足够）。 */
    private String readText(Path file) {
        if (!Files.isRegularFile(file)) {
            return "";
        }
        try {
            if (Files.size(file) > 2 * 1024 * 1024) {
                return "";
            }
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    /** 首次构建前把 .dockerignore 写入工作目录（已存在则不覆盖用户文件）。 */
    public void ensureDockerignore(Path workspace) {
        Path ignore = workspace.resolve(".dockerignore");
        if (Files.exists(ignore)) {
            return;
        }
        try {
            Files.writeString(ignore, DOCKERIGNORE, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // 写入失败仅影响构建速度，不影响正确性
        }
    }
}
