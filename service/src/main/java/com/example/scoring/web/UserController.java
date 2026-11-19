package com.example.scoring.web;

import com.example.scoring.common.ApiResponse;
import com.example.scoring.dto.MyScoreResponse;
import com.example.scoring.dto.RankingRow;
import com.example.scoring.security.SecurityUtils;
import com.example.scoring.service.RankingService;
import com.example.scoring.service.ScoreService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 用户相关接口：全员排名 + 我的得分。
 * 对应设计文档：GET /api/users/ranking。
 */
@RestController
public class UserController {

    private final RankingService rankingService;
    private final ScoreService scoreService;

    public UserController(RankingService rankingService, ScoreService scoreService) {
        this.rankingService = rankingService;
        this.scoreService = scoreService;
    }

    /** 全员累计准确度排名（仅教师可见：u/排名不向用户公开）。 */
    @GetMapping("/api/users/ranking")
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<List<RankingRow>> ranking() {
        return ApiResponse.ok(rankingService.ranking());
    }

    /** 当前用户的“我的得分”（历史行 + 累计准确度）。 */
    @GetMapping("/api/users/me/score")
    public ApiResponse<MyScoreResponse> myScore() {
        return ApiResponse.ok(scoreService.getMyScore(SecurityUtils.currentUserId()));
    }
}
