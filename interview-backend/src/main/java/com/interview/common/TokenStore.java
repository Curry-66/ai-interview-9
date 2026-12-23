package com.interview.common;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.interview.entity.AuthToken;
import com.interview.entity.SysUser;
import com.interview.mapper.AuthTokenMapper;
import com.interview.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 数据库 TokenStore（V9 起替代内存实现）：token=UUID 落库，有效期 24h。
 * 服务重启登录态不丢；resolve 每次从库读用户快照，改显示名即时生效。
 * 撤销语义：登出删单行；改密/注销 revokeByUser 删全部行；过期行由定时任务清理。
 */
@Component
@RequiredArgsConstructor
public class TokenStore {
    private static final long TTL_SECONDS = 24 * 3600;

    private final AuthTokenMapper authTokenMapper;
    private final SysUserMapper sysUserMapper;

    public String issue(LoginUser user) {
        String token = UUID.randomUUID().toString();
        AuthToken row = new AuthToken();
        row.setToken(token);
        row.setUserId(user.getUserId());
        row.setExpiresAt(LocalDateTime.now().plusSeconds(TTL_SECONDS));
        row.setCreatedAt(LocalDateTime.now());
        authTokenMapper.insert(row);
        return token;
    }

    /** 无效/过期返回 null；过期顺手删行。注销用户残留 token 同样拒绝 */
    public LoginUser resolve(String token) {
        if (token == null) return null;
        AuthToken row = authTokenMapper.selectById(token);
        if (row == null) return null;
        if (row.getExpiresAt().isBefore(LocalDateTime.now())) {
            authTokenMapper.deleteById(token);
            return null;
        }
        SysUser u = sysUserMapper.selectById(row.getUserId());
        if (u == null || (u.getDeleted() != null && u.getDeleted() == 1)) {
            authTokenMapper.deleteById(token);
            return null;
        }
        return new LoginUser(u.getId(), u.getRole(), u.getDisplayName());
    }

    public void revoke(String token) {
        if (token != null) authTokenMapper.deleteById(token);
    }

    /** 撤销某用户全部活跃 token（改密/注销用） */
    public void revokeByUser(Long userId) {
        authTokenMapper.delete(new LambdaQueryWrapper<AuthToken>()
                .eq(AuthToken::getUserId, userId));
    }
}
