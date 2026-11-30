package com.example.one_stop_network.auth.config;

import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.auth.security.MustChangePasswordInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 注册“必须修改初始密码”拦截器。
 * 放行改密、退出、当前用户信息与登录接口；错误页也放行，避免拦截异常自身被拦截。
 */
@Configuration
public class AuthWebConfig implements WebMvcConfigurer {

    private final UserRepository users;

    public AuthWebConfig(UserRepository users) {
        this.users = users;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new MustChangePasswordInterceptor(users))
                .addPathPatterns("/api/**")
                .excludePathPatterns(
                        "/api/auth/login",
                        "/api/auth/logout",
                        "/api/auth/me",
                        "/api/auth/password",
                        "/error");
    }
}
