package com.example.one_stop_network.auth.dto;

import java.time.Instant;
import java.util.List;

/**
 * 当前登录用户信息（前端导航与按钮权限依据）。
 * frozen 用于登录与页面双重校验：冻结账号仍可登录查看历史，但申报入口会被禁用。
 * mustChangePassword 为 true 时前端强制进入改密页，服务端也会拦截除改密外的接口。
 */
public record AuthUserView(
        Long id,
        String username,
        String name,
        List<String> authorities,
        List<String> roleLabels,
        String avatarText,
        boolean frozen,
        String accountStatus,
        String frozenMessage,
        String frozenReason,
        Instant frozenAt,
        boolean mustChangePassword
) {
    public static final String FROZEN_MESSAGE = "账号已冻结，无法申报";
    public static final String PASSWORD_NOTICE = "首次登录或密码已重置，请先修改初始密码";

    /** 兼容既有调用方：不携带改密标记。 */
    public AuthUserView(Long id, String username, String name, List<String> authorities, List<String> roleLabels,
                        String avatarText, boolean frozen, String accountStatus, String frozenMessage,
                        String frozenReason, Instant frozenAt) {
        this(id, username, name, authorities, roleLabels, avatarText, frozen, accountStatus, frozenMessage,
                frozenReason, frozenAt, false);
    }
}
