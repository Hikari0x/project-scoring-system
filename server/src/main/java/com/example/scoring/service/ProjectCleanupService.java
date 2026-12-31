package com.example.scoring.service;

import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.Project;
import com.example.scoring.domain.Score;
import com.example.scoring.domain.Task;
import com.example.scoring.domain.TaskStatus;
import com.example.scoring.domain.repository.ProjectRepository;
import com.example.scoring.domain.repository.ProjectTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreItemRepository;
import com.example.scoring.domain.repository.ScoreRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.List;

/**
 * 项目删除编排（独立于 ProjectService/RunEnvService，避免循环依赖）：
 * 按顺序清理 容器（日志留档→docker rm -f）→ 镜像（docker rmi -f）→ 本地源码目录
 * → DB 级联（评分明细 → 评分 → 维度快照 → 项目）。
 * Docker 资源清理全部静默失败（Docker 未启动不阻断删除，残留容器在下次 Docker 可用时
 * 不再被引用；镜像名含项目 id，后续按需手工清理即可）。
 * 内置演示项目受保护不可删除。
 */
@Service
public class ProjectCleanupService {

    private static final Logger log = LoggerFactory.getLogger(ProjectCleanupService.class);

    private final ProjectRepository projectRepository;
    private final ScoreRepository scoreRepository;
    private final ScoreItemRepository scoreItemRepository;
    private final ProjectTemplateItemRepository projectTemplateItemRepository;
    private final DockerContainerRunner containerRunner;
    private final TaskService taskService;

    @Value("${app.run.data-dir:./data/projects}")
    private String dataDir;

    public ProjectCleanupService(ProjectRepository projectRepository,
                                 ScoreRepository scoreRepository,
                                 ScoreItemRepository scoreItemRepository,
                                 ProjectTemplateItemRepository projectTemplateItemRepository,
                                 DockerContainerRunner containerRunner,
                                 TaskService taskService) {
        this.projectRepository = projectRepository;
        this.scoreRepository = scoreRepository;
        this.scoreItemRepository = scoreItemRepository;
        this.projectTemplateItemRepository = projectTemplateItemRepository;
        this.containerRunner = containerRunner;
        this.taskService = taskService;
    }

    /** 删除项目及其全部关联资源（容器/镜像/本地源码/评分数据）。内置项目返回 403。 */
    @Transactional
    public void deleteProject(Long projectId) {
        deleteProject(projectId, null, true); // 兼容内部调用（不受归属限制）
    }

    /**
     * 带归属校验的删除（v1.32 任务制）：
     * - 内置项目任何人都不可删；
     * - 管理员、任务发布教师可删任意提交物；
     * - 提交者本人仅可在任务尚未进入评分阶段（PUBLISHED / SUBMIT_CLOSED）时删除；
     * - 评分开始后提交被锁定，提交者删除返回 409；
     * - 其余用户 403。
     *
     * @param currentUserId 当前登录用户 id
     * @param admin         是否管理员
     */
    @Transactional
    public void deleteProject(Long projectId, Long currentUserId, boolean admin) {
        Project p = projectRepository.findById(projectId)
                .orElseThrow(() -> new BusinessException(404, "项目不存在"));
        if (p.isBuiltin()) {
            throw new BusinessException(403, "内置演示项目不可删除");
        }
        Task task = p.getTask();
        if (task != null) {
            taskService.advanceIfNeeded(task);
        }
        boolean owner = p.getPublisher() != null
                && currentUserId != null && currentUserId.equals(p.getPublisher().getId());
        boolean taskPublisher = task != null && task.getPublisher() != null
                && currentUserId != null && currentUserId.equals(task.getPublisher().getId());
        if (!admin && !taskPublisher) {
            if (!owner) {
                throw new BusinessException(403, "只能删除自己的提交物");
            }
            if (task != null && (task.getStatus() == TaskStatus.SCORING
                    || task.getStatus() == TaskStatus.FINISHED)) {
                throw new BusinessException(409, "评分已开始，不能删除提交物");
            }
        }

        // 1. 容器：运行日志留档后删除（Docker 不可用时静默跳过）
        Path logFile = Paths.get(dataDir, String.valueOf(projectId), "run.log");
        containerRunner.appendContainerLogs(projectId, logFile);
        containerRunner.removeContainerQuietly(projectId);

        // 2. 镜像：删除构建缓存
        containerRunner.removeImageQuietly(projectId);

        // 3. 本地源码与构建产物（data/projects/{id} 整目录）
        deleteDirectoryQuietly(Paths.get(dataDir, String.valueOf(projectId)));

        // 4. DB 级联：评分明细 → 评分 → 维度快照 → 项目
        List<Score> scores = scoreRepository.findByProjectId(projectId);
        for (Score s : scores) {
            scoreItemRepository.deleteByScoreId(s.getId());
        }
        scoreRepository.deleteAll(scores);
        projectTemplateItemRepository.deleteByProjectId(projectId);
        projectRepository.delete(p);

        log.info("项目 {} 及关联资源已删除（含 {} 条评分记录）", projectId, scores.size());
    }

    private void deleteDirectoryQuietly(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (var stream = Files.walk(dir)) {
            stream.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (Exception ignored) {
                    // 单个文件被占用删不掉不阻断整体删除
                }
            });
        } catch (Exception e) {
            log.warn("删除目录 {} 失败（忽略）：{}", dir, e.getMessage());
        }
    }
}
