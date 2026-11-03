package com.example.scoring.dto;

/**
 * 登录响应：JWT 令牌 + 用户信息。
 */
public record LoginResponse(String token, UserView user) {
}
