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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 运行环境编排（方案 C：Docker 容器，替代原受限进程池）：
 * - 启动：定位工作目录（{@link SandboxWorkspaceManager}）→ 确保源码（同上）
 *   → 首次启动生成 scoring.Dockerfile 并构建镜像（{@link DockerfileGenerator} + {@link DockerContainerRunner}，
 *   镜像即缓存，重复启动秒级）→ 分配端口（{@link SandboxPortPool}）→ docker run
 *   → 端口健康探测（同上）→ RUNNING；
 * - 停止：容器日志留档到 run.log → 删除容器、释放端口；镜像保留作下次启动缓存；
 * - 容器文件系统一次性：应用内写入（如 H2 数据）随容器删除自动重置，无需手工清理；
 * - 后端重启导致的"僵尸 RUNNING"（DB 记录 RUNNING 但容器已消失）自动检测并允许重新启动；
 * - 代理访问：/api/projects/{id}/run/** → 127.0.0.1:{port}/**（见 RunProxyController）。
 */
@Service
public class RunEnvService {

    private static final Logger log = LoggerFactory.getLogger(RunEnvService.class);

    @Value("${app.run.build-timeout-ms:600000}")
    private long buildTimeoutMs;

    @Value("${app.run.health-timeout-ms:120000}")
    private long healthTimeoutMs;

    @Value("${app.run.container-memory:1g}")
    private String containerMemory;

    @Value("${app.run.container-cpus:1.5}")
    private String containerCpus;

    @Value("${app.run.data-dir:./data/projects}")
    private String dataDir;

    private final ProjectRepository projectRepository;
    private final ProjectService projectService;
    private final SandboxWorkspaceManager workspaceManager;
    private final DockerContainerRunner containerRunner;
    private final DockerfileGenerator dockerfileGenerator;
    private final SandboxPortPool portPool;

    /** projectId → 生命周期互斥锁：并发双击 start 会创建两个容器，必须串行化。 */
    private final ConcurrentHashMap<Long, Object> lifecycleLocks = new ConcurrentHashMap<>();

    /** 本实例分配的端口归属 port → projectId：僵尸纠正/停止时只释放自己名下的端口，防止误释放他项目端口。 */
    private final ConcurrentHashMap<Integer, Long> portOwners = new ConcurrentHashMap<>();

    public RunEnvService(ProjectRepository projectRepository,
                         ProjectService projectService,
                         SandboxWorkspaceManager workspaceManager,
                         DockerContainerRunner containerRunner,
                         DockerfileGenerator dockerfileGenerator,
                         SandboxPortPool portPool) {
        this.projectRepository = projectRepository;
        this.projectService = projectService;
        this.workspaceManager = workspaceManager;
        this.containerRunner = containerRunner;
        this.dockerfileGenerator = dockerfileGenerator;
        this.portPool = portPool;
    }

    /** 启动容器：教师可启动任意项目；学生仅已发布项目。同一项目并发启动/停止按 projectId 互斥。 */
    public ProjectView start(Long projectId, boolean admin, Long userId) {
        synchronized (lockOf(projectId)) {
            return doStart(projectId, admin, userId);
        }
    }

    private ProjectView doStart(Long projectId, boolean admin, Long userId) {
        Project p = requireProject(projectId);
        if (!admin && !isPublished(p.getStatus())) {
            throw new BusinessException(403, "项目未发布，不可运行");
        }
        if (p.getRunCommand() == null || p.getRunCommand().isBlank()) {
            throw new BusinessException(400,
                    "该项目类型不支持在线运行（如移动端/桌面应用），请通过项目 README 与演示材料评分");
        }
        if (p.getRunStatus() == RunStatus.RUNNING || p.getRunStatus() == RunStatus.STARTING) {
            if (containerRunner.containerRunning(projectId)) {
                return projectService.view(projectId, admin, userId);
            }
            // 僵尸状态：后端重启/容器被外部删除导致 DB 与实际不符，重置后继续启动
            log.info("项目 {} 状态为 {} 但容器不存在，重置后重新启动", projectId, p.getRunStatus());
            releasePortSafely(p.getRunPort(), projectId);
            p.setRunPort(null);
            p.setRunStatus(RunStatus.NOT_STARTED);
        }

        if (!containerRunner.dockerAvailable()) {
            throw new BusinessException(503,
                    "Docker 未运行，请先启动 Docker（macOS 可执行：colima start）");
        }

        Path workspace = workspaceManager.workspaceOf(p);
        if (workspace == null) {
            throw new BusinessException(500,
                    "未找到内置示例项目源码 sandbox-apps/library-system，请检查目录或配置 app.run.builtin-dir");
        }

        Integer allocatedPort = null;
        try {
            p.setRunStatus(RunStatus.STARTING);
            p.setRunPort(null);
            projectRepository.save(p);

            workspaceManager.ensureSource(p, workspace);
            Path artifactsDir = artifactsDirOf(p);
            Path logFile = artifactsDir.resolve("run.log");

            // 镜像即缓存：首次构建后重复启动跳过 docker build
            if (!containerRunner.imageExists(projectId)) {
                writeLogHeader(logFile, projectId, workspace);
                Path dockerfile = artifactsDir.resolve("scoring.Dockerfile");
                Files.writeString(dockerfile, dockerfileGenerator.generate(workspace), StandardCharsets.UTF_8);
                dockerfileGenerator.ensureDockerignore(workspace);
                containerRunner.buildImage(projectId, workspace, dockerfile, logFile, buildTimeoutMs);
            }

            int port = portPool.allocate();
            allocatedPort = port;
            portOwners.put(port, projectId);
            containerRunner.startContainer(projectId, port, containerMemory, containerCpus, logFile);

            if (!portPool.waitUntilOpen(port, healthTimeoutMs)) {
                containerRunner.appendContainerLogs(projectId, logFile);
                containerRunner.removeContainerQuietly(projectId);
                portPool.release(port);
                allocatedPort = null;
                p.setRunStatus(RunStatus.FAILED);
                p.setRunPort(null);
                projectRepository.save(p);
                log.warn("项目 {} 容器启动失败，日志：{}", projectId, logFile);
                throw new BusinessException(500, "容器启动失败（端口探测超时），请查看运行日志");
            }

            p.setRunStatus(RunStatus.RUNNING);
            p.setRunPort(port);
            projectRepository.save(p);
            allocatedPort = null; // 已落库为 RUNNING，后续由 stop 负责释放
            log.info("项目 {} 容器已启动：127.0.0.1:{}", projectId, port);
            return projectService.view(projectId, admin, userId);
        } catch (BusinessException e) {
            releasePortSafely(allocatedPort, projectId);
            throw e;
        } catch (Exception e) {
            releasePortSafely(allocatedPort, projectId);
            containerRunner.removeContainerQuietly(projectId);
            p.setRunStatus(RunStatus.FAILED);
            p.setRunPort(null);
            projectRepository.save(p);
            throw new BusinessException(500, "容器启动失败：" + e.getMessage());
        }
    }

    /** 停止/回收容器：日志留档 → 删除容器 → 释放端口；镜像保留作下次启动缓存。 */
    public ProjectView stop(Long projectId, boolean admin, Long userId) {
        synchronized (lockOf(projectId)) {
            Project p = requireProject(projectId);
            if (!admin && !isPublished(p.getStatus())) {
                throw new BusinessException(403, "项目未发布，不可操作");
            }
            Path logFile = artifactsDirOf(p).resolve("run.log");
            containerRunner.appendContainerLogs(projectId, logFile);
            containerRunner.removeContainerQuietly(projectId);
            releasePortSafely(p.getRunPort(), projectId);
            p.setRunStatus(RunStatus.STOPPED);
            p.setRunPort(null);
            projectRepository.save(p);
            log.info("项目 {} 容器已回收", projectId);
            return projectService.view(projectId, admin, userId);
        }
    }

    private Object lockOf(Long projectId) {
        return lifecycleLocks.computeIfAbsent(projectId, k -> new Object());
    }

    /** 释放端口：仅当该端口确属此项目（本实例分配）才回收，防止僵尸纠正时误释放其他项目的端口。 */
    private void releasePortSafely(Integer port, Long projectId) {
        if (port != null && portOwners.remove(port, projectId)) {
            portPool.release(port);
        }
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
        containerRunner.removeAllContainers();
        log.info("scoring-p* 容器已全部回收");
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

    /**
     * 构建产物目录：Git 项目为 data/projects/{id}/（workspace 同级，run.log/scoring.Dockerfile 存放处）；
     * 内置项目源码在仓库内不能写产物，统一落到 data/projects/{id}/artifacts/。
     */
    private Path artifactsDirOf(Project p) {
        try {
            if (!p.isBuiltin() && p.getSourcePath() != null && !p.getSourcePath().isBlank()) {
                Path ws = Paths.get(p.getSourcePath());
                if (ws.getParent() != null) {
                    Files.createDirectories(ws.getParent());
                    return ws.getParent();
                }
            }
            Path dir = Paths.get(dataDir, String.valueOf(p.getId()), "artifacts");
            Files.createDirectories(dir);
            return dir;
        } catch (Exception e) {
            // sourcePath 解析失败时回落默认位置
            try {
                Path dir = Paths.get(dataDir, String.valueOf(p.getId()), "artifacts");
                Files.createDirectories(dir);
                return dir;
            } catch (Exception ex) {
                throw new BusinessException(500, "无法创建运行产物目录：" + ex.getMessage());
            }
        }
    }

    /** 每轮构建在 run.log 顶部写入分隔头，便于区分多次构建/启动。 */
    private void writeLogHeader(Path logFile, Long projectId, Path workspace) {
        try {
            Files.createDirectories(logFile.getParent());
            Files.writeString(logFile,
                    "\n===== [" + LocalDateTime.now() + "] 构建项目 " + projectId
                            + " workspace=" + workspace + " =====\n",
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception ignored) {
            // 日志头写不进去不影响构建
        }
    }
}
