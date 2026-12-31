package com.example.scoring.service;

import com.example.scoring.algorithm.ScoreCalculator;
import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.Project;
import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.ProjectTemplateItem;
import com.example.scoring.domain.Score;
import com.example.scoring.domain.Task;
import com.example.scoring.domain.UserRole;
import com.example.scoring.domain.repository.ProjectRepository;
import com.example.scoring.domain.repository.ProjectTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreRepository;
import com.example.scoring.domain.repository.UserRepository;
import com.example.scoring.dto.ProjectView;
import com.example.scoring.dto.ScoreItemRequest;
import com.example.scoring.dto.TemplateItemView;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 提交物服务（原项目服务）：列表（角色感知 + F 保密）/ 查看 / README / 维度加权校验。
 * 提交物的状态与时间窗由所属任务（Task）决定：所有入口先推进任务到期，再按提交物状态判断。
 * 评分冻结与截止时间均由 TaskService 统一处理（项目级「开启/关闭评分」接口已删除）。
 */
@Service
public class ProjectService {

    private final ProjectRepository projectRepository;
    private final ScoreRepository scoreRepository;
    private final ProjectTemplateItemRepository projectTemplateItemRepository;
    private final SandboxWorkspaceManager workspaceManager;
    private final UserRepository userRepository;
    private final TaskService taskService;

    public ProjectService(ProjectRepository projectRepository,
                          ScoreRepository scoreRepository,
                          ProjectTemplateItemRepository projectTemplateItemRepository,
                          SandboxWorkspaceManager workspaceManager,
                          UserRepository userRepository,
                          TaskService taskService) {
        this.projectRepository = projectRepository;
        this.scoreRepository = scoreRepository;
        this.projectTemplateItemRepository = projectTemplateItemRepository;
        this.workspaceManager = workspaceManager;
        this.userRepository = userRepository;
        this.taskService = taskService;
    }

    /**
     * 提交物列表：
     * - 教师/管理员见全部（含待评分提交与历史遗留提交）；
     * - 学生仅见已进入评分/已结束的提交（SCORING/FINISHED）与自己提交的；
     * - F：FINISHED 公布；SCORING 时教师可见、学生仅在本人已提交评分后可见；
     * - runCommand 仅教师可见。
     */
    @Transactional
    public List<ProjectView> listAll(boolean admin, Long userId) {
        taskService.advanceAll();
        return projectRepository.findAll(Sort.by(Sort.Direction.ASC, "id")).stream()
                .filter(p -> admin || isPublished(p.getStatus()) || isOwnProject(p, userId))
                .map(p -> toView(p, admin, userId))
                .toList();
    }

    /** 教师查看某任务下的全部提交物（含提交阶段尚未评分）。 */
    @Transactional
    public List<ProjectView> listByTask(Long taskId, Long userId, boolean admin) {
        Task task = taskService.requireTask(taskId);
        taskService.assertCanManage(task, userId, admin);
        taskService.advanceIfNeeded(task);
        return projectRepository.findByTaskIdOrderByIdAsc(taskId).stream()
                .map(p -> toView(p, true, userId))
                .toList();
    }

    /** 是否为当前用户的提交物（v1.22）。 */
    private boolean isOwnProject(Project p, Long userId) {
        return userId != null && p.getPublisher() != null
                && userId.equals(p.getPublisher().getId());
    }

    /**
     * 单提交物到期兜底：先推进所属任务（可能进入评分/冻结），再把提交物状态同步为任务派生状态。
     * 评分提交、查看、README、删除入口都必须先调用，防止截止时间后被绕过。
     */
    @Transactional
    public void expireIfNeeded(Project p) {
        Task t = p.getTask();
        if (t == null) {
            return;
        }
        taskService.advanceIfNeeded(t);
        ProjectStatus derived = TaskService.derivedStatus(t);
        if (derived != null && p.getStatus() != derived) {
            p.setStatus(derived);
            p.setClosedAt(t.getClosedAt());
            projectRepository.save(p);
        }
    }

    /**
     * 应评评委 id 列表：全体 STUDENT，排除提交物归属人（禁止自评）。
     * 教师可评分计入 F，但不参与「应评评委」口径（不因未评被扣分）。
     */
    public List<Long> eligibleJudgeIds(Project p) {
        Long publisherId = p.getPublisher() == null ? null : p.getPublisher().getId();
        return userRepository.findByRole(UserRole.STUDENT).stream()
                .map(u -> u.getId())
                .filter(id -> !id.equals(publisherId))
                .toList();
    }

    // 不能标 readOnly：expireIfNeeded 会把到期任务与提交物状态落库
    @Transactional
    public ProjectView view(Long projectId, boolean admin, Long userId) {
        Project p = requireProject(projectId);
        expireIfNeeded(p);
        if (!admin && !isPublished(p.getStatus()) && !isOwnProject(p, userId)) {
            throw new BusinessException(403, "提交物尚未进入评分阶段，不可访问");
        }
        return toView(p, admin, userId);
    }

    private Project requireProject(Long id) {
        return projectRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "项目不存在"));
    }

    /**
     * 读提交物 README 全文（Markdown 原文，前端渲染）：所有类型提交物的核心评分材料。
     * 学生仅已进入评分阶段的提交物或自己提交的可读。
     */
    @Transactional
    public String readme(Long projectId, boolean admin, Long userId) {
        Project p = requireProject(projectId);
        expireIfNeeded(p);
        if (!admin && !isPublished(p.getStatus()) && !isOwnProject(p, userId)) {
            throw new BusinessException(403, "提交物尚未进入评分阶段，不可访问");
        }
        Path workspace = workspaceManager.workspaceOf(p);
        if (workspace == null) {
            throw new BusinessException(404, "该项目没有 README");
        }
        for (String name : new String[]{"README.md", "readme.md", "README.rst", "README.txt", "README"}) {
            Path f = workspace.resolve(name);
            if (!Files.isRegularFile(f)) {
                continue;
            }
            try {
                if (Files.size(f) > 256 * 1024) {
                    throw new BusinessException(404, "该项目没有 README");
                }
                return Files.readString(f, StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new BusinessException(500, "README 读取失败：" + e.getMessage());
            }
        }
        throw new BusinessException(404, "该项目没有 README");
    }

    private boolean isPublished(ProjectStatus status) {
        return status == ProjectStatus.SCORING || status == ProjectStatus.FINISHED;
    }

    /** 按提交物维度快照校验提交并计算加权总分。 */
    double computeWeightedTotal(Project project, List<ScoreItemRequest> items, String action) {
        List<ProjectTemplateItem> dims = projectTemplateItemRepository.findByProjectId(project.getId());
        if (dims.isEmpty()) {
            throw new BusinessException(400, "项目未配置评分维度");
        }
        if (items == null || items.size() != dims.size()) {
            throw new BusinessException(400, action + "需覆盖全部 " + dims.size() + " 个维度");
        }
        Map<Long, Integer> values = new HashMap<>();
        for (ScoreItemRequest item : items) {
            if (item.projectTemplateItemId() == null || item.value() == null) {
                throw new BusinessException(400, "维度 id 与分值不能为空");
            }
            if (item.value() < 0 || item.value() > 100) {
                throw new BusinessException(400, "维度分值需在 0~100 之间");
            }
            values.put(item.projectTemplateItemId(), item.value());
        }
        List<ScoreCalculator.DimensionScore> ds = new ArrayList<>();
        for (ProjectTemplateItem d : dims) {
            Integer v = values.get(d.getId());
            if (v == null) {
                throw new BusinessException(400, "维度「" + d.getDimensionName() + "」未打分");
            }
            ds.add(new ScoreCalculator.DimensionScore(v, d.getWeight()));
        }
        return ScoreCalculator.weightedTotal(ds);
    }

    ProjectView toView(Project p, boolean admin) {
        return toView(p, admin, null);
    }

    /**
     * 组装提交物视图。
     * F 可见性：FINISHED 公布；SCORING 时教师始终可见，学生仅本人已提交过该项目评分时可见
     * （未提交者看不到，避免照抄他人打分）。
     */
    ProjectView toView(Project p, boolean admin, Long userId) {
        List<Score> scores = scoreRepository.findByProjectId(p.getId());
        long n = scores.size();
        Double f = null;
        boolean fVisible = p.getStatus() == ProjectStatus.FINISHED
                || (p.getStatus() == ProjectStatus.SCORING
                && (admin || (userId != null
                && scoreRepository.findByProjectIdAndUserId(p.getId(), userId).isPresent())));
        if (fVisible) {
            f = ScoreCalculator.finalScore(scores.stream().map(Score::getTotalScore).toList());
        }

        List<TemplateItemView> templateItems = projectTemplateItemRepository
                .findByProjectId(p.getId()).stream()
                .map(i -> new TemplateItemView(i.getId(), i.getDimensionName(), i.getWeight()))
                .toList();

        return new ProjectView(
                p.getId(),
                p.getTitle(),
                p.getDescription(),
                p.getRepoUrl(),
                p.getDemoUrl(),
                p.getStatus(),
                p.getTask() == null ? null : p.getTask().getId(),
                p.getTask() == null ? null : p.getTask().getTitle(),
                p.getPublisher().getName(),
                p.getPublisher().getId(),
                p.getCreatedAt(),
                p.getSubmittedAt(),
                p.isLate(),
                p.getClosedAt(),
                n,
                f,
                p.getRunStatus(),
                p.getRunPort(),
                p.getTemplate() == null ? null : p.getTemplate().getId(),
                templateItems,
                admin ? p.getRunCommand() : null,
                p.isBuiltin() || (p.getRunCommand() != null && !p.getRunCommand().isBlank()),
                p.isBuiltin());
    }
}
