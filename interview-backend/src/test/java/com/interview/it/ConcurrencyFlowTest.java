package com.interview.it;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.interview.common.BizException;
import com.interview.entity.InterviewSession;
import com.interview.entity.QaRound;
import com.interview.entity.Report;
import com.interview.mapper.InterviewSessionMapper;
import com.interview.mapper.QaRoundMapper;
import com.interview.mapper.ReportMapper;
import com.interview.session.SessionDto;
import com.interview.session.SessionService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 并发写证据（真实 MySQL + 两线程栅栏同时起跑）：
 * D1 同 answerToken 双击只能定稿一条 USER 轮；D3 同会话并发触发报告只能存在一行，最终可完成。
 * 允许竞争失败方收到幂等重放或乐观锁版本冲突，但数据库绝不出现双份答案/双份报告。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://localhost:3306/interview_system_test?createDatabaseIfNotExist=true&useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai",
        "interview.llm.provider=fake"
})
class ConcurrencyFlowTest {

    @Autowired SessionService sessionService;
    @Autowired InterviewSessionMapper sessionMapper;
    @Autowired QaRoundMapper qaRoundMapper;
    @Autowired ReportMapper reportMapper;

    @Test
    @DisplayName("并发双击同 answerToken：两线程同时提交只定稿一条 USER 轮，失败方只允许幂等命中或版本冲突")
    void parallelSameTokenProducesSingleFinalAnswer() throws Exception {
        long uid = uniqueUser();
        SessionDto.SessionView s = sessionService.create(uid, 1L, new boolean[1]);
        Long itemId = s.getQuestionItems().get(0).getId();
        String token = UUID.randomUUID().toString();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    try {
                        SessionDto.AnswerReq req = new SessionDto.AnswerReq();
                        req.setQuestionItemId(itemId);
                        req.setContent("并发双击只应定稿一次：InnoDB B+ 树叶子节点双向链表利于范围扫描。");
                        req.setAnswerToken(token);
                        req.setClientVersion(s.getVersion());
                        req.setCorrectsPrevious(false);
                        return sessionService.submitAnswer(uid, s.getId(), req);
                    } catch (BizException e) {
                        return e;
                    }
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            int accepted = 0;
            for (Future<Object> f : futures) {
                Object r = f.get(15, TimeUnit.SECONDS);
                if (r instanceof SessionDto.AnswerResult) {
                    accepted++;
                } else {
                    BizException e = (BizException) r;
                    assertTrue(List.of("VERSION_CONFLICT", "ANSWER_ALREADY_FINAL").contains(e.getCode()),
                            "竞争失败方只允许乐观锁冲突或已定稿，实际=" + e.getCode());
                }
            }
            assertTrue(accepted >= 1, "至少一个并发请求成功定稿");
            List<QaRound> rounds = qaRoundMapper.selectList(new LambdaQueryWrapper<QaRound>()
                    .eq(QaRound::getQuestionItemId, itemId).eq(QaRound::getRole, QaRound.ROLE_USER));
            assertEquals(1, rounds.size(), "ANSWER_TOKEN UNIQUE + 事务必须保证只有一条最终 USER 答案");
            assertEquals(token, rounds.get(0).getAnswerToken());
            assertEquals(2, sessionMapper.selectById(s.getId()).getVersion(), "会话版本只前进一版");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("并发触发同会话报告：只保留一行 report，竞争失败只允许 REPORT_GENERATING，最终可完成")
    void parallelReportTriggersKeepSingleReportRow() throws Exception {
        long uid = uniqueUser();
        SessionDto.SessionView s = sessionService.create(uid, 1L, new boolean[1]);
        Long itemId = s.getQuestionItems().get(0).getId();
        SessionDto.AnswerReq req = new SessionDto.AnswerReq();
        req.setQuestionItemId(itemId);
        req.setContent("报告并发只应落一行：B+ 树叶子节点双向链表利于范围查询。");
        req.setAnswerToken(UUID.randomUUID().toString());
        req.setClientVersion(s.getVersion());
        sessionService.submitAnswer(uid, s.getId(), req);
        sessionService.finish(uid, s.getId());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    try {
                        return sessionService.generateReport(uid, s.getId());
                    } catch (BizException e) {
                        return e;
                    }
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            for (Future<Object> f : futures) {
                Object r = f.get(20, TimeUnit.SECONDS);
                if (r instanceof BizException e) {
                    assertEquals("REPORT_GENERATING", e.getCode(), "竞争失败只允许提示正在生成");
                }
            }
            Long reportRows = reportMapper.selectCount(new LambdaQueryWrapper<Report>()
                    .eq(Report::getSessionId, s.getId()));
            assertEquals(1L, reportRows, "report.session_id UNIQUE 保证并发下仍只有一行");
            Report finalRow = null;
            for (int i = 0; i < 60; i++) {
                finalRow = reportMapper.selectOne(new LambdaQueryWrapper<Report>()
                        .eq(Report::getSessionId, s.getId()).last("LIMIT 1"));
                if (finalRow != null && Report.STATUS_COMPLETED.equals(finalRow.getStatus())) break;
                Thread.sleep(150);
            }
            assertNotNull(finalRow);
            assertEquals(Report.STATUS_COMPLETED, finalRow.getStatus(), "并发触发后报告最终应完成，而不是永久卡在 GENERATING");
            assertEquals(InterviewSession.STATUS_COMPLETED, sessionMapper.selectById(s.getId()).getStatus(),
                    "报告完成后会话也必须进入 COMPLETED");
        } finally {
            pool.shutdownNow();
        }
    }

    private static long uniqueUser() {
        return 2_000_000L + Math.abs(new java.util.Random().nextInt(800_000_000));
    }
}
