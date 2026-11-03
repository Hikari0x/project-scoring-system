package com.example.scoring.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 发布项目请求。
 */
public record CreateProjectRequest(
        @NotBlank(message = "项目名不能为空") String title,
        @NotBlank(message = "项目描述不能为空") String description) {
}
