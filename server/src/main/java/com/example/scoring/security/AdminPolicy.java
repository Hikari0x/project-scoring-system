package com.example.scoring.security;

import com.example.scoring.domain.UserRole;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 管理员判定（v1.22）：指定教师为管理员，不新增角色。
 *
 * <p>配置项 {@code app.admin.username}（环境变量 {@code APP_ADMIN_USERNAME}）指定管理员账号，
 * 默认 {@code lht}。仅当登录用户是 TEACHER 且账号匹配时才是管理员；ADMIN 不参与常规鉴权注解
 * （仍用 hasRole('TEACHER')），只在「删除任意项目 / 管理越权」时放行。
 */
@Component
public class AdminPolicy {

    private final String adminUsername;

    public AdminPolicy(@Value("${app.admin.username:lht}") String adminUsername) {
        this.adminUsername = adminUsername;
    }

    public String getAdminUsername() {
        return adminUsername;
    }

    /** 指定用户是否为管理员（教师角色 + 账号匹配）。 */
    public boolean isAdmin(LoginUser user) {
        return user != null
                && user.getRole() == UserRole.TEACHER
                && adminUsername.equalsIgnoreCase(user.getUsername());
    }

    /** 当前登录用户是否为管理员。 */
    public boolean isCurrentUserAdmin() {
        return isAdmin(SecurityUtils.currentUser());
    }

    /** 当前用户是否可删除给定归属人的项目：本人，或管理员。 */
    public boolean canDelete(Long publisherId) {
        LoginUser current = SecurityUtils.currentUser();
        return isAdmin(current)
                || (current != null && publisherId != null && publisherId.equals(current.getId()));
    }
}
