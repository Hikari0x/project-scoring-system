package com.example.scoring.service;

import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.User;
import com.example.scoring.domain.UserRole;
import com.example.scoring.domain.repository.UserRepository;
import com.example.scoring.dto.LoginRequest;
import com.example.scoring.dto.LoginResponse;
import com.example.scoring.dto.RegisterRequest;
import com.example.scoring.dto.UserView;
import com.example.scoring.security.JwtUtil;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 认证服务：
 * - 登录：账号 + 密码，角色由账号决定（登录页不再选角色）；
 * - 注册：普通用户自助注册（登录页），注册成功即登录；
 * - 创建管理员：仅管理员可调用（控制器鉴权），初始管理员 lht/123456 见 DataInitializer。
 */
@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtUtil jwtUtil) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
    }

    public LoginResponse login(LoginRequest request) {
        User user = userRepository.findByUsername(request.username().trim())
                .orElseThrow(() -> new BusinessException(401, "账号或密码错误"));

        if (!passwordEncoder.matches(request.password(), user.getPassword())) {
            throw new BusinessException(401, "账号或密码错误");
        }
        return toLoginResponse(user);
    }

    /**
     * 用户自助注册（普通用户）。注册成功后直接返回令牌，前端自动登录进入用户端。
     */
    @Transactional
    public LoginResponse register(RegisterRequest request) {
        User user = createUser(request.username(), request.password(), UserRole.USER);
        return toLoginResponse(user);
    }

    /**
     * 管理员创建管理员账号（仅 ADMIN 角色可调用）。
     */
    @Transactional
    public UserView createAdmin(RegisterRequest request) {
        User user = createUser(request.username(), request.password(), UserRole.ADMIN);
        return UserView.from(user);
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
        return new LoginResponse(token, UserView.from(user));
    }
}
