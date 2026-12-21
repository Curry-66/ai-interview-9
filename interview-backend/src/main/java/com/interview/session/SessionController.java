package com.interview.session;

import com.interview.common.LoginContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/v1/sessions")
@RequiredArgsConstructor
public class SessionController {

    private final SessionService sessionService;

    @PostMapping
    public ResponseEntity<SessionDto.SessionView> create(@Valid @RequestBody SessionDto.CreateReq req) {
        boolean[] created = new boolean[1];
        SessionDto.SessionView view = sessionService.create(LoginContext.userId(), req, created);
        return ResponseEntity.status(created[0] ? HttpStatus.CREATED : HttpStatus.OK).body(view);
    }

    @GetMapping
    public Object history(@RequestParam(required = false) Integer page,
                          @RequestParam(required = false) Integer size) {
        return sessionService.history(LoginContext.userId(), page, size);
    }

    @GetMapping("/{sessionId}")
    public SessionDto.SessionView detail(@PathVariable Long sessionId) {
        return sessionService.detail(LoginContext.userId(), sessionId);
    }

    /** 201 = 首次定稿；200 = 幂等命中（D1）返回首次结果——replay 由服务端判定，不靠时间戳猜 */
    @PostMapping("/{sessionId}/answers")
    public ResponseEntity<SessionDto.AnswerResult> submitAnswer(@PathVariable Long sessionId,
                                                                @Valid @RequestBody SessionDto.AnswerReq req) {
        SessionDto.AnswerResult result = sessionService.submitAnswer(LoginContext.userId(), sessionId, req);
        return ResponseEntity.status(Boolean.TRUE.equals(result.getReplay()) ? HttpStatus.OK : HttpStatus.CREATED).body(result);
    }

    @PostMapping("/{sessionId}/questions/{itemId}/follow-up/retry")
    public SessionDto.AnswerResult retryFollowUp(@PathVariable Long sessionId, @PathVariable Long itemId) {
        return sessionService.retryFollowUp(LoginContext.userId(), sessionId, itemId);
    }

    @GetMapping(value = "/{sessionId}/questions/{itemId}/follow-up/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter followUpStream(@PathVariable Long sessionId, @PathVariable Long itemId,
                                     @RequestParam String token) {
        return sessionService.openFollowUpStream(LoginContext.userId(), sessionId, itemId);
    }

    @PostMapping("/{sessionId}/finish")
    public SessionDto.SessionView finish(@PathVariable Long sessionId) {
        return sessionService.finish(LoginContext.userId(), sessionId);
    }

    @PostMapping("/{sessionId}/report")
    public SessionDto.ReportView generateReport(@PathVariable Long sessionId) {
        return sessionService.generateReport(LoginContext.userId(), sessionId);
    }

    @GetMapping("/{sessionId}/report")
    public SessionDto.ReportView getReport(@PathVariable Long sessionId) {
        return sessionService.getReport(LoginContext.userId(), sessionId);
    }

    /** 删除本人的一场历史（含轮次/题目/报告），仅限本人，204 */
    @DeleteMapping("/{sessionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteSession(@PathVariable Long sessionId) {
        sessionService.deleteSession(LoginContext.userId(), sessionId);
    }

    /** 清空本人全部历史场次，204（前端删完自行刷新列表） */
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clearSessions() {
        sessionService.clearSessions(LoginContext.userId());
    }
}
