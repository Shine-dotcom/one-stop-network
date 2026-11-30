package com.example.one_stop_network.auth.dto;

import java.time.Instant;
import java.util.List;

/**
 * 当前登录用户信息（前端导航与按钮权限依据）。
 * frozen 用于登录与页面双重校验：冻结账号仍可登录查看历史，但申报入口会被禁用。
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
        Instant frozenAt
) {
    public static final String FROZEN_MESSAGE = "账号已冻结，无法申报";
}
