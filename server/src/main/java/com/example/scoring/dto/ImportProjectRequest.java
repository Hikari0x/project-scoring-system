package com.example.scoring.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 添加 Git 项目请求：仓库地址 + 评分模板（可微调权重）。
 * 标题/描述选填：留空时自动获取——标题取仓库地址最后一段（去 .git），
 * 描述读仓库 README 首段文字；均获取不到时回退占位文案。
 * demoUrl 选填：演示材料链接（视频/截图页/发布页），不可运行项目的主要评分证据。
 * weights 可为空（用模板默认权重）；非空时必须覆盖全部维度且合计 = 100。
 * 识别不出可运行技术栈（移动端/桌面/游戏等）不再拒绝：导入为 runnable=false 仅评分。
 */
public record ImportProjectRequest(
        @NotBlank(message = "Git 仓库地址不能为空") String repoUrl,
        String title,
        String description,
        String demoUrl,
        @NotNull(message = "请选择评分模板") Long templateId,
        List<WeightOverride> weights) {

    public record WeightOverride(
            @NotNull Long templateItemId,
            @NotNull Integer weight) {
    }
}
