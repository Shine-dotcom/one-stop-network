package com.example.one_stop_network.auth.security;

import com.example.one_stop_network.common.exception.BizException;

import java.util.Locale;
import java.util.Set;

/**
 * 口令强度规则（服务端唯一判定入口）。
 *
 * <p>规则刻意保持「能记住」的强度：8~32 位、同时含字母和数字、不含账号、不在弱口令表里。
 * 不强制大小写与符号，因为强制符号只会把用户逼去写 {@code Password1!} 这类更好猜的口令。</p>
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = 32;

    private static final Set<String> WEAK_PASSWORDS = Set.of(
            "12345678", "123456789", "1234567890", "password", "password1", "password123",
            "qwerty123", "abc12345", "abcd1234", "admin123", "administrator", "iloveyou",
            "woaini1314", "a1234567", "1qaz2wsx", "qwer1234", "zxcvbnm1", "11111111",
            "88888888", "66666666", "aa123456", "abc123456", "123456abc", "student1",
            "teacher1", "superadmin");

    private PasswordPolicy() {
    }

    /**
     * 校验新口令；不合格直接抛 {@link BizException}（400），message 面向最终用户。
     *
     * @param username 账号（学号/工号），用于「不能包含账号」判定
     * @param raw      用户输入的新口令
     */
    public static void validate(String username, String raw) {
        if (raw == null || raw.isEmpty()) {
            throw BizException.badRequest("请输入新密码");
        }
        if (raw.length() < MIN_LENGTH || raw.length() > MAX_LENGTH) {
            throw BizException.badRequest("新密码长度需为 " + MIN_LENGTH + "~" + MAX_LENGTH + " 位");
        }
        if (!raw.trim().equals(raw)) {
            throw BizException.badRequest("新密码首尾不能包含空格");
        }
        boolean hasLetter = false;
        boolean hasDigit = false;
        for (char c : raw.toCharArray()) {
            if (Character.isLetter(c)) hasLetter = true;
            else if (Character.isDigit(c)) hasDigit = true;
        }
        if (!hasLetter || !hasDigit) {
            throw BizException.badRequest("新密码需同时包含字母和数字");
        }
        String lower = raw.toLowerCase(Locale.ROOT);
        String account = username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
        if (!account.isEmpty() && account.length() >= 4 && lower.contains(account)) {
            throw BizException.badRequest("新密码不能包含账号（学号/工号）");
        }
        if (WEAK_PASSWORDS.contains(lower)) {
            throw BizException.badRequest("新密码过于简单，请更换");
        }
    }
}
