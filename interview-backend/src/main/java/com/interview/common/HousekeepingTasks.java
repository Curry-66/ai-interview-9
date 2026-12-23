package com.interview.common;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.interview.entity.AuditLog;
import com.interview.entity.AuthToken;
import com.interview.mapper.AuditLogMapper;
import com.interview.mapper.AuthTokenMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 每日定时清理（03:30）：过期登录 token、90 天前审计日志。
 * audit_log 只增不删，长跑必然膨胀；token 过期行在 resolve 时顺手删，这里兜底。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HousekeepingTasks {

    private static final int AUDIT_RETENTION_DAYS = 90;

    private final AuthTokenMapper authTokenMapper;
    private final AuditLogMapper auditLogMapper;

    @Scheduled(cron = "0 30 3 * * ?")
    public void cleanup() {
        LocalDateTime now = LocalDateTime.now();
        int tokens = authTokenMapper.delete(new LambdaQueryWrapper<AuthToken>()
                .lt(AuthToken::getExpiresAt, now));
        int audits = auditLogMapper.delete(new LambdaQueryWrapper<AuditLog>()
                .lt(AuditLog::getCreatedAt, now.minusDays(AUDIT_RETENTION_DAYS)));
        log.info("定时清理完成：过期 token {} 行、{} 天前审计日志 {} 行", tokens, AUDIT_RETENTION_DAYS, audits);
    }
}
