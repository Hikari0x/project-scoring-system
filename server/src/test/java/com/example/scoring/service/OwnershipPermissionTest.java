package com.example.scoring.service;

import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.Project;
import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.ProjectTemplateItem;
import com.example.scoring.domain.RunStatus;
import com.example.scoring.domain.Task;
import com.example.scoring.domain.TaskStatus;
import com.example.scoring.domain.User;
import com.example.scoring.domain.UserRole;
import com.example.scoring.domain.repository.ProjectRepository;
import com.example.scoring.domain.repository.ProjectTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreItemRepository;
import com.example.scoring.domain.repository.ScoreRepository;
import com.example.scoring.domain.repository.UserRepository;
import com.example.scoring.dto.ProjectView;
import com.example.scoring.dto.ScoreItemRequest;
import com.example.scoring.security.AdminPolicy;
import com.example.scoring.security.LoginUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 任务制归属权限红线（v1.32）：提交物删除权限 / 管理员判定 / 列表可见性 / 归属人字段。
 */
class OwnershipPermissionTest {

    @TempDir
    Path tempDir;

    private ProjectRepository projectRepository;
    private ScoreRepository scoreRepository;
    private ProjectTemplateItemRepository itemRepository;
    private UserRepository userRepository;
    private ProjectService projectService;
    private ProjectCleanupService cleanupService;
    private AdminPolicy adminPolicy;

    private User owner;      // 提交物归属人（学生）
    private User other;      // 其他学生
    private User adminUser;  // 管理员（教师 lht），同时是任务发布人
    private User otherTeacher;

    @BeforeEach
    void setUp() {
        projectRepository = mock(ProjectRepository.class);
        scoreRepository = mock(ScoreRepository.class);
        itemRepository = mock(ProjectTemplateItemRepository.class);
        userRepository = mock(UserRepository.class);
        SandboxWorkspaceManager workspaceManager = mock(SandboxWorkspaceManager.class);
        TaskService taskService = mock(TaskService.class);
        projectService = new ProjectService(projectRepository, scoreRepository, itemRepository,
                workspaceManager, userRepository, taskService);
        cleanupService = new ProjectCleanupService(projectRepository, scoreRepository,
                mock(ScoreItemRepository.class), itemRepository, mock(DockerContainerRunner.class),
                taskService);
        ReflectionTestUtils.setField(cleanupService, "dataDir", tempDir.toString());
        adminPolicy = new AdminPolicy("lht");

        owner = user(1L, "stu1", UserRole.STUDENT);
        other = user(2L, "stu2", UserRole.STUDENT);
        adminUser = user(3L, "lht", UserRole.TEACHER);
        otherTeacher = user(4L, "teacher02", UserRole.TEACHER);
        when(userRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(userRepository.findById(2L)).thenReturn(Optional.of(other));
        when(userRepository.findById(3L)).thenReturn(Optional.of(adminUser));
        when(scoreRepository.findByProjectId(any())).thenReturn(List.of());
        when(scoreRepository.findByProjectIdAndUserId(any(), any())).thenReturn(Optional.empty());
        when(itemRepository.findByProjectId(any())).thenReturn(List.of());
        when(projectRepository.save(any(Project.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private User user(Long id, String username, UserRole role) {
        User u = new User();
        u.setId(id);
        u.setUsername(username);
        u.setName(username);
        u.setRole(role);
        return u;
    }

    private Task task(long id, TaskStatus status, User publisher) {
        Task t = new Task();
        t.setId(id);
        t.setTitle("任务" + id);
        t.setStatus(status);
        t.setPublisher(publisher);
        LocalDateTime now = LocalDateTime.now();
        t.setSubmitDeadline(now.plusDays(1));
        t.setScoringStart(now.plusDays(1));
        t.setScoringDeadline(now.plusDays(2));
        return t;
    }

    private Project project(Long id, User publisher, ProjectStatus status, Task task) {
        Project p = new Project();
        p.setId(id);
        p.setTitle("提交物" + id);
        p.setDescription("desc");
        p.setRepoUrl("https://example.com/repo.git");
        p.setStatus(status);
        p.setTask(task);
        p.setRunStatus(RunStatus.NOT_STARTED);
        p.setPublisher(publisher);
        when(projectRepository.findById(id)).thenReturn(Optional.of(p));
        return p;
    }

    // ============ 删除权限红线 ============

    @Test
    @DisplayName("删除：提交者本人在任务未进入评分阶段时可删")
    void deleteByOwnerBeforeScoring() {
        project(10L, owner, ProjectStatus.SUBMITTED, task(100L, TaskStatus.PUBLISHED, adminUser));
        assertDoesNotThrow(() -> cleanupService.deleteProject(10L, 1L, false));
        verify(projectRepository).delete(any(Project.class));
    }

    @Test
    @DisplayName("删除：评分开始后提交者本人不可删（409）")
    void deleteByOwnerAfterScoringStartedRejected() {
        project(11L, owner, ProjectStatus.SCORING, task(101L, TaskStatus.SCORING, adminUser));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> cleanupService.deleteProject(11L, 1L, false));
        assertEquals(409, ex.getCode());
        assertTrue(ex.getMessage().contains("评分已开始"));
        verify(projectRepository, never()).delete(any(Project.class));
    }

    @Test
    @DisplayName("删除：非归属人（其他学生/其他教师）403，不触碰任何资源")
    void deleteByOtherForbidden() {
        project(12L, owner, ProjectStatus.SUBMITTED, task(102L, TaskStatus.PUBLISHED, adminUser));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> cleanupService.deleteProject(12L, 2L, false));
        assertEquals(403, ex.getCode());
        assertTrue(ex.getMessage().contains("只能删除自己的提交物"));
        verify(projectRepository, never()).delete(any(Project.class));

        BusinessException teacherEx = assertThrows(BusinessException.class,
                () -> cleanupService.deleteProject(12L, 4L, false));
        assertEquals(403, teacherEx.getCode());
    }

    @Test
    @DisplayName("删除：任务发布教师可删任务下任意提交物；管理员可删任意提交物")
    void deleteByTaskPublisherOrAdmin() {
        project(13L, owner, ProjectStatus.SCORING, task(103L, TaskStatus.SCORING, adminUser));
        assertDoesNotThrow(() -> cleanupService.deleteProject(13L, 3L, false)); // 任务发布教师
        verify(projectRepository).delete(any(Project.class));

        project(14L, owner, ProjectStatus.FINISHED, task(104L, TaskStatus.FINISHED, otherTeacher));
        assertDoesNotThrow(() -> cleanupService.deleteProject(14L, 3L, true)); // 管理员
    }

    @Test
    @DisplayName("删除：内置提交物谁都不能删（含管理员）")
    void deleteBuiltinForbidden() {
        Project p = project(15L, adminUser, ProjectStatus.SCORING, task(105L, TaskStatus.SCORING, adminUser));
        p.setBuiltin(true);
        assertEquals(403, assertThrows(BusinessException.class,
                () -> cleanupService.deleteProject(15L, 3L, true)).getCode());
    }

    // ============ 管理员判定 ============

    @Test
    @DisplayName("管理员判定：配置账号的 TEACHER 是管理员；学生同名不算")
    void adminPolicy() {
        assertTrue(adminPolicy.isAdmin(LoginUser.from(adminUser)));
        assertFalse(adminPolicy.isAdmin(LoginUser.from(owner)));
        User studentNamedLht = user(9L, "lht", UserRole.STUDENT);
        assertFalse(adminPolicy.isAdmin(LoginUser.from(studentNamedLht)));
        assertFalse(adminPolicy.isAdmin(LoginUser.from(otherTeacher)));
    }

    // ============ 列表可见性 ============

    @Test
    @DisplayName("列表：学生仅见评分中/已结束的提交 + 自己提交的；教师见全部（含待评分提交）")
    void listVisibility() {
        Task published = task(200L, TaskStatus.PUBLISHED, adminUser);
        Project ownSubmitted = project(30L, owner, ProjectStatus.SUBMITTED, published);
        Project otherSubmitted = project(31L, other, ProjectStatus.SUBMITTED, published);
        Project otherScoring = project(32L, other, ProjectStatus.SCORING, task(201L, TaskStatus.SCORING, adminUser));
        when(projectRepository.findAll(any(Sort.class)))
                .thenReturn(List.of(ownSubmitted, otherSubmitted, otherScoring));

        List<ProjectView> studentViews = projectService.listAll(false, 1L);
        assertEquals(2, studentViews.size());
        assertTrue(studentViews.stream().anyMatch(v -> v.id().equals(30L)));
        assertTrue(studentViews.stream().anyMatch(v -> v.id().equals(32L)));
        assertTrue(studentViews.stream().noneMatch(v -> v.id().equals(31L)));
        assertEquals(3, projectService.listAll(true, 3L).size());
    }

    @Test
    @DisplayName("归属人标注：publisherId / publisherName / taskId 都在视图中")
    void ownerFieldsInView() {
        Task task = task(202L, TaskStatus.SCORING, adminUser);
        project(40L, owner, ProjectStatus.SCORING, task);
        ProjectView v = projectService.view(40L, false, 1L);
        assertEquals(1L, v.publisherId());
        assertEquals("stu1", v.publisherName());
        assertEquals(202L, v.taskId());
    }

    @Test
    @DisplayName("计分纯函数不掺权限：computeWeightedTotal 只算分，自评拦截在 submitScore")
    void computeWeightedTotalIsPure() {
        Project p = project(41L, owner, ProjectStatus.SCORING, task(203L, TaskStatus.SCORING, adminUser));
        ProjectTemplateItem dim = new ProjectTemplateItem();
        dim.setId(200L);
        dim.setWeight(100);
        when(itemRepository.findByProjectId(41L)).thenReturn(List.of(dim));
        double total = projectService.computeWeightedTotal(p,
                List.of(new ScoreItemRequest(200L, 90)), "打分");
        assertEquals(90.0, total);
    }
}
