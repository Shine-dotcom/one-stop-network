package com.example.one_stop_network.auth.dto;

import java.util.List;

/** 当前登录用户信息（前端导航与按钮权限依据） */
public record AuthUserView(
        Long id,
        String username,
        String name,
        List<String> authorities,
        List<String> roleLabels,
        String avatarText
) {
}
