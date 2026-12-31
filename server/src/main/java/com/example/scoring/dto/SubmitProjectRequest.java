package com.example.scoring.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 学生按任务提交项目请求：只填仓库地址与展示信息；
 * 评分模板/权重由任务决定，学生不可自选；截止时间由任务控制。
 */
public record SubmitProjectRequest(
        @NotBlank(message = "Git 仓库地址不能为空") String repoUrl,
        String title,
        String description,
        String demoUrl) {
}
