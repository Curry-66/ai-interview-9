package com.interview.growth;

import com.interview.common.LoginContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/me/growth")
@RequiredArgsConstructor
public class GrowthController {

    private final GrowthService growthService;

    @GetMapping
    public List<GrowthService.GrowthLine> growth(@RequestParam(required = false) Long positionId) {
        return growthService.curve(LoginContext.userId(), positionId);
    }
}
