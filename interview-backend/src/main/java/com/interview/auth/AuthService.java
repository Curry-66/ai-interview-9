package com.interview.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.interview.audit.AuditService;
import com.interview.common.BizException;
import com.interview.common.LoginUser;
import com.interview.common.TokenStore;
import com.interview.entity.SysUser;
import com.interview.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final SysUserMapper sysUserMapper;
    private final TokenStore tokenStore;
    private final PasswordEncoder passwordEncoder;

    /** 审计旁路：单测直接构造服务时为 null，不阻断测试 */
    @Autowired(required = false)
    private AuditService auditService;

    /** 注册固定写 USER（管理员走种子账号，契约 /auth/register） */
    @Transactional
    public AuthDto.LoginResp register(AuthDto.RegisterReq req) {
        Long count = sysUserMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getEmail, req.getEmail()));
        if (count > 0) {
            throw BizException.conflict("EMAIL_TAKEN", "该邮箱已注册");
        }
        SysUser u = new SysUser();
        u.setEmail(req.getEmail());
        u.setPasswordHash(passwordEncoder.encode(req.getPassword()));
        u.setDisplayName(req.getDisplayName());
        u.setRole("USER");
        u.setCreatedAt(LocalDateTime.now());
        sysUserMapper.insert(u);
        AuthDto.LoginResp resp = issue(u);
        audit(u.getId(), "REGISTER", "SYS_USER", u.getId(), u.getEmail());
        return resp;
    }

    /** 401 不区分邮箱/密码哪项错（防枚举探测，契约 /auth/login）；已注销账号明确提示 */
    @Transactional
    public AuthDto.LoginResp login(AuthDto.LoginReq req) {
        SysUser u = sysUserMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getEmail, req.getEmail()));
        if (u != null && u.getDeleted() != null && u.getDeleted() == 1) {
            throw BizException.unauthorized("该账号已注销");
        }
        if (u == null || !passwordEncoder.matches(req.getPassword(), u.getPasswordHash())) {
            throw BizException.unauthorized("邮箱或密码错误");
        }
        u.setLastLoginAt(LocalDateTime.now());
        sysUserMapper.updateById(u);
        audit(u.getId(), "LOGIN", "SYS_USER", u.getId(), null);
        return issue(u);
    }

    public void logout(String token) {
        tokenStore.revoke(token);
    }

    /**
     * 注销账号（软删）：登录入口永久关闭，历史会话/报告保留（历史不可变红线）。
     * 邮箱仍被占用（uk 约束），需重新使用需管理端处理；全部活跃 token 立即失效。
     */
    @Transactional
    public void deactivate(LoginUser user, String token) {
        SysUser u = sysUserMapper.selectById(user.getUserId());
        if (u != null) {
            u.setDeleted(1);
            sysUserMapper.updateById(u);
        }
        tokenStore.revokeByUser(user.getUserId());
        tokenStore.revoke(token);
        audit(user.getUserId(), "DEACTIVATE", "SYS_USER", user.getUserId(), null);
    }

    public AuthDto.MeResp me(LoginUser user) {
        SysUser u = sysUserMapper.selectById(user.getUserId());
        AuthDto.MeResp resp = new AuthDto.MeResp();
        resp.setUserId(u.getId());
        resp.setEmail(u.getEmail());
        resp.setDisplayName(u.getDisplayName());
        resp.setRole(u.getRole());
        resp.setCreatedAt(fmt(u.getCreatedAt()));
        resp.setLastLoginAt(fmt(u.getLastLoginAt()));
        return resp;
    }

    /** 改显示名：同步刷新 token 内的 LoginUser 快照，避免旧名继续出现在拦截器上下文 */
    @Transactional
    public AuthDto.MeResp updateProfile(LoginUser user, AuthDto.UpdateProfileReq req) {
        SysUser u = requireActive(user);
        u.setDisplayName(req.getDisplayName().trim());
        sysUserMapper.updateById(u);
        tokenStore.refreshDisplayName(u.getId(), u.getDisplayName());
        audit(u.getId(), "UPDATE_PROFILE", "SYS_USER", u.getId(), u.getDisplayName());
        return me(user);
    }

    /**
     * 改密码：校验当前密码 → 写入新 hash → 撤销该用户全部 token。
     * 撤销是刻意的：密码变更意味着凭据轮换，其它端必须重新登录。
     */
    @Transactional
    public void changePassword(LoginUser user, AuthDto.ChangePasswordReq req) {
        SysUser u = requireActive(user);
        if (!passwordEncoder.matches(req.getCurrentPassword(), u.getPasswordHash())) {
            throw BizException.badRequest("PASSWORD_MISMATCH", "当前密码不对，再确认一下");
        }
        if (passwordEncoder.matches(req.getNewPassword(), u.getPasswordHash())) {
            throw BizException.badRequest("PASSWORD_UNCHANGED", "新密码和当前密码一样，换一个");
        }
        u.setPasswordHash(passwordEncoder.encode(req.getNewPassword()));
        sysUserMapper.updateById(u);
        tokenStore.revokeByUser(u.getId());
        audit(u.getId(), "CHANGE_PASSWORD", "SYS_USER", u.getId(), null);
    }

    private SysUser requireActive(LoginUser user) {
        SysUser u = sysUserMapper.selectById(user.getUserId());
        if (u == null || (u.getDeleted() != null && u.getDeleted() == 1)) {
            throw BizException.unauthorized("账号不存在或已注销");
        }
        return u;
    }

    private void audit(Long userId, String action, String targetType, Long targetId, String detail) {
        if (auditService != null) auditService.log(userId, action, targetType, targetId, detail);
    }

    private static String fmt(LocalDateTime t) {
        return t == null ? null : t.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }

    private AuthDto.LoginResp issue(SysUser u) {
        AuthDto.LoginResp resp = new AuthDto.LoginResp();
        resp.setToken(tokenStore.issue(new LoginUser(u.getId(), u.getRole(), u.getDisplayName())));
        resp.setRole(u.getRole());
        resp.setDisplayName(u.getDisplayName());
        return resp;
    }
}
