package com.example.scoring.dto;

import com.example.scoring.domain.User;
import com.example.scoring.domain.UserRole;

/**
 * 用户对外视图（不暴露密码）。
 *
 * <p>{@code admin} 由后端 {@code AdminPolicy} 按配置的 {@code app.admin.username} 判定后下发，
 * 前端只用于按钮显隐，权限权威仍在后端。
 */
public record UserView(Long id, String username, String name, UserRole role, boolean admin) {

    public static UserView from(User user, boolean admin) {
        return new UserView(user.getId(), user.getUsername(), user.getName(), user.getRole(), admin);
    }
}
