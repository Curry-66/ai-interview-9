package com.interview.common;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.interview.entity.AuthToken;
import com.interview.entity.SysUser;
import com.interview.mapper.AuthTokenMapper;
import com.interview.mapper.SysUserMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** TokenStore（V9 落库）：发放/解析读库、过期删行、单点与按用户撤销、注销用户拒登 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TokenStoreTest {

    @Mock AuthTokenMapper authTokenMapper;
    @Mock SysUserMapper sysUserMapper;

    private TokenStore store;
    private final ConcurrentHashMap<String, AuthToken> rows = new ConcurrentHashMap<>();

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        assistant.setCurrentNamespace("test");
        TableInfoHelper.initTableInfo(assistant, AuthToken.class);
        TableInfoHelper.initTableInfo(assistant, SysUser.class);
    }

    @BeforeEach
    void setUp() {
        rows.clear();
        store = new TokenStore(authTokenMapper, sysUserMapper);

        when(authTokenMapper.insert(any(AuthToken.class))).thenAnswer(inv -> {
            AuthToken t = inv.getArgument(0);
            rows.put(t.getToken(), t);
            return 1;
        });
        when(authTokenMapper.selectById(any())).thenAnswer(inv -> rows.get((String) inv.getArgument(0)));
        when(authTokenMapper.deleteById(any(String.class))).thenAnswer(inv -> rows.remove((String) inv.getArgument(0)) == null ? 0 : 1);
        when(authTokenMapper.delete(any())).thenAnswer(inv -> rows.values().removeIf(r -> true) ? 1 : 0); // 具体条件见用例内覆写
        when(sysUserMapper.selectById(any())).thenAnswer(inv -> {
            SysUser u = new SysUser();
            u.setId((Long) inv.getArgument(0));
            u.setRole("USER");
            u.setDisplayName("库里名字");
            u.setDeleted(0);
            return u;
        });
    }

    private void issueFor(Long userId, String token) {
        AuthToken row = new AuthToken();
        row.setToken(token);
        row.setUserId(userId);
        row.setExpiresAt(LocalDateTime.now().plusHours(1));
        row.setCreatedAt(LocalDateTime.now());
        rows.put(token, row);
    }

    @Test
    @DisplayName("issue 落库，resolve 从库读用户快照（显示名即时生效）")
    void issueAndResolve() {
        String token = store.issue(new LoginUser(1L, "USER", "小明"));
        assertNotNull(token);
        assertTrue(rows.containsKey(token));
        LoginUser u = store.resolve(token);
        assertNotNull(u);
        assertEquals(1L, u.getUserId());
        assertEquals("USER", u.getRole());
        assertEquals("库里名字", u.getDisplayName());
    }

    @Test
    @DisplayName("无效 / null token 返回 null，不抛异常")
    void resolveUnknown() {
        assertNull(store.resolve("not-a-token"));
        assertNull(store.resolve(null));
        assertDoesNotThrow(() -> store.revoke(null));
    }

    @Test
    @DisplayName("过期 token 拒绝并顺手删行")
    void expiredTokenRejected() {
        issueFor(1L, "expired");
        rows.get("expired").setExpiresAt(LocalDateTime.now().minusSeconds(1));
        assertNull(store.resolve("expired"));
        assertFalse(rows.containsKey("expired"));
    }

    @Test
    @DisplayName("revoke 只删指定 token 行")
    void revokeOne() {
        String t1 = store.issue(new LoginUser(1L, "USER", "a"));
        String t2 = store.issue(new LoginUser(1L, "USER", "a"));
        store.revoke(t1);
        assertNull(store.resolve(t1));
        assertNotNull(store.resolve(t2));
    }

    @Test
    @DisplayName("revokeByUser 按条件删该用户全部行，不影响别人")
    void revokeByUser() {
        when(authTokenMapper.delete(any())).thenAnswer(inv -> {
            int before = rows.size();
            rows.values().removeIf(r -> r.getUserId().equals(7L));
            return before - rows.size();
        });
        String a1 = store.issue(new LoginUser(7L, "USER", "a"));
        String a2 = store.issue(new LoginUser(7L, "USER", "a"));
        String b1 = store.issue(new LoginUser(8L, "USER", "b"));
        store.revokeByUser(7L);
        assertNull(store.resolve(a1));
        assertNull(store.resolve(a2));
        assertNotNull(store.resolve(b1));
    }

    @Test
    @DisplayName("已注销用户残留 token：拒绝并删行（兜底）")
    void deactivatedUserRejected() {
        issueFor(9L, "ghost");
        when(sysUserMapper.selectById(9L)).thenAnswer(inv -> {
            SysUser u = new SysUser();
            u.setId(9L);
            u.setRole("USER");
            u.setDisplayName("已注销");
            u.setDeleted(1);
            return u;
        });
        assertNull(store.resolve("ghost"));
        assertFalse(rows.containsKey("ghost"));
    }
}
