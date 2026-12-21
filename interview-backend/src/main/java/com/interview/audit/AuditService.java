package com.interview.audit;

import com.interview.entity.AuditLog;
import com.interview.mapper.AuditLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 审计日志：只追加，旁路写入（失败记 warn，不影响主业务）。
 * 与业务服务用 @Autowired(required=false) 解耦，单测构造服务时不强制传审计依赖。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditLogMapper auditLogMapper;

    public void log(Long userId, String action, String targetType, Long targetId, String detail) {
        try {
            AuditLog row = new AuditLog();
            row.setUserId(userId);
            row.setAction(action);
            row.setTargetType(targetType);
            row.setTargetId(targetId);
            row.setDetail(detail == null ? null : detail.substring(0, Math.min(detail.length(), 500)));
            row.setCreatedAt(LocalDateTime.now());
            auditLogMapper.insert(row);
        } catch (Exception e) {
            log.warn("审计日志写入失败（不影响业务）: action={}, reason={}", action, e.getMessage());
        }
    }
}
