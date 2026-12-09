package com.example.scoring.web;

import com.example.scoring.common.ApiResponse;
import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.UserRole;
import com.example.scoring.domain.repository.UserRepository;
import com.example.scoring.dto.RegisterRequest;
import com.example.scoring.dto.TeacherAccountView;
import com.example.scoring.dto.UserView;
import com.example.scoring.security.AdminPolicy;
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
 * 教师账号管理（v1.26）：教师角色 + 管理员专属。
 *
 * <p>需求口径：教师账号由管理员创建；普通教师只管理学生（审核学生项目、查看学生得分），
 * 不能创建或查看教师账号。类级 {@code @PreAuthorize} 保证教师角色，管理员判定统一走
 * {@link AdminPolicy}（按 {@code app.admin.username} 配置），与项目删除权限同一权威。
 */
@RestController
@RequestMapping("/api/teacher/accounts")
@PreAuthorize("hasRole('TEACHER')")
public class TeacherAccountController {

    private final AuthService authService;
    private final UserRepository userRepository;
    private final AdminPolicy adminPolicy;

    public TeacherAccountController(AuthService authService, UserRepository userRepository,
                                    AdminPolicy adminPolicy) {
        this.authService = authService;
        this.userRepository = userRepository;
        this.adminPolicy = adminPolicy;
    }

    /** 管理员专属：普通教师越权返回 403。 */
    private void requireAdmin() {
        if (!adminPolicy.isCurrentUserAdmin()) {
            throw new BusinessException(403, "只有管理员可以管理教师账号");
        }
    }

    /** 教师账号列表（仅管理员）。 */
    @GetMapping
    public ApiResponse<List<TeacherAccountView>> list() {
        requireAdmin();
        return ApiResponse.ok(userRepository.findByRole(UserRole.TEACHER).stream()
                .map(TeacherAccountView::from)
                .toList());
    }

    /** 创建教师账号（仅管理员；账号 ≤20 字符、密码 4~20 字符）。 */
    @PostMapping
    public ApiResponse<UserView> create(@Valid @RequestBody RegisterRequest request) {
        requireAdmin();
        return ApiResponse.ok(authService.createTeacher(request));
    }
}
