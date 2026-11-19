package com.example.scoring.web;

import com.example.scoring.common.ApiResponse;
import com.example.scoring.domain.UserRole;
import com.example.scoring.domain.repository.UserRepository;
import com.example.scoring.dto.RegisterRequest;
import com.example.scoring.dto.TeacherAccountView;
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
 * 教师账号管理（教师端）：仅教师可访问。
 * 需求：教师账号需先以初始教师（lht）登录教师端后创建；学生不能自助注册教师账号。
 */
@RestController
@RequestMapping("/api/teacher/accounts")
@PreAuthorize("hasRole('TEACHER')")
public class TeacherAccountController {

    private final AuthService authService;
    private final UserRepository userRepository;

    public TeacherAccountController(AuthService authService, UserRepository userRepository) {
        this.authService = authService;
        this.userRepository = userRepository;
    }

    /** 教师账号列表。 */
    @GetMapping
    public ApiResponse<List<TeacherAccountView>> list() {
        return ApiResponse.ok(userRepository.findByRole(UserRole.TEACHER).stream()
                .map(TeacherAccountView::from)
                .toList());
    }

    /** 创建教师账号（账号 ≤20 字符、密码 4~20 字符）。 */
    @PostMapping
    public ApiResponse<UserView> create(@Valid @RequestBody RegisterRequest request) {
        return ApiResponse.ok(authService.createTeacher(request));
    }
}
