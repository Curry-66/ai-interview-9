package com.interview.review;

import com.interview.common.LoginContext;
import com.interview.session.SessionDto;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** 错题复习队列（第三条业务流程，V10） */
@RestController
@RequestMapping("/api/v1/me/review-queue")
@RequiredArgsConstructor
public class ReviewQueueController {

    private final ReviewQueueService reviewService;

    @GetMapping
    public List<ReviewQueueDto.ReviewItemView> list(@RequestParam(required = false) String status) {
        return reviewService.list(LoginContext.userId(), status);
    }

    @PostMapping("/from-weaknesses")
    public ReviewQueueDto.ImportResult importWeak() {
        return reviewService.importWeakQuestions(LoginContext.userId());
    }

    @PostMapping("/{id}/master")
    public ReviewQueueDto.ReviewItemView master(@PathVariable Long id) {
        return reviewService.master(LoginContext.userId(), id);
    }

    @PostMapping("/{id}/defer")
    public ReviewQueueDto.ReviewItemView defer(@PathVariable Long id,
                                               @RequestBody(required = false) ReviewQueueDto.DeferReq req) {
        return reviewService.defer(LoginContext.userId(), id, req == null ? null : req.getDays());
    }

    @PostMapping("/{id}/drill")
    public ResponseEntity<SessionDto.SessionView> drill(@PathVariable Long id,
                                                        @RequestParam(required = false, defaultValue = "true") boolean variant) {
        boolean[] created = new boolean[1];
        SessionDto.SessionView view = reviewService.drill(LoginContext.userId(), id, created, variant);
        return ResponseEntity.status(created[0] ? HttpStatus.CREATED : HttpStatus.OK).body(view);
    }
}
