package com.example.scoring.web;

import com.example.scoring.common.ApiResponse;
import com.example.scoring.dto.LoginRequest;
import com.example.scoring.dto.LoginResponse;
import com.example.scoring.dto.RegisterRequest;
import com.example.scoring.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证接口：登录（公开）+ 用户自助注册（公开）。
 * 对应需求文档：登录页账号/密码登录、随时注册。
 */
@RestController
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/api/login")
    public ApiResponse<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.ok(authService.login(request));
    }

    /** 用户自助注册：账号 ≤20 字符、密码 4~20 字符；注册成功返回令牌，前端自动登录。 */
    @PostMapping("/api/auth/register")
    public ApiResponse<LoginResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ApiResponse.ok(authService.register(request));
    }
}
