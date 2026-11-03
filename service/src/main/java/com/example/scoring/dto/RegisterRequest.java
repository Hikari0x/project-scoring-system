package com.example.scoring.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 注册请求：账号 + 密码。
 * 规则：账号 ≤20 字符；密码 4~20 字符。
 * 用于两处：普通用户登录页自助注册、管理员在管理端创建新管理员。
 */
public record RegisterRequest(
        @NotBlank(message = "账号不能为空")
        @Size(max = 20, message = "账号最多 20 个字符")
        String username,
        @NotBlank(message = "密码不能为空")
        @Size(min = 4, max = 20, message = "密码长度需为 4~20 个字符")
        String password) {
}
