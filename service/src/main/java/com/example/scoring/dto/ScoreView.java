package com.example.scoring.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 评分视图（管理员查看项目评分明细用）：用户 + 维度加权总分 + 各维度分。
 */
public record ScoreView(
        Long projectId,
        Long userId,
        String userName,
        Double totalScore,
        List<AdminScoreItem> items,
        LocalDateTime updatedAt) {
}
