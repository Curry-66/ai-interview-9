package com.interview.jd;

import com.interview.common.LoginContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/** JD 匹配定制组卷（第五条业务流程，V12） */
@RestController
@RequiredArgsConstructor
public class JdController {

    private final JdService jdService;

    @PutMapping("/api/v1/admin/positions/{positionId}/jd")
    public JdDto.JdView upsert(@PathVariable Long positionId,
                               @Valid @RequestBody JdDto.JdUpsertReq req) {
        return jdService.upsert(LoginContext.userId(), positionId, req.getJdText());
    }

    @GetMapping("/api/v1/admin/positions/{positionId}/jd")
    public JdDto.JdView adminView(@PathVariable Long positionId) {
        return jdService.adminView(positionId);
    }

    @GetMapping("/api/v1/admin/positions/{positionId}/jd/match-preview")
    public JdDto.MatchPreviewView preview(@PathVariable Long positionId,
                                          @RequestParam(required = false) Integer limit) {
        return jdService.preview(positionId, limit);
    }

    @GetMapping("/api/v1/positions/{positionId}/jd")
    public JdDto.JdView publicView(@PathVariable Long positionId) {
        return jdService.publicView(positionId);
    }
}
