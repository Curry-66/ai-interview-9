package com.interview.growth;

import com.interview.common.LoginContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** R2 同题多轮一致性：只读，身份只从 Bearer Token 解析。 */
@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class ConsistencyController {

    private final ConsistencyService consistencyService;

    @GetMapping("/consistency")
    public Map<String, Object> consistency(@RequestParam(required = false) Long positionId,
                                           @RequestParam(required = false) Long questionId) {
        return consistencyService.consistency(LoginContext.userId(), positionId, questionId);
    }
}
