package com.example.scoring.dto;

import com.example.scoring.domain.UserRole;

/**
 * 用户对外视图（不暴露密码）。
 */
public record UserView(Long id, String username, String name, UserRole role) {

    public static UserView from(com.example.scoring.domain.User user) {
        return new UserView(user.getId(), user.getUsername(), user.getName(), user.getRole());
    }
}
