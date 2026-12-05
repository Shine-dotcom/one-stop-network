package com.example.one_stop_network.auth.service;

import com.example.one_stop_network.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * 登录失败计数与锁定（防口令爆破）。
 *
 * <p>两个维度同时计数：</p>
 * <ul>
 *   <li>账号维度：窗口期内失败达到阈值即锁定该账号，避免针对单个学号/工号的爆破；</li>
 *   <li>IP 维度：阈值更高，避免攻击者换账号刷、同时不误伤同一出口 IP 下的正常用户。</li>
 * </ul>
 *
 * <p>计数落在 Redis 上，多实例部署天然共享；Redis 不可用时 <b>放行登录</b>（fail-open），
 * 因为把整套系统锁死比短暂失去防爆破更糟，异常会打日志。</p>
 */
@Service
public class LoginAttemptService {

    private static final Logger log = LoggerFactory.getLogger(LoginAttemptService.class);

    private static final String USER_KEY_PREFIX = "auth:fail:user:";
    private static final String IP_KEY_PREFIX = "auth:fail:ip:";

    private final StringRedisTemplate redis;
    private final int maxFailures;
    private final int ipMaxFailures;
    private final Duration window;

    public LoginAttemptService(StringRedisTemplate redis,
                               @Value("${app.security.login.max-failures:5}") int maxFailures,
                               @Value("${app.security.login.ip-max-failures:30}") int ipMaxFailures,
                               @Value("${app.security.login.window-minutes:15}") long windowMinutes) {
        this.redis = redis;
        this.maxFailures = Math.max(1, maxFailures);
        this.ipMaxFailures = Math.max(this.maxFailures, ipMaxFailures);
        this.window = Duration.ofMinutes(Math.max(1, windowMinutes));
    }

    /** 登录前调用：已锁定则直接拒绝，不校验口令，避免用正确口令试探锁定状态。 */
    public void assertNotLocked(String username, String ip) {
        long userWait = remainingSeconds(userKey(username), maxFailures);
        if (userWait > 0) {
            throw new BizException(429, "登录失败次数过多，请 " + toMinutes(userWait) + " 分钟后再试");
        }
        long ipWait = remainingSeconds(ipKey(ip), ipMaxFailures);
        if (ipWait > 0) {
            throw new BizException(429, "当前网络登录失败次数过多，请 " + toMinutes(ipWait) + " 分钟后再试");
        }
    }

    public void recordFailure(String username, String ip) {
        increment(userKey(username));
        increment(ipKey(ip));
    }

    public void recordSuccess(String username) {
        try {
            redis.delete(userKey(username));
        } catch (RuntimeException ex) {
            log.warn("清除登录失败计数失败，account={}", mask(username), ex);
        }
    }

    private long remainingSeconds(String key, int threshold) {
        try {
            String raw = redis.opsForValue().get(key);
            if (raw == null) return 0;
            int count;
            try {
                count = Integer.parseInt(raw);
            } catch (NumberFormatException ex) {
                return 0;
            }
            if (count < threshold) return 0;
            Long ttl = redis.getExpire(key, TimeUnit.SECONDS);
            return ttl == null || ttl <= 0 ? window.toSeconds() : ttl;
        } catch (RuntimeException ex) {
            // Redis 故障时 fail-open，只记日志
            log.warn("读取登录失败计数失败，key={}，本次放行", key, ex);
            return 0;
        }
    }

    private void increment(String key) {
        try {
            Long count = redis.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redis.expire(key, window);
            }
        } catch (RuntimeException ex) {
            log.warn("写入登录失败计数失败，key={}，本次放行", key, ex);
        }
    }

    private String userKey(String username) {
        return USER_KEY_PREFIX + (username == null ? "" : username.trim().toLowerCase(Locale.ROOT));
    }

    private String ipKey(String ip) {
        return IP_KEY_PREFIX + (ip == null || ip.isBlank() ? "unknown" : ip.trim());
    }

    private long toMinutes(long seconds) {
        return Math.max(1, (seconds + 59) / 60);
    }

    /** 日志里不打印完整账号，避免把学号写进日志。 */
    private String mask(String username) {
        if (username == null || username.length() <= 2) return "**";
        return username.charAt(0) + "***" + username.charAt(username.length() - 1);
    }
}
