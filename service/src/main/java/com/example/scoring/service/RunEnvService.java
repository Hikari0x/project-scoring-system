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

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 沙箱运行环境（方案 B：受限进程池，无 Docker 亦可运行）—— 只做生命周期编排：
 * - 启动：定位工作目录（{@link SandboxWorkspaceManager}）→ 准备源码与依赖（同上）
 *   → 分配端口（{@link SandboxPortPool}）→ 按 runCommand 启动进程（{@link SandboxProcessRunner}）
 *   → 端口健康探测（同上）→ RUNNING；
 * - 停止：结束进程树，释放端口；内置项目同时删除 data/ 实现一次性数据库重置；
 * - 打分与回收解耦：本服务只管理运行生命周期，与评分接口无关。
 * 代理访问：/api/projects/{id}/run/** → 127.0.0.1:{port}/**（见 RunProxyController）。
 */
@Service
public class RunEnvService {

    private static final Logger log = LoggerFactory.getLogger(RunEnvService.class);

    @Value("${app.run.prepare-timeout-ms:300000}")
    private long prepareTimeoutMs;

    @Value("${app.run.health-timeout-ms:120000}")
    private long healthTimeoutMs;

    private final ProjectRepository projectRepository;
    private final ProjectService projectService;
    private final SandboxWorkspaceManager workspaceManager;
    private final SandboxProcessRunner processRunner;
    private final SandboxPortPool portPool;

    /** projectId → 运行中的进程 */
    private final Map<Long, Process> processes = new ConcurrentHashMap<>();

    public RunEnvService(ProjectRepository projectRepository,
                         ProjectService projectService,
                         SandboxWorkspaceManager workspaceManager,
                         SandboxProcessRunner processRunner,
                         SandboxPortPool portPool) {
        this.projectRepository = projectRepository;
        this.projectService = projectService;
        this.workspaceManager = workspaceManager;
        this.processRunner = processRunner;
        this.portPool = portPool;
    }

    /** 启动沙箱：教师可启动任意项目；学生仅已发布项目。 */
    public ProjectView start(Long projectId, boolean admin, Long userId) {
        Project p = requireProject(projectId);
        if (!admin && !isPublished(p.getStatus())) {
            throw new BusinessException(403, "项目未发布，不可运行");
        }
        if (p.getRunStatus() == RunStatus.RUNNING || p.getRunStatus() == RunStatus.STARTING) {
            return projectService.view(projectId, admin, userId);
        }

        Path workspace = workspaceManager.workspaceOf(p);
        if (workspace == null) {
            throw new BusinessException(500,
                    "未找到内置示例项目源码 sandbox-apps/library-system，请检查目录或配置 app.run.builtin-dir");
        }

        try {
            p.setRunStatus(RunStatus.STARTING);
            p.setRunPort(null);
            projectRepository.save(p);

            workspaceManager.ensureSource(p, workspace);
            workspaceManager.prepareDependencies(workspace, prepareTimeoutMs);

            int port = portPool.allocate();
            String command = buildCommand(p, port);
            Path logFile = workspace.getParent().resolve("run.log");
            Process proc = processRunner.spawn(command, workspace, logFile);
            processes.put(projectId, proc);

            if (!portPool.waitUntilOpen(port, healthTimeoutMs)) {
                processRunner.kill(proc);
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
            return projectService.view(projectId, admin, userId);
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
    public ProjectView stop(Long projectId, boolean admin, Long userId) {
        Project p = requireProject(projectId);
        if (!admin && !isPublished(p.getStatus())) {
            throw new BusinessException(403, "项目未发布，不可操作");
        }
        Process proc = processes.remove(projectId);
        if (proc != null) {
            processRunner.kill(proc);
        }
        workspaceManager.resetBuiltinData(p);
        p.setRunStatus(RunStatus.STOPPED);
        p.setRunPort(null);
        projectRepository.save(p);
        log.info("项目 {} 沙箱已回收", projectId);
        return projectService.view(projectId, admin, userId);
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
        processes.values().forEach(processRunner::kill);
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

    private String buildCommand(Project p, int port) {
        String cmd = p.getRunCommand();
        if (cmd == null || cmd.isBlank()) {
            throw new BusinessException(500, "项目未配置启动命令");
        }
        return cmd.replace("{port}", String.valueOf(port));
    }
}
