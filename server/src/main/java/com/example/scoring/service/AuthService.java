package com.example.scoring.service;

import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.User;
import com.example.scoring.domain.UserRole;
import com.example.scoring.domain.repository.UserRepository;
import com.example.scoring.dto.LoginRequest;
import com.example.scoring.dto.LoginResponse;
import com.example.scoring.dto.RegisterRequest;
import com.example.scoring.dto.UserView;
import com.example.scoring.security.AdminPolicy;
import com.example.scoring.security.JwtUtil;
import com.example.scoring.security.LoginUser;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Locale;

/**
 * 认证服务（教师 / 学生双身份）：
 * - 登录：账号 + 密码 + 登录身份；身份须与账号真实角色一致，否则 403 并提示改用正确入口；
 * - 注册：学生自助注册（登录页“学生”tab），注册成功即登录；教师账号由教师端创建；
 * - 创建教师：仅教师可调用（控制器鉴权），初始教师 lht/123456 见 DataInitializer。
 */
@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final AdminPolicy adminPolicy;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                       JwtUtil jwtUtil, AdminPolicy adminPolicy) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.adminPolicy = adminPolicy;
    }

    public LoginResponse login(LoginRequest request) {
        User user = userRepository.findByUsername(request.username().trim())
                .orElseThrow(() -> new BusinessException(401, "账号或密码错误"));

        if (!passwordEncoder.matches(request.password(), user.getPassword())) {
            throw new BusinessException(401, "账号或密码错误");
        }
        checkLoginRole(request.role(), user.getRole());
        return toLoginResponse(user);
    }

    /**
     * 校验登录页选择的身份与账号真实角色是否一致。
     * 未选择（null / 空白）时按账号角色登录，兼容脚本与旧客户端。
     */
    private void checkLoginRole(String requested, UserRole actual) {
        if (requested == null || requested.isBlank()) {
            return;
        }
        UserRole expected;
        try {
            expected = UserRole.valueOf(requested.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessException(400, "登录身份仅支持 TEACHER（教师）或 STUDENT（学生）");
        }
        if (expected != actual) {
            String hint = actual == UserRole.TEACHER ? "教师" : "学生";
            throw new BusinessException(403, "该账号是" + hint + "账号，请选择“" + hint + "”身份登录");
        }
    }

    /**
     * 学生自助注册。注册成功后直接返回令牌，前端自动登录进入学生端。
     */
    @Transactional
    public LoginResponse register(RegisterRequest request) {
        User user = createUser(request.username(), request.password(), UserRole.STUDENT);
        return toLoginResponse(user);
    }

    /**
     * 教师创建教师账号（仅 TEACHER 角色可调用）。
     */
    @Transactional
    public UserView createTeacher(RegisterRequest request) {
        User user = createUser(request.username(), request.password(), UserRole.TEACHER);
        return toView(user);
    }

    private User createUser(String username, String rawPassword, UserRole role) {
        String name = username.trim();
        if (userRepository.findByUsername(name).isPresent()) {
            throw new BusinessException(409, "账号已存在，请更换账号");
        }
        User user = new User();
        user.setUsername(name);
        user.setPassword(passwordEncoder.encode(rawPassword));
        user.setName(name);
        user.setRole(role);
        user.setCreatedAt(LocalDateTime.now());
        return userRepository.save(user);
    }

    private LoginResponse toLoginResponse(User user) {
        String token = jwtUtil.generateToken(user);
        return new LoginResponse(token, toView(user));
    }

    private UserView toView(User user) {
        return UserView.from(user, adminPolicy.isAdmin(LoginUser.from(user)));
    }
}
