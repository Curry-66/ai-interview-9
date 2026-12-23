package com.interview.session;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * 报告异步执行器：POST /report 的同步段只负责 D3 建行/状态分流，
 * LLM 调用与落库在本线程池执行，HTTP 线程立即返回 GENERATING（前端轮询已有）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReportAsyncRunner {

    private final SessionService sessionService;

    @Async("reportExecutor")
    public void run(Long sessionId) {
        try {
            sessionService.finishReportGeneration(sessionId);
        } catch (Exception e) {
            // doGenerate 内部已把失败写为 FAILED；这里兜底防线程池吞异常
            log.error("异步报告生成线程异常: session={}", sessionId, e);
        }
    }
}
