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
import com.example.scoring.dto.ReopenTaskRequest;
import com.example.scoring.dto.TaskView;
import com.example.scoring.dto.UpdateTaskRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 任务生命周期单测（v1.32）：
 * 创建/时间校验、发布、改期约束（含缩短拦截与评分中仅延长）、改期审计、
 * 定时推进（SUBMIT_CLOSED / SCORING / FINISHED）、手动关闭与重开评分、权限。
 */
class TaskLifecycleTest {

    private TaskRepository taskRepository;
    private ProjectRepository projectRepository;
    private ScoreTemplateRepository templateRepository;
    private ScoreTemplateItemRepository templateItemRepository;
    private TaskDeadlineHistoryRepository historyRepository;
    private UserRepository userRepository;
    private TaskService service;

    private User teacher;
    private User otherTeacher;
    private User student;
    private ScoreTemplate template;

    @BeforeEach
    void setUp() {
        taskRepository = mock(TaskRepository.class);
        projectRepository = mock(ProjectRepository.class);
        templateRepository = mock(ScoreTemplateRepository.class);
        templateItemRepository = mock(ScoreTemplateItemRepository.class);
        historyRepository = mock(TaskDeadlineHistoryRepository.class);
        userRepository = mock(UserRepository.class);
        service = new TaskService(taskRepository, projectRepository, templateRepository,
                templateItemRepository, historyRepository, userRepository);

        teacher = user(9L, "教师", UserRole.TEACHER);
        otherTeacher = user(10L, "其他教师", UserRole.TEACHER);
        student = user(1L, "学生", UserRole.STUDENT);
        template = new ScoreTemplate();
        template.setId(7L);
        template.setName("通用Web");

        when(userRepository.findById(9L)).thenReturn(Optional.of(teacher));
        when(userRepository.findById(10L)).thenReturn(Optional.of(otherTeacher));
        when(userRepository.findById(1L)).thenReturn(Optional.of(student));
        when(templateRepository.findById(7L)).thenReturn(Optional.of(template));
        when(templateRepository.findById(99L)).thenReturn(Optional.empty());
        when(templateItemRepository.findByTemplateId(any())).thenReturn(List.of());
        when(taskRepository.findAllByOrderByIdAsc()).thenReturn(List.of());
        when(historyRepository.findByTaskIdOrderByIdAsc(anyLong())).thenReturn(List.of());
        when(projectRepository.findByTaskIdOrderByIdAsc(anyLong())).thenReturn(List.of());
        when(taskRepository.save(any(Task.class))).thenAnswer(inv -> {
            Task t = inv.getArgument(0);
            if (t.getId() == null) {
                t.setId(100L);
            }
            return t;
        });
    }

    private User user(Long id, String name, UserRole role) {
        User u = new User();
        u.setId(id);
        u.setName(name);
        u.setUsername(name);
        u.setRole(role);
        return u;
    }

    private CreateTaskRequest validCreate() {
        LocalDateTime now = LocalDateTime.now();
        return new CreateTaskRequest("期末项目", "实现一个 Web 应用", 7L, null,
                now.plusDays(7), now.plusDays(7), now.plusDays(10), false, 1);
    }

    private Task task(long id, TaskStatus status, LocalDateTime submit, LocalDateTime start, LocalDateTime end) {
        Task t = new Task();
        t.setId(id);
        t.setTitle("任务" + id);
        t.setDescription("任务要求");
        t.setPublisher(teacher);
        t.setTemplate(template);
        t.setStatus(status);
        t.setSubmitDeadline(submit);
        t.setScoringStart(start);
        t.setScoringDeadline(end);
        t.setAllowLate(false);
        t.setMaxSubmissions(1);
        t.setCreatedAt(LocalDateTime.now());
        when(taskRepository.findById(id)).thenReturn(Optional.of(t));
        return t;
    }

    private Project submission(long id, Task task) {
        Project p = new Project();
        p.setId(id);
        p.setTitle("提交物" + id);
        p.setStatus(ProjectStatus.SUBMITTED);
        p.setTask(task);
        p.setPublisher(student);
        return p;
    }

    // ---------- 创建 ----------

    @Test
    @DisplayName("创建任务：默认草稿，字段与返回视图完整")
    void createDraft() {
        TaskView v = service.create(validCreate(), 9L);
        assertEquals(TaskStatus.DRAFT, v.status());
        assertEquals("期末项目", v.title());
        assertEquals("教师", v.publisherName());
        assertEquals(7L, v.templateId());
        assertEquals("通用Web", v.templateName());
        assertEquals(1, v.maxSubmissions());
        assertEquals(0, v.submissionCount());
        assertNull(v.mySubmissionId());
        assertNotNull(v.deadlineHistory());
    }

    @Test
    @DisplayName("创建校验：时间顺序/必填/未来/标题/模板/提交上限/非教师")
    void createValidation() {
        LocalDateTime now = LocalDateTime.now();
        // 评分开始早于提交截止
        assertCode(400, () -> service.create(new CreateTaskRequest("t", "d", 7L, null,
                now.plusDays(3), now.plusDays(2), now.plusDays(4), false, 1), 9L));
        // 评分截止不晚于评分开始
        assertCode(400, () -> service.create(new CreateTaskRequest("t", "d", 7L, null,
                now.plusDays(2), now.plusDays(2), now.plusDays(2), false, 1), 9L));
        // 可见时间晚于提交截止
        assertCode(400, () -> service.create(new CreateTaskRequest("t", "d", 7L, now.plusDays(8),
                now.plusDays(2), now.plusDays(2), now.plusDays(4), false, 1), 9L));
        // 提交截止在过去
        assertCode(400, () -> service.create(new CreateTaskRequest("t", "d", 7L, null,
                now.minusHours(1), now.plusDays(2), now.plusDays(4), false, 1), 9L));
        // 最大提交数越界
        assertCode(400, () -> service.create(new CreateTaskRequest("t", "d", 7L, null,
                now.plusDays(2), now.plusDays(2), now.plusDays(4), false, 11), 9L));
        // 标题空白
        assertCode(400, () -> service.create(new CreateTaskRequest("  ", "d", 7L, null,
                now.plusDays(2), now.plusDays(2), now.plusDays(4), false, 1), 9L));
        // 模板不存在
        assertCode(400, () -> service.create(new CreateTaskRequest("t", "d", 99L, null,
                now.plusDays(2), now.plusDays(2), now.plusDays(4), false, 1), 9L));
        // 非教师（学生）不可创建
        assertCode(403, () -> service.create(validCreate(), 1L));
    }

    // ---------- 发布 ----------

    @Test
    @DisplayName("发布：DRAFT → PUBLISHED；重复发布 409；非发布人 403；管理员可代发")
    void publishRules() {
        LocalDateTime now = LocalDateTime.now();
        Task t = task(200L, TaskStatus.DRAFT, now.plusDays(2), now.plusDays(2), now.plusDays(4));

        assertCode(403, () -> service.publish(200L, 10L, false)); // 其他教师
        TaskView v = service.publish(200L, 10L, true);          // 管理员
        assertEquals(TaskStatus.PUBLISHED, v.status());
        assertCode(409, () -> service.publish(200L, 9L, true));  // 已发布不可再发

        Task past = task(201L, TaskStatus.DRAFT, now.minusHours(1), now.minusHours(1), now.plusDays(2));
        assertCode(400, () -> service.publish(201L, 9L, false)); // 提交截止已过
    }

    // ---------- 定时推进 ----------

    @Test
    @DisplayName("推进：PUBLISHED → SUBMIT_CLOSED → SCORING（提交物同步 SCORING）→ FINISHED（提交物冻结）")
    void advanceThroughLifecycle() {
        LocalDateTime now = LocalDateTime.now();
        Task t = task(300L, TaskStatus.PUBLISHED, now.minusHours(2), now.minusHours(1), now.minusMinutes(30));
        Project sub = submission(1L, t);
        when(projectRepository.findByTaskIdOrderByIdAsc(300L)).thenReturn(List.of(sub));

        // 未到任何截止：保持 PUBLISHED
        Task t0 = task(301L, TaskStatus.PUBLISHED, now.plusDays(1), now.plusDays(1), now.plusDays(2));
        service.advanceIfNeeded(t0);
        assertEquals(TaskStatus.PUBLISHED, t0.getStatus());

        // 提交截止已过、评分未开始 → SUBMIT_CLOSED
        Task t1 = task(302L, TaskStatus.PUBLISHED, now.minusHours(1), now.plusHours(1), now.plusDays(2));
        service.advanceIfNeeded(t1);
        assertEquals(TaskStatus.SUBMIT_CLOSED, t1.getStatus());

        // PUBLISHED 且评分开始已到 → 直接 SCORING，提交物同步 SCORING
        service.advanceIfNeeded(t);
        assertEquals(TaskStatus.SCORING, t.getStatus());
        assertEquals(ProjectStatus.SCORING, sub.getStatus());
        verify(projectRepository).saveAll(List.of(sub));

        // 到评分截止 → FINISHED，提交物冻结且写 closedAt
        t.setScoringDeadline(now.minusSeconds(1));
        service.advanceIfNeeded(t);
        assertEquals(TaskStatus.FINISHED, t.getStatus());
        assertNotNull(t.getClosedAt());
        assertEquals(ProjectStatus.FINISHED, sub.getStatus());
        assertNotNull(sub.getClosedAt());

        // 幂等：FINISHED 再推进不变
        LocalDateTime closedAt = t.getClosedAt();
        service.advanceIfNeeded(t);
        assertEquals(closedAt, t.getClosedAt());
    }

    @Test
    @DisplayName("advanceAll：只扫进行中任务，草稿/已结束不处理")
    void advanceAllOnlyScansActive() {
        LocalDateTime now = LocalDateTime.now();
        Task scoringDue = task(310L, TaskStatus.SCORING, now.minusDays(1), now.minusDays(1), now.minusMinutes(1));
        when(taskRepository.findByStatusIn(List.of(TaskStatus.PUBLISHED, TaskStatus.SUBMIT_CLOSED, TaskStatus.SCORING)))
                .thenReturn(List.of(scoringDue));
        service.advanceAll();
        assertEquals(TaskStatus.FINISHED, scoringDue.getStatus());
    }

    // ---------- 手动关闭 / 重开 ----------

    @Test
    @DisplayName("关闭评分：SCORING → FINISHED；非评分中 409；非发布人 403")
    void closeScoring() {
        LocalDateTime now = LocalDateTime.now();
        Task t = task(400L, TaskStatus.SCORING, now.minusDays(1), now.minusDays(1), now.plusDays(2));
        assertCode(403, () -> service.closeScoring(400L, 10L, false));
        TaskView v = service.closeScoring(400L, 9L, false);
        assertEquals(TaskStatus.FINISHED, v.status());
        assertNotNull(v.closedAt());

        Task published = task(401L, TaskStatus.PUBLISHED, now.plusDays(1), now.plusDays(1), now.plusDays(2));
        assertCode(409, () -> service.closeScoring(401L, 9L, false));
    }

    @Test
    @DisplayName("重开评分：FINISHED → SCORING（须未来截止时间），提交物恢复 SCORING，截止变更留审计")
    void reopenScoring() {
        LocalDateTime now = LocalDateTime.now();
        Task t = task(410L, TaskStatus.FINISHED, now.minusDays(3), now.minusDays(3), now.minusDays(1));
        t.setClosedAt(now.minusDays(1));
        Project sub = submission(2L, t);
        sub.setStatus(ProjectStatus.FINISHED);
        when(projectRepository.findByTaskIdOrderByIdAsc(410L)).thenReturn(List.of(sub));

        assertCode(400, () -> service.reopen(410L, new ReopenTaskRequest(now.minusMinutes(1)), 9L, false));
        assertCode(400, () -> service.reopen(410L, new ReopenTaskRequest(null), 9L, false));
        assertCode(403, () -> service.reopen(410L, new ReopenTaskRequest(now.plusDays(1)), 10L, false));

        TaskView v = service.reopen(410L, new ReopenTaskRequest(now.plusDays(2)), 9L, false);
        assertEquals(TaskStatus.SCORING, v.status());
        assertNull(v.closedAt());
        assertEquals(ProjectStatus.SCORING, sub.getStatus());
        assertNull(sub.getClosedAt());
        verify(historyRepository).save(any(TaskDeadlineHistory.class));

        Task notFinished = task(411L, TaskStatus.SCORING, now.minusDays(1), now.minusDays(1), now.plusDays(1));
        assertCode(409, () -> service.reopen(411L, new ReopenTaskRequest(now.plusDays(2)), 9L, false));
    }

    // ---------- 改期规则 ----------

    @Test
    @DisplayName("改期：草稿可自由调整且不记审计")
    void rescheduleDraftFree() {
        LocalDateTime now = LocalDateTime.now();
        task(500L, TaskStatus.DRAFT, now.plusDays(5), now.plusDays(5), now.plusDays(8));
        TaskView v = service.update(500L, new UpdateTaskRequest(null, null, null,
                now.plusDays(1), now.plusDays(1), now.plusDays(2), null, null, null), 9L, false);
        assertEquals(now.plusDays(1).withNano(0), v.submitDeadline().withNano(0));
        verify(historyRepository, never()).save(any());
    }

    @Test
    @DisplayName("改期：已有提交后只能延长不能提前（400）；延长成功并写审计")
    void rescheduleWithSubmissionsOnlyExtend() {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        Task t = task(510L, TaskStatus.PUBLISHED, now.plusDays(2), now.plusDays(3), now.plusDays(5));
        when(projectRepository.countByTaskId(510L)).thenReturn(1L);

        // 缩短提交截止 → 400
        assertCode(400, () -> service.update(510L, new UpdateTaskRequest(null, null, null,
                now.plusDays(1), null, null, null, null, "提前"), 9L, false));
        // 延长评分截止 → 成功 + 审计
        TaskView v = service.update(510L, new UpdateTaskRequest(null, null, null,
                null, null, now.plusDays(6), null, null, "延长评分"), 9L, false);
        assertEquals(now.plusDays(6), v.scoringDeadline());
        verify(historyRepository, times(1)).save(any(TaskDeadlineHistory.class));

        ArgumentCaptor<TaskDeadlineHistory> cap = ArgumentCaptor.forClass(TaskDeadlineHistory.class);
        verify(historyRepository).save(cap.capture());
        assertEquals("scoringDeadline", cap.getValue().getField());
        assertEquals("延长评分", cap.getValue().getReason());
        assertEquals("教师", cap.getValue().getOperatorName());
    }

    @Test
    @DisplayName("改期：评分中只能延长评分截止（缩短 400，改提交截止 409）")
    void rescheduleDuringScoring() {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        task(520L, TaskStatus.SCORING, now.minusDays(1), now.minusDays(1), now.plusDays(2));

        assertCode(409, () -> service.update(520L, new UpdateTaskRequest(null, null, null,
                now.plusDays(3), null, null, null, null, null), 9L, false));
        assertCode(409, () -> service.update(520L, new UpdateTaskRequest(null, null, null,
                null, now.plusHours(1), null, null, null, null), 9L, false));
        assertCode(400, () -> service.update(520L, new UpdateTaskRequest(null, null, null,
                null, null, now.plusDays(1), null, null, null), 9L, false));

        TaskView v = service.update(520L, new UpdateTaskRequest(null, null, null,
                null, null, now.plusDays(3), null, null, "延长"), 9L, false);
        assertEquals(now.plusDays(3), v.scoringDeadline());
    }

    @Test
    @DisplayName("改期：已结束任务不可改时间（409），但可改标题等元数据")
    void rescheduleFinished() {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        task(530L, TaskStatus.FINISHED, now.minusDays(3), now.minusDays(3), now.minusDays(1));

        assertCode(409, () -> service.update(530L, new UpdateTaskRequest(null, null, null,
                null, null, now.plusDays(2), null, null, null), 9L, false));

        TaskView v = service.update(530L, new UpdateTaskRequest("新标题", null, null,
                null, null, null, null, null, null), 9L, false);
        assertEquals("新标题", v.title());
    }

    @Test
    @DisplayName("改期：非发布教师 403；时间顺序校验 400；元数据校验 400")
    void rescheduleGuards() {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        task(540L, TaskStatus.PUBLISHED, now.plusDays(2), now.plusDays(2), now.plusDays(5));

        assertCode(403, () -> service.update(540L, new UpdateTaskRequest("x", null, null,
                null, null, null, null, null, null), 10L, false));
        // 评分开始早于提交截止
        assertCode(400, () -> service.update(540L, new UpdateTaskRequest(null, null, null,
                null, now.plusDays(1), null, null, null, null), 9L, false));
        // 标题空白 / 最大提交数越界
        assertCode(400, () -> service.update(540L, new UpdateTaskRequest("  ", null, null,
                null, null, null, null, null, null), 9L, false));
        assertCode(400, () -> service.update(540L, new UpdateTaskRequest(null, null, null,
                null, null, null, null, 0, null), 9L, false));
        // 可见时间晚于提交截止
        assertCode(400, () -> service.update(540L, new UpdateTaskRequest(null, null, now.plusDays(3),
                null, null, null, null, null, null), 9L, false));
    }

    // ---------- 学生视图 ----------

    @Test
    @DisplayName("学生任务视图：DRAFT 与未到 visibleAt 的任务不可见；mySubmissionId 正确回填")
    void studentVisibility() {
        LocalDateTime now = LocalDateTime.now();
        Task draft = task(600L, TaskStatus.DRAFT, now.plusDays(1), now.plusDays(1), now.plusDays(2));
        Task hidden = task(601L, TaskStatus.PUBLISHED, now.plusDays(5), now.plusDays(5), now.plusDays(6));
        hidden.setVisibleAt(now.plusDays(1));
        Task visible = task(602L, TaskStatus.PUBLISHED, now.plusDays(5), now.plusDays(5), now.plusDays(6));
        visible.setVisibleAt(now.minusMinutes(1));
        when(taskRepository.findAllByOrderByIdAsc()).thenReturn(List.of(draft, hidden, visible));

        List<TaskView> list = service.listForStudent(1L);
        assertEquals(1, list.size());
        assertEquals(602L, list.get(0).id());

        // 学生访问不可见任务 403；教师可见全部
        assertCode(403, () -> service.view(600L, 1L, false));
        assertEquals(600L, service.view(600L, 9L, true).id());

        // mySubmissionId 回填
        when(projectRepository.countByTaskId(602L)).thenReturn(3L);
        Project mine = submission(55L, visible);
        when(projectRepository.findByTaskIdAndPublisherIdOrderByIdAsc(602L, 1L)).thenReturn(List.of(mine));
        TaskView v = service.view(602L, 1L, false);
        assertEquals(55L, v.mySubmissionId());
        assertEquals(3L, v.submissionCount());
    }

    private void assertCode(int expected, org.junit.jupiter.api.function.Executable exec) {
        BusinessException ex = assertThrows(BusinessException.class, exec);
        assertEquals(expected, ex.getCode(), ex.getMessage());
    }

    @SuppressWarnings("unused")
    private static List<TaskDeadlineHistory> noHistory() {
        return new ArrayList<>();
    }
}
