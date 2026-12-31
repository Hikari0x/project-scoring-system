package com.example.scoring.dto;

import java.time.LocalDateTime;

/**
 * 重开评分请求：已结束任务重新进入评分中，必须提供新的评分截止时间（晚于当前时间）。
 */
public record ReopenTaskRequest(
        LocalDateTime scoringDeadline) {
}
