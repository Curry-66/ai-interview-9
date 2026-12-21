package com.interview.audit;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.interview.common.BizException;
import com.interview.common.LoginContext;
import com.interview.entity.AuditLog;
import com.interview.mapper.AuditLogMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 审计日志只读查询：不传 page/size 返回 List；传了返回分页对象（兼容旧客户端） */
@RestController
@RequestMapping("/api/v1/me/audit-log")
@RequiredArgsConstructor
public class AuditController {

    private final AuditLogMapper auditLogMapper;

    @GetMapping
    public Object list(@RequestParam(required = false) String action,
                       @RequestParam(required = false) Integer page,
                       @RequestParam(required = false) Integer size) {
        if (page == null && size == null) {
            return auditLogMapper.selectList(wrapper(action));
        }
        int p = page == null ? 1 : page;
        int s = size == null ? 20 : size;
        if (p < 1 || s < 1 || s > 100) throw BizException.badRequest("page 从 1 起，size 范围 1–100");
        Page<AuditLog> result = auditLogMapper.selectPage(new Page<>(p, s), wrapper(action));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("records", result.getRecords());
        out.put("total", result.getTotal());
        out.put("page", p);
        out.put("size", s);
        return out;
    }

    private LambdaQueryWrapper<AuditLog> wrapper(String action) {
        return new LambdaQueryWrapper<AuditLog>()
                .eq(LoginContext.userId() != null, AuditLog::getUserId, LoginContext.userId())
                .eq(action != null && !action.isBlank(), AuditLog::getAction, action)
                .orderByDesc(AuditLog::getCreatedAt)
                .orderByDesc(AuditLog::getId);
    }
}
