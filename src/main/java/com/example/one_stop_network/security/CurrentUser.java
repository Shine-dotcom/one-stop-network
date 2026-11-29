package com.example.one_stop_network.security;

import com.example.one_stop_network.news.enums.RoleType;

import java.util.Set;

/**
 * 当前登录用户的统一视图。
 *
 * - id：用户 ID
 * - account：登录账号（用于删除日志等审计）
 * - name：显示姓名（新闻展示/发布人快照使用）
 *
 * TODO（用户模块对接）：用户/认证模块落地后，由该模块产出等价信息并注入 SecurityContext。
 */
public record CurrentUser(Long id, String account, String name, Set<String> authorities) {

    public boolean hasRole(RoleType role) {
        return authorities != null && authorities.contains(role.authority());
    }
}
