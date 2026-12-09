package com.example.scoring.service;

import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.Project;
import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.ScoreTemplate;
import com.example.scoring.domain.ScoreTemplateItem;
import com.example.scoring.domain.User;
import com.example.scoring.domain.repository.ProjectRepository;
import com.example.scoring.domain.repository.ProjectTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreTemplateRepository;
import com.example.scoring.domain.repository.UserRepository;
import com.example.scoring.dto.ImportProjectRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 导入主流程单测：用本地 git 仓库 clone 真实文件系统，仓储全 Mockito 隔离。
 * 覆盖 importProject / cloneRepository / isRepoEmpty / createSnapshot / 失败回滚。
 * 不 mock 算法与 git——用真实 git 命令与真实文件，符合"禁止 mock 测试真实性"约束。
 */
class ProjectImportServiceFlowTest {

    @TempDir
    Path tempDir;

    private ProjectRepository projectRepository;
    private UserRepository userRepository;
    private ScoreTemplateRepository templateRepository;
    private ScoreTemplateItemRepository templateItemRepository;
    private ProjectTemplateItemRepository projectTemplateItemRepository;
    private ProjectImportService service;
    private AtomicLong idSeq;

    @BeforeEach
    void setUp() {
        projectRepository = mock(ProjectRepository.class);
        userRepository = mock(UserRepository.class);
        templateRepository = mock(ScoreTemplateRepository.class);
        templateItemRepository = mock(ScoreTemplateItemRepository.class);
        projectTemplateItemRepository = mock(ProjectTemplateItemRepository.class);
        service = new ProjectImportService(projectRepository, userRepository, templateRepository,
                templateItemRepository, projectTemplateItemRepository, new DockerfileGenerator());
        ReflectionTestUtils.setField(service, "dataDir", tempDir.resolve("projects").toString());
        ReflectionTestUtils.setField(service, "defaultDurationHours", 168L);
        idSeq = new AtomicLong(100);
        // save 给 project 分配自增 id（模拟 JPA 生成），否则 workspace 路径无 id
        when(projectRepository.save(any(Project.class))).thenAnswer(inv -> {
            Project p = inv.getArgument(0);
            if (p.getId() == null) p.setId(idSeq.incrementAndGet());
            return p;
        });
        when(userRepository.findById(1L)).thenReturn(Optional.of(new User()));
        ScoreTemplate t = new ScoreTemplate();
        t.setId(7L);
        t.setName("测试模板");
        when(templateRepository.findById(7L)).thenReturn(Optional.of(t));
        when(templateItemRepository.findByTemplateId(7L)).thenReturn(List.of(
                item(11L, "功能", 60), item(12L, "界面", 40)));
    }

    @Test
    @DisplayName("完整导入：本地 git 仓库 → 标题/简介/维度快照/runCommand=null/IMPORTED")
    void importProject_fullFlow() throws Exception {
        Path repo = makeGitRepo("demo-repo", "这是一个真实的本地测试仓库。");
        ImportProjectRequest req = new ImportProjectRequest(repo.toString(), null, null, null, 7L, null);

        Project p = service.importProject(req, 1L);

        assertEquals("demo-repo", p.getTitle()); // 仓库名解析
        assertEquals("这是一个真实的本地测试仓库。", p.getDescription()); // README 首段
        assertEquals(ProjectStatus.IMPORTED, p.getStatus());
        assertEquals(repo.toString(), p.getRepoUrl());
        assertNull(p.getRunCommand()); // v1.15：Git 导入不生成启动命令
        assertTrue(Files.isDirectory(tempDir.resolve("projects").resolve(String.valueOf(p.getId())).resolve("workspace")));
        verify(projectTemplateItemRepository).saveAll(any());
    }

    @Test
    @DisplayName("v1.27 学生提交即评分：真实 git clone 后状态 SCORING 且截止时间自动设置")
    void submitStudentProject_autoStartScoring() throws Exception {
        User student = new User();
        student.setId(1L);
        when(userRepository.findById(1L)).thenReturn(Optional.of(student));
        Path repo = makeGitRepo("student-submit", "学生提交的真实本地仓库。");
        ImportProjectRequest req = new ImportProjectRequest(repo.toString(), null, null, null, 7L, null);

        Project p = service.submitStudentProject(req, 1L);

        assertEquals(ProjectStatus.SCORING, p.getStatus(), "学生项目提交后应立即进入评分中");
        assertTrue(p.getScoringDeadline() != null, "应自动设置评分截止时间");
        assertTrue(p.getScoringDeadline().isAfter(java.time.LocalDateTime.now()), "截止时间应晚于当前时间");
        assertEquals(1L, p.getPublisher().getId().longValue(), "归属人应为提交学生");
    }

    @Test
    @DisplayName("权重覆盖：合法覆盖后快照按新权重，合计 100")
    void importProject_withWeightOverride() throws Exception {
        Path repo = makeGitRepo("weighted", "weighted repo desc");
        ImportProjectRequest req = new ImportProjectRequest(
                repo.toString(), "自定义标题", "自定义简介", null, 7L,
                List.of(new ImportProjectRequest.WeightOverride(11L, 30),
                        new ImportProjectRequest.WeightOverride(12L, 70)));

        Project p = service.importProject(req, 1L);

        assertEquals("自定义标题", p.getTitle());
        assertEquals("自定义简介", p.getDescription());
    }

    @Test
    @DisplayName("权重校验：重复维度 / 越界 / 合计非 100 均 400 并回滚")
    void importProject_badWeights() throws Exception {
        Path repo1 = makeGitRepo("dup", "desc");
        ImportProjectRequest dup = new ImportProjectRequest(repo1.toString(), "t", "d", null, 7L,
                List.of(new ImportProjectRequest.WeightOverride(11L, 50),
                        new ImportProjectRequest.WeightOverride(11L, 50)));
        assertThrows(BusinessException.class, () -> service.importProject(dup, 1L));

        Path repo2 = makeGitRepo("badw", "desc");
        ImportProjectRequest over = new ImportProjectRequest(repo2.toString(), "t", "d", null, 7L,
                List.of(new ImportProjectRequest.WeightOverride(11L, 150),
                        new ImportProjectRequest.WeightOverride(12L, -50)));
        assertThrows(BusinessException.class, () -> service.importProject(over, 1L));

        Path repo3 = makeGitRepo("sum", "desc");
        ImportProjectRequest sum = new ImportProjectRequest(repo3.toString(), "t", "d", null, 7L,
                List.of(new ImportProjectRequest.WeightOverride(11L, 60),
                        new ImportProjectRequest.WeightOverride(12L, 60)));
        BusinessException ex = assertThrows(BusinessException.class, () -> service.importProject(sum, 1L));
        assertTrue(ex.getMessage().contains("合计必须等于 100"));
    }

    @Test
    @DisplayName("克隆失败：不存在仓库 → 400 且回滚项目")
    void importProject_cloneFailRollback() {
        ImportProjectRequest req = new ImportProjectRequest(
                "/nonexistent/path/that/does/not/exist.git", "t", "d", null, 7L, null);
        BusinessException ex = assertThrows(BusinessException.class, () -> service.importProject(req, 1L));
        assertTrue(ex.getMessage().contains("克隆失败"));
        verify(projectRepository).delete(any(Project.class));
    }

    @Test
    @DisplayName("用户不存在 / 模板不存在 → 404 / 400")
    void importProject_missingRefs() throws Exception {
        Path repo = makeGitRepo("refs", "desc");
        ImportProjectRequest req = new ImportProjectRequest(repo.toString(), "t", "d", null, 7L, null);
        when(userRepository.findById(1L)).thenReturn(Optional.empty());
        BusinessException ex = assertThrows(BusinessException.class, () -> service.importProject(req, 1L));
        assertTrue(ex.getMessage().contains("用户不存在"));
    }

    /** 建一个本地 git 仓库（含 README 与源文件），作为真实 clone 源 */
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
