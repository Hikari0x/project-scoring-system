package com.example.scoring.web;

import com.example.scoring.common.ApiResponse;
import com.example.scoring.domain.UserRole;
import com.example.scoring.domain.repository.UserRepository;
import com.example.scoring.dto.AdminUserView;
import com.example.scoring.dto.RegisterRequest;
import com.example.scoring.dto.UserView;
import com.example.scoring.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理员账号管理：仅管理员可访问。
 * 需求：管理员注册功能需先以初始管理员登录管理端，才能创建新管理员；
 * 普通用户不能自助注册管理员。
 */
@RestController
@RequestMapping("/api/admin/users")
@PreAuthorize("hasRole('ADMIN')")
public class AdminUserController {

    private final AuthService authService;
    private final UserRepository userRepository;

    public AdminUserController(AuthService authService, UserRepository userRepository) {
        this.authService = authService;
        this.userRepository = userRepository;
    }

    /** 管理员账号列表。 */
    @GetMapping
    public ApiResponse<List<AdminUserView>> list() {
        return ApiResponse.ok(userRepository.findByRole(UserRole.ADMIN).stream()
                .map(AdminUserView::from)
                .toList());
    }

    /** 创建管理员账号（账号 ≤20 字符、密码 4~20 字符）。 */
    @PostMapping
    public ApiResponse<UserView> create(@Valid @RequestBody RegisterRequest request) {
        return ApiResponse.ok(authService.createAdmin(request));
    }
}
