package com.example.one_stop_network.auth.service;

import com.example.one_stop_network.auth.dto.AuthUserView;
import com.example.one_stop_network.auth.dto.ChangePasswordRequest;
import com.example.one_stop_network.auth.dto.LoginRequest;
import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.domain.EvaluationStudent;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import com.example.one_stop_network.news.enums.RoleType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 认证服务：账号密码登录（BCrypt 校验），登录态写入 HTTP Session（Redis）。
 */
@Service
public class AuthService {

    private final UserRepository userRepository;
    private final EvaluationStudentRepository studentRepository;
    private final PasswordEncoder passwordEncoder;
    private final HttpSessionSecurityContextRepository securityContextRepository;

    public AuthService(UserRepository userRepository,
                       EvaluationStudentRepository studentRepository,
                       PasswordEncoder passwordEncoder,
                       HttpSessionSecurityContextRepository securityContextRepository) {
        this.userRepository = userRepository;
        this.studentRepository = studentRepository;
        this.passwordEncoder = passwordEncoder;
        this.securityContextRepository = securityContextRepository;
    }

    public AuthUserView login(LoginRequest req, HttpServletRequest request, HttpServletResponse response) {
        if (req == null || req.username() == null || req.password() == null) {
            throw BizException.badRequest("请输入账号和密码");
        }
        User user = userRepository.findByUsername(req.username().trim())
                .orElseThrow(() -> BizException.unauthorized("账号或密码错误"));
        if (!Boolean.TRUE.equals(user.getEnabled())
                || !passwordEncoder.matches(req.password(), user.getPassword())) {
            throw BizException.unauthorized("账号或密码错误");
        }

        List<GrantedAuthority> authorities = parseAuthorities(user.getAuthorities());
        Authentication authentication = UsernamePasswordAuthenticationToken
                .authenticated(user.getUsername(), null, authorities);

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);

        // 冻结账号仍允许登录查看历史结果，但登录响应会带上冻结标识与提示；
        // 真正的申报拦截在提交接口的服务端再次执行，避免只依赖前端。
        return toView(user, studentOf(user));
    }

    public AuthUserView currentUser(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw BizException.unauthorized("未登录");
        }
        User user = userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> BizException.unauthorized("账号不存在"));
        return toView(user, studentOf(user));
    }

    private EvaluationStudent studentOf(User user) {
        return studentRepository.findByUserId(user.getId()).orElse(null);
    }

    private List<GrantedAuthority> parseAuthorities(String raw) {
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(SimpleGrantedAuthority::new)
                .map(GrantedAuthority.class::cast)
                .toList();
    }

    private AuthUserView toView(User user, EvaluationStudent student) {
        List<String> authorities = Arrays.stream(user.getAuthorities().split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        List<String> labels = new ArrayList<>();
        for (String authority : authorities) {
            String label = authority;
            for (RoleType role : RoleType.values()) {
                if (role.authority().equals(authority)) {
                    label = role.getLabel();
                    break;
                }
            }
            labels.add(label);
        }
        String name = user.getDisplayName();
        String avatar = name == null || name.isEmpty() ? "?" : name.substring(0, 1);
        boolean frozen = student != null && student.isGraduatedFrozen();
        return new AuthUserView(user.getId(), user.getUsername(), name, authorities, labels, avatar,
                frozen,
                frozen ? "FROZEN" : "ACTIVE",
                frozen ? AuthUserView.FROZEN_MESSAGE : null,
                frozen ? student.getFrozenReason() : null,
                frozen ? student.getFrozenAt() : null,
                Boolean.TRUE.equals(user.getMustChangePassword()));
    }

    /** 修改密码：校验原密码、新密码强度与不重复后更新，并清除“必须改密”标记。 */
    public AuthUserView changePassword(Authentication authentication, ChangePasswordRequest req) {
        if (authentication == null || !authentication.isAuthenticated())
            throw BizException.unauthorized("未登录");
        if (req == null) throw BizException.badRequest("请填写原密码与新密码");
        User user = userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> BizException.unauthorized("账号不存在"));
        String oldPassword = req.oldPassword() == null ? "" : req.oldPassword();
        String newPassword = req.newPassword() == null ? "" : req.newPassword();
        if (!passwordEncoder.matches(oldPassword, user.getPassword()))
            throw BizException.badRequest("原密码不正确");
        if (newPassword.length() < 6 || newPassword.length() > 32)
            throw BizException.badRequest("新密码长度需为 6~32 位");
        if (newPassword.trim().length() != newPassword.length())
            throw BizException.badRequest("新密码首尾不能包含空格");
        if (newPassword.equals(oldPassword))
            throw BizException.badRequest("新密码不能与原密码相同");
        if (newPassword.equals(user.getUsername()))
            throw BizException.badRequest("新密码不能与账号（学号/工号）相同");

        user.setPassword(passwordEncoder.encode(newPassword));
        user.setMustChangePassword(false);
        user.setPasswordChangedAt(java.time.Instant.now());
        userRepository.save(user);
        return toView(user, studentOf(user));
    }

    /** 管理员重置为初始密码：账号下次登录必须修改。 */
    public User resetToInitialPassword(User user, String initialPassword) {
        user.setPassword(passwordEncoder.encode(initialPassword));
        user.setMustChangePassword(true);
        user.setPasswordChangedAt(null);
        return userRepository.save(user);
    }
}
