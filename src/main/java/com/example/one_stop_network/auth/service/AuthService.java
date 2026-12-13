package com.example.one_stop_network.auth.service;

import com.example.one_stop_network.auth.dto.AuthUserView;
import com.example.one_stop_network.auth.dto.ChangePasswordRequest;
import com.example.one_stop_network.auth.dto.LoginRequest;
import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.auth.security.PasswordPolicy;
import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.domain.EvaluationStudent;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import com.example.one_stop_network.evaluation.roster.StudentRoleLevel;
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
import java.util.Set;

/**
 * 认证服务：账号密码登录（BCrypt 校验），登录态写入 HTTP Session（Redis）。
 *
 * <p>登录链路的安全约束（改动时一起看）：失败计数与锁定、账号不存在时的等时校验、
 * 登录成功后轮换 sessionId、口令强度统一走 {@link PasswordPolicy}。</p>
 */
@Service
public class AuthService {

    /** 账号不存在时用来消耗等量 CPU 的假哈希（BCrypt 10 轮），仅用于抹平响应时间差异。 */
    private static final String DUMMY_PASSWORD_HASH =
            "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";

    /** 学生侧四级身份对应的 authority，展示时合并成一条标签（见 {@link #roleLabels}）。 */
    private static final Set<String> STUDENT_AUTHORITIES = Set.of(
            "ROLE_STUDENT", "ROLE_CLASS_COMMITTEE", "ROLE_STUDENT_UNION", "ROLE_SCHOOL_UNION");

    private final UserRepository userRepository;
    private final EvaluationStudentRepository studentRepository;
    private final PasswordEncoder passwordEncoder;
    private final HttpSessionSecurityContextRepository securityContextRepository;
    private final LoginAttemptService loginAttempts;

    public AuthService(UserRepository userRepository,
                       EvaluationStudentRepository studentRepository,
                       PasswordEncoder passwordEncoder,
                       HttpSessionSecurityContextRepository securityContextRepository,
                       LoginAttemptService loginAttempts) {
        this.userRepository = userRepository;
        this.studentRepository = studentRepository;
        this.passwordEncoder = passwordEncoder;
        this.securityContextRepository = securityContextRepository;
        this.loginAttempts = loginAttempts;
    }

    public AuthUserView login(LoginRequest req, HttpServletRequest request, HttpServletResponse response) {
        if (req == null || req.username() == null || req.password() == null) {
            throw BizException.badRequest("请输入账号和密码");
        }
        String username = req.username().trim();
        String clientIp = clientIp(request);

        // 1. 先看是否已被锁定：锁定期间不校验口令，避免用口令正确与否探测锁定状态
        loginAttempts.assertNotLocked(username, clientIp);

        User user = userRepository.findByUsername(username).orElse(null);
        // 先做口令校验再判账号状态：禁用账号也走一次 BCrypt，避免用响应时间区分「不存在/被禁用」
        boolean passwordOk = user != null && passwordEncoder.matches(req.password(), user.getPassword());
        boolean matched = passwordOk && Boolean.TRUE.equals(user.getEnabled());
        if (!matched) {
            // 账号不存在时也执行一次 BCrypt 校验，抹平「账号是否存在」的响应时间差异
            if (user == null) {
                passwordEncoder.matches(req.password(), DUMMY_PASSWORD_HASH);
            }
            loginAttempts.recordFailure(username, clientIp);
            throw BizException.unauthorized("账号或密码错误");
        }

        // 2. 登录成功：清空失败计数，登录后轮换会话 ID（防会话固定）
        loginAttempts.recordSuccess(username);
        rotateSessionId(request);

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
        List<String> labels = roleLabels(authorities);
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

    /**
     * 把 authority 翻译成界面展示的角色标签。
     *
     * <p>学生侧的四级身份（普通学生/班委/院学生会/校学生会）只输出最高一级：
     * 账号权限是叠加的，若逐条翻译，一个班委会同时显示“班委”和“普通学生”，
     * 侧栏取第一条时还会把普通学生误显示成更高等级。教职工身份优先于学生身份显示。</p>
     */
    private static List<String> roleLabels(List<String> authorities) {
        List<String> labels = new ArrayList<>();
        boolean staff = false;
        for (RoleType role : RoleType.values()) {
            if (STUDENT_AUTHORITIES.contains(role.authority())) continue;
            if (authorities.contains(role.authority())) {
                labels.add(role.getLabel());
                staff = true;
            }
        }
        if (!staff) {
            String studentLabel = studentLabel(authorities);
            if (studentLabel != null) labels.add(studentLabel);
        }
        // 兜底：出现未登记的自定义 authority 时仍展示原始串，避免前端因空数组显示“未登录”
        return labels.isEmpty() ? authorities : labels;
    }

    /** 学生四级身份取最高一级；没有任何学生 authority 时返回 null。 */
    private static String studentLabel(List<String> authorities) {
        if (authorities.contains("ROLE_SCHOOL_UNION")) return StudentRoleLevel.SCHOOL_UNION.getLabel();
        if (authorities.contains("ROLE_STUDENT_UNION")) return StudentRoleLevel.COLLEGE_UNION.getLabel();
        if (authorities.contains("ROLE_CLASS_COMMITTEE")) return StudentRoleLevel.CLASS_COMMITTEE.getLabel();
        if (authorities.contains("ROLE_STUDENT")) return StudentRoleLevel.STUDENT.getLabel();
        return null;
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
        if (!passwordEncoder.matches(oldPassword, user.getPassword())) {
            throw BizException.badRequest("原密码不正确");
        }
        if (newPassword.equals(oldPassword)) {
            throw BizException.badRequest("新密码不能与原密码相同");
        }
        if (newPassword.equals(user.getUsername())) {
            throw BizException.badRequest("新密码不能与账号（学号/工号）相同");
        }
        PasswordPolicy.validate(user.getUsername(), newPassword);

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

    /**
     * 登录成功后轮换 sessionId，防会话固定：攻击者预先塞给受害者一个已知 sessionId，
     * 受害者登录后该 ID 变成已认证会话，攻击者即可复用。轮换后旧 ID 作废。
     */
    private void rotateSessionId(HttpServletRequest request) {
        try {
            request.changeSessionId();
        } catch (IllegalStateException noSessionYet) {
            // 本次请求本来就没有会话（首次登录），没有可轮换的对象
        }
    }

    /**
     * 客户端 IP：nginx 反代后需要 {@code server.forward-headers-strategy=native} 才能还原真实地址，
     * 还原后 getRemoteAddr 即为客户端 IP。直接暴露在公网时不要信任 X-Forwarded-For（可伪造）。
     */
    private String clientIp(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        return remote == null || remote.isBlank() ? "unknown" : remote;
    }
}
