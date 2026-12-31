package com.example.scoring.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

/**
 * 教师创建任务请求：任务书 + 评分模板 + 三个时间（全部由教师设置）。
 * - submitDeadline 提交截止时间（必填，晚于当前时间）；
 * - scoringStart 评分开始时间（必填，>= submitDeadline，保证收齐提交后再互评）；
 * - scoringDeadline 评分截止时间（必填，> scoringStart，到点自动冻结 F）；
 * - visibleAt 对学生可见时间（选填，缺省=发布即可见；不得晚于提交截止）；
 * - allowLate 是否允许提交截止后、评分截止前补交（默认 false）；
 * - maxSubmissions 每位学生最多提交数（默认 1，范围 1~10）。
 */
public record CreateTaskRequest(
        @NotBlank(message = "任务标题不能为空") String title,
        @NotBlank(message = "任务要求不能为空") String description,
        @NotNull(message = "请选择评分模板") Long templateId,
        LocalDateTime visibleAt,
        @NotNull(message = "请设置提交截止时间") LocalDateTime submitDeadline,
        @NotNull(message = "请设置评分开始时间") LocalDateTime scoringStart,
        @NotNull(message = "请设置评分截止时间") LocalDateTime scoringDeadline,
        Boolean allowLate,
        Integer maxSubmissions) {
}
