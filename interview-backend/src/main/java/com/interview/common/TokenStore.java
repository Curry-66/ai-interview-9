package com.interview.common;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 内存 TokenStore（项目一同款）：token=UUID，有效期 24h，登出即移除。
 * 服务重启全体失效——课程项目可接受（契约 /auth/logout 描述）。
 */
@Component
public class TokenStore {
    private static final long TTL_SECONDS = 24 * 3600;

    private record Entry(LoginUser user, Instant expiresAt) {}

    private final Map<String, Entry> store = new ConcurrentHashMap<>();

    public String issue(LoginUser user) {
        String token = java.util.UUID.randomUUID().toString();
        store.put(token, new Entry(user, Instant.now().plusSeconds(TTL_SECONDS)));
        return token;
    }

    /** 无效/过期返回 null；过期顺手清理 */
    public LoginUser resolve(String token) {
        if (token == null) return null;
        Entry e = store.get(token);
        if (e == null) return null;
        if (e.expiresAt().isBefore(Instant.now())) {
            store.remove(token);
            return null;
        }
        return e.user();
    }

    public void revoke(String token) {
        if (token != null) store.remove(token);
    }

    /** 撤销某用户全部活跃 token（账号注销用）：ConcurrentHashMap 遍历安全 */
    public void revokeByUser(Long userId) {
        store.entrySet().removeIf(e -> e.getValue().user().getUserId().equals(userId));
    }

    /**
     * 用户改了显示名：活跃 token 里缓存的 LoginUser 快照要同步，
     * 否则改完名下一条请求仍用旧名。仅撤销除外，不打断登录态。
     */
    public void refreshDisplayName(Long userId, String displayName) {
        store.values().forEach(e -> {
            LoginUser u = e.user();
            if (u.getUserId().equals(userId)) u.setDisplayName(displayName);
        });
    }
}
