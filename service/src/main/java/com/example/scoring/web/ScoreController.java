package com.example.scoring.web;

import com.example.scoring.common.ApiResponse;
import com.example.scoring.dto.ScoreView;
import com.example.scoring.dto.SubmitScoreRequest;
import com.example.scoring.dto.UserProjectRow;
import com.example.scoring.security.SecurityUtils;
import com.example.scoring.service.ScoreService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 评分接口（维度打分）：
 * - POST /api/scores：提交/更新（仅评分中项目，F 保密）；
 * - GET /api/projects/{id}/scores：项目评分明细（教师）；
 * - GET /api/projects/{id}/my-score：我在此项目的评分（仅本人）。
 */
@RestController
public class ScoreController {

    private final ScoreService scoreService;

    public ScoreController(ScoreService scoreService) {
        this.scoreService = scoreService;
    }

    @PostMapping("/api/scores")
    public ApiResponse<ScoreView> submit(@Valid @RequestBody SubmitScoreRequest request) {
        return ApiResponse.ok(scoreService.submitScore(
                request.projectId(), request.items(), SecurityUtils.currentUserId()));
    }

    @GetMapping("/api/projects/{projectId}/scores")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<List<ScoreView>> scoresOfProject(@PathVariable Long projectId) {
        return ApiResponse.ok(scoreService.getScoresOfProject(projectId));
    }

    @GetMapping("/api/projects/{projectId}/my-score")
    public ApiResponse<UserProjectRow> myScoreOfProject(@PathVariable Long projectId) {
        return ApiResponse.ok(scoreService.getMyScoreOfProject(projectId, SecurityUtils.currentUserId()));
    }
}
