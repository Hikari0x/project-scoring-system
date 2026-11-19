package com.example.scoring.dto;

import com.example.scoring.domain.User;
import com.example.scoring.domain.UserRole;

import java.time.LocalDateTime;

/**
 * 教师账号视图（教师端"教师账号"页使用）。
 */
public record TeacherAccountView(Long id, String username, String name, UserRole role, LocalDateTime createdAt) {

    public static TeacherAccountView from(User user) {
        return new TeacherAccountView(user.getId(), user.getUsername(), user.getName(),
                user.getRole(), user.getCreatedAt());
    }
}
