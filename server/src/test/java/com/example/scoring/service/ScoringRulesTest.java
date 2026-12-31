package com.example.scoring.service;

import com.example.scoring.algorithm.ScoreCalculator;
import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.Project;
import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.ProjectTemplateItem;
import com.example.scoring.domain.RunStatus;
import com.example.scoring.domain.Score;
import com.example.scoring.domain.Task;
import com.example.scoring.domain.TaskStatus;
import com.example.scoring.domain.User;
import com.example.scoring.domain.UserRole;
import com.example.scoring.domain.repository.ProjectRepository;
import com.example.scoring.domain.repository.ProjectTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreItemRepository;
import com.example.scoring.domain.repository.ScoreRepository;
import com.example.scoring.domain.repository.UserRepository;
import com.example.scoring.dto.ScoreItemRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 任务制评分规则红线（v1.32）：禁止自评 / 应评评委口径 / 不再全员评完即冻结 /
 * 任务冻结后拒绝打分 / 缺评扣分 u=0。
 * 仓储用 Mockito 隔离，规则判定走真实业务代码（ProjectService / ScoreService / ScoreCalculator）。
 */
class ScoringRulesTest {

    private ProjectRepository projectRepository;
    private ScoreRepository scoreRepository;
    private ProjectTemplateItemRepository itemRepository;
    private ScoreItemRepository scoreItemRepository;
    private UserRepository userRepository;
    private ProjectService projectService;
    private ScoreService scoreService;

    private User owner;
    private User judge1;
    private User judge2;
    private User judge3;
    private User teacher;
    private ProjectTemplateItem dim;

    @BeforeEach
    void setUp() {
        projectRepository = mock(ProjectRepository.class);
        scoreRepository = mock(ScoreRepository.class);
        itemRepository = mock(ProjectTemplateItemRepository.class);
        scoreItemRepository = mock(ScoreItemRepository.class);
        userRepository = mock(UserRepository.class);
        SandboxWorkspaceManager workspaceManager = mock(SandboxWorkspaceManager.class);
        TaskService taskService = mock(TaskService.class);
        projectService = new ProjectService(projectRepository, scoreRepository, itemRepository,
                workspaceManager, userRepository, taskService);
        scoreService = new ScoreService(scoreRepository, scoreItemRepository, projectRepository,
                itemRepository, userRepository, projectService);

        owner = user(1L, "student01", UserRole.STUDENT);
        judge1 = user(2L, "student02", UserRole.STUDENT);
        judge2 = user(3L, "student03", UserRole.STUDENT);
        judge3 = user(4L, "student04", UserRole.STUDENT);
        teacher = user(9L, "teacher01", UserRole.TEACHER);

        when(userRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(userRepository.findById(2L)).thenReturn(Optional.of(judge1));
        when(userRepository.findById(3L)).thenReturn(Optional.of(judge2));
        when(userRepository.findById(4L)).thenReturn(Optional.of(judge3));
        when(userRepository.findById(9L)).thenReturn(Optional.of(teacher));
        when(userRepository.findByRole(UserRole.STUDENT))
                .thenReturn(List.of(owner, judge1, judge2, judge3));
        when(projectRepository.save(any(Project.class))).thenAnswer(inv -> inv.getArgument(0));
        when(scoreRepository.findByProjectId(any())).thenReturn(List.of());
        when(scoreRepository.findByProjectIdAndUserId(any(), any())).thenReturn(Optional.empty());

        dim = new ProjectTemplateItem();
        dim.setId(100L);
        dim.setWeight(100);
        when(itemRepository.findByProjectId(any())).thenReturn(List.of(dim));
    }

    private User user(Long id, String username, UserRole role) {
        User u = new User();
        u.setId(id);
        u.setUsername(username);
        u.setName(username);
        u.setRole(role);
        return u;
    }

    private Task task(long id, TaskStatus status) {
        Task t = new Task();
        t.setId(id);
        t.setTitle("任务" + id);
        t.setStatus(status);
        LocalDateTime now = LocalDateTime.now();
        t.setSubmitDeadline(now.plusDays(1));
        t.setScoringStart(now.plusDays(1));
        t.setScoringDeadline(now.plusDays(2));
        return t;
    }

    private Project project(Long id, User publisher, Task task, ProjectStatus status) {
        Project p = new Project();
        p.setId(id);
        p.setTitle("项目" + id);
        p.setDescription("desc");
        p.setRepoUrl("https://example.com/repo.git");
        p.setStatus(status);
        p.setTask(task);
        p.setRunStatus(RunStatus.NOT_STARTED);
        p.setPublisher(publisher);
        p.setCreatedAt(LocalDateTime.now());
        when(projectRepository.findById(id)).thenReturn(Optional.of(p));
        return p;
    }

    private List<ScoreItemRequest> items(int value) {
        return List.of(new ScoreItemRequest(100L, value));
    }

    private Score scoreOf(Project p, User u, double total) {
        Score s = new Score();
        s.setProject(p);
        s.setUser(u);
        s.setTotalScore(total);
        s.setUpdatedAt(LocalDateTime.now());
        return s;
    }

    // ============ 禁止自评 ============

    @Test
    @DisplayName("禁止自评：归属学生给自己的提交物打分返回 403")
    void selfScoringRejected() {
        Project p = project(10L, owner, task(10L, TaskStatus.SCORING), ProjectStatus.SCORING);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> scoreService.submitScore(10L, items(90), 1L));
        assertEquals(403, ex.getCode());
        assertTrue(ex.getMessage().contains("不能给自己的项目打分"));
        verify(scoreRepository, never()).save(any(Score.class));
        assertEquals(ProjectStatus.SCORING, p.getStatus());
    }

    @Test
    @DisplayName("教师是提交物归属人时自评同样 403")
    void teacherSelfScoringRejected() {
        project(11L, teacher, task(11L, TaskStatus.SCORING), ProjectStatus.SCORING);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> scoreService.submitScore(11L, items(90), 9L));
        assertEquals(403, ex.getCode());
    }

    @Test
    @DisplayName("非归属学生正常评分：分数落库，任务保持评分中（不再全员评完即冻结）")
    void nonOwnerCanScoreWithoutAutoFreeze() {
        Project p = project(12L, owner, task(12L, TaskStatus.SCORING), ProjectStatus.SCORING);
        when(scoreRepository.save(any(Score.class))).thenAnswer(inv -> inv.getArgument(0));
        scoreService.submitScore(12L, items(88), 2L);
        verify(scoreRepository).save(any(Score.class));
        assertEquals(ProjectStatus.SCORING, p.getStatus(), "v1.32：评分冻结只由截止时间或教师关闭触发");
    }

    @Test
    @DisplayName("教师评分计入 F：教师（非归属人）可正常提交评分")
    void teacherCanScoreNonOwnProject() {
        Project p = project(13L, owner, task(13L, TaskStatus.SCORING), ProjectStatus.SCORING);
        when(scoreRepository.save(any(Score.class))).thenAnswer(inv -> inv.getArgument(0));
        scoreService.submitScore(13L, items(70), 9L);
        verify(scoreRepository).save(any(Score.class));
        assertEquals(ProjectStatus.SCORING, p.getStatus());
    }

    // ============ 应评评委口径 ============

    @Test
    @DisplayName("应评评委：全体 STUDENT 排除归属人；教师不计入")
    void eligibleJudgesExcludeOwnerAndTeacher() {
        Project p = project(20L, owner, task(20L, TaskStatus.SCORING), ProjectStatus.SCORING);
        List<Long> ids = projectService.eligibleJudgeIds(p);
        assertEquals(3, ids.size(), "4 名学生排除归属人 → 3 名应评评委");
        assertFalse(ids.contains(1L));
        assertFalse(ids.contains(9L));
        assertTrue(ids.contains(2L) && ids.contains(3L) && ids.contains(4L));
    }

    // ============ 任务冻结后拒绝打分 ============

    @Test
    @DisplayName("任务已冻结（FINISHED）但提交物状态滞后：submitted 前先同步状态再拒绝（409）")
    void frozenTaskRejectsScoring() {
        Project p = project(21L, owner, task(21L, TaskStatus.FINISHED), ProjectStatus.SCORING);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> scoreService.submitScore(21L, items(90), 2L));
        assertEquals(409, ex.getCode());
        assertEquals(ProjectStatus.FINISHED, p.getStatus(), "应先同步为 FINISHED 再拒绝");
        verify(scoreRepository, never()).save(any(Score.class));
    }

    @Test
    @DisplayName("提交物尚未进入评分阶段（SUBMITTED）：不可打分 409")
    void submittedCannotBeScored() {
        project(22L, owner, task(22L, TaskStatus.PUBLISHED), ProjectStatus.SUBMITTED);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> scoreService.submitScore(22L, items(90), 2L));
        assertEquals(409, ex.getCode());
    }

    // ============ 缺评扣分 ============

    @Test
    @DisplayName("缺评扣分纯函数：unscoredAccuracy = 0，计入累计平均拉低")
    void unscoredAccuracyPenalty() {
        assertEquals(0.0, ScoreCalculator.unscoredAccuracy());
        assertEquals(73.5, ScoreCalculator.cumulativeAccuracy(List.of(99.0, 97.0, 98.0, 0.0)));
    }

    @Test
    @DisplayName("我的得分：FINISHED 项目中我是应评评委但未评分 → u=0 行并入累计")
    void myScoreIncludesUnscoredZero() {
        Project p = project(24L, owner, task(24L, TaskStatus.FINISHED), ProjectStatus.FINISHED);
        when(scoreRepository.findByProjectId(24L)).thenReturn(List.of(
                scoreOf(p, judge1, 90), scoreOf(p, judge2, 85)));
        when(projectRepository.findByStatus(ProjectStatus.FINISHED)).thenReturn(List.of(p));
        when(scoreRepository.findByUserId(3L)).thenReturn(List.of()); // judge2 本人没评分

        var resp = scoreService.getMyScore(3L);
        assertEquals(1, resp.rows().size(), "缺评提交物应出现一行 u=0");
        var row = resp.rows().get(0);
        assertEquals(24L, row.projectId());
        assertEquals(0.0, row.u());
        assertNull(row.myTotal());
        assertEquals(1, resp.summary().count());
        assertEquals(0.0, resp.summary().accuracy());
    }

    @Test
    @DisplayName("我的得分：归属人本人不因自己的提交物缺评被扣分")
    void ownerNotPenalizedForOwnProject() {
        Project p = project(25L, owner, task(25L, TaskStatus.FINISHED), ProjectStatus.FINISHED);
        when(projectRepository.findByStatus(ProjectStatus.FINISHED)).thenReturn(List.of(p));
        when(scoreRepository.findByUserId(1L)).thenReturn(List.of());

        var resp = scoreService.getMyScore(1L);
        assertEquals(0, resp.rows().size(), "归属人对自己提交物无评分义务");
        assertNull(resp.summary().accuracy());
    }

    @Test
    @DisplayName("我的得分：已评分项目按 u = max(0, 100-|S-F|) 实时计算")
    void myScoreComputesAccuracy() {
        Project p = project(26L, owner, task(26L, TaskStatus.FINISHED), ProjectStatus.FINISHED);
        Score mine = scoreOf(p, judge1, 80);
        Score other = scoreOf(p, judge2, 90);
        when(scoreRepository.findByProjectId(26L)).thenReturn(List.of(mine, other));
        when(scoreRepository.findByUserId(2L)).thenReturn(List.of(mine));

        var resp = scoreService.getMyScore(2L);
        assertEquals(1, resp.rows().size());
        assertEquals(85.0, resp.rows().get(0).F());
        assertEquals(95.0, resp.rows().get(0).u());
        assertNotNull(resp.summary().accuracy());
    }
}
