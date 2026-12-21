package com.interview.auth;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.interview.common.BizException;
import com.interview.common.LoginUser;
import com.interview.common.TokenStore;
import com.interview.entity.SysUser;
import com.interview.mapper.SysUserMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** AuthService：注册/登录/注销/改密/资料的红线与错误码（不启 Spring，纯 Mockito） */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuthServiceTest {

    @Mock SysUserMapper sysUserMapper;
    @Mock TokenStore tokenStore;
    @Mock PasswordEncoder passwordEncoder;

    private AuthService service;
    private final LoginUser login = new LoginUser(1L, "USER", "小明");

    @BeforeAll
    static void initTableInfoCache() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        assistant.setCurrentNamespace("test");
        TableInfoHelper.initTableInfo(assistant, SysUser.class);
    }

    @BeforeEach
    void setUp() {
        service = new AuthService(sysUserMapper, tokenStore, passwordEncoder);
        when(passwordEncoder.encode(anyString())).thenAnswer(inv -> "ENC(" + inv.getArgument(0) + ")");
        when(tokenStore.issue(any())).thenReturn("tok-1");
    }

    private static SysUser user(long id, String email, String name) {
        SysUser u = new SysUser();
        u.setId(id);
        u.setEmail(email);
        u.setPasswordHash("ENC(pass12345)");
        u.setDisplayName(name);
        u.setRole("USER");
        u.setDeleted(0);
        u.setCreatedAt(LocalDateTime.of(2026, 11, 1, 9, 30));
        return u;
    }

    private static AuthDto.RegisterReq reg(String email) {
        AuthDto.RegisterReq r = new AuthDto.RegisterReq();
        r.setEmail(email);
        r.setPassword("pass12345");
        r.setDisplayName("小明");
        return r;
    }

    private static AuthDto.LoginReq loginReq(String email, String pwd) {
        AuthDto.LoginReq r = new AuthDto.LoginReq();
        r.setEmail(email);
        r.setPassword(pwd);
        return r;
    }

    @Test
    @DisplayName("注册成功：固定 USER 角色、密码只存 hash、返回 token")
    void registerSuccess() {
        when(sysUserMapper.selectCount(any())).thenReturn(0L);
        AuthDto.LoginResp resp = service.register(reg("a@test.local"));

        assertEquals("tok-1", resp.getToken());
        assertEquals("USER", resp.getRole());
        assertEquals("小明", resp.getDisplayName());

        ArgumentCaptor<SysUser> cap = ArgumentCaptor.forClass(SysUser.class);
        verify(sysUserMapper).insert(cap.capture());
        SysUser saved = cap.getValue();
        assertEquals("a@test.local", saved.getEmail());
        assertEquals("ENC(pass12345)", saved.getPasswordHash());
        assertEquals("USER", saved.getRole());
        assertNotNull(saved.getCreatedAt());
    }

    @Test
    @DisplayName("重复邮箱注册 409 EMAIL_TAKEN，不落库不发 token")
    void registerDuplicateEmail() {
        when(sysUserMapper.selectCount(any())).thenReturn(1L);
        BizException ex = assertThrows(BizException.class, () -> service.register(reg("dup@test.local")));
        assertEquals(409, ex.getStatus().value());
        assertEquals("EMAIL_TAKEN", ex.getCode());
        verify(sysUserMapper, never()).insert(any(SysUser.class));
        verify(tokenStore, never()).issue(any());
    }

    @Test
    @DisplayName("登录成功：更新 lastLoginAt 并签发 token")
    void loginSuccess() {
        SysUser u = user(1L, "a@test.local", "小明");
        when(sysUserMapper.selectOne(any())).thenReturn(u);
        when(passwordEncoder.matches("pass12345", u.getPasswordHash())).thenReturn(true);

        AuthDto.LoginResp resp = service.login(loginReq("a@test.local", "pass12345"));
        assertEquals("tok-1", resp.getToken());
        assertEquals("USER", resp.getRole());
        assertNotNull(u.getLastLoginAt());
        verify(sysUserMapper).updateById(u);
    }

    @Test
    @DisplayName("邮箱不存在或密码错误：统一 401，不泄露哪项错")
    void loginWrongCredentials() {
        when(sysUserMapper.selectOne(any())).thenReturn(null);
        BizException ex1 = assertThrows(BizException.class, () -> service.login(loginReq("no@test.local", "pass12345")));
        assertEquals(401, ex1.getStatus().value());
        assertEquals("邮箱或密码错误", ex1.getMessage());

        SysUser u = user(1L, "a@test.local", "小明");
        when(sysUserMapper.selectOne(any())).thenReturn(u);
        when(passwordEncoder.matches("wrong", u.getPasswordHash())).thenReturn(false);
        BizException ex2 = assertThrows(BizException.class, () -> service.login(loginReq("a@test.local", "wrong")));
        assertEquals(401, ex2.getStatus().value());
        assertEquals("邮箱或密码错误", ex2.getMessage());
        verify(tokenStore, never()).issue(any());
    }

    @Test
    @DisplayName("已注销账号登录 401 且提示明确")
    void loginDeactivated() {
        SysUser u = user(1L, "a@test.local", "小明");
        u.setDeleted(1);
        when(sysUserMapper.selectOne(any())).thenReturn(u);
        BizException ex = assertThrows(BizException.class, () -> service.login(loginReq("a@test.local", "pass12345")));
        assertEquals(401, ex.getStatus().value());
        assertTrue(ex.getMessage().contains("注销"));
        verify(passwordEncoder, never()).matches(anyString(), anyString());
    }

    @Test
    @DisplayName("logout 撤销当前 token")
    void logout() {
        service.logout("tok-1");
        verify(tokenStore).revoke("tok-1");
    }

    @Test
    @DisplayName("注销账号：软删 deleted=1，撤销全部 token")
    void deactivate() {
        SysUser u = user(1L, "a@test.local", "小明");
        when(sysUserMapper.selectById(1L)).thenReturn(u);
        service.deactivate(login, "tok-1");
        assertEquals(1, u.getDeleted());
        verify(sysUserMapper).updateById(u);
        verify(tokenStore).revokeByUser(1L);
        verify(tokenStore).revoke("tok-1");
    }

    @Test
    @DisplayName("me 映射字段并格式化时间")
    void me() {
        SysUser u = user(1L, "a@test.local", "小明");
        u.setLastLoginAt(LocalDateTime.of(2026, 12, 21, 14, 5));
        when(sysUserMapper.selectById(1L)).thenReturn(u);
        AuthDto.MeResp me = service.me(login);
        assertEquals(1L, me.getUserId());
        assertEquals("a@test.local", me.getEmail());
        assertEquals("小明", me.getDisplayName());
        assertEquals("USER", me.getRole());
        assertEquals("2026-11-01 09:30", me.getCreatedAt());
        assertEquals("2026-12-21 14:05", me.getLastLoginAt());
    }

    @Test
    @DisplayName("改显示名：去首尾空格后落库，并同步 token 快照")
    void updateProfile() {
        SysUser u = user(1L, "a@test.local", "小明");
        when(sysUserMapper.selectById(1L)).thenReturn(u);
        AuthDto.UpdateProfileReq req = new AuthDto.UpdateProfileReq();
        req.setDisplayName("  新名字  ");
        AuthDto.MeResp me = service.updateProfile(login, req);
        assertEquals("新名字", u.getDisplayName());
        assertEquals("新名字", me.getDisplayName());
        verify(sysUserMapper).updateById(u);
        verify(tokenStore).refreshDisplayName(1L, "新名字");
    }

    @Test
    @DisplayName("已注销账号改资料 401")
    void updateProfileDeactivated() {
        SysUser u = user(1L, "a@test.local", "小明");
        u.setDeleted(1);
        when(sysUserMapper.selectById(1L)).thenReturn(u);
        AuthDto.UpdateProfileReq req = new AuthDto.UpdateProfileReq();
        req.setDisplayName("新名字");
        BizException ex = assertThrows(BizException.class, () -> service.updateProfile(login, req));
        assertEquals(401, ex.getStatus().value());
        verify(sysUserMapper, never()).updateById(any(SysUser.class));
    }

    @Test
    @DisplayName("改密码：当前密码不对 400 PASSWORD_MISMATCH")
    void changePasswordWrongCurrent() {
        SysUser u = user(1L, "a@test.local", "小明");
        when(sysUserMapper.selectById(1L)).thenReturn(u);
        when(passwordEncoder.matches("wrongpass", u.getPasswordHash())).thenReturn(false);
        BizException ex = assertThrows(BizException.class, () -> service.changePassword(login, pwdReq("wrongpass", "newpass123")));
        assertEquals(400, ex.getStatus().value());
        assertEquals("PASSWORD_MISMATCH", ex.getCode());
        verify(tokenStore, never()).revokeByUser(anyLong());
    }

    @Test
    @DisplayName("改密码：新旧密码相同 400 PASSWORD_UNCHANGED")
    void changePasswordUnchanged() {
        SysUser u = user(1L, "a@test.local", "小明");
        when(sysUserMapper.selectById(1L)).thenReturn(u);
        when(passwordEncoder.matches("pass12345", u.getPasswordHash())).thenReturn(true);
        when(passwordEncoder.matches("pass12345", u.getPasswordHash())).thenReturn(true);
        // 当前密码校验与“新旧相同”校验都走 matches(明文, 旧hash)
        BizException ex = assertThrows(BizException.class, () -> service.changePassword(login, pwdReq("pass12345", "pass12345")));
        assertEquals(400, ex.getStatus().value());
        assertEquals("PASSWORD_UNCHANGED", ex.getCode());
        verify(sysUserMapper, never()).updateById(any(SysUser.class));
    }

    @Test
    @DisplayName("改密码成功：写入新 hash 并撤销该用户全部 token")
    void changePasswordSuccess() {
        SysUser u = user(1L, "a@test.local", "小明");
        when(sysUserMapper.selectById(1L)).thenReturn(u);
        when(passwordEncoder.matches("pass12345", u.getPasswordHash())).thenReturn(true);
        when(passwordEncoder.matches("newpass123", u.getPasswordHash())).thenReturn(false);
        service.changePassword(login, pwdReq("pass12345", "newpass123"));
        assertEquals("ENC(newpass123)", u.getPasswordHash());
        verify(sysUserMapper).updateById(u);
        verify(tokenStore).revokeByUser(1L);
    }

    private static AuthDto.ChangePasswordReq pwdReq(String cur, String next) {
        AuthDto.ChangePasswordReq r = new AuthDto.ChangePasswordReq();
        r.setCurrentPassword(cur);
        r.setNewPassword(next);
        return r;
    }
}
