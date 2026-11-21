package com.example.scoring.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 单个维度分值提交：维度 id（项目维度快照 project_template_item）+ 分值（0~100 整数）。
 */
public record ScoreItemRequest(
        @NotNull(message = "维度 id 不能为空") Long projectTemplateItemId,
        @NotNull(message = "维度分值不能为空") Integer value) {
}
