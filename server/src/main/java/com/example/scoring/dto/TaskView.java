package com.example.scoring.dto;

import com.example.scoring.domain.TaskStatus;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 任务视图（教师/学生共用）：
 * - 三个时间（提交截止 / 评分开始 / 评分截止）与 status 由后端按服务端时间推进后下发；
 * - templateItems 为任务模板维度（学生提交物快照的来源）；
 * - submissionCount：任务下提交物数量（教师端用于进度，学生端只展示总数）；
 * - mySubmissionId：当前学生在本任务下的提交物 id（未提交为 null；教师视角为 null）；
 * - deadlineHistory：改期审计记录（学生端可见，改期有据可查）。
 */
public record TaskView(
        Long id,
        String title,
        String description,
        TaskStatus status,
        Long publisherId,
        String publisherName,
        Long templateId,
        String templateName,
        List<TemplateItemView> templateItems,
        LocalDateTime visibleAt,
        LocalDateTime submitDeadline,
        LocalDateTime scoringStart,
        LocalDateTime scoringDeadline,
        boolean allowLate,
        int maxSubmissions,
        LocalDateTime createdAt,
        LocalDateTime closedAt,
        long submissionCount,
        Long mySubmissionId,
        List<DeadlineChangeView> deadlineHistory) {
}
