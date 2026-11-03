package com.example.scoring.dto;

import com.example.scoring.domain.User;
import com.example.scoring.domain.UserRole;

import java.time.LocalDateTime;

/**
 * 管理员账号视图（管理端"管理员账号"页使用）。
 */
public record AdminUserView(Long id, String username, String name, UserRole role, LocalDateTime createdAt) {

    public static AdminUserView from(User user) {
        return new AdminUserView(user.getId(), user.getUsername(), user.getName(),
                user.getRole(), user.getCreatedAt());
    }
}
