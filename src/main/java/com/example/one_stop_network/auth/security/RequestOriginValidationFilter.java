package com.example.one_stop_network.auth.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * CSRF 防护：对「会改变状态」的 /api/** 请求做 Origin / Referer 同源校验。
 *
 * <p>为什么不是 Token 方案：本项目有三类客户端（浏览器 SPA、Capacitor 安卓容器、脚本联调），
 * 上 token 需要同时改三处，且 App 内的原生 HTTP 请求跨域策略更麻烦。同源校验的等价效果是：
 * 浏览器发起的跨站 POST 一定带对方 Origin，直接拒掉；而真正的同源请求、安卓原生请求
 * （不带 Origin/Referer）照常放行。配合 {@code SameSite=Strict} 的会话 Cookie 构成双保险。</p>
 *
 * <p>校验规则：</p>
 * <ol>
 *   <li>Origin 存在 → 必须命中 {@code app.security.allowed-origins} 或与本次请求自身同源；</li>
 *   <li>只有 Referer → 取 Referer 的 scheme://host:port 按上面同样的规则判定；</li>
 *   <li>两者都没有 → 放行（原生客户端、curl 联调）。</li>
 * </ol>
 *
 * <p>生产环境部署在 nginx 之后时，必须设置 {@code FORWARD_HEADERS_STRATEGY=native}，
 * 否则服务端看到的自身源是 http://127.0.0.1:8080，会把正常 POST 全部拒掉。</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class RequestOriginValidationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestOriginValidationFilter.class);

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    private final boolean enabled;
    private final Set<String> allowedOrigins;

    public RequestOriginValidationFilter(
            @Value("${app.security.csrf-origin-check:true}") boolean enabled,
            @Value("${app.security.allowed-origins:}") String allowedOrigins) {
        this.enabled = enabled;
        this.allowedOrigins = new LinkedHashSet<>();
        if (allowedOrigins != null) {
            Arrays.stream(allowedOrigins.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .map(this::normalize)
                    .forEach(this.allowedOrigins::add);
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!enabled) return true;
        if (SAFE_METHODS.contains(request.getMethod())) return true;
        String uri = request.getRequestURI();
        // 只保护业务接口；actuator、静态资源、错误页不在此列
        return uri == null || !uri.startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String origin = trimToNull(request.getHeader("Origin"));
        String source = origin != null ? origin : originOfReferer(trimToNull(request.getHeader("Referer")));
        if (source != null && !isSameOrigin(source, request)) {
            log.warn("拒绝跨站写请求: method={} uri={} origin={} referer={} serverOrigin={}",
                    request.getMethod(), request.getRequestURI(), origin,
                    request.getHeader("Referer"), serverOrigin(request));
            writeForbidden(response);
            return;
        }
        filterChain.doFilter(request, response);
    }

    private boolean isSameOrigin(String source, HttpServletRequest request) {
        String normalized = normalize(source);
        if (normalized.isEmpty()) return false;
        if (allowedOrigins.contains(normalized)) return true;
        return normalized.equals(serverOrigin(request));
    }

    /** 本次请求自身的源：nginx 下通过 ForwardedHeaderFilter 还原为 https://域名。 */
    private String serverOrigin(HttpServletRequest request) {
        String scheme = request.getScheme();
        String host = request.getServerName();
        int port = request.getServerPort();
        boolean defaultPort = ("https".equalsIgnoreCase(scheme) && port == 443)
                || ("http".equalsIgnoreCase(scheme) && port == 80);
        return defaultPort ? scheme.toLowerCase(Locale.ROOT) + "://" + host.toLowerCase(Locale.ROOT)
                : scheme.toLowerCase(Locale.ROOT) + "://" + host.toLowerCase(Locale.ROOT) + ":" + port;
    }

    private String originOfReferer(String referer) {
        if (referer == null) return null;
        int schemeEnd = referer.indexOf("://");
        if (schemeEnd < 0) return null;
        int pathStart = referer.indexOf('/', schemeEnd + 3);
        return pathStart < 0 ? referer : referer.substring(0, pathStart);
    }

    /** 去掉末尾斜杠、统一小写，便于比较。 */
    private String normalize(String value) {
        if (value == null) return "";
        String v = value.trim().toLowerCase(Locale.ROOT);
        while (v.endsWith("/")) {
            v = v.substring(0, v.length() - 1);
        }
        return v;
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String v = value.trim();
        return v.isEmpty() ? null : v;
    }

    private void writeForbidden(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":403,\"message\":\"非法请求来源，已拒绝\"}");
        response.getWriter().flush();
    }
}
