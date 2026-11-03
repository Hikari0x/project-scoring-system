package com.example.scoring.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 登录请求：账号 + 密码。
 * 角色由账号本身决定（管理员/普通用户），登录页不再让用户选择角色。
 */
public record LoginRequest(
        @NotBlank(message = "账号不能为空")
        @Size(max = 20, message = "账号最多 20 个字符")
        String username,
        @NotBlank(message = "密码不能为空")
        @Size(min = 4, max = 20, message = "密码长度需为 4~20 个字符")
        String password) {
}
