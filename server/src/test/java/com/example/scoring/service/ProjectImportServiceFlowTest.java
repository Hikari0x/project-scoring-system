package com.example.scoring.service;

import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.Project;
import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.ScoreTemplate;
import com.example.scoring.domain.ScoreTemplateItem;
import com.example.scoring.domain.Task;
import com.example.scoring.domain.TaskStatus;
import com.example.scoring.domain.User;
import com.example.scoring.domain.UserRole;
import com.example.scoring.domain.repository.ProjectRepository;
import com.example.scoring.domain.repository.ProjectTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreTemplateItemRepository;
import com.example.scoring.domain.repository.TaskRepository;
import com.example.scoring.domain.repository.UserRepository;
import com.example.scoring.dto.SubmitProjectRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 按任务提交主流程单测（v1.32）：真实本地 git 仓库 clone + 仓储 Mockito 隔离。
 * 覆盖：正常提交（SUBMITTED）/ 迟交（allowLate）/ 截止拒绝 / 草稿拒绝 / 提交上限 / 克隆失败回滚。
 */
class ProjectImportServiceFlowTest {

    @TempDir
    Path tempDir;

    private ProjectRepository projectRepository;
    private UserRepository userRepository;
    private TaskRepository taskRepository;
    private ScoreTemplateItemRepository templateItemRepository;
    private ProjectTemplateItemRepository projectTemplateItemRepository;
    private ProjectImportService service;
    private AtomicLong idSeq;

    private User student;
    private ScoreTemplate template;
    private Task task;

    @BeforeEach
    void setUp() {
        projectRepository = mock(ProjectRepository.class);
        userRepository = mock(UserRepository.class);
        taskRepository = mock(TaskRepository.class);
        TaskService taskService = mock(TaskService.class);
        templateItemRepository = mock(ScoreTemplateItemRepository.class);
        projectTemplateItemRepository = mock(ProjectTemplateItemRepository.class);
        service = new ProjectImportService(projectRepository, userRepository, taskRepository,
                taskService, templateItemRepository, projectTemplateItemRepository, new DockerfileGenerator());
        ReflectionTestUtils.setField(service, "dataDir", tempDir.resolve("projects").toString());

        idSeq = new AtomicLong(100);
        when(projectRepository.save(any(Project.class))).thenAnswer(inv -> {
            Project p = inv.getArgument(0);
            if (p.getId() == null) {
                p.setId(idSeq.incrementAndGet());
            }
            return p;
        });

        student = new User();
        student.setId(1L);
        student.setUsername("student01");
        student.setName("体验学生01");
        student.setRole(UserRole.STUDENT);
        when(userRepository.findById(1L)).thenReturn(Optional.of(student));

        template = new ScoreTemplate();
        template.setId(7L);
        template.setName("测试模板");

        when(templateItemRepository.findByTemplateId(7L)).thenReturn(List.of(
                item(11L, "功能", 60), item(12L, "界面", 40)));

        task = new Task();
        task.setId(50L);
        task.setTitle("期末项目任务");
        task.setDescription("任务要求");
        task.setTemplate(template);
        when(taskRepository.findById(50L)).thenReturn(Optional.of(task));
    }

    private void setWindow(TaskStatus status, LocalDateTime submit, LocalDateTime start,
                           LocalDateTime end, boolean allowLate, int maxSubmissions) {
        task.setStatus(status);
        task.setSubmitDeadline(submit);
        task.setScoringStart(start);
        task.setScoringDeadline(end);
        task.setAllowLate(allowLate);
        task.setMaxSubmissions(maxSubmissions);
    }

    @Test
    @DisplayName("提交窗口内提交：clone 成功 → SUBMITTED，关联任务与模板维度快照，late=false")
    void submitBeforeDeadline_createsSubmitted() throws Exception {
        LocalDateTime now = LocalDateTime.now();
        setWindow(TaskStatus.PUBLISHED, now.plusDays(2), now.plusDays(2), now.plusDays(3), false, 1);
        Path repo = makeGitRepo("student-submit", "学生提交的真实本地仓库。");

        Project p = service.submitToTask(50L, new SubmitProjectRequest(repo.toString(), null, null, null), 1L);

        assertEquals(ProjectStatus.SUBMITTED, p.getStatus(), "提交截止前提交 → 待评分（不自动开评）");
        assertEquals(50L, p.getTask().getId());
        assertEquals(1L, p.getPublisher().getId());
        assertEquals("student-submit", p.getTitle());
        assertEquals("学生提交的真实本地仓库。", p.getDescription());
        assertNotNull(p.getSubmittedAt());
        assertFalse(p.isLate());
        assertTrue(Files.isDirectory(tempDir.resolve("projects").resolve(String.valueOf(p.getId())).resolve("workspace")));
        verify(projectTemplateItemRepository).saveAll(any());
    }

    @Test
    @DisplayName("迟交：提交截止后 allowLate=true 且未到评分截止 → 允许提交，late=true，评分中任务下直接 SCORING")
    void lateSubmissionAllowedDuringScoring() throws Exception {
        LocalDateTime now = LocalDateTime.now();
        setWindow(TaskStatus.SCORING, now.minusHours(2), now.minusHours(1), now.plusDays(1), true, 2);
        Path repo = makeGitRepo("late-submit", "迟交仓库。");

        Project p = service.submitToTask(50L, new SubmitProjectRequest(repo.toString(), "迟交标题", "迟交说明", null), 1L);

        assertTrue(p.isLate());
        assertEquals(ProjectStatus.SCORING, p.getStatus(), "评分中任务的迟交提交直接可被评分");
        assertEquals("迟交标题", p.getTitle());
        assertEquals("迟交说明", p.getDescription());
    }

    @Test
    @DisplayName("提交截止后未开启迟交：409 提交已截止")
    void submitAfterDeadlineRejected() {
        LocalDateTime now = LocalDateTime.now();
        setWindow(TaskStatus.SUBMIT_CLOSED, now.minusMinutes(1), now.plusDays(1), now.plusDays(2), false, 1);
        BusinessException ex = assertThrows(BusinessException.class, () -> service.submitToTask(50L,
                new SubmitProjectRequest("/tmp/x", null, null, null), 1L));
        assertEquals(409, ex.getCode());
        assertTrue(ex.getMessage().contains("提交已截止"));
    }

    @Test
    @DisplayName("评分截止后即使 allowLate=true 也不可提交（409）")
    void lateAfterScoringDeadlineRejected() {
        LocalDateTime now = LocalDateTime.now();
        setWindow(TaskStatus.SCORING, now.minusDays(2), now.minusDays(2), now.minusMinutes(1), true, 1);
        BusinessException ex = assertThrows(BusinessException.class, () -> service.submitToTask(50L,
                new SubmitProjectRequest("/tmp/x", null, null, null), 1L));
        assertEquals(409, ex.getCode());
    }

    @Test
    @DisplayName("草稿任务不可提交（409）")
    void draftTaskRejected() {
        LocalDateTime now = LocalDateTime.now();
        setWindow(TaskStatus.DRAFT, now.plusDays(1), now.plusDays(1), now.plusDays(2), false, 1);
        BusinessException ex = assertThrows(BusinessException.class, () -> service.submitToTask(50L,
                new SubmitProjectRequest("/tmp/x", null, null, null), 1L));
        assertEquals(409, ex.getCode());
        assertTrue(ex.getMessage().contains("尚未发布"));
    }

    @Test
    @DisplayName("超过任务允许的提交数：409 提示可先删除已有提交")
    void maxSubmissionsExceeded() {
        LocalDateTime now = LocalDateTime.now();
        setWindow(TaskStatus.PUBLISHED, now.plusDays(1), now.plusDays(1), now.plusDays(2), false, 1);
        when(projectRepository.countByTaskIdAndPublisherId(50L, 1L)).thenReturn(1L);
        BusinessException ex = assertThrows(BusinessException.class, () -> service.submitToTask(50L,
                new SubmitProjectRequest("/tmp/x", null, null, null), 1L));
        assertEquals(409, ex.getCode());
        assertTrue(ex.getMessage().contains("最多提交 1 个"));
    }

    @Test
    @DisplayName("克隆失败：400 且回滚项目")
    void cloneFailRollback() {
        LocalDateTime now = LocalDateTime.now();
        setWindow(TaskStatus.PUBLISHED, now.plusDays(1), now.plusDays(1), now.plusDays(2), false, 1);
        BusinessException ex = assertThrows(BusinessException.class, () -> service.submitToTask(50L,
                new SubmitProjectRequest("/nonexistent/path/that/does/not/exist.git", "t", "d", null), 1L));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("克隆失败"));
        verify(projectRepository).delete(any(Project.class));
    }

    @Test
    @DisplayName("用户不存在：404")
    void missingUser404() {
        when(userRepository.findById(1L)).thenReturn(Optional.empty());
        BusinessException ex = assertThrows(BusinessException.class, () -> service.submitToTask(50L,
                new SubmitProjectRequest("/tmp/x", null, null, null), 1L));
        assertEquals(404, ex.getCode());
    }

    private Path makeGitRepo(String name, String readmeFirstLine) throws Exception {
        Path repo = tempDir.resolve("repos").resolve(name);
        Files.createDirectories(repo);
        run(repo, "git", "init", "-q");
        run(repo, "git", "config", "user.email", "test@example.com");
        run(repo, "git", "config", "user.name", "test");
        Files.write(repo.resolve("README.md"),
                ("# " + name + "\n\n" + readmeFirstLine + "\n").getBytes(StandardCharsets.UTF_8));
        Files.write(repo.resolve("app.py"), "print('hi')\n".getBytes(StandardCharsets.UTF_8));
        run(repo, "git", "add", ".");
        run(repo, "git", "commit", "-qm", "init");
        return repo;
    }

    private void run(Path dir, String... cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).directory(dir.toFile())
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        if (!p.waitFor(30, java.util.concurrent.TimeUnit.SECONDS) || p.exitValue() != 0) {
            throw new IllegalStateException("命令失败: " + String.join(" ", cmd));
        }
    }

    private ScoreTemplateItem item(long id, String name, int weight) {
        ScoreTemplateItem i = new ScoreTemplateItem();
        i.setId(id);
        i.setDimensionName(name);
        i.setWeight(weight);
        return i;
    }
}
