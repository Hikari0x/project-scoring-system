package com.example.scoring.service;

import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.Project;
import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.ScoreTemplate;
import com.example.scoring.domain.Task;
import com.example.scoring.domain.TaskDeadlineHistory;
import com.example.scoring.domain.TaskStatus;
import com.example.scoring.domain.User;
import com.example.scoring.domain.UserRole;
import com.example.scoring.domain.repository.ProjectRepository;
import com.example.scoring.domain.repository.ScoreTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreTemplateRepository;
import com.example.scoring.domain.repository.TaskDeadlineHistoryRepository;
import com.example.scoring.domain.repository.TaskRepository;
import com.example.scoring.domain.repository.UserRepository;
import com.example.scoring.dto.CreateTaskRequest;
import com.example.scoring.dto.DeadlineChangeView;
import com.example.scoring.dto.ReopenTaskRequest;
import com.example.scoring.dto.TaskView;
import com.example.scoring.dto.TemplateItemView;
import com.example.scoring.dto.UpdateTaskRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * 任务服务（v1.32 任务制核心）：
 * - 教师发布任务：任务书 + 评分模板 + 三个时间（提交截止 / 评分开始 / 评分截止）；
 * - 时间只能由教师（任务发布人或管理员）修改，改期写入 task_deadline_history；
 * - 状态由时间推进：PUBLISHED → SUBMIT_CLOSED → SCORING → FINISHED，共两处触发：
 *   ① 定时调度（advanceAll，每 sweep-interval-ms 一轮）② 各读写入口先调 advanceIfNeeded 兜底；
 * - 评分冻结 = 到达评分截止时间 或 教师手动关闭评分（不再「全员评完即冻结」）。
 */
@Service
public class TaskService {

    private static final Logger log = LoggerFactory.getLogger(TaskService.class);

    public static final String FIELD_SUBMIT_DEADLINE = "submitDeadline";
    public static final String FIELD_SCORING_START = "scoringStart";
    public static final String FIELD_SCORING_DEADLINE = "scoringDeadline";

    private final TaskRepository taskRepository;
    private final ProjectRepository projectRepository;
    private final ScoreTemplateRepository templateRepository;
    private final ScoreTemplateItemRepository templateItemRepository;
    private final TaskDeadlineHistoryRepository historyRepository;
    private final UserRepository userRepository;

    public TaskService(TaskRepository taskRepository,
                       ProjectRepository projectRepository,
                       ScoreTemplateRepository templateRepository,
                       ScoreTemplateItemRepository templateItemRepository,
                       TaskDeadlineHistoryRepository historyRepository,
                       UserRepository userRepository) {
        this.taskRepository = taskRepository;
        this.projectRepository = projectRepository;
        this.templateRepository = templateRepository;
        this.templateItemRepository = templateItemRepository;
        this.historyRepository = historyRepository;
        this.userRepository = userRepository;
    }

    // ---------- 教师端 ----------

    @Transactional
    public TaskView create(CreateTaskRequest req, Long teacherId) {
        User teacher = userRepository.findById(teacherId)
                .orElseThrow(() -> new BusinessException(404, "用户不存在"));
        if (teacher.getRole() != UserRole.TEACHER) {
            throw new BusinessException(403, "仅教师可发布任务");
        }
        String title = validateTitle(req.title());
        String description = validateDescription(req.description());
        ScoreTemplate template = templateRepository.findById(req.templateId())
                .orElseThrow(() -> new BusinessException(400, "评分模板不存在"));
        int maxSubmissions = req.maxSubmissions() == null ? 1 : req.maxSubmissions();
        validateMaxSubmissions(maxSubmissions);

        LocalDateTime now = LocalDateTime.now();
        validateOrdering(req.visibleAt(), req.submitDeadline(), req.scoringStart(), req.scoringDeadline());
        if (!req.submitDeadline().isAfter(now)) {
            throw new BusinessException(400, "提交截止时间必须晚于当前时间");
        }
        if (!req.scoringDeadline().isAfter(now)) {
            throw new BusinessException(400, "评分截止时间必须晚于当前时间");
        }

        Task t = new Task();
        t.setTitle(title);
        t.setDescription(description);
        t.setPublisher(teacher);
        t.setTemplate(template);
        t.setVisibleAt(req.visibleAt());
        t.setSubmitDeadline(req.submitDeadline());
        t.setScoringStart(req.scoringStart());
        t.setScoringDeadline(req.scoringDeadline());
        t.setAllowLate(Boolean.TRUE.equals(req.allowLate()));
        t.setMaxSubmissions(maxSubmissions);
        t.setStatus(TaskStatus.DRAFT);
        t.setCreatedAt(now);
        return toView(taskRepository.save(t), null, true);
    }

    /**
     * 编辑任务 / 改期：
     * - 元数据（标题/任务要求/可见时间/迟交开关/最大提交数）随时可改（已结束任务也可改元数据）；
     * - 时间改期约束：已成提交的任务只能延长不能缩短；评分中只能延长 scoringDeadline；
     *   已结束任务不可改期（须先重开评分）；草稿与无提交的任务可自由调整；
     * - 每次时间变更写入改期审计（deadlineHistory）。
     */
    @Transactional
    public TaskView update(Long taskId, UpdateTaskRequest req, Long userId, boolean admin) {
        Task t = requireTask(taskId);
        assertCanManage(t, userId, admin);
        advanceIfNeeded(t);
        LocalDateTime now = LocalDateTime.now();

        String newTitle = req.title() != null ? validateTitle(req.title()) : t.getTitle();
        String newDescription = req.description() != null ? validateDescription(req.description()) : t.getDescription();
        LocalDateTime newVisible = req.visibleAt() != null ? req.visibleAt() : t.getVisibleAt();
        boolean allowLate = req.allowLate() != null ? req.allowLate() : t.isAllowLate();
        int maxSubmissions = req.maxSubmissions() != null ? req.maxSubmissions() : t.getMaxSubmissions();
        validateMaxSubmissions(maxSubmissions);

        LocalDateTime oldSubmit = t.getSubmitDeadline();
        LocalDateTime oldStart = t.getScoringStart();
        LocalDateTime oldEnd = t.getScoringDeadline();
        LocalDateTime newSubmit = req.submitDeadline() != null ? req.submitDeadline() : oldSubmit;
        LocalDateTime newStart = req.scoringStart() != null ? req.scoringStart() : oldStart;
        LocalDateTime newEnd = req.scoringDeadline() != null ? req.scoringDeadline() : oldEnd;

        boolean submitChanged = !Objects.equals(newSubmit, oldSubmit);
        boolean startChanged = !Objects.equals(newStart, oldStart);
        boolean endChanged = !Objects.equals(newEnd, oldEnd);
        boolean timeChanged = submitChanged || startChanged || endChanged;
        boolean visibleChanged = req.visibleAt() != null && !Objects.equals(newVisible, t.getVisibleAt());

        if (timeChanged) {
            validateReschedule(t, oldSubmit, oldStart, oldEnd, newSubmit, newStart, newEnd, now);
        }
        if (visibleChanged || timeChanged) {
            validateOrdering(newVisible, newSubmit, newStart, newEnd);
        }

        // 先记录改期审计（仅已发布任务的时间变更）
        if (timeChanged && t.getStatus() != TaskStatus.DRAFT) {
            User operator = userRepository.findById(userId).orElse(null);
            String reason = normalizeReason(req.reason());
            if (submitChanged) {
                recordHistory(t, FIELD_SUBMIT_DEADLINE, oldSubmit, newSubmit, reason, operator, now);
            }
            if (startChanged) {
                recordHistory(t, FIELD_SCORING_START, oldStart, newStart, reason, operator, now);
            }
            if (endChanged) {
                recordHistory(t, FIELD_SCORING_DEADLINE, oldEnd, newEnd, reason, operator, now);
            }
        }

        t.setTitle(newTitle);
        t.setDescription(newDescription);
        t.setVisibleAt(newVisible);
        t.setSubmitDeadline(newSubmit);
        t.setScoringStart(newStart);
        t.setScoringDeadline(newEnd);
        t.setAllowLate(allowLate);
        t.setMaxSubmissions(maxSubmissions);
        Task saved = taskRepository.save(t);
        return toView(saved, null, true);
    }

    /** 发布任务：DRAFT → PUBLISHED。要求提交截止与评分截止都仍在未来。 */
    @Transactional
    public TaskView publish(Long taskId, Long userId, boolean admin) {
        Task t = requireTask(taskId);
        assertCanManage(t, userId, admin);
        advanceIfNeeded(t);
        if (t.getStatus() != TaskStatus.DRAFT) {
            throw new BusinessException(409, "仅草稿任务可发布");
        }
        LocalDateTime now = LocalDateTime.now();
        if (!t.getSubmitDeadline().isAfter(now)) {
            throw new BusinessException(400, "提交截止时间必须晚于当前时间");
        }
        if (!t.getScoringDeadline().isAfter(now)) {
            throw new BusinessException(400, "评分截止时间必须晚于当前时间");
        }
        t.setStatus(TaskStatus.PUBLISHED);
        Task saved = taskRepository.save(t);
        log.info("任务 {}「{}」已发布：提交截止 {}，评分 {} ~ {}", saved.getId(), saved.getTitle(),
                saved.getSubmitDeadline(), saved.getScoringStart(), saved.getScoringDeadline());
        return toView(saved, null, true);
    }

    /** 教师手动关闭评分：SCORING → FINISHED（F 冻结公布，缺评者 u=0）。 */
    @Transactional
    public TaskView closeScoring(Long taskId, Long userId, boolean admin) {
        Task t = requireTask(taskId);
        assertCanManage(t, userId, admin);
        advanceIfNeeded(t);
        if (t.getStatus() != TaskStatus.SCORING) {
            throw new BusinessException(409, "仅评分中任务可关闭评分");
        }
        freeze(t, LocalDateTime.now());
        log.info("任务 {} 被教师 {} 手动关闭评分", taskId, userId);
        return toView(t, null, true);
    }

    /** 重新开启评分：FINISHED → SCORING，须提供新的评分截止时间（晚于当前时间）。 */
    @Transactional
    public TaskView reopen(Long taskId, ReopenTaskRequest req, Long userId, boolean admin) {
        Task t = requireTask(taskId);
        assertCanManage(t, userId, admin);
        advanceIfNeeded(t);
        if (t.getStatus() != TaskStatus.FINISHED) {
            throw new BusinessException(409, "仅已结束任务可重新开启评分");
        }
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime newDeadline = req.scoringDeadline();
        if (newDeadline == null || !newDeadline.isAfter(now)) {
            throw new BusinessException(400, "评分截止时间必须晚于当前时间");
        }
        if (!t.getScoringStart().isBefore(newDeadline)) {
            throw new BusinessException(400, "评分截止时间必须晚于评分开始时间");
        }
        LocalDateTime oldDeadline = t.getScoringDeadline();
        t.setScoringDeadline(newDeadline);
        t.setStatus(TaskStatus.SCORING);
        t.setClosedAt(null);
        taskRepository.save(t);
        updateSubmissionsStatus(t, ProjectStatus.SCORING, null);
        if (!Objects.equals(oldDeadline, newDeadline)) {
            User operator = userRepository.findById(userId).orElse(null);
            recordHistory(t, FIELD_SCORING_DEADLINE, oldDeadline, newDeadline, "重开评分", operator, now);
        }
        log.info("任务 {} 重开评分：新评分截止 {}", taskId, newDeadline);
        return toView(t, null, true);
    }

    @Transactional
    public List<TaskView> listForTeacher() {
        advanceAll();
        return taskRepository.findAllByOrderByIdAsc().stream()
                .map(t -> toView(t, null, true))
                .toList();
    }

    /** 教师查看任务下全部提交物（含未进入评分阶段的提交）。 */
    @Transactional
    public List<Long> submissionIdsOf(Long taskId, Long userId, boolean admin) {
        Task t = requireTask(taskId);
        assertCanManage(t, userId, admin);
        advanceIfNeeded(t);
        return projectRepository.findByTaskIdOrderByIdAsc(taskId).stream().map(Project::getId).toList();
    }

    // ---------- 学生 / 通用 ----------

    /** 学生可见任务：非草稿且到达可见时间（visibleAt 为空表示发布即可见）。 */
    @Transactional
    public List<TaskView> listForStudent(Long studentId) {
        advanceAll();
        LocalDateTime now = LocalDateTime.now();
        return taskRepository.findAllByOrderByIdAsc().stream()
                .filter(t -> isVisibleToStudent(t, now))
                .map(t -> toView(t, studentId, false))
                .toList();
    }

    @Transactional
    public TaskView view(Long taskId, Long userId, boolean teacher) {
        Task t = requireTask(taskId);
        advanceIfNeeded(t);
        if (!teacher && !isVisibleToStudent(t, LocalDateTime.now())) {
            throw new BusinessException(403, "任务未发布，不可访问");
        }
        return toView(t, teacher ? null : userId, teacher);
    }

    // ---------- 状态推进（定时 + 入口兜底） ----------

    /**
     * 定时推进所有进行中任务（每 app.task.sweep-interval-ms 一轮，默认 30s）。
     * 只处理 PUBLISHED / SUBMIT_CLOSED / SCORING，幂等：状态已到位时不做写操作。
     */
    @Scheduled(fixedDelayString = "${app.task.sweep-interval-ms:30000}")
    @Transactional
    public void advanceAll() {
        List<Task> due = taskRepository.findByStatusIn(
                List.of(TaskStatus.PUBLISHED, TaskStatus.SUBMIT_CLOSED, TaskStatus.SCORING));
        for (Task t : due) {
            advanceIfNeeded(t);
        }
    }

    /**
     * 单个任务的时间推进（调用方须处于事务中）：
     * PUBLISHED（到 scoringStart → SCORING；到 submitDeadline 而未到 scoringStart → SUBMIT_CLOSED）
     * → SUBMIT_CLOSED（到 scoringStart → SCORING）
     * → SCORING（到 scoringDeadline → FINISHED，冻结 F）。
     */
    public void advanceIfNeeded(Task t) {
        if (t == null) {
            return;
        }
        TaskStatus status = t.getStatus();
        if (status == TaskStatus.DRAFT || status == TaskStatus.FINISHED) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        if (status == TaskStatus.PUBLISHED) {
            if (!t.getScoringStart().isAfter(now)) {
                enterScoring(t);
            } else if (!t.getSubmitDeadline().isAfter(now)) {
                t.setStatus(TaskStatus.SUBMIT_CLOSED);
                taskRepository.save(t);
            }
        } else if (status == TaskStatus.SUBMIT_CLOSED) {
            if (!t.getScoringStart().isAfter(now)) {
                enterScoring(t);
            }
        } else if (status == TaskStatus.SCORING) {
            if (!t.getScoringDeadline().isAfter(now)) {
                freeze(t, now);
            }
        }
    }

    private void enterScoring(Task t) {
        t.setStatus(TaskStatus.SCORING);
        taskRepository.save(t);
        updateSubmissionsStatus(t, ProjectStatus.SCORING, null);
        log.info("任务 {}「{}」进入评分中（评分截止 {}）", t.getId(), t.getTitle(), t.getScoringDeadline());
    }

    private void freeze(Task t, LocalDateTime now) {
        t.setStatus(TaskStatus.FINISHED);
        t.setClosedAt(now);
        taskRepository.save(t);
        updateSubmissionsStatus(t, ProjectStatus.FINISHED, now);
        log.info("任务 {}「{}」评分冻结（F 公布，缺评者 u=0）", t.getId(), t.getTitle());
    }

    private void updateSubmissionsStatus(Task t, ProjectStatus status, LocalDateTime closedAt) {
        List<Project> subs = projectRepository.findByTaskIdOrderByIdAsc(t.getId());
        for (Project p : subs) {
            p.setStatus(status);
            p.setClosedAt(closedAt);
        }
        if (!subs.isEmpty()) {
            projectRepository.saveAll(subs);
        }
    }

    /** 提交物状态与任务状态的映射（任务权威）。 */
    public static ProjectStatus derivedStatus(Task t) {
        if (t == null) {
            return null;
        }
        return switch (t.getStatus()) {
            case SCORING -> ProjectStatus.SCORING;
            case FINISHED -> ProjectStatus.FINISHED;
            default -> ProjectStatus.SUBMITTED;
        };
    }

    // ---------- 校验与工具 ----------

    public Task requireTask(Long taskId) {
        return taskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(404, "任务不存在"));
    }

    public void assertCanManage(Task t, Long userId, boolean admin) {
        if (admin) {
            return;
        }
        boolean publisher = t.getPublisher() != null && userId != null
                && userId.equals(t.getPublisher().getId());
        if (!publisher) {
            throw new BusinessException(403, "只能管理自己发布的任务");
        }
    }

    private void validateOrdering(LocalDateTime visibleAt, LocalDateTime submit,
                                  LocalDateTime start, LocalDateTime end) {
        if (submit == null || start == null || end == null) {
            throw new BusinessException(400, "提交截止、评分开始、评分截止均为必填");
        }
        if (start.isBefore(submit)) {
            throw new BusinessException(400, "评分开始时间不得早于提交截止时间");
        }
        if (!end.isAfter(start)) {
            throw new BusinessException(400, "评分截止时间必须晚于评分开始时间");
        }
        if (visibleAt != null && visibleAt.isAfter(submit)) {
            throw new BusinessException(400, "可见时间不得晚于提交截止时间");
        }
    }

    private void validateReschedule(Task t, LocalDateTime oldSubmit, LocalDateTime oldStart, LocalDateTime oldEnd,
                                    LocalDateTime newSubmit, LocalDateTime newStart, LocalDateTime newEnd,
                                    LocalDateTime now) {
        TaskStatus status = t.getStatus();
        if (status == TaskStatus.FINISHED) {
            throw new BusinessException(409, "已结束任务不可改期，请先重开评分");
        }
        if (status == TaskStatus.SCORING) {
            if (!Objects.equals(newSubmit, oldSubmit) || !Objects.equals(newStart, oldStart)) {
                throw new BusinessException(409, "评分中仅可调整评分截止时间");
            }
            if (!newEnd.isAfter(oldEnd)) {
                throw new BusinessException(400, "评分中只能延长评分截止时间");
            }
            if (!newEnd.isAfter(now)) {
                throw new BusinessException(400, "评分截止时间必须晚于当前时间");
            }
            return;
        }
        // DRAFT / PUBLISHED / SUBMIT_CLOSED
        long submissions = projectRepository.countByTaskId(t.getId());
        if (submissions > 0) {
            if (newSubmit.isBefore(oldSubmit) || newStart.isBefore(oldStart) || newEnd.isBefore(oldEnd)) {
                throw new BusinessException(400, "已有提交，截止时间只能延长不能提前");
            }
        }
        if (!newSubmit.isAfter(now)) {
            throw new BusinessException(400, "提交截止时间必须晚于当前时间");
        }
        if (!newEnd.isAfter(now)) {
            throw new BusinessException(400, "评分截止时间必须晚于当前时间");
        }
    }

    private String validateTitle(String title) {
        if (title == null || title.isBlank()) {
            throw new BusinessException(400, "任务标题不能为空");
        }
        String v = title.trim();
        if (v.length() > 128) {
            throw new BusinessException(400, "任务标题不超过 128 字");
        }
        return v;
    }

    private String validateDescription(String description) {
        if (description == null || description.isBlank()) {
            throw new BusinessException(400, "任务要求不能为空");
        }
        String v = description.trim();
        if (v.length() > 2000) {
            throw new BusinessException(400, "任务要求不超过 2000 字");
        }
        return v;
    }

    private void validateMaxSubmissions(int maxSubmissions) {
        if (maxSubmissions < 1 || maxSubmissions > 10) {
            throw new BusinessException(400, "每位学生最多提交数需在 1~10 之间");
        }
    }

    private String normalizeReason(String reason) {
        if (reason == null || reason.isBlank()) {
            return null;
        }
        String r = reason.trim();
        return r.length() > 500 ? r.substring(0, 500) : r;
    }

    private void recordHistory(Task t, String field, LocalDateTime oldValue, LocalDateTime newValue,
                               String reason, User operator, LocalDateTime now) {
        TaskDeadlineHistory h = new TaskDeadlineHistory();
        h.setTask(t);
        h.setField(field);
        h.setOldValue(oldValue);
        h.setNewValue(newValue);
        h.setReason(reason);
        h.setOperatorId(operator == null ? null : operator.getId());
        h.setOperatorName(operator == null ? null : operator.getName());
        h.setChangedAt(now);
        historyRepository.save(h);
    }

    private boolean isVisibleToStudent(Task t, LocalDateTime now) {
        if (t.getStatus() == TaskStatus.DRAFT) {
            return false;
        }
        return t.getVisibleAt() == null || !t.getVisibleAt().isAfter(now);
    }

    TaskView toView(Task t, Long studentId, boolean teacher) {
        var templateItems = templateItemRepository.findByTemplateId(t.getTemplate().getId()).stream()
                .map(i -> new TemplateItemView(i.getId(), i.getDimensionName(), i.getWeight()))
                .toList();
        long submissionCount = projectRepository.countByTaskId(t.getId());
        Long mySubmissionId = null;
        if (!teacher && studentId != null) {
            List<Project> mine = projectRepository.findByTaskIdAndPublisherIdOrderByIdAsc(t.getId(), studentId);
            if (!mine.isEmpty()) {
                mySubmissionId = mine.get(0).getId();
            }
        }
        List<DeadlineChangeView> history = historyRepository.findByTaskIdOrderByIdAsc(t.getId()).stream()
                .map(h -> new DeadlineChangeView(h.getField(), h.getOldValue(), h.getNewValue(),
                        h.getReason(), h.getOperatorName(), h.getChangedAt()))
                .toList();
        return new TaskView(
                t.getId(),
                t.getTitle(),
                t.getDescription(),
                t.getStatus(),
                t.getPublisher() == null ? null : t.getPublisher().getId(),
                t.getPublisher() == null ? null : t.getPublisher().getName(),
                t.getTemplate() == null ? null : t.getTemplate().getId(),
                t.getTemplate() == null ? null : t.getTemplate().getName(),
                templateItems,
                t.getVisibleAt(),
                t.getSubmitDeadline(),
                t.getScoringStart(),
                t.getScoringDeadline(),
                t.isAllowLate(),
                t.getMaxSubmissions(),
                t.getCreatedAt(),
                t.getClosedAt(),
                submissionCount,
                mySubmissionId,
                history);
    }
}
