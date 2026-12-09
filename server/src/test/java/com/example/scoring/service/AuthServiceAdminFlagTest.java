package com.example.scoring.service;

import com.example.scoring.domain.User;
import com.example.scoring.domain.UserRole;
import com.example.scoring.domain.repository.UserRepository;
import com.example.scoring.dto.LoginRequest;
import com.example.scoring.dto.LoginResponse;
import com.example.scoring.security.AdminPolicy;
import com.example.scoring.security.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 登录响应管理员标识回归：前端按钮显隐不应硬编码默认管理员账号。
 */
class AuthServiceAdminFlagTest {

    private UserRepository userRepository;
    private PasswordEncoder passwordEncoder;
    private JwtUtil jwtUtil;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        jwtUtil = mock(JwtUtil.class);
        authService = new AuthService(userRepository, passwordEncoder, jwtUtil, new AdminPolicy("lht"));
    }

    private User user(Long id, String username, UserRole role) {
        User u = new User();
        u.setId(id);
        u.setUsername(username);
        u.setName(username);
        u.setRole(role);
        u.setPassword("hash");
        return u;
    }

    private LoginResponse login(User u) {
        when(userRepository.findByUsername(u.getUsername())).thenReturn(Optional.of(u));
        when(passwordEncoder.matches("123456", "hash")).thenReturn(true);
        when(jwtUtil.generateToken(u)).thenReturn("token");
        return authService.login(new LoginRequest(u.getUsername(), "123456", u.getRole().name()));
    }

    @Test
    @DisplayName("登录响应：配置账号的 TEACHER 下发 admin=true")
    void adminFlagForConfiguredTeacher() {
        LoginResponse response = login(user(1L, "lht", UserRole.TEACHER));
        assertTrue(response.user().admin());
    }

    @Test
    @DisplayName("登录响应：其他教师与学生 admin=false")
    void adminFlagFalseForOthers() {
        assertFalse(login(user(2L, "teacher2", UserRole.TEACHER)).user().admin());
        assertFalse(login(user(3L, "stu1", UserRole.STUDENT)).user().admin());
    }
}
