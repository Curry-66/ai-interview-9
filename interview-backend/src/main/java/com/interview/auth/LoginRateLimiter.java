package com.interview.auth;

import com.interview.common.BizException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 登录/注册防爆破限流（纯内存滑动窗口，不引第三方依赖）：
 * 同一「IP + 邮箱」1 分钟内最多 5 次尝试，超限 429 TOO_MANY_ATTEMPTS。
 * 仅保护 register/login 两个白名单入口；成功登录清空计数，避免正常用户被误伤。
 */
@Component
public class LoginRateLimiter {

    private static final int LIMIT = 5;
    private static final Duration WINDOW = Duration.ofMinutes(1);

    private final Map<String, Deque<Instant>> hits = new ConcurrentHashMap<>();

    /** 超限抛 429；未超限记录一次尝试 */
    public void checkAndRecord(String key) {
        Deque<Instant> deque = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
        Instant now = Instant.now();
        synchronized (deque) {
            while (!deque.isEmpty() && deque.peekFirst().isBefore(now.minus(WINDOW))) {
                deque.pollFirst();
            }
            if (deque.size() >= LIMIT) {
                throw new BizException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_ATTEMPTS",
                        "尝试太频繁了，请一分钟后再试");
            }
            deque.addLast(now);
        }
    }

    /** 登录/注册成功后清空该 key 的计数 */
    public void clear(String key) {
        if (key != null) hits.remove(key);
    }

    /** 限流键：IP + 邮箱（邮箱缺失时退化为仅 IP） */
    public static String keyOf(String ip, String email) {
        return (ip == null ? "unknown" : ip) + "|" + (email == null ? "-" : email.toLowerCase());
    }
}
