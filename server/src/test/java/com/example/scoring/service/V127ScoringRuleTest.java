package com.example.scoring.service;

import com.example.scoring.algorithm.ScoreCalculator;
import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.Project;
import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.ProjectTemplateItem;
import com.example.scoring.domain.RunStatus;
import com.example.scoring.domain.Score;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * v1.27 评分规则红线：提交即评分 / 全员评完冻结 / 缺评扣分 / 禁止自评。
 * 仓储用 Mockito 隔离，规则判定走真实业务代码（ProjectService / ScoreService / ScoreCalculator）。
 */
class V127ScoringRuleTest {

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
        projectService = new ProjectService(projectRepository, scoreRepository, itemRepository,
                workspaceManager, userRepository);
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
        // 默认应评评委：student01~04（4 人）
        when(userRepository.findByRole(UserRole.STUDENT))
                .thenReturn(List.of(owner, judge1, judge2, judge3));
        when(projectRepository.save(any(Project.class))).thenAnswer(inv -> inv.getArgument(0));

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

    private Project project(Long id, User publisher, ProjectStatus status) {
        Project p = new Project();
        p.setId(id);
        p.setTitle("项目" + id);
        p.setDescription("desc");
        p.setRepoUrl("https://example.com/repo.git");
        p.setStatus(status);
        p.setRunStatus(RunStatus.NOT_STARTED);
        p.setPublisher(publisher);
        p.setCreatedAt(LocalDateTime.now());
        when(projectRepository.findById(id)).thenReturn(Optional.of(p));
        return p;
    }

    private List<ScoreItemRequest> items(int value) {
        return List.of(new ScoreItemRequest(100L, value));
    }

    private void storeScore(Project p, User u, double total) {
        Score s = new Score();
        s.setProject(p);
        s.setUser(u);
        s.setTotalScore(total);
        s.setUpdatedAt(LocalDateTime.now());
        when(scoreRepository.findByProjectIdAndUserId(p.getId(), u.getId()))
                .thenReturn(Optional.of(s));
    }

    // ============ 提交即评分（无审核环节） ============

    @Test
    @DisplayName("学生提交即评分：SCORING 项目无需审核可直接打分")
    void submittedProjectCanBeScoredDirectly() {
        Project p = project(15L, owner, ProjectStatus.SCORING);
        when(scoreRepository.findByProjectId(15L)).thenReturn(List.of());
        when(scoreRepository.save(any(Score.class))).thenAnswer(inv -> inv.getArgument(0));
        scoreService.submitScore(15L, items(90), 2L);
        verify(scoreRepository).save(any(Score.class));
        assertEquals(ProjectStatus.SCORING, p.getStatus());
    }

    // ============ 禁止自评 ============

    @Test
    @DisplayName("禁止自评：归属学生给自己的项目打分返回 403")
    void selfScoringRejected() {
        Project p = project(10L, owner, ProjectStatus.SCORING);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> scoreService.submitScore(10L, items(90), 1L));
        assertEquals(403, ex.getCode());
        assertTrue(ex.getMessage().contains("不能给自己的项目打分"));
        verify(scoreRepository, never()).save(any(Score.class));
    }

    @Test
    @DisplayName("教师项目：归属教师给自己项目打分同样 403")
    void teacherSelfScoringRejected() {
        Project p = project(11L, teacher, ProjectStatus.SCORING);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> scoreService.submitScore(11L, items(90), 9L));
        assertEquals(403, ex.getCode());
    }

    @Test
    @DisplayName("非归属学生正常评分：分数落库，不触发自评拦截")
    void nonOwnerCanScore() {
        project(12L, owner, ProjectStatus.SCORING);
        when(scoreRepository.findByProjectId(12L)).thenReturn(List.of());
        when(scoreRepository.save(any(Score.class))).thenAnswer(inv -> inv.getArgument(0));
        scoreService.submitScore(12L, items(88), 2L);
        verify(scoreRepository).save(any(Score.class));
    }

    // ============ 全员评完冻结 ============

    @Test
    @DisplayName("应评评委判定：全体 STUDENT 排除归属人；教师不计入")
    void eligibleJudgesExcludeOwnerAndTeacher() {
        Project p = project(20L, owner, ProjectStatus.SCORING);
        List<Long> ids = projectService.eligibleJudgeIds(p);
        assertEquals(3, ids.size(), "4 名学生排除归属人 → 3 名应评评委");
        assertFalse(ids.contains(1L), "归属人不应自评");
        assertFalse(ids.contains(9L), "教师不计入应评评委");
        assertTrue(ids.contains(2L) && ids.contains(3L) && ids.contains(4L));
    }

    @Test
    @DisplayName("全员评完：最后一名应评评委提交后项目立即冻结为 FINISHED")
    void finishWhenAllJudged() {
        Project p = project(21L, owner, ProjectStatus.SCORING);
        // judge1/judge2 已评，judge3 未评 → 尚未全员
        storeScore(p, judge1, 90);
        storeScore(p, judge2, 85);
        when(scoreRepository.findByProjectId(21L)).thenReturn(List.of(
                scoreOf(p, judge1, 90), scoreOf(p, judge2, 85)));
        assertFalse(projectService.allEligibleJudgesScored(p));

        // judge3 提交（用真实 submitScore 触发 finishIfAllJudged）
        when(scoreRepository.save(any(Score.class))).thenAnswer(inv -> inv.getArgument(0));
        List<Score> afterAll = List.of(scoreOf(p, judge1, 90), scoreOf(p, judge2, 85), scoreOf(p, judge3, 88));
        when(scoreRepository.findByProjectId(21L)).thenReturn(afterAll);
        when(scoreRepository.findByProjectIdAndUserId(21L, 4L)).thenReturn(Optional.of(scoreOf(p, judge3, 88)));
        scoreService.submitScore(21L, items(88), 4L);

        assertEquals(ProjectStatus.FINISHED, p.getStatus(), "最后一人评完应立即冻结");
        assertNotNull(p.getClosedAt());
    }

    @Test
    @DisplayName("全员未评完：还有应评评委未提交时项目保持 SCORING")
    void stayScoringWhenNotAllJudged() {
        Project p = project(22L, owner, ProjectStatus.SCORING);
        when(scoreRepository.findByProjectId(22L)).thenReturn(List.of(scoreOf(p, judge1, 90)));
        when(scoreRepository.save(any(Score.class))).thenAnswer(inv -> inv.getArgument(0));
        scoreService.submitScore(22L, items(92), 2L);
        assertEquals(ProjectStatus.SCORING, p.getStatus());
    }

    @Test
    @DisplayName("教师评分不阻断冻结：教师评分计入 F 但不参与全员判定")
    void teacherScoreNotBlockFreeze() {
        Project p = project(23L, owner, ProjectStatus.SCORING);
        // 3 名学生评委全部评分 + 1 位教师评分
        when(scoreRepository.findByProjectId(23L)).thenReturn(List.of(
                scoreOf(p, judge1, 90), scoreOf(p, judge2, 85), scoreOf(p, judge3, 88),
                scoreOf(p, teacher, 70)));
        assertTrue(projectService.allEligibleJudgesScored(p), "教师评分不应成为全员评完的额外条件");
    }

    // ============ 缺评扣分 ============

    @Test
    @DisplayName("缺评扣分纯函数：unscoredAccuracy = 0，计入累计平均拉低")
    void unscoredAccuracyPenalty() {
        assertEquals(0.0, ScoreCalculator.unscoredAccuracy());
        // 3 人评分 u 分别 99/97/98，1 人缺评 u=0 → 平均 = (99+97+98+0)/4 = 73.5
        assertEquals(73.5, ScoreCalculator.cumulativeAccuracy(List.of(99.0, 97.0, 98.0, 0.0)));
    }

    @Test
    @DisplayName("我的得分：FINISHED 项目中我是应评评委但未评分 → u=0 行并入累计")
    void myScoreIncludesUnscoredZero() {
        Project p = project(24L, owner, ProjectStatus.FINISHED);
        when(scoreRepository.findByProjectId(24L)).thenReturn(List.of(
                scoreOf(p, judge1, 90), scoreOf(p, judge2, 85)));
        when(projectRepository.findByStatus(ProjectStatus.FINISHED)).thenReturn(List.of(p));
        when(scoreRepository.findByUserId(3L)).thenReturn(List.of()); // judge2 本人没评分

        var resp = scoreService.getMyScore(3L);
        assertEquals(1, resp.rows().size(), "缺评项目应出现一行 u=0");
        var row = resp.rows().get(0);
        assertEquals(24L, row.projectId());
        assertEquals(0.0, row.u());
        assertNull(row.myTotal());
        assertEquals(1, resp.summary().count());
        assertEquals(0.0, resp.summary().accuracy());
    }

    @Test
    @DisplayName("我的得分：归属人本人不因自己的项目缺评被扣分")
    void ownerNotPenalizedForOwnProject() {
        Project p = project(25L, owner, ProjectStatus.FINISHED);
        when(projectRepository.findByStatus(ProjectStatus.FINISHED)).thenReturn(List.of(p));
        when(scoreRepository.findByUserId(1L)).thenReturn(List.of()); // owner 没评分任何项目

        var resp = scoreService.getMyScore(1L);
        assertEquals(0, resp.rows().size(), "归属人对自己项目无评分义务，不应出现扣分行");
        assertNull(resp.summary().accuracy());
    }

    private Score scoreOf(Project p, User u, double total) {
        Score s = new Score();
        s.setProject(p);
        s.setUser(u);
        s.setTotalScore(total);
        s.setUpdatedAt(LocalDateTime.now());
        return s;
    }
}
