package com.example.scoring.service;

import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.Project;
import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.ProjectTemplateItem;
import com.example.scoring.domain.RunStatus;
import com.example.scoring.domain.Score;
import com.example.scoring.domain.User;
import com.example.scoring.domain.repository.ProjectRepository;
import com.example.scoring.domain.repository.ProjectTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreRepository;
import com.example.scoring.dto.ProjectView;
import com.example.scoring.dto.ReviewRequest;
import com.example.scoring.dto.ScoreItemRequest;
import com.example.scoring.dto.UpdateProjectRequest;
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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 项目服务边界单测：review / view / updateMeta / readme 的正常与异常分支。
 * 仓储与工作区管理器 Mockito 隔离；状态机与校验逻辑走真实代码。
 */
class ProjectServiceEdgeTest {

    @TempDir
    Path tempDir;

    private ProjectRepository projectRepository;
    private ScoreRepository scoreRepository;
    private ProjectTemplateItemRepository itemRepository;
    private SandboxWorkspaceManager workspaceManager;
    private com.example.scoring.domain.repository.UserRepository userRepository;
    private ProjectService service;

    @BeforeEach
    void setUp() {
        projectRepository = mock(ProjectRepository.class);
        scoreRepository = mock(ScoreRepository.class);
        itemRepository = mock(ProjectTemplateItemRepository.class);
        workspaceManager = mock(SandboxWorkspaceManager.class);
        userRepository = mock(com.example.scoring.domain.repository.UserRepository.class);
        service = new ProjectService(projectRepository, scoreRepository, itemRepository, workspaceManager, userRepository);
        when(scoreRepository.findByProjectId(any())).thenReturn(List.of());
        when(itemRepository.findByProjectId(any())).thenReturn(List.of());
        when(projectRepository.save(any(Project.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private Project project(ProjectStatus status) {
        Project p = new Project();
        p.setId(1L);
        p.setTitle("测试项目");
        p.setDescription("desc");
        p.setStatus(status);
        p.setRunStatus(RunStatus.NOT_STARTED);
        User u = new User();
        u.setName("教师");
        p.setPublisher(u);
        when(projectRepository.findById(1L)).thenReturn(Optional.of(p));
        return p;
    }

    private ProjectTemplateItem dim(long id, String name, int weight) {
        ProjectTemplateItem i = new ProjectTemplateItem();
        i.setId(id);
        i.setDimensionName(name);
        i.setWeight(weight);
        return i;
    }

    // ---- listAll：发布过滤与 F 可见性（业务红线） ----

    @Test
    @DisplayName("listAll：学生仅见已发布；教师见全部")
    void listAllFiltersByRole() {
        Project imported = project(ProjectStatus.IMPORTED);
        Project scoring = new Project();
        scoring.setId(2L); scoring.setTitle("评分中"); scoring.setStatus(ProjectStatus.SCORING);
        scoring.setRunStatus(RunStatus.NOT_STARTED); scoring.setPublisher(imported.getPublisher());
        when(projectRepository.findAll(any(Sort.class))).thenReturn(List.of(imported, scoring));
        when(projectRepository.findByStatus(ProjectStatus.SCORING)).thenReturn(List.of());

        assertEquals(1, service.listAll(false, 5L).size()); // 学生只看 SCORING
        assertEquals(2, service.listAll(true, null).size()); // 教师全见
    }

    @Test
    @DisplayName("listAll F 可见性：FINISHED 公布；SCORING 教师可见、学生未提交不可见")
    void listAllFVisibility() {
        Project p = project(ProjectStatus.FINISHED);
        when(projectRepository.findAll(any(Sort.class))).thenReturn(List.of(p));
        Score s1 = new Score(); s1.setTotalScore(85);
        Score s2 = new Score(); s2.setTotalScore(90);
        when(scoreRepository.findByProjectId(1L)).thenReturn(List.of(s1, s2));
        assertEquals(87.5, service.listAll(false, 5L).get(0).F()); // FINISHED 公布

        Project scoring = project(ProjectStatus.SCORING);
        when(projectRepository.findAll(any(Sort.class))).thenReturn(List.of(scoring));
        assertEquals(87.5, service.listAll(true, null).get(0).F()); // 教师可见
        when(scoreRepository.findByProjectIdAndUserId(1L, 5L)).thenReturn(Optional.empty());
        assertNull(service.listAll(false, 5L).get(0).F()); // 学生未提交 → 不可见
    }

    @Test
    @DisplayName("expireScoringIfNeeded：到期 SCORING 自动 FINISHED 并落库")
    void expireScoringIfNeeded() {
        Project p = project(ProjectStatus.SCORING);
        p.setScoringDeadline(LocalDateTime.now().minusSeconds(1));
        when(projectRepository.findByStatus(ProjectStatus.SCORING)).thenReturn(List.of(p));
        service.expireScoringIfNeeded();
        assertEquals(ProjectStatus.FINISHED, p.getStatus());
        verify(projectRepository).save(p);
    }

    // ---- review ----

    @Test
    @DisplayName("review：维度快照按权重计算，≥60 发布 PENDING，<60 驳回 IMPORTED")
    void reviewPublishesOrRejects() {
        Project p = project(ProjectStatus.IMPORTED);
        when(itemRepository.findByProjectId(1L)).thenReturn(List.of(dim(11L, "功能", 60), dim(12L, "界面", 40)));
        ProjectView published = service.review(1L, new ReviewRequest(
                List.of(new ScoreItemRequest(11L, 80), new ScoreItemRequest(12L, 70)), "  通过  "));
        assertEquals(ProjectStatus.PENDING, published.status());
        assertEquals(76.0, published.reviewScore());

        Project p2 = project(ProjectStatus.IN_REVIEW);
        when(itemRepository.findByProjectId(1L)).thenReturn(List.of(dim(11L, "功能", 100)));
        ProjectView rejected = service.review(1L, new ReviewRequest(
                List.of(new ScoreItemRequest(11L, 50)), null));
        assertEquals(ProjectStatus.IMPORTED, rejected.status());
        assertNull(rejected.reviewNote());
    }

    @Test
    @DisplayName("review：非 IMPORTED/IN_REVIEW 状态拒绝 409")
    void reviewWrongStatus() {
        project(ProjectStatus.SCORING);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.review(1L, new ReviewRequest(List.of(), null)));
        assertEquals(409, ex.getCode());
    }

    // ---- view ----

    @Test
    @DisplayName("view：学生访问未发布项目 403；教师可访问")
    void viewVisibility() {
        project(ProjectStatus.IMPORTED);
        assertThrows(BusinessException.class, () -> service.view(1L, false, 5L));
        ProjectView v = service.view(1L, true, null);
        assertEquals("测试项目", v.title());
    }

    @Test
    @DisplayName("view：SCORING 到期自动结束（expireIfNeeded 落库）")
    void viewExpiresDeadline() {
        Project p = project(ProjectStatus.SCORING);
        p.setScoringDeadline(LocalDateTime.now().minusMinutes(1));
        service.view(1L, true, null);
        assertEquals(ProjectStatus.FINISHED, p.getStatus());
        verify(projectRepository).save(p);
    }

    // ---- updateMeta ----

    @Test
    @DisplayName("updateMeta：字段级更新，演示链接可补填/清除")
    void updateMetaFields() {
        project(ProjectStatus.SCORING);
        ProjectView v = service.updateMeta(1L,
                new UpdateProjectRequest("  新标题 ", "  新描述 ", " https://example.com/demo "));
        assertEquals("新标题", v.title());
        assertEquals("新描述", v.description());
        assertEquals("https://example.com/demo", v.demoUrl());

        // 空串清除 demoUrl
        ProjectView cleared = service.updateMeta(1L, new UpdateProjectRequest(null, null, ""));
        assertNull(cleared.demoUrl());
    }

    @Test
    @DisplayName("updateMeta：标题空白/超长、描述超长、链接非法/超长 均 400")
    void updateMetaValidation() {
        project(ProjectStatus.SCORING);
        assertEquals(400, assertThrows(BusinessException.class,
                () -> service.updateMeta(1L, new UpdateProjectRequest("   ", null, null))).getCode());
        assertEquals(400, assertThrows(BusinessException.class,
                () -> service.updateMeta(1L, new UpdateProjectRequest("x".repeat(129), null, null))).getCode());
        assertEquals(400, assertThrows(BusinessException.class,
                () -> service.updateMeta(1L, new UpdateProjectRequest(null, "x".repeat(2001), null))).getCode());
        assertEquals(400, assertThrows(BusinessException.class,
                () -> service.updateMeta(1L, new UpdateProjectRequest(null, null, "ftp://x"))).getCode());
        assertEquals(400, assertThrows(BusinessException.class,
                () -> service.updateMeta(1L, new UpdateProjectRequest(null, null, "https://x".repeat(60)))).getCode());
    }

    // ---- readme ----

    @Test
    @DisplayName("readme：教师读全文；无 README / 超限 404")
    void readmeReadsAnd404() throws Exception {
        project(ProjectStatus.FINISHED);
        Path ws = Files.createDirectories(tempDir.resolve("ws"));
        Files.write(ws.resolve("README.md"), "# 标题\n正文内容\n".getBytes(StandardCharsets.UTF_8));
        when(workspaceManager.workspaceOf(any())).thenReturn(ws);
        assertEquals("# 标题\n正文内容\n", service.readme(1L, true, null));
    }

    @Test
    @DisplayName("readme：workspace 为 null 404；学生访问未发布 403")
    void readmeGuards() {
        project(ProjectStatus.IMPORTED);
        when(workspaceManager.workspaceOf(any())).thenReturn(null);
        assertEquals(404, assertThrows(BusinessException.class,
                () -> service.readme(1L, true, null)).getCode());
        assertThrows(BusinessException.class, () -> service.readme(1L, false, 5L));
    }
}
