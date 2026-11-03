package com.example.scoring.service;

import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.Project;
import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.RunStatus;
import com.example.scoring.domain.repository.ProjectRepository;
import com.example.scoring.dto.ProjectView;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 沙箱运行环境（方案 B：受限进程池，无 Docker 亦可运行）：
 * - 启动：准备源码（缺失时重新 clone）→ 安装依赖/打包（npm install / mvn package，超时保护）
 *   → 分配端口（18000~18100）→ 按 runCommand 启动进程 → 端口健康探测 → RUNNING；
 * - 停止：结束进程树，释放端口；内置项目（图书系统）同时删除工作目录下 data/ 实现一次性数据库重置；
 * - 打分与回收解耦：本服务只管理运行生命周期，与评分接口无关。
 * 代理访问：/api/projects/{id}/run/** → 127.0.0.1:{port}/**（见 RunProxyController）。
 */
@Service
public class RunEnvService {

    private static final Logger log = LoggerFactory.getLogger(RunEnvService.class);

    @Value("${app.run.data-dir:./data/projects}")
    private String dataDir;

    @Value("${app.run.port-min:18000}")
    private int portMin;

    @Value("${app.run.port-max:18100}")
    private int portMax;

    @Value("${app.run.prepare-timeout-ms:300000}")
    private long prepareTimeoutMs;

    @Value("${app.run.health-timeout-ms:120000}")
    private long healthTimeoutMs;

    private final ProjectRepository projectRepository;
    private final ProjectService projectService;

    /** projectId → 运行中的进程 */
    private final Map<Long, Process> processes = new ConcurrentHashMap<>();

    public RunEnvService(ProjectRepository projectRepository, ProjectService projectService) {
        this.projectRepository = projectRepository;
        this.projectService = projectService;
    }

    /** 启动沙箱：管理员可启动任意项目；普通用户仅已发布项目。 */
    public ProjectView start(Long projectId, boolean admin) {
        Project p = requireProject(projectId);
        if (!admin && !isPublished(p.getStatus())) {
            throw new BusinessException(403, "项目未发布，不可运行");
        }
        if (p.getRunStatus() == RunStatus.RUNNING || p.getRunStatus() == RunStatus.STARTING) {
            return projectService.view(projectId, admin);
        }

        try {
            p.setRunStatus(RunStatus.STARTING);
            p.setRunPort(null);
            projectRepository.save(p);

            Path workspace = workspaceOf(p);
            ensureSource(p, workspace);
            prepareDependencies(workspace);

            int port = allocatePort();
            String command = buildCommand(p, workspace, port);
            Path logFile = workspace.getParent().resolve("run.log");
            Process proc = spawn(command, workspace, logFile);
            processes.put(projectId, proc);

            if (!waitForPort(port, healthTimeoutMs)) {
                killProcess(proc);
                processes.remove(projectId);
                p.setRunStatus(RunStatus.FAILED);
                p.setRunPort(null);
                projectRepository.save(p);
                log.warn("项目 {} 启动失败，日志：{}", projectId, logFile);
                throw new BusinessException(500, "沙箱启动失败（端口探测超时），请查看运行日志");
            }

            p.setRunStatus(RunStatus.RUNNING);
            p.setRunPort(port);
            projectRepository.save(p);
            log.info("项目 {} 沙箱已启动：127.0.0.1:{}", projectId, port);
            return projectService.view(projectId, admin);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            p.setRunStatus(RunStatus.FAILED);
            p.setRunPort(null);
            projectRepository.save(p);
            throw new BusinessException(500, "沙箱启动失败：" + e.getMessage());
        }
    }

    /** 停止/回收沙箱：结束进程树、释放端口；内置项目重置一次性数据库。 */
    public ProjectView stop(Long projectId, boolean admin) {
        Project p = requireProject(projectId);
        if (!admin && !isPublished(p.getStatus())) {
            throw new BusinessException(403, "项目未发布，不可操作");
        }
        Process proc = processes.remove(projectId);
        if (proc != null) {
            killProcess(proc);
        }
        if (p.isBuiltin() && p.getSourcePath() != null) {
            deleteRecursively(Paths.get(p.getSourcePath(), "data"));
        }
        p.setRunStatus(RunStatus.STOPPED);
        p.setRunPort(null);
        projectRepository.save(p);
        log.info("项目 {} 沙箱已回收", projectId);
        return projectService.view(projectId, admin);
    }

    /** 代理层查询运行端口；未运行返回 null。 */
    public Integer runningPort(Long projectId) {
        return projectRepository.findById(projectId)
                .filter(p -> p.getRunStatus() == RunStatus.RUNNING)
                .map(Project::getRunPort)
                .orElse(null);
    }

    @PreDestroy
    public void shutdown() {
        processes.values().forEach(this::killProcess);
        processes.clear();
        log.info("沙箱进程已全部回收");
    }

    // ---------- 内部 ----------

    private Project requireProject(Long id) {
        return projectRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "项目不存在"));
    }

    private boolean isPublished(ProjectStatus status) {
        return status == ProjectStatus.PENDING
                || status == ProjectStatus.SCORING
                || status == ProjectStatus.FINISHED;
    }

    private Path workspaceOf(Project p) {
        if (p.getSourcePath() != null && !p.getSourcePath().isBlank()) {
            return Paths.get(p.getSourcePath());
        }
        return Paths.get(dataDir, String.valueOf(p.getId()), "workspace");
    }

    /** 源码缺失时：内置项目报错；Git 项目重新 clone。 */
    private void ensureSource(Project p, Path workspace) throws IOException, InterruptedException {
        if (Files.exists(workspace) && Files.list(workspace).findAny().isPresent()) {
            return;
        }
        if (p.isBuiltin()) {
            throw new BusinessException(500, "内置项目源码缺失：" + workspace);
        }
        Files.createDirectories(workspace.getParent());
        log.info("工作目录缺失，重新 clone {}", p.getRepoUrl());
        ProcessBuilder pb = new ProcessBuilder("git", "clone", "--depth", "1",
                p.getRepoUrl(), workspace.toString());
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        Process p2 = pb.start();
        boolean done = p2.waitFor(180, TimeUnit.SECONDS);
        if (!done) {
            p2.destroyForcibly();
            throw new IOException("git clone 超时");
        }
        if (p2.exitValue() != 0) {
            throw new IOException("git clone 退出码 " + p2.exitValue());
        }
    }

    /** 依赖准备：maven 打包（缺 target/*.jar 时）、npm install（缺 node_modules 时）。 */
    private void prepareDependencies(Path workspace) throws IOException, InterruptedException {
        if (Files.exists(workspace.resolve("pom.xml"))) {
            boolean hasJar = Files.exists(workspace.resolve("target"))
                    && Files.list(workspace.resolve("target"))
                    .anyMatch(f -> f.toString().endsWith(".jar"));
            if (!hasJar) {
                log.info("检测到 Maven 项目，执行打包（可能耗时）");
                runWithTimeout(workspace, "mvn -q -DskipTests package", prepareTimeoutMs);
            }
        }
        if (Files.exists(workspace.resolve("package.json"))) {
            if (!Files.exists(workspace.resolve("node_modules"))) {
                log.info("检测到 Node 项目，执行 npm install（可能耗时）");
                runWithTimeout(workspace, "npm install", prepareTimeoutMs);
            }
        }
    }

    private void runWithTimeout(Path workspace, String command, long timeoutMs)
            throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder("bash", "-c", command);
        pb.directory(workspace.toFile());
        // 显式指定 JAVA_HOME（后端进程自身 JDK），避免 PATH 中 jenv shim 干扰 mvn
        pb.environment().put("JAVA_HOME", System.getProperty("java.home"));
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        Process p = pb.start();
        boolean done = p.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
        if (!done) {
            p.destroyForcibly();
            throw new IOException("命令超时：" + command);
        }
        if (p.exitValue() != 0) {
            throw new IOException("命令执行失败（" + p.exitValue() + "）：" + command);
        }
    }

    private String buildCommand(Project p, Path workspace, int port) {
        String cmd = p.getRunCommand();
        if (cmd == null || cmd.isBlank()) {
            throw new BusinessException(500, "项目未配置启动命令");
        }
        return cmd.replace("{port}", String.valueOf(port));
    }

    private Process spawn(String command, Path workspace, Path logFile) throws IOException {
        Files.createDirectories(logFile.getParent());
        // 命令中的 `java` 一律解析为后端进程自身的 JDK（绕开 PATH 中 jenv 等 shim 干扰）
        command = resolveJava(command);
        ProcessBuilder pb = new ProcessBuilder("bash", "-c", command);
        pb.directory(workspace.toFile());
        pb.environment().put("JAVA_HOME", System.getProperty("java.home"));
        pb.redirectOutput(logFile.toFile());
        pb.redirectError(logFile.toFile());
        return pb.start();
    }

    /** 将命令中独立的 `java` 调用替换为后端 JVM 的绝对路径 java。 */
    private String resolveJava(String command) {
        String javaBin = System.getProperty("java.home") + "/bin/java";
        return command.replaceAll("(?<=^|[\\s;&|])java(?=\\s)", javaBin);
    }

    /** 在 18000~18100 区间找一个可用端口。 */
    private int allocatePort() throws IOException {
        for (int port = portMin; port <= portMax; port++) {
            try (ServerSocket ss = new ServerSocket(port)) {
                return port;
            } catch (IOException ignored) {
                // 端口被占用，继续
            }
        }
        throw new IOException("无可用沙箱端口（" + portMin + "~" + portMax + "）");
    }

    private boolean waitForPort(int port, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (portOpen(port)) {
                return true;
            }
            Thread.sleep(1000);
        }
        return false;
    }

    private boolean portOpen(int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 1000);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private void killProcess(Process process) {
        if (process == null) {
            return;
        }
        try {
            process.descendants().forEach(ProcessHandle::destroy);
            process.destroy();
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void deleteRecursively(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (var stream = Files.walk(dir)) {
            stream.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
            log.info("已重置内置项目数据目录：{}", dir);
        } catch (IOException e) {
            log.warn("重置数据目录失败：{}", e.getMessage());
        }
    }
}
