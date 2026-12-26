package com.example.scoring.service;

import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.Project;
import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.ProjectTemplateItem;
import com.example.scoring.domain.RunStatus;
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
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 归属人权限与项目可见性红线测试。
 * 仓储用 Mockito 隔离，权限判定 / 状态机 / 可见性走真实业务代码（不 mock 算法与规则）。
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

    private User owner;      // 归属人（学生）
    private User other;      // 其他用户
    private User adminUser;  // 管理员（教师 lht）

    @BeforeEach
    void setUp() {
        projectRepository = mock(ProjectRepository.class);
        scoreRepository = mock(ScoreRepository.class);
        itemRepository = mock(ProjectTemplateItemRepository.class);
        userRepository = mock(UserRepository.class);
        SandboxWorkspaceManager workspaceManager = mock(SandboxWorkspaceManager.class);
        projectService = new ProjectService(projectRepository, scoreRepository, itemRepository,
                workspaceManager, userRepository);
        cleanupService = new ProjectCleanupService(projectRepository, scoreRepository,
                mock(ScoreItemRepository.class), itemRepository, mock(DockerContainerRunner.class));
        ReflectionTestUtils.setField(cleanupService, "dataDir", tempDir.toString());
        adminPolicy = new AdminPolicy("lht");

        owner = user(1L, "stu1", UserRole.STUDENT);
        other = user(2L, "stu2", UserRole.STUDENT);
        adminUser = user(3L, "lht", UserRole.TEACHER);
        when(userRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(userRepository.findById(2L)).thenReturn(Optional.of(other));
        when(userRepository.findById(3L)).thenReturn(Optional.of(adminUser));
        when(scoreRepository.findByProjectId(any())).thenReturn(List.of());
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

    private Project project(Long id, User publisher, ProjectStatus status) {
        Project p = new Project();
        p.setId(id);
        p.setTitle("项目" + id);
        p.setDescription("desc");
        p.setRepoUrl("https://example.com/repo.git");
        p.setStatus(status);
        p.setRunStatus(RunStatus.NOT_STARTED);
        p.setPublisher(publisher);
        when(projectRepository.findById(id)).thenReturn(Optional.of(p));
        return p;
    }

    // ============ 删除权限红线 ============

    @Test
    @DisplayName("删除：归属人本人可删")
    void deleteByOwner() {
        project(10L, owner, ProjectStatus.SCORING);
        assertDoesNotThrow(() -> cleanupService.deleteProject(10L, 1L, false));
        verify(projectRepository).delete(any(Project.class));
    }

    @Test
    @DisplayName("删除：非归属人（教师也一样）403，不触碰任何资源")
    void deleteByOtherForbidden() {
        project(11L, owner, ProjectStatus.SCORING);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> cleanupService.deleteProject(11L, 2L, false));
        assertEquals(403, ex.getCode());
        assertTrue(ex.getMessage().contains("只能删除自己上传的项目"));
        verify(projectRepository, never()).delete(any(Project.class));
    }

    @Test
    @DisplayName("删除：管理员可删任意归属人项目")
    void deleteByAdmin() {
        project(12L, owner, ProjectStatus.SCORING);
        assertDoesNotThrow(() -> cleanupService.deleteProject(12L, 3L, true));
        verify(projectRepository).delete(any(Project.class));
    }

    @Test
    @DisplayName("删除：内置项目谁都不能删（含管理员）")
    void deleteBuiltinForbidden() {
        Project p = project(13L, adminUser, ProjectStatus.PENDING);
        p.setBuiltin(true);
        assertEquals(403, assertThrows(BusinessException.class,
                () -> cleanupService.deleteProject(13L, 3L, true)).getCode());
    }

    // ============ 管理员判定 ============

    @Test
    @DisplayName("管理员判定：配置账号的 TEACHER 是管理员；学生同名不算")
    void adminPolicy() {
        assertTrue(adminPolicy.isAdmin(LoginUser.from(adminUser)));
        assertFalse(adminPolicy.isAdmin(LoginUser.from(owner)));
        User studentNamedLht = user(9L, "lht", UserRole.STUDENT);
        assertFalse(adminPolicy.isAdmin(LoginUser.from(studentNamedLht)));
        User otherTeacher = user(8L, "teacher2", UserRole.TEACHER);
        assertFalse(adminPolicy.isAdmin(LoginUser.from(otherTeacher)));
    }

    // ============ 列表可见性 ============

    @Test
    @DisplayName("列表：学生只见已发布项目，教师见全部（含已导入）")
    void listVisibility() {
        Project ownScoring = project(30L, owner, ProjectStatus.SCORING);  // 学生提交即评分 → 已发布，可见
        Project otherImported = project(32L, other, ProjectStatus.IMPORTED); // 教师导入未评测 → 学生不可见
        Project otherPublished = project(33L, other, ProjectStatus.PENDING); // 已发布 → 可见
        when(projectRepository.findAll(any(Sort.class))).thenReturn(
                List.of(ownScoring, otherImported, otherPublished));

        List<ProjectView> studentViews = projectService.listAll(false, 1L);
        assertEquals(2, studentViews.size());
        assertTrue(studentViews.stream().anyMatch(v -> v.id().equals(30L)));
        assertTrue(studentViews.stream().anyMatch(v -> v.id().equals(33L)));
        assertTrue(studentViews.stream().noneMatch(v -> v.id().equals(32L)));

        assertEquals(3, projectService.listAll(true, 3L).size());
    }

    @Test
    @DisplayName("归属人标注：publisherId 与 publisherName 都在视图中")
    void ownerFieldsInView() {
        Project p = project(40L, owner, ProjectStatus.SCORING);
        ProjectView v = projectService.view(40L, false, 1L);
        assertEquals(1L, v.publisherId());
        assertEquals("stu1", v.publisherName());
    }

    @Test
    @DisplayName("计分纯函数不掺权限：computeWeightedTotal 只算分，自评拦截在 submitScore（v1.27，见 V127ScoringRuleTest）")
    void computeWeightedTotalIsPure() {
        // 计分是纯函数，与归属无关；禁止自评由 ScoreService.submitScore 前置校验（403），不在计分层
        Project p = project(41L, owner, ProjectStatus.SCORING);
        ProjectTemplateItem dim = new ProjectTemplateItem();
        dim.setId(200L);
        dim.setWeight(100);
        when(itemRepository.findByProjectId(41L)).thenReturn(List.of(dim));
        double total = projectService.computeWeightedTotal(p,
                List.of(new ScoreItemRequest(200L, 90)), "打分");
        assertEquals(90.0, total);
    }
}
