package com.example.scoring.service;

import com.example.scoring.common.BusinessException;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 按工作目录特征生成容器化所需的 scoring.Dockerfile（应用统一监听环境变量 PORT，
 * 由 DockerContainerRunner 以 -e PORT={port} 注入，宿主端口=容器端口）。
 * 支持技术栈与 ProjectImportService.detectRunCommand 的识别规则保持一致：
 * Node（package.json）/ Maven（pom.xml）/ Gradle（build.gradle）/ Python（requirements.txt|app.py|main.py）/ 静态页（index.html）。
 */
@Component
public class DockerfileGenerator {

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

    /**
     * 生成 Dockerfile 内容；无法识别技术栈抛 400（导入时已拦截，此处兜底）。
     */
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
        boolean hasRequirements = Files.exists(workspace.resolve("requirements.txt"));
        boolean hasApp = Files.exists(workspace.resolve("app.py"));
        boolean hasMain = Files.exists(workspace.resolve("main.py"));
        if (hasRequirements || hasApp || hasMain) {
            return pythonDockerfile(hasRequirements, hasApp);
        }
        if (Files.exists(workspace.resolve("index.html"))) {
            return staticDockerfile();
        }
        throw new BusinessException(400,
                "无法识别项目技术栈（未发现 package.json/pom.xml/build.gradle/requirements.txt/index.html）");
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

    /** Python：requirements.txt 存在时先装依赖（清华 PyPI 源）；入口 app.py 优先于 main.py。 */
    private String pythonDockerfile(boolean hasRequirements, boolean hasApp) {
        StringBuilder sb = new StringBuilder();
        sb.append("FROM python:3.12-slim\n")
                .append("WORKDIR /app\n");
        if (hasRequirements) {
            sb.append("COPY requirements.txt ./\n")
                    .append("RUN pip install --no-cache-dir -i https://pypi.tuna.tsinghua.edu.cn/simple -r requirements.txt\n");
        }
        sb.append("COPY . .\n")
                .append("ENV PORT=5000\n")
                .append("CMD [\"sh\", \"-c\", \"python3 ")
                .append(hasApp ? "app.py" : "main.py")
                .append(" --port ${PORT}\"]\n");
        return sb.toString();
    }

    /** 静态页：python http.server 托管当前目录。 */
    private String staticDockerfile() {
        return """
                FROM python:3.12-alpine
                WORKDIR /app
                COPY . .
                ENV PORT=8080
                CMD ["sh", "-c", "python3 -m http.server ${PORT}"]
                """;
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
