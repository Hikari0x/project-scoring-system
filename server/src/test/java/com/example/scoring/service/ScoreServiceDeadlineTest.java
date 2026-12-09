package com.example.scoring.service;

import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.Project;
import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.RunStatus;
import com.example.scoring.domain.Score;
import com.example.scoring.domain.repository.ProjectRepository;
import com.example.scoring.domain.repository.ProjectTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreItemRepository;
import com.example.scoring.domain.repository.ScoreRepository;
import com.example.scoring.domain.repository.UserRepository;
import com.example.scoring.dto.ScoreItemRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 评分截止时间红线回归：直接 POST /api/scores 不能绕过列表/详情的懒到期。
 */
class ScoreServiceDeadlineTest {

    @Test
    @DisplayName("submitScore：截止时间已过但状态仍是 SCORING 时，先到期再拒绝打分（409）")
    void submitAfterDeadlineRejected() {
        ProjectRepository projectRepository = mock(ProjectRepository.class);
        ScoreRepository scoreRepository = mock(ScoreRepository.class);
        ScoreItemRepository scoreItemRepository = mock(ScoreItemRepository.class);
        ProjectTemplateItemRepository itemRepository = mock(ProjectTemplateItemRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        SandboxWorkspaceManager workspaceManager = mock(SandboxWorkspaceManager.class);

        ProjectService projectService = new ProjectService(
                projectRepository, scoreRepository, itemRepository, workspaceManager, userRepository);
        ScoreService scoreService = new ScoreService(
                scoreRepository, scoreItemRepository, projectRepository, itemRepository,
                userRepository, projectService);

        Project p = new Project();
        p.setId(1L);
        p.setStatus(ProjectStatus.SCORING);
        p.setScoringDeadline(LocalDateTime.now().minusSeconds(1));
        p.setRunStatus(RunStatus.NOT_STARTED);
        when(projectRepository.findById(1L)).thenReturn(Optional.of(p));
        when(projectRepository.save(any(Project.class))).thenAnswer(inv -> inv.getArgument(0));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> scoreService.submitScore(1L,
                        List.of(new ScoreItemRequest(10L, 90)), 5L));

        assertEquals(409, ex.getCode());
        assertEquals(ProjectStatus.FINISHED, p.getStatus(), "截止后应先落库为 FINISHED");
        verify(scoreRepository, never()).save(any(Score.class));
    }
}
