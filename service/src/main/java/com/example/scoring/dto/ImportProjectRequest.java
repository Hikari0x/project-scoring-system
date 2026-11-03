package com.example.scoring.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 添加 Git 项目请求：仓库地址 + 标题/描述 + 评分模板（可微调权重）。
 * weights 可为空（用模板默认权重）；非空时必须覆盖全部维度且合计 = 100。
 */
public record ImportProjectRequest(
        @NotBlank(message = "Git 仓库地址不能为空") String repoUrl,
        @NotBlank(message = "项目标题不能为空") String title,
        @NotBlank(message = "项目描述不能为空") String description,
        @NotNull(message = "请选择评分模板") Long templateId,
        List<WeightOverride> weights) {

    public record WeightOverride(
            @NotNull Long templateItemId,
            @NotNull Integer weight) {
    }
}
