package com.interview.session;

import com.interview.common.LoginContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** R1 历史会话证据包：只读，身份只从 Bearer Token 解析。 */
@RestController
@RequestMapping("/api/v1/sessions")
@RequiredArgsConstructor
public class EvidenceController {

    private final EvidenceService evidenceService;

    @GetMapping("/{sessionId}/evidence")
    public Map<String, Object> evidence(@PathVariable Long sessionId) {
        return evidenceService.evidence(LoginContext.userId(), sessionId);
    }
}
