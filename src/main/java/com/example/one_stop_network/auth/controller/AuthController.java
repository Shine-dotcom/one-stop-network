package com.example.one_stop_network.auth.controller;

import com.example.one_stop_network.auth.dto.AuthUserView;
import com.example.one_stop_network.auth.dto.ChangePasswordRequest;
import com.example.one_stop_network.auth.dto.LoginRequest;
import com.example.one_stop_network.auth.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证接口：登录、当前用户、退出。
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public AuthUserView login(@RequestBody LoginRequest req,
                              HttpServletRequest request,
                              HttpServletResponse response) {
        return authService.login(req, request, response);
    }

    @GetMapping("/me")
    public AuthUserView me(Authentication authentication) {
        return authService.currentUser(authentication);
    }

    /** 修改密码：首次登录强制改密与日常修改密码共用；成功后 mustChangePassword 变 false。 */
    @PostMapping("/password")
    public AuthUserView changePassword(@RequestBody ChangePasswordRequest body, Authentication authentication) {
        return authService.changePassword(authentication, body);
    }

    @PostMapping("/logout")
    public void logout(HttpServletRequest request, HttpServletResponse response,
                       Authentication authentication) {
        new SecurityContextLogoutHandler().logout(request, response, authentication);
    }
}
