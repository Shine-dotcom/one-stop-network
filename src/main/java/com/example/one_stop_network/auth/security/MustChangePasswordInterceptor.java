package com.example.one_stop_network.auth.security;

import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.common.exception.PasswordChangeRequiredException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 强制修改初始密码的拦截：
 *
 * <p>由导入或手动新增创建的账号（以及被管理员重置密码的账号）带 {@code mustChangePassword=true}，
 * 首次登录后只能访问改密、退出与当前用户信息接口，其余接口统一返回
 * {@link PasswordChangeRequiredException}。前端同时会把用户锁在改密页，服务端拦截用于防止绕过。</p>
 */
public class MustChangePasswordInterceptor implements HandlerInterceptor {

    private final UserRepository users;

    public MustChangePasswordInterceptor(UserRepository users) {
        this.users = users;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) return true;
        String account = auth.getName();
        if (account == null || "anonymousUser".equals(account)) return true;
        User user = users.findByUsername(account).orElse(null);
        if (user == null) return true;
        if (Boolean.TRUE.equals(user.getMustChangePassword())) throw new PasswordChangeRequiredException();
        return true;
    }
}
