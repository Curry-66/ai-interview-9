package com.interview.plan;

import com.interview.common.LoginContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** 练习计划与打卡（第二条业务流程） */
@RestController
@RequestMapping("/api/v1/me/plans")
@RequiredArgsConstructor
public class PlanController {

    private final PlanService planService;

    @PostMapping
    public ResponseEntity<PlanDto.PlanView> create(@Valid @RequestBody(required = false) PlanDto.CreateReq req) {
        boolean[] created = new boolean[1];
        PlanDto.PlanView view = planService.create(LoginContext.userId(), req, created);
        return ResponseEntity.status(created[0] ? HttpStatus.CREATED : HttpStatus.OK).body(view);
    }

    @GetMapping
    public List<PlanDto.PlanView> list() {
        return planService.list(LoginContext.userId());
    }

    @GetMapping("/stats")
    public PlanDto.StatsView stats() {
        return planService.stats(LoginContext.userId());
    }

    @GetMapping("/{planId}")
    public PlanDto.PlanView detail(@PathVariable Long planId) {
        return planService.detail(LoginContext.userId(), planId);
    }

    @PostMapping("/{planId}/check-in")
    public ResponseEntity<PlanDto.CheckinResult> checkIn(@PathVariable Long planId,
                                                         @Valid @RequestBody PlanDto.CheckinReq req) {
        PlanDto.CheckinResult result = planService.checkIn(LoginContext.userId(), planId, req);
        return ResponseEntity.status(Boolean.TRUE.equals(result.getReplay()) ? HttpStatus.OK : HttpStatus.CREATED)
                .body(result);
    }

    @DeleteMapping("/{planId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archive(@PathVariable Long planId) {
        planService.archive(LoginContext.userId(), planId);
    }
}
