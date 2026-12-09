package com.example.scoring.service;

import com.example.scoring.algorithm.ScoreCalculator;
import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.Project;
import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.ProjectTemplateItem;
import com.example.scoring.domain.Score;
import com.example.scoring.domain.repository.ProjectRepository;
import com.example.scoring.domain.repository.ProjectTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreRepository;
import com.example.scoring.domain.repository.UserRepository;
import com.example.scoring.dto.ProjectView;
import com.example.scoring.dto.ReviewRequest;
import com.example.scoring.dto.ScoreItemRequest;
import com.example.scoring.dto.TemplateItemView;
import com.example.scoring.dto.UpdateProjectRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 项目服务：列表（角色感知 + F 保密）/ 内部评测发布 / 开启评分 / 关闭评分。
 */
@Service
public class ProjectService {

    private final ProjectRepository projectRepository;
    private final ScoreRepository scoreRepository;
    private final ProjectTemplateItemRepository projectTemplateItemRepository;
    private final SandboxWorkspaceManager workspaceManager;
    private final UserRepository userRepository;

    public ProjectService(ProjectRepository projectRepository,
                          ScoreRepository scoreRepository,
                          ProjectTemplateItemRepository projectTemplateItemRepository,
                          SandboxWorkspaceManager workspaceManager,
                          UserRepository userRepository) {
        this.projectRepository = projectRepository;
        this.scoreRepository = scoreRepository;
        this.projectTemplateItemRepository = projectTemplateItemRepository;
        this.workspaceManager = workspaceManager;
        this.userRepository = userRepository;
    }

    /**
     * 项目列表（v1.22 可见性）：
     * - 教师/管理员见全部（含 IMPORTED/IN_REVIEW/AWAITING_REVIEW/REJECTED）；
     * - 学生见已发布项目（PENDING/SCORING/FINISHED）**+ 自己提交的项目**（AWAITING_REVIEW/REJECTED），
     *   其他学生的待审核/驳回项目不可见；
     * - F：FINISHED 公布；SCORING 时教师可见、学生仅在本人已提交评分后可见；
     * - reviewScore/reviewNote/runCommand 仅教师可见。
     */
    @Transactional
    public List<ProjectView> listAll(boolean admin, Long userId) {
        expireScoringIfNeeded();
        return projectRepository.findAll(Sort.by(Sort.Direction.ASC, "id")).stream()
                .filter(p -> admin || isPublished(p.getStatus()) || isOwnProject(p, userId))
                .map(p -> toView(p, admin, userId))
                .toList();
    }

    /** 是否为当前用户的归属项目（v1.22）。 */
    private boolean isOwnProject(Project p, Long userId) {
        return userId != null && p.getPublisher() != null
                && userId.equals(p.getPublisher().getId());
    }

    /** 懒到期：评分中且已过截止时间的项目自动结束评分（F 冻结公布）。 */
    @Transactional
    public void expireScoringIfNeeded() {
        LocalDateTime now = LocalDateTime.now();
        for (Project p : projectRepository.findByStatus(ProjectStatus.SCORING)) {
            if (p.getScoringDeadline() != null && !p.getScoringDeadline().isAfter(now)) {
                finishScoring(p, now);
            }
        }
    }

    /** 单项目懒到期（查看/操作/评分入口调用）。评分提交必须先调用，防止截止时间后绕过状态检查。 */
    public void expireIfNeeded(Project p) {
        if (p.getStatus() == ProjectStatus.SCORING
                && p.getScoringDeadline() != null
                && !p.getScoringDeadline().isAfter(LocalDateTime.now())) {
            finishScoring(p, LocalDateTime.now());
        }
    }

    private void finishScoring(Project p, LocalDateTime now) {
        p.setStatus(ProjectStatus.FINISHED);
        p.setClosedAt(now);
        projectRepository.save(p);
    }

    /**
     * v1.27：全体应评评委是否都已评分。
     * 应评评委 = 全部 STUDENT（一个班即全体学生评委），排除项目归属人（禁止自评）。
     * 教师可评分计入 F，但不参与「全员评完」判定，也不因未评分被扣分。
     */
    public boolean allEligibleJudgesScored(Project p) {
        List<Long> scoredUserIds = scoreRepository.findByProjectId(p.getId()).stream()
                .map(s -> s.getUser().getId())
                .toList();
        List<Long> eligible = eligibleJudgeIds(p);
        if (eligible.isEmpty()) {
            return false; // 无应评评委时不自动冻结（避免空集误判为全员评完）
        }
        return eligible.stream().allMatch(scoredUserIds::contains);
    }

    /** v1.27：应评评委 id 列表（全体 STUDENT，排除归属人本人）。 */
    public List<Long> eligibleJudgeIds(Project p) {
        Long publisherId = p.getPublisher() == null ? null : p.getPublisher().getId();
        return userRepository.findByRole(com.example.scoring.domain.UserRole.STUDENT).stream()
                .map(u -> u.getId())
                .filter(id -> !id.equals(publisherId))
                .toList();
    }

    /**
     * v1.27：本次评分提交后，若全体应评评委均已评分则立即冻结为 FINISHED。
     * 在 ScoreService.submitScore 保存评分后调用。
     */
    public void finishIfAllJudged(Project p) {
        if (p.getStatus() == ProjectStatus.SCORING && allEligibleJudgesScored(p)) {
            finishScoring(p, LocalDateTime.now());
        }
    }

    /** 教师内部评测：按项目维度快照打分，≥60 发布到测试列表，<60 驳回（可重评）。 */
    @Transactional
    public ProjectView review(Long projectId, ReviewRequest request) {
        Project project = requireProject(projectId);
        if (project.getStatus() != ProjectStatus.IMPORTED
                && project.getStatus() != ProjectStatus.IN_REVIEW) {
            throw new BusinessException(409, "仅「已导入/评测中」项目可提交内部评测");
        }
        double total = computeWeightedTotal(project, request.items(), "评测");

        project.setReviewScore(total);
        project.setReviewNote(request.note() == null ? null : request.note().trim());
        project.setStatus(total >= 60 ? ProjectStatus.PENDING : ProjectStatus.IMPORTED);
        return toView(projectRepository.save(project), true);
    }

    // ============ v1.22 学生项目审核 ============

    /**
     * 对学生项目逐维度打分（参考分，不阻断发布、不计 F）。
     * v1.27：审核与评分解耦，AWAITING_REVIEW（历史/可选质量标记）与 SCORING（提交即评分后的常态）均可打参考分。
     */
    @Transactional
    public ProjectView auditScore(Long projectId, ReviewRequest request, Long reviewerId) {
        Project p = requireProject(projectId);
        if (p.getStatus() != ProjectStatus.AWAITING_REVIEW && p.getStatus() != ProjectStatus.SCORING) {
            throw new BusinessException(409, "仅「待审核/评分中」学生项目可打审核参考分");
        }
        double total = computeWeightedTotal(p, request.items(), "审核打分");
        p.setReviewScore(total);
        p.setReviewNote(request.note() == null ? null : request.note().trim());
        p.setReviewer(requireUser(reviewerId));
        return toView(projectRepository.save(p), true);
    }

    /** 审核通过：AWAITING_REVIEW → PENDING，记录审核人。 */
    @Transactional
    public ProjectView approve(Long projectId, Long reviewerId) {
        Project p = requireAwaitingReview(projectId);
        p.setStatus(ProjectStatus.PENDING);
        p.setReviewer(requireUser(reviewerId));
        p.setReviewNote(null); // 驳回原因在重新提交/通过时清空
        return toView(projectRepository.save(p), true);
    }

    /** 审核驳回：AWAITING_REVIEW → REJECTED，记录原因与审核人。 */
    @Transactional
    public ProjectView reject(Long projectId, String reason, Long reviewerId) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException(400, "驳回原因不能为空");
        }
        Project p = requireAwaitingReview(projectId);
        p.setStatus(ProjectStatus.REJECTED);
        p.setReviewNote(reason.trim().length() > 500 ? reason.trim().substring(0, 500) : reason.trim());
        p.setReviewer(requireUser(reviewerId));
        return toView(projectRepository.save(p), true);
    }

    /** 学生重新提交：REJECTED → AWAITING_REVIEW，仅归属人可操作。 */
    @Transactional
    public ProjectView resubmit(Long projectId, Long studentId) {
        Project p = requireProject(projectId);
        if (!isOwnProject(p, studentId)) {
            throw new BusinessException(403, "只能重新提交自己的项目");
        }
        if (p.getStatus() != ProjectStatus.REJECTED) {
            throw new BusinessException(409, "仅「已驳回」项目可重新提交");
        }
        p.setStatus(ProjectStatus.AWAITING_REVIEW);
        p.setReviewNote(null);
        p.setReviewer(null);
        p.setReviewScore(null); // 新提交视为新一轮审核，清空上一轮参考分，避免误导教师
        return toView(projectRepository.save(p), false, studentId);
    }

    private Project requireAwaitingReview(Long projectId) {
        Project p = requireProject(projectId);
        if (p.getStatus() != ProjectStatus.AWAITING_REVIEW) {
            throw new BusinessException(409, "仅「待审核」项目可操作");
        }
        return p;
    }

    private com.example.scoring.domain.User requireUser(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "用户不存在"));
    }

    /**
     * 开启评分：PENDING 或已结束（FINISHED）→ SCORING。
     * deadline 二选一：非空 = 限时（须未来时间，到期自动结束）；null = 不限时（手动关闭才结束）。
     * 已结束项目可重新开启（F 重新保密，截止后再次冻结并重算准确度）。
     */
    @Transactional
    public ProjectView openScoring(Long projectId, LocalDateTime deadline) {
        Project project = requireProject(projectId);
        expireIfNeeded(project);
        if (project.getStatus() != ProjectStatus.PENDING
                && project.getStatus() != ProjectStatus.FINISHED) {
            throw new BusinessException(409, "仅「待评分/已结束」项目可开启评分");
        }
        if (deadline != null && !deadline.isAfter(LocalDateTime.now())) {
            throw new BusinessException(400, "评分截止时间必须晚于当前时间");
        }
        project.setStatus(ProjectStatus.SCORING);
        project.setScoringDeadline(deadline); // null = 不限时
        project.setClosedAt(null); // 重新开启时清空上次关闭时间
        return toView(projectRepository.save(project), true);
    }

    /** 关闭评分：SCORING → FINISHED，冻结 F，closedAt 落库 */
    @Transactional
    public ProjectView closeScoring(Long projectId) {
        Project project = requireProject(projectId);
        expireIfNeeded(project);
        if (project.getStatus() != ProjectStatus.SCORING) {
            throw new BusinessException(409, "仅「评分中」项目可关闭评分");
        }
        finishScoring(project, LocalDateTime.now());
        return toView(projectRepository.save(project), true);
    }

    // 不能标 readOnly：expireIfNeeded 会把到期项目落库为 FINISHED（只读事务下 save 静默丢失）
    @Transactional
    public ProjectView view(Long projectId, boolean admin, Long userId) {
        Project p = requireProject(projectId);
        expireIfNeeded(p);
        if (!admin && !isPublished(p.getStatus()) && !isOwnProject(p, userId)) {
            throw new BusinessException(403, "项目未发布，不可访问");
        }
        return toView(p, admin, userId);
    }

    private Project requireProject(Long id) {
        return projectRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "项目不存在"));
    }

    /**
     * 教师编辑项目资料（标题/描述/演示链接）：演示链接是不可运行项目（移动端/桌面/游戏）
     * 的核心评分证据，导入后常需补填。字段级更新：请求里出现（含空串）即更新，null 表示不改。
     */
    @Transactional
    public ProjectView updateMeta(Long projectId, UpdateProjectRequest request) {
        Project p = requireProject(projectId);
        if (request.title() != null) {
            if (request.title().isBlank() || request.title().trim().length() > 128) {
                throw new BusinessException(400, "标题不能为空且不超过 128 字");
            }
            p.setTitle(request.title().trim());
        }
        if (request.description() != null) {
            if (request.description().length() > 2000) {
                throw new BusinessException(400, "描述不超过 2000 字");
            }
            p.setDescription(request.description().trim());
        }
        if (request.demoUrl() != null) {
            String url = request.demoUrl().trim();
            if (!url.isEmpty() && !url.startsWith("http://") && !url.startsWith("https://")) {
                throw new BusinessException(400, "演示链接须以 http:// 或 https:// 开头");
            }
            if (url.length() > 500) {
                throw new BusinessException(400, "演示链接不超过 500 字");
            }
            p.setDemoUrl(url.isEmpty() ? null : url);
        }
        return toView(projectRepository.save(p), true);
    }

    /**
     * 读项目 README 全文（Markdown 原文，前端渲染）：
     * 所有类型项目（含不可运行）的核心评分材料；学生仅已发布项目可读。
     * 未找到/超限（256KB）抛 404 由前端隐藏"项目说明"区。
     */
    @Transactional
    public String readme(Long projectId, boolean admin, Long userId) {
        Project p = requireProject(projectId);
        expireIfNeeded(p);
        if (!admin && !isPublished(p.getStatus()) && !isOwnProject(p, userId)) {
            throw new BusinessException(403, "项目未发布，不可访问");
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
        return status == ProjectStatus.PENDING
                || status == ProjectStatus.SCORING
                || status == ProjectStatus.FINISHED;
    }

    /** 按项目维度快照校验提交并计算加权总分。 */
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
     * 组装项目视图。
     * F 可见性：FINISHED 公布；SCORING 时教师始终可见，学生仅本人已提交过该项目评分时可见
     * （对应实操手册"提交后实时显示当前 F"，未提交者看不到，避免照抄他人打分）。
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
                p.getPublisher().getName(),
                p.getPublisher().getId(),
                p.getReviewer() == null ? null : p.getReviewer().getName(),
                p.getCreatedAt(),
                p.getClosedAt(),
                p.getScoringDeadline(),
                n,
                f,
                p.getRunStatus(),
                p.getRunPort(),
                p.getTemplate() == null ? null : p.getTemplate().getId(),
                templateItems,
                admin ? p.getReviewScore() : null,
                admin ? p.getReviewNote() : null,
                admin ? p.getRunCommand() : null,
                p.isBuiltin() || (p.getRunCommand() != null && !p.getRunCommand().isBlank()),
                p.isBuiltin());
    }
}
