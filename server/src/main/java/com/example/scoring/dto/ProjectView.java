package com.example.scoring.dto;

import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.RunStatus;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 提交物视图（原「项目视图」，角色感知）：
 * - F：已结束（FINISHED）一律公布；评分中（SCORING）教师始终可见，学生仅在
 *   本人已提交该提交物评分后可见（防照抄）；
 * - runCommand：仅教师可见；runnable 表示是否支持在线运行；
 * - 任务归属：taskId / taskTitle / submittedAt / late（任务进度与截止展示）；
 * - templateItems：提交物维度快照（打分表单用）。
 * 序列化策略：@JsonInclude(NON_NULL) —— 不应暴露的字段直接不出现在响应中。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProjectView(
        Long id,
        String title,
        String description,
        String repoUrl,
        String demoUrl,
        ProjectStatus status,
        Long taskId,
        String taskTitle,
        String publisherName,
        Long publisherId,
        LocalDateTime createdAt,
        LocalDateTime submittedAt,
        boolean late,
        LocalDateTime closedAt,
        long n,
        Double F,
        RunStatus runStatus,
        Integer runPort,
        Long templateId,
        List<TemplateItemView> templateItems,
        String runCommand,
        boolean runnable,
        boolean builtin) {
}
