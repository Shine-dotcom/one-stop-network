package com.example.one_stop_network.security;

import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.common.exception.BizException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 基于 Spring Security SecurityContext 的用户解析：
 * 登录成功后 Authentication 的 name 为账号，这里回查用户表补全用户 ID 与显示姓名，
 * 供新闻的作者判定、审核人校验与展示快照使用。
 */
@Component
public class SecurityContextCurrentUserResolver implements CurrentUserResolver {

    private final UserRepository userRepository;

    public SecurityContextCurrentUserResolver(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public CurrentUser requireCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        // 匿名访问在 Spring Security 里也是 isAuthenticated()=true，必须单独排除，
        // 否则“未登录”会被后续的归属校验当成「已登录但没权限」，错误码从 401 变 403。
        if (auth == null || !auth.isAuthenticated()
                || auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken) {
            throw BizException.unauthorized("未登录");
        }
        Set<String> authorities = auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());

        String account = auth.getName();
        if (account == null || "anonymousUser".equals(account)) {
            throw BizException.unauthorized("未登录");
        }
        User user = userRepository.findByUsername(account).orElse(null);
        if (user != null) {
            // 权限以用户表为准：调整教师角色（普通老师 ↔ 辅导员）后无需重新登录即可生效，
            // 也与 /api/auth/me 返回的 authorities 保持一致。
            Set<String> dbAuthorities = user.getAuthorities() == null ? Set.of()
                    : Arrays.stream(user.getAuthorities().split(","))
                            .map(String::strip)
                            .filter(item -> !item.isEmpty())
                            .collect(Collectors.toSet());
            return new CurrentUser(user.getId(), user.getUsername(), user.getDisplayName(), dbAuthorities);
        }
        // 兜底：账号不在用户表中（例如后续接入其它认证源）
        return new CurrentUser(null, account, account, authorities);
    }
}
