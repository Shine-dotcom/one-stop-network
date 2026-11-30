package com.example.one_stop_network.auth.dto;

/** 修改密码请求：原密码 + 新密码（6~32 位，不能与账号相同）。 */
public record ChangePasswordRequest(String oldPassword, String newPassword) {
}
