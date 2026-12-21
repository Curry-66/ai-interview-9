package com.interview.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** TokenStore：内存发放 / 过期清理入口 / 单点撤销 / 按用户撤销 / 改显示名同步快照 */
class TokenStoreTest {

    @Test
    @DisplayName("issue 发放随机 token，resolve 能取回同一用户")
    void issueAndResolve() {
        TokenStore store = new TokenStore();
        String token = store.issue(new LoginUser(1L, "USER", "小明"));
        assertNotNull(token);
        LoginUser u = store.resolve(token);
        assertNotNull(u);
        assertEquals(1L, u.getUserId());
        assertEquals("USER", u.getRole());
        assertEquals("小明", u.getDisplayName());
    }

    @Test
    @DisplayName("无效 / null token 返回 null，不抛异常")
    void resolveUnknown() {
        TokenStore store = new TokenStore();
        assertNull(store.resolve("not-a-token"));
        assertNull(store.resolve(null));
        assertDoesNotThrow(() -> store.revoke(null));
    }

    @Test
    @DisplayName("revoke 只撤销指定 token")
    void revokeOne() {
        TokenStore store = new TokenStore();
        String t1 = store.issue(new LoginUser(1L, "USER", "a"));
        String t2 = store.issue(new LoginUser(1L, "USER", "a"));
        store.revoke(t1);
        assertNull(store.resolve(t1));
        assertNotNull(store.resolve(t2));
    }

    @Test
    @DisplayName("revokeByUser 撤销该用户全部 token，不影响别人")
    void revokeByUser() {
        TokenStore store = new TokenStore();
        String a1 = store.issue(new LoginUser(7L, "USER", "a"));
        String a2 = store.issue(new LoginUser(7L, "USER", "a"));
        String b1 = store.issue(new LoginUser(8L, "USER", "b"));
        store.revokeByUser(7L);
        assertNull(store.resolve(a1));
        assertNull(store.resolve(a2));
        assertNotNull(store.resolve(b1));
    }

    @Test
    @DisplayName("refreshDisplayName 同步活跃 token 里的用户快照")
    void refreshDisplayName() {
        TokenStore store = new TokenStore();
        String t = store.issue(new LoginUser(2L, "USER", "旧名"));
        String other = store.issue(new LoginUser(3L, "USER", "别人"));
        store.refreshDisplayName(2L, "新名");
        assertEquals("新名", store.resolve(t).getDisplayName());
        assertEquals("别人", store.resolve(other).getDisplayName());
    }
}
