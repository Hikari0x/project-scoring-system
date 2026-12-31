package com.example.scoring.dto;

import java.time.LocalDateTime;

/**
 * 教师编辑任务请求（字段级更新，null 表示不改）：
 * 标题、任务要求、可见时间、三个截止时间、迟交开关、最大提交数可改；
 * 时间调整受改期规则约束（见 TaskService.update），变更写入 deadlineHistory。
 */
public record UpdateTaskRequest(
        String title,
        String description,
        LocalDateTime visibleAt,
        LocalDateTime submitDeadline,
        LocalDateTime scoringStart,
        LocalDateTime scoringDeadline,
        Boolean allowLate,
        Integer maxSubmissions,
        String reason) {
}
