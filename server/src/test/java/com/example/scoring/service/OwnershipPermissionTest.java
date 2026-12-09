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
import com.example.scoring.dto.ReviewRequest;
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
 * v1.22 归属人权限与审核流程红线测试。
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

    // ============ 审核流程 ============

    private ReviewRequest reviewRequest(int value) {
        ProjectTemplateItem dim = new ProjectTemplateItem();
        dim.setId(100L);
        dim.setWeight(100);
        when(itemRepository.findByProjectId(any())).thenReturn(List.of(dim));
        return new ReviewRequest(List.of(new ScoreItemRequest(100L, value)), "参考分");
    }

    @Test
    @DisplayName("审核打分：落库但不改变待审核状态，不计 F")
    void auditScoreDoesNotPublish() {
        Project p = project(20L, owner, ProjectStatus.AWAITING_REVIEW);
        ProjectView v = projectService.auditScore(20L, reviewRequest(85), 3L);
        assertEquals(ProjectStatus.AWAITING_REVIEW, v.status());
        assertEquals(85.0, v.reviewScore());
        assertEquals("lht", v.reviewerName());
        assertNull(v.F());
    }

    @Test
    @DisplayName("审核通过：AWAITING_REVIEW → PENDING，记录审核人")
    void approvePublishes() {
        project(21L, owner, ProjectStatus.AWAITING_REVIEW);
        ProjectView v = projectService.approve(21L, 3L);
        assertEquals(ProjectStatus.PENDING, v.status());
        assertEquals("lht", v.reviewerName());
    }

    @Test
    @DisplayName("审核驳回：AWAITING_REVIEW → REJECTED，原因落库")
    void rejectWithReason() {
        project(22L, owner, ProjectStatus.AWAITING_REVIEW);
        ProjectView v = projectService.reject(22L, "代码未提交完整", 3L);
        assertEquals(ProjectStatus.REJECTED, v.status());
        assertEquals("代码未提交完整", v.reviewNote());
    }

    @Test
    @DisplayName("驳回原因不能为空")
    void rejectRequiresReason() {
        project(23L, owner, ProjectStatus.AWAITING_REVIEW);
        assertEquals(400, assertThrows(BusinessException.class,
                () -> projectService.reject(23L, "  ", 3L)).getCode());
    }

    @Test
    @DisplayName("重新提交：仅归属人、仅 REJECTED，回到 AWAITING_REVIEW 并清空审核痕迹")
    void resubmitRules() {
        Project p = project(24L, owner, ProjectStatus.REJECTED);
        p.setReviewNote("旧原因");
        p.setReviewer(adminUser);
        p.setReviewScore(88.0);
        // 非归属人 403
        assertEquals(403, assertThrows(BusinessException.class,
                () -> projectService.resubmit(24L, 2L)).getCode());
        ProjectView v = projectService.resubmit(24L, 1L);
        assertEquals(ProjectStatus.AWAITING_REVIEW, v.status());
        assertNull(v.reviewNote());
        assertNull(v.reviewerName());
        assertNull(v.reviewScore(), "重新提交视为新一轮审核，旧参考分应清空");
        // 状态不对 409
        p.setStatus(ProjectStatus.PENDING);
        assertEquals(409, assertThrows(BusinessException.class,
                () -> projectService.resubmit(24L, 1L)).getCode());
    }

    @Test
    @DisplayName("v1.27 审核解耦：SCORING 学生项目仍可打参考分，且不改变评分状态")
    void auditScoreAllowedOnScoring() {
        Project p = project(26L, owner, ProjectStatus.SCORING);
        ProjectView v = projectService.auditScore(26L, reviewRequest(85), 3L);
        assertEquals(ProjectStatus.SCORING, v.status(), "审核打分不应改变评分状态");
        assertEquals(85.0, v.reviewScore());
    }

    @Test
    @DisplayName("审核接口状态前置：非待审核项目不可操作")
    void auditRequiresAwaitingStatus() {
        project(25L, owner, ProjectStatus.PENDING);
        assertEquals(409, assertThrows(BusinessException.class,
                () -> projectService.approve(25L, 3L)).getCode());
        assertEquals(409, assertThrows(BusinessException.class,
                () -> projectService.reject(25L, "理由", 3L)).getCode());
        assertEquals(409, assertThrows(BusinessException.class,
                () -> projectService.auditScore(25L, reviewRequest(80), 3L)).getCode());
    }

    // ============ 列表可见性 ============

    @Test
    @DisplayName("列表：学生只见已发布 + 自己提交的待审核/驳回；不见他人待审核")
    void listVisibilityIncludesOwnPending() {
        Project ownAwaiting = project(30L, owner, ProjectStatus.AWAITING_REVIEW);   // 本人待审核 → 可见
        Project ownRejected = project(31L, owner, ProjectStatus.REJECTED);          // 本人驳回 → 可见
        Project otherAwaiting = project(32L, other, ProjectStatus.AWAITING_REVIEW); // 他人待审核 → 不可见
        Project otherPublished = project(33L, other, ProjectStatus.PENDING);       // 他人已发布 → 可见
        when(projectRepository.findAll(any(Sort.class))).thenReturn(
                List.of(ownAwaiting, ownRejected, otherAwaiting, otherPublished));

        List<ProjectView> views = projectService.listAll(false, 1L);
        assertEquals(3, views.size());
        assertTrue(views.stream().anyMatch(v -> v.id().equals(30L)));
        assertTrue(views.stream().anyMatch(v -> v.id().equals(31L)));
        assertTrue(views.stream().anyMatch(v -> v.id().equals(33L)));
        assertTrue(views.stream().noneMatch(v -> v.id().equals(32L)));
    }

    @Test
    @DisplayName("归属人标注：publisherId 与 publisherName 都在视图中")
    void ownerFieldsInView() {
        Project p = project(40L, owner, ProjectStatus.AWAITING_REVIEW);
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
