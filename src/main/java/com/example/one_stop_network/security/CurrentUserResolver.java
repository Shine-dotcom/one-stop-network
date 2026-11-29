package com.example.one_stop_network.security;

/**
 * 当前用户解析器：业务代码通过它拿到登录用户，与认证实现解耦。
 */
public interface CurrentUserResolver {

    /** 取当前登录用户；未登录时抛出 401 */
    CurrentUser requireCurrentUser();
}
