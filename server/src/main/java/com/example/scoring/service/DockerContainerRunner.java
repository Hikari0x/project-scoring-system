package com.example.scoring.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Docker 容器执行器：docker CLI 的统一封装（替代原受限进程池方案）。
 * - 镜像/容器命名约定：scoring-p{projectId}，镜像即缓存（删除项目时连同清理）；
 * - 所有命令输出统一追加到 run.log（构建过程、运行报错可追溯）；
 * - 提供静默清理方法（removeContainerQuietly/removeImage）：Docker 不可用或资源不存在时不抛异常，
 *   保证"删除项目"这类清理流程不被阻断。
 */
@Component
public class DockerContainerRunner {

    private static final Logger log = LoggerFactory.getLogger(DockerContainerRunner.class);

    /** 容器名/镜像名统一前缀；多实例共用同一 Docker daemon 时可通过配置隔离（如 E2E 用 scoring-e2e-p）。 */
    @Value("${app.run.container-prefix:scoring-p}")
    private String namePrefix;

    @Value("${app.run.docker-info-timeout-ms:10000}")
    private long dockerInfoTimeoutMs;

    /** 本 JVM 实例启动且尚未删除的 projectId 集合：@PreDestroy 只回收自己的，避免误杀同前缀其他实例。 */
    private final Set<Long> startedContainers = ConcurrentHashMap.newKeySet();

    /** docker CLI 是否可用且守护进程在运行（docker info 退出码 0）。 */
    public boolean dockerAvailable() {
        try {
            Process p = new ProcessBuilder("docker", "info")
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            if (!p.waitFor(dockerInfoTimeoutMs, TimeUnit.MILLISECONDS)) {
                p.destroyForcibly();
                return false;
            }
            return p.exitValue() == 0;
        } catch (IOException e) {
            return false; // CLI 未安装
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public String imageName(Long projectId) {
        return namePrefix + projectId;
    }

    public String containerName(Long projectId) {
        return namePrefix + projectId;
    }

    /** 镜像是否已构建（作为构建缓存判断：已构建则跳过 docker build）。 */
    public boolean imageExists(Long projectId) {
        return inspectOk("image", imageName(projectId));
    }

    /** 容器是否正在运行。 */
    public boolean containerRunning(Long projectId) {
        try {
            Process p = new ProcessBuilder("docker", "inspect", "-f", "{{.State.Running}}",
                            containerName(projectId))
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            if (!p.waitFor(dockerInfoTimeoutMs, TimeUnit.MILLISECONDS)) {
                p.destroyForcibly();
                return false;
            }
            if (p.exitValue() != 0) {
                return false; // 容器不存在
            }
            return true;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** 构建镜像：docker build -f <dockerfile> -t scoring-p{id} <context>；输出追加到 logFile。 */
    public void buildImage(Long projectId, Path contextDir, Path dockerfile, Path logFile, long timeoutMs)
            throws IOException, InterruptedException {
        runBlocking(Arrays.asList(
                        "docker", "build",
                        "-f", dockerfile.toAbsolutePath().toString(),
                        "-t", imageName(projectId),
                        contextDir.toAbsolutePath().toString()),
                logFile, timeoutMs, "镜像构建超时");
    }

    /**
     * 启动容器：先删同名残留（崩溃遗留的孤儿容器会让 docker run 报"名称已占用"），
     * 再 docker run -d --name scoring-p{id} -p 127.0.0.1:port:port -e PORT=port 限内存/CPU。
     * 容器内应用监听 PORT 环境变量（由生成的 Dockerfile 约定），宿主端口=容器端口（仅绑回环，
     * 公网部署不暴露运行端口，统一走后端代理），代理层无需改动。
     */
    public String startContainer(Long projectId, int port, String memory, String cpus, Path logFile)
            throws IOException, InterruptedException {
        removeContainerQuietly(projectId); // 同名孤儿容器：同项目历史实例，可安全覆盖
        List<String> cmd = new ArrayList<>(Arrays.asList(
                "docker", "run", "-d",
                "--name", containerName(projectId),
                "-p", "127.0.0.1:" + port + ":" + port,
                "-e", "PORT=" + port,
                "--memory", memory,
                "--cpus", cpus,
                "--restart", "no"));
        cmd.add(imageName(projectId));
        String containerId = runBlocking(cmd, logFile, 60_000, "容器启动超时");
        startedContainers.add(projectId);
        return containerId;
    }

    /** 容器日志尾部追加到 logFile（回收前留档，方便教师排障）。 */
    public void appendContainerLogs(Long projectId, Path logFile) {
        try {
            runBlocking(Arrays.asList("docker", "logs", "--tail", "200", containerName(projectId)),
                    logFile, 15_000, "读取容器日志超时");
        } catch (Exception e) {
            log.debug("读取容器 {} 日志失败（忽略）：{}", containerName(projectId), e.getMessage());
        }
    }

    /** 删除容器（docker rm -f）。容器不存在视为成功（幂等）。 */
    public void removeContainer(Long projectId, Path logFile) throws IOException, InterruptedException {
        try {
            runBlocking(Arrays.asList("docker", "rm", "-f", containerName(projectId)),
                    logFile, 30_000, "删除容器超时");
        } catch (IOException e) {
            if (isNoSuchResource(e)) {
                return;
            }
            throw e;
        }
    }

    /** 静默删除容器：Docker 不可用/容器不存在时不抛异常（项目删除清理流程用）。 */
    public void removeContainerQuietly(Long projectId) {
        try {
            removeContainer(projectId, null);
            startedContainers.remove(projectId);
        } catch (Exception e) {
            log.warn("清理容器 {} 失败（忽略，Docker 可能未启动）：{}", containerName(projectId), e.getMessage());
        }
    }

    /** 删除镜像（docker rmi -f）。镜像不存在视为成功（幂等）。 */
    public void removeImage(Long projectId) throws IOException, InterruptedException {
        try {
            runBlocking(Arrays.asList("docker", "rmi", "-f", imageName(projectId)),
                    null, 60_000, "删除镜像超时");
        } catch (IOException e) {
            if (isNoSuchResource(e)) {
                return;
            }
            throw e;
        }
    }

    /** 静默删除镜像。 */
    public void removeImageQuietly(Long projectId) {
        try {
            removeImage(projectId);
        } catch (Exception e) {
            log.warn("清理镜像 {} 失败（忽略）：{}", imageName(projectId), e.getMessage());
        }
    }

    /** 服务关闭时回收容器：只删**本实例启动的**（同前缀的其他 JVM 实例——如测试——互不干扰），
     *  镜像保留作构建缓存；崩溃遗留的孤儿容器由下次启动同名覆盖（startContainer 先删后起）与
     *  e2e-reset.sh 前缀批量清理兜底。 */
    public void removeAllContainers() {
        for (Long id : new ArrayList<>(startedContainers)) {
            removeContainerQuietly(id);
        }
        if (!startedContainers.isEmpty()) {
            log.info("已回收本实例启动的 {} 个容器", startedContainers.size());
        }
        startedContainers.clear();
    }

    // ---------- 内部 ----------

    /**
     * 前台阻塞执行：stdout+stderr 追加到 logFile（可空=丢弃），超时或非零退出码抛 IOException。
     * 返回 stdout 内容（如 docker run 的容器 id）。
     */
    private String runBlocking(List<String> command, Path logFile, long timeoutMs, String timeoutMessage)
            throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(true);
        if (logFile != null) {
            Files.createDirectories(logFile.getParent());
            pb.redirectOutput(ProcessBuilder.Redirect.appendTo(logFile.toFile()));
        } else {
            pb.redirectOutput(ProcessBuilder.Redirect.PIPE);
        }
        Process p = pb.start();
        String stdout = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean done = p.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
        if (!done) {
            p.destroyForcibly();
            throw new IOException(timeoutMessage + "：" + String.join(" ", command));
        }
        if (p.exitValue() != 0) {
            throw new IOException("命令执行失败（退出码 " + p.exitValue() + "）："
                    + String.join(" ", command));
        }
        return stdout.trim();
    }

    private boolean inspectOk(String subcommand, String name) {
        try {
            Process p = new ProcessBuilder("docker", subcommand, "inspect", name)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            if (!p.waitFor(dockerInfoTimeoutMs, TimeUnit.MILLISECONDS)) {
                p.destroyForcibly();
                return false;
            }
            return p.exitValue() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** docker CLI 对不存在资源的报错（No such container/image）。 */
    private boolean isNoSuchResource(IOException e) {
        String m = String.valueOf(e.getMessage());
        return m.contains("No such") || m.contains("non-empty");
    }
}
