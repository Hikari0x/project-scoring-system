package com.example.scoring.service;

import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.Project;
import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.ProjectTemplateItem;
import com.example.scoring.domain.RunStatus;
import com.example.scoring.domain.Score;
import com.example.scoring.domain.Task;
import com.example.scoring.domain.TaskStatus;
import com.example.scoring.domain.User;
import com.example.scoring.domain.repository.ProjectRepository;
import com.example.scoring.domain.repository.ProjectTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreRepository;
import com.example.scoring.domain.repository.UserRepository;
import com.example.scoring.dto.ProjectView;
import com.example.scoring.dto.ScoreItemRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.domain.Sort;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 提交物服务边界单测（v1.32 任务制）：列表可见性 / F 可见性 / 任务到期同步 / 查看与 README 守卫 / 加权总分。
 */
class ProjectServiceEdgeTest {

    @TempDir
    Path tempDir;

    private ProjectRepository projectRepository;
    private ScoreRepository scoreRepository;
    private ProjectTemplateItemRepository itemRepository;
    private SandboxWorkspaceManager workspaceManager;
    private UserRepository userRepository;
    private TaskService taskService;
    private ProjectService service;

    private User teacher;
    private User student;

    @BeforeEach
    void setUp() {
        projectRepository = mock(ProjectRepository.class);
        scoreRepository = mock(ScoreRepository.class);
        itemRepository = mock(ProjectTemplateItemRepository.class);
        workspaceManager = mock(SandboxWorkspaceManager.class);
        userRepository = mock(UserRepository.class);
        taskService = mock(TaskService.class);
        service = new ProjectService(projectRepository, scoreRepository, itemRepository,
                workspaceManager, userRepository, taskService);
        when(scoreRepository.findByProjectId(any())).thenReturn(List.of());
        when(itemRepository.findByProjectId(any())).thenReturn(List.of());
        when(projectRepository.save(any(Project.class))).thenAnswer(inv -> inv.getArgument(0));

        teacher = new User();
        teacher.setId(9L);
        teacher.setName("教师");
        student = new User();
        student.setId(5L);
        student.setName("学生");
    }

    private Project project(long id, ProjectStatus status, Task task, User publisher) {
        Project p = new Project();
        p.setId(id);
        p.setTitle("提交物" + id);
        p.setDescription("desc");
        p.setRepoUrl("https://example.com/repo.git");
        p.setStatus(status);
        p.setTask(task);
        p.setPublisher(publisher);
        p.setRunStatus(RunStatus.NOT_STARTED);
        p.setCreatedAt(LocalDateTime.now());
        return p;
    }

    private Task task(TaskStatus status) {
        Task t = new Task();
        t.setId(100L);
        t.setTitle("任务");
        t.setStatus(status);
        LocalDateTime now = LocalDateTime.now();
        t.setSubmitDeadline(now.plusDays(1));
        t.setScoringStart(now.plusDays(1));
        t.setScoringDeadline(now.plusDays(2));
        return t;
    }

    // ---- listAll：可见性 ----

    @Test
    @DisplayName("listAll：学生只看评分中/已结束 + 自己提交的；教师看全部（含待评分提交）")
    void listAllFiltersByRole() {
        Task publishedTask = task(TaskStatus.PUBLISHED);
        Task scoringTask = task(TaskStatus.SCORING);
        Project othersSubmitted = project(1L, ProjectStatus.SUBMITTED, publishedTask, teacher);
        Project ownSubmitted = project(2L, ProjectStatus.SUBMITTED, publishedTask, student);
        Project scoring = project(3L, ProjectStatus.SCORING, scoringTask, teacher);
        when(projectRepository.findAll(any(Sort.class)))
                .thenReturn(List.of(othersSubmitted, ownSubmitted, scoring));

        List<ProjectView> studentView = service.listAll(false, 5L);
        assertEquals(2, studentView.size(), "学生可见：自己提交的待评分 + 已进入评分的");
        assertEquals(3, service.listAll(true, null).size(), "教师可见全部提交物");
    }

    @Test
    @DisplayName("listAll F 可见性：FINISHED 公布；SCORING 教师可见、学生未提交评分不可见")
    void listAllFVisibility() {
        Project finished = project(1L, ProjectStatus.FINISHED, task(TaskStatus.FINISHED), teacher);
        when(projectRepository.findAll(any(Sort.class))).thenReturn(List.of(finished));
        Score s1 = new Score();
        s1.setTotalScore(85);
        Score s2 = new Score();
        s2.setTotalScore(90);
        when(scoreRepository.findByProjectId(1L)).thenReturn(List.of(s1, s2));
        assertEquals(87.5, service.listAll(false, 5L).get(0).F()); // FINISHED 公布

        Project scoring = project(2L, ProjectStatus.SCORING, task(TaskStatus.SCORING), teacher);
        when(projectRepository.findAll(any(Sort.class))).thenReturn(List.of(scoring));
        when(scoreRepository.findByProjectId(2L)).thenReturn(List.of(s1, s2));
        assertEquals(87.5, service.listAll(true, null).get(0).F()); // 教师可见
        when(scoreRepository.findByProjectIdAndUserId(2L, 5L)).thenReturn(Optional.empty());
        assertNull(service.listAll(false, 5L).get(0).F()); // 学生未提交 → 不可见
        when(scoreRepository.findByProjectIdAndUserId(2L, 5L)).thenReturn(Optional.of(s1));
        assertEquals(87.5, service.listAll(false, 5L).get(0).F()); // 学生已提交 → 可见
    }

    // ---- view / expireIfNeeded ----

    @Test
    @DisplayName("view：未进入评分的他人提交学生 403；自己的提交可查看；教师可查看")
    void viewVisibility() {
        Project submitted = project(1L, ProjectStatus.SUBMITTED, task(TaskStatus.PUBLISHED), teacher);
        when(projectRepository.findById(1L)).thenReturn(Optional.of(submitted));
        assertEquals(403, assertThrows(BusinessException.class,
                () -> service.view(1L, false, 5L)).getCode());
        ProjectView own = service.view(1L, false, 9L); // 归属人本人（教师）可见
        assertEquals("提交物1", own.title());

        Project othersSubmitted = project(2L, ProjectStatus.SUBMITTED, task(TaskStatus.PUBLISHED), student);
        when(projectRepository.findById(2L)).thenReturn(Optional.of(othersSubmitted));
        assertEquals(403, assertThrows(BusinessException.class,
                () -> service.view(2L, false, 77L)).getCode()); // 他人提交且未进入评分 → 不可见
        ProjectView mine = service.view(2L, false, 5L); // 学生本人可查看自己的提交
        assertEquals("提交物2", mine.title());
    }

    @Test
    @DisplayName("expireIfNeeded：任务已 FINISHED 时，SCORING 提交物同步落库为 FINISHED 并写入 closedAt")
    void expireSyncsStatusFromTask() {
        Task finishedTask = task(TaskStatus.FINISHED);
        LocalDateTime closed = LocalDateTime.now().minusMinutes(1);
        finishedTask.setClosedAt(closed);
        Project p = project(1L, ProjectStatus.SCORING, finishedTask, teacher);
        when(projectRepository.findById(1L)).thenReturn(Optional.of(p));

        service.view(1L, true, null);

        assertEquals(ProjectStatus.FINISHED, p.getStatus());
        assertEquals(closed, p.getClosedAt());
        verify(projectRepository).save(p);
        verify(taskService).advanceIfNeeded(finishedTask);
    }

    // ---- readme ----

    @Test
    @DisplayName("readme：读取全文；无 README 404；学生访问未进入评分的提交 403")
    void readmeGuards() throws Exception {
        Project finished = project(1L, ProjectStatus.FINISHED, task(TaskStatus.FINISHED), teacher);
        when(projectRepository.findById(1L)).thenReturn(Optional.of(finished));
        Path ws = Files.createDirectories(tempDir.resolve("ws"));
        Files.write(ws.resolve("README.md"), "# 标题\n正文内容\n".getBytes(StandardCharsets.UTF_8));
        when(workspaceManager.workspaceOf(any())).thenReturn(ws);
        assertEquals("# 标题\n正文内容\n", service.readme(1L, true, null));

        when(workspaceManager.workspaceOf(any())).thenReturn(null);
        assertEquals(404, assertThrows(BusinessException.class,
                () -> service.readme(1L, true, null)).getCode());

        Project submitted = project(2L, ProjectStatus.SUBMITTED, task(TaskStatus.PUBLISHED), teacher);
        when(projectRepository.findById(2L)).thenReturn(Optional.of(submitted));
        assertEquals(403, assertThrows(BusinessException.class,
                () -> service.readme(2L, false, 5L)).getCode());
    }

    // ---- 维度加权总分 ----

    @Test
    @DisplayName("computeWeightedTotal：按维度快照计算加权分；缺维度/越界 400")
    void computeWeightedTotal() {
        Project p = project(1L, ProjectStatus.SCORING, task(TaskStatus.SCORING), teacher);
        ProjectTemplateItem d1 = new ProjectTemplateItem();
        d1.setId(11L);
        d1.setDimensionName("功能");
        d1.setWeight(60);
        ProjectTemplateItem d2 = new ProjectTemplateItem();
        d2.setId(12L);
        d2.setDimensionName("界面");
        d2.setWeight(40);
        when(itemRepository.findByProjectId(1L)).thenReturn(List.of(d1, d2));

        double total = service.computeWeightedTotal(p,
                List.of(new ScoreItemRequest(11L, 80), new ScoreItemRequest(12L, 70)), "打分");
        assertEquals(76.0, total);

        assertEquals(400, assertThrows(BusinessException.class, () -> service.computeWeightedTotal(p,
                List.of(new ScoreItemRequest(11L, 80)), "打分")).getCode());
        assertEquals(400, assertThrows(BusinessException.class, () -> service.computeWeightedTotal(p,
                List.of(new ScoreItemRequest(11L, 101), new ScoreItemRequest(12L, 70)), "打分")).getCode());
    }
}
