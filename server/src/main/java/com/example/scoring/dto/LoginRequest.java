package com.example.scoring.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 登录请求：账号 + 密码 + 登录身份（TEACHER / STUDENT）。
 *
 * 身份由登录页的“教师 / 学生”选择传入，后端会与账号真实角色比对：
 * - 一致：正常登录；
 * - 不一致：403，提示改用正确身份登录（避免学生误入教师端、教师误入学生端）；
 * - 未传（兼容旧客户端 / 脚本）：按账号真实角色登录。
 */
public record LoginRequest(
        @NotBlank(message = "账号不能为空")
        @Size(max = 20, message = "账号最多 20 个字符")
        String username,
        @NotBlank(message = "密码不能为空")
        @Size(min = 4, max = 20, message = "密码长度需为 4~20 个字符")
        String password,
        String role) {
}
