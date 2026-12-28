package com.interview.session;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interview.common.BizException;
import com.interview.config.InterviewProperties;
import com.interview.entity.*;
import com.interview.llm.LlmClient;
import com.interview.llm.LlmProperties;
import com.interview.mapper.*;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * SessionService 核心红线单测（纯 Mockito，不启 Spring 上下文，不依赖数据库与真实 LLM）。
 * 覆盖：BR2 抽题 / BR3 未作答不计分归一化 / BR6 证据校验 / D4 会话幂等 / D1 答案幂等 / 入口校验。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SessionServiceTest {

    @Mock InterviewSessionMapper sessionMapper;
    @Mock QuestionItemMapper questionItemMapper;
    @Mock QaRoundMapper qaRoundMapper;
    @Mock QuestionMapper questionMapper;
    @Mock PositionMapper positionMapper;
    @Mock ReportMapper reportMapper;
    @Mock KnowledgeItemMapper knowledgeItemMapper;
    @Mock LlmClient llmClient;
    @Mock PlatformTransactionManager txManager;

    private InterviewProperties props;
    private SessionService service;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final Long UID = 1L;
    private static final Long POS = 1L;

    @BeforeAll
    static void initTableInfoCache() {
        // 纯单测无 MyBatis 环境：手动初始化 Lambda 列名解析所需的 TableInfo 缓存
        org.apache.ibatis.builder.MapperBuilderAssistant assistant =
                new org.apache.ibatis.builder.MapperBuilderAssistant(new MybatisConfiguration(), "");
        assistant.setCurrentNamespace("test");
        for (Class<?> e : List.of(Question.class, InterviewSession.class, QuestionItem.class,
                QaRound.class, Position.class, Report.class)) {
            TableInfoHelper.initTableInfo(assistant, e);
        }
    }

    @BeforeEach
    void setUp() {
        props = new InterviewProperties();
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        // 报告异步执行器：测试里直接同步执行（不经 @Async 代理），等价于真实线程跑完后的最终态
        java.util.concurrent.atomic.AtomicReference<SessionService> ref =
                new java.util.concurrent.atomic.AtomicReference<>();
        @SuppressWarnings("unchecked")
        org.springframework.beans.factory.ObjectProvider<ReportAsyncRunner> provider =
                org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class);
        org.mockito.Mockito.when(provider.getObject())
                .thenAnswer(inv -> new ReportAsyncRunner(ref.get()));
        service = new SessionService(sessionMapper, questionItemMapper, qaRoundMapper,
                questionMapper, positionMapper, reportMapper, new KnowledgeRetriever(knowledgeItemMapper), llmClient,
                new LlmProperties(), props, txManager, objectMapper, provider);
        ref.set(service);
        when(llmClient.isAvailable()).thenReturn(true);
    }

    // ---------- 测试工具 ----------

    private Question q(long id, String category) {
        Question q = new Question();
        q.setId(id); q.setPositionId(POS); q.setCategory(category);
        q.setDifficulty("MEDIUM"); q.setStem("题干 " + id); q.setDeleted(0L);
        q.setFollowUpHints("[\"提示A\"]");
        return q;
    }

    /** 构造 10 题池：TECH×4 / PROJECT×2 / SCENARIO×2 / BEHAVIOR×2 */
    private List<Question> poolOf10() {
        List<Question> pool = new ArrayList<>();
        long id = 1;
        for (int i = 0; i < 4; i++) pool.add(q(id++, "TECH"));
        for (int i = 0; i < 2; i++) pool.add(q(id++, "PROJECT"));
        for (int i = 0; i < 2; pool.add(q(id++, "SCENARIO")), i++);
        for (int i = 0; i < 2; pool.add(q(id++, "BEHAVIOR")), i++);
        return pool;
    }

    private Position enabledPosition() {
        Position p = new Position();
        p.setId(POS); p.setName("Java 后端开发工程师"); p.setEnabled(true);
        return p;
    }

    private InterviewSession session(long id, String status) {
        InterviewSession s = new InterviewSession();
        s.setId(id); s.setUserId(UID); s.setPositionId(POS);
        s.setPositionName("Java 后端开发工程师"); s.setStatus(status); s.setVersion(1);
        s.setStartedAt(LocalDateTime.now()); s.setLastActiveAt(LocalDateTime.now());
        return s;
    }

    private QuestionItem item(long id, long sessionId, int index, String category, String status) {
        QuestionItem it = new QuestionItem();
        it.setId(id); it.setSessionId(sessionId); it.setQuestionIndex(index);
        it.setCategory(category); it.setDifficulty("MEDIUM"); it.setStem("题干 " + id);
        it.setStatus(status); it.setFollowUpCount(0); it.setVersion(1);
        return it;
    }

    private QaRound round(long id, long itemId, int seq, String role, String content) {
        QaRound r = new QaRound();
        r.setId(id); r.setQuestionItemId(itemId); r.setSeq(seq); r.setRole(role);
        r.setContent(content); r.setCreatedAt(LocalDateTime.now());
        return r;
    }

    // ==================== create（S03）：入口校验 ====================

    @Test
    @DisplayName("C4：LLM 不可用时发起会话直接 503")
    void create_throwsWhenLlmUnavailable() {
        when(llmClient.isAvailable()).thenReturn(false);
        assertThrows(BizException.class, () -> service.create(UID, POS, new boolean[1]));
        verifyNoInteractions(positionMapper);
    }

    @Test
    @DisplayName("岗位不存在或停用 → 400")
    void create_throwsWhenPositionMissing() {
        when(positionMapper.selectById(POS)).thenReturn(null);
        assertThrows(BizException.class, () -> service.create(UID, POS, new boolean[1]));
    }

    @Test
    @DisplayName("D4：时间窗内重复发起 → 返回既有会话且 created=false（幂等）")
    void create_dedupReturnsExisting() {
        boolean[] created = new boolean[1];
        when(positionMapper.selectById(POS)).thenReturn(enabledPosition());
        InterviewSession existing = session(77, InterviewSession.STATUS_IN_PROGRESS);
        when(sessionMapper.selectOne(any())).thenReturn(existing);
        // detailOf 需要按 id 再查一次会话
        when(sessionMapper.selectById(77L)).thenReturn(existing);
        when(questionItemMapper.selectList(any())).thenReturn(List.of());

        SessionDto.SessionView v = service.create(UID, POS, created);

        assertFalse(created[0], "dedup 命中应返回 200（created=false）");
        assertEquals(77L, v.getId());
        verify(sessionMapper, never()).insert(any(InterviewSession.class));
    }

    @Test
    @DisplayName("A5：当日发起次数达上限 → 429")
    void create_throwsWhenDailyQuotaExceeded() {
        when(positionMapper.selectById(POS)).thenReturn(enabledPosition());
        when(sessionMapper.selectOne(any())).thenReturn(null);              // D4 未命中
        when(sessionMapper.selectCount(any()))
                .thenReturn((long) props.getQuota().getDailySessionLimit()); // 限额命中
        BizException ex = assertThrows(BizException.class,
                () -> service.create(UID, POS, new boolean[1]));
        assertEquals("DAILY_QUOTA_EXCEEDED", ex.getCode());
    }

    @Test
    @DisplayName("同岗位进行中会话（恢复窗内）→ 409 SESSION_EXISTS")
    void create_throwsWhenInProgressExists() {
        when(positionMapper.selectById(POS)).thenReturn(enabledPosition());
        when(sessionMapper.selectOne(any())).thenReturn(null);
        when(sessionMapper.selectCount(any()))
                .thenReturn(0L)              // 限额查询
                .thenReturn(1L);             // 进行中查询
        BizException ex = assertThrows(BizException.class,
                () -> service.create(UID, POS, new boolean[1]));
        assertEquals("SESSION_EXISTS", ex.getCode());
    }

    @Test
    @DisplayName("题库题目不足 → 400，不写任何行")
    void create_throwsWhenInsufficientQuestions() {
        when(positionMapper.selectById(POS)).thenReturn(enabledPosition());
        when(sessionMapper.selectOne(any())).thenReturn(null);
        when(sessionMapper.selectCount(any())).thenReturn(0L).thenReturn(0L);
        when(questionMapper.selectList(any())).thenReturn(poolOf10().subList(0, 3)); // 3 < 5

        assertThrows(BizException.class, () -> service.create(UID, POS, new boolean[1]));
        verify(sessionMapper, never()).insert(any(InterviewSession.class));
    }

    // ==================== create（S03）：BR2 抽题 ====================

    @Test
    @DisplayName("BR2：抽题 5 道，四类题型各 ≥1，且不重复")
    void create_picksOnePerCategory() {
        when(positionMapper.selectById(POS)).thenReturn(enabledPosition());
        when(sessionMapper.selectOne(any())).thenReturn(null);
        when(sessionMapper.selectCount(any())).thenReturn(0L).thenReturn(0L);
        List<Question> pool = poolOf10();
        when(questionMapper.selectList(any())).thenReturn(pool);

        // insert 会话时回填主键
        AtomicLong seq = new AtomicLong(0);
        when(sessionMapper.insert(any(InterviewSession.class))).thenAnswer(inv -> {
            inv.getArgument(0, InterviewSession.class).setId(500L);
            return 1;
        });
        when(questionItemMapper.insert(any(QuestionItem.class))).thenAnswer(inv -> {
            inv.getArgument(0, QuestionItem.class).setId(1000 + seq.incrementAndGet());
            return 1;
        });
        when(qaRoundMapper.insert(any(QaRound.class))).thenReturn(1);
        when(sessionMapper.selectById(500L)).thenReturn(session(500, InterviewSession.STATUS_IN_PROGRESS));
        when(questionItemMapper.selectList(any())).thenReturn(List.of());

        boolean[] created = new boolean[1];
        service.create(UID, POS, created);

        ArgumentCaptor<QuestionItem> captor = ArgumentCaptor.forClass(QuestionItem.class);
        verify(questionItemMapper, times(5)).insert(captor.capture());
        List<QuestionItem> items = captor.getAllValues();

        assertEquals(5, items.size(), "抽题总数 = questionCount");
        Set<String> cats = new HashSet<>();
        Set<Long> qids = new HashSet<>();
        for (QuestionItem it : items) {
            cats.add(it.getCategory());
            assertTrue(qids.add(it.getQuestionId()), "同一道题不得重复抽取");
        }
        assertTrue(cats.containsAll(List.of("TECH", "PROJECT", "SCENARIO", "BEHAVIOR")),
                "四类题型各 ≥1（BR2），实际: " + cats);
        // 题目快照（红线 5：历史不可变）
        assertTrue(items.stream().allMatch(i -> i.getStem() != null && i.getVersion() == 1));
        // 主问轮随题落库（seq 0 = INTERVIEWER）
        verify(qaRoundMapper, times(5)).insert(
                org.mockito.ArgumentMatchers.<QaRound>argThat(r ->
                        r != null && r.getSeq() == 0 && QaRound.ROLE_INTERVIEWER.equals(r.getRole())));
    }

    @Test
    @DisplayName("BR2 连续多次抽题均满足四类各 ≥1（随机性下不变量成立）")
    void create_pickingInvariantHoldsAcrossRuns() {
        when(positionMapper.selectById(POS)).thenReturn(enabledPosition());
        when(sessionMapper.selectOne(any())).thenReturn(null);
        when(sessionMapper.selectCount(any())).thenReturn(0L).thenReturn(0L);
        when(questionMapper.selectList(any())).thenReturn(poolOf10());
        when(sessionMapper.insert(any(InterviewSession.class))).thenAnswer(inv -> {
            inv.getArgument(0, InterviewSession.class).setId(500L);
            return 1;
        });
        AtomicLong seq = new AtomicLong(0);
        when(questionItemMapper.insert(any(QuestionItem.class))).thenAnswer(inv -> {
            inv.getArgument(0, QuestionItem.class).setId(1000 + seq.incrementAndGet());
            return 1;
        });
        when(qaRoundMapper.insert(any(QaRound.class))).thenReturn(1);
        when(sessionMapper.selectById(500L)).thenReturn(session(500, InterviewSession.STATUS_IN_PROGRESS));
        when(questionItemMapper.selectList(any())).thenReturn(List.of());

        for (int run = 0; run < 30; run++) {
            ArgumentCaptor<QuestionItem> captor = ArgumentCaptor.forClass(QuestionItem.class);
            service.create(UID, POS, new boolean[1]);
            verify(questionItemMapper, atLeast(5)).insert(captor.capture());
            List<QuestionItem> items = captor.getAllValues()
                    .subList(captor.getAllValues().size() - 5, captor.getAllValues().size());
            Set<String> cats = new HashSet<>();
            items.forEach(i -> cats.add(i.getCategory()));
            assertTrue(cats.containsAll(List.of("TECH", "PROJECT", "SCENARIO", "BEHAVIOR")),
                    "第 " + run + " 轮抽题缺类型: " + cats);
        }
    }

    // ==================== submitAnswer：D1 答案幂等 ====================

    @Test
    @DisplayName("D1：同 answerToken 重放 → 返回首次结果且 replay=true，不再写库")
    void submitAnswer_replaysOnDuplicateToken() {
        InterviewSession s = session(500, InterviewSession.STATUS_IN_PROGRESS);
        when(sessionMapper.selectById(500L)).thenReturn(s);
        QuestionItem item = item(10, 500, 1, "TECH", QuestionItem.STATUS_ANSWERED);
        when(questionItemMapper.selectById(10L)).thenReturn(item);

        QaRound first = round(900, 10, 1, QaRound.ROLE_USER, "首答内容");
        first.setAnswerToken("tok-1");
        first.setFinalizedAt(LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
        when(qaRoundMapper.selectOne(any())).thenReturn(first);   // 幂等查询命中

        SessionDto.AnswerReq req = new SessionDto.AnswerReq();
        req.setQuestionItemId(10L); req.setAnswerToken("tok-1");
        req.setContent("重复提交内容"); req.setClientVersion(1);

        SessionDto.AnswerResult r = service.submitAnswer(UID, 500L, req);

        assertTrue(r.getReplay(), "幂等命中 replay=true");
        assertEquals("tok-1", r.getAnswerToken());
        // sessionMapper.update 仅剩 ownedSession 里的 B1 懾判定收割 1 次（B1 正常行为），答案定稿链路未再触发写库
        verify(sessionMapper, times(1)).update(any(), any());
        verify(qaRoundMapper, never()).insert(any(QaRound.class));
    }

    // ==================== generateReport：BR3 归一化 + BR6 证据 ====================

    private InterviewSession pendingSession() {
        return session(500, InterviewSession.STATUS_PENDING_REPORT);
    }

    /** 2 题：#1 TECH 已答（有轮次），#2 PROJECT 未答 */
    private void stubItemsForReport() {
        when(sessionMapper.selectById(500L)).thenReturn(pendingSession());
        QuestionItem answered = item(10, 500, 1, "TECH", QuestionItem.STATUS_ANSWERED);
        QuestionItem unanswered = item(20, 500, 2, "PROJECT", QuestionItem.STATUS_UNANSWERED);
        when(questionItemMapper.selectList(any())).thenReturn(List.of(answered, unanswered));
        when(qaRoundMapper.selectList(any())).thenReturn(List.of(
                round(1, 10, 0, QaRound.ROLE_INTERVIEWER, "讲讲 MySQL 索引"),
                round(2, 10, 1, QaRound.ROLE_USER, "B+ 树、聚簇索引……")));
    }

    private String validReportJsonWithScoreForUnanswered() {
        // LLM 故意给未作答的 #2 打了 7 分 → 归一化必须强制清空（绝不造分）
        return """
            {
              "totalScore": "8.0",
              "contentScores": {
                "correctness": {"score": 8, "comment": "概念准确"},
                "depth": {"score": 7, "comment": "深度尚可"},
                "logic": {"score": 9, "comment": "条理清晰"},
                "match": {"score": 8, "comment": "匹配岗位"}
              },
              "perQuestion": [
                {"questionIndex": 1, "category": "TECH", "score": 8, "comment": "回答到位",
                 "highlight": ["索引结构"]},
                {"questionIndex": 2, "category": "PROJECT", "score": 7, "comment": "幻觉评分"}
              ]
            }""";
    }

    @Test
    @DisplayName("BR3：LLM 给未作答题打了分 → 落库前强制 score=null，分母只含 ANSWERED")
    void report_normalizesUnansweredRows() throws Exception {
        stubItemsForReport();
        // 异步段 finishReportGeneration 会重读行：selectOne 返回 insert 落下的 GENERATING 行
        java.util.concurrent.atomic.AtomicReference<Report> inserted =
                new java.util.concurrent.atomic.AtomicReference<>();
        when(reportMapper.selectOne(any())).thenAnswer(inv -> inserted.get());
        when(reportMapper.insert(any(Report.class))).thenAnswer(inv -> {
            Report r = inv.getArgument(0, Report.class);
            r.setId(300L);
            inserted.set(r);
            return 1;
        });
        when(llmClient.generateReport(any())).thenReturn(validReportJsonWithScoreForUnanswered());
        when(sessionMapper.update(any(), any())).thenReturn(1);
        when(reportMapper.update(any(), any())).thenReturn(1);
        // doGenerate 末尾按 id 重读 → 返回已完成的行
        when(reportMapper.selectById(300L)).thenAnswer(inv -> completedRow());

        SessionDto.ReportView v = service.generateReport(UID, 500L);

        assertEquals(Report.STATUS_COMPLETED, v.getStatus());
        assertEquals(1, v.getAnsweredCount(), "分母只含 ANSWERED（BR3）");

        // service 走 update(null, wrapper)：从 wrapper 参数值里取 payload JSON / totalScore 断言
        @SuppressWarnings("unchecked")
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<Report>> wCaptor =
                ArgumentCaptor.forClass((Class) com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class);
        verify(reportMapper).update(isNull(), wCaptor.capture());
        Collection<Object> setVals = wCaptor.getValue().getParamNameValuePairs().values();
        String payloadJson = setVals.stream()
                .filter(x -> x instanceof String s && s.contains("perQuestion"))
                .map(String::valueOf).findFirst().orElseThrow();
        Map<String, Object> payload = objectMapper.readValue(payloadJson, Map.class);
        List<Map<String, Object>> perQ =
                (List<Map<String, Object>>) (List<?>) payload.get("perQuestion");

        assertEquals(2, perQ.size(), "归一化后逐题明细必须覆盖全部题目");
        Map<Integer, Map<String, Object>> byIdx = new LinkedHashMap<>();
        perQ.forEach(r -> byIdx.put((Integer) r.get("questionIndex"), r));
        assertEquals(8, ((Number) byIdx.get(1).get("score")).intValue());
        assertNull(byIdx.get(2).get("score"), "未作答行强制 score=null，LLM 给的分必须清掉");
        assertEquals("未作答（不计入平均分）", byIdx.get(2).get("comment"));
        assertFalse(byIdx.get(2).containsKey("highlight"), "未作答行不得保留 highlight");
        assertTrue(setVals.contains(new BigDecimal("8.0")), "totalScore=8.0 必须落库");
    }

    @Test
    @DisplayName("C2 总分归一化：LLM totalScore=NaN 时按已作答逐题分回算，未作答仍不进分母")
    void report_derivesTotalWhenLlmTotalIsNotNumeric() throws Exception {
        stubItemsForReport();
        java.util.concurrent.atomic.AtomicReference<Report> inserted =
                new java.util.concurrent.atomic.AtomicReference<>();
        when(reportMapper.selectOne(any())).thenAnswer(inv -> inserted.get());
        when(reportMapper.insert(any(Report.class))).thenAnswer(inv -> {
            Report r = inv.getArgument(0, Report.class);
            r.setId(300L);
            inserted.set(r);
            return 1;
        });
        String malformedTotal = """
            {
              "totalScore": "NaN",
              "contentScores": {
                "correctness": {"score": 4, "comment": "概念准确"},
                "depth": {"score": 4, "comment": "深度尚可"},
                "logic": {"score": 4, "comment": "条理清晰"},
                "match": {"score": 4, "comment": "匹配岗位"}
              },
              "perQuestion": [
                {"questionIndex": 1, "category": "TECH", "score": 4, "comment": "回答到位"},
                {"questionIndex": 2, "category": "PROJECT", "score": 5, "comment": "未作答却被模型打分"}
              ]
            }""";
        when(llmClient.generateReport(any())).thenReturn(malformedTotal);
        when(sessionMapper.update(any(), any())).thenReturn(1);
        when(reportMapper.update(any(), any())).thenReturn(1);
        when(reportMapper.selectById(300L)).thenAnswer(inv -> completedRow());

        SessionDto.ReportView v = service.generateReport(UID, 500L);

        assertEquals(Report.STATUS_COMPLETED, v.getStatus());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<Report>> wCaptor =
                ArgumentCaptor.forClass((Class) com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class);
        verify(reportMapper).update(isNull(), wCaptor.capture());
        Collection<Object> setVals = wCaptor.getValue().getParamNameValuePairs().values();
        assertTrue(setVals.contains(new BigDecimal("4.00")), "总分应由唯一已作答的第 1 题分数 4 回算为 4.00");
        String payloadJson = setVals.stream()
                .filter(x -> x instanceof String s && s.contains("perQuestion"))
                .map(String::valueOf).findFirst().orElseThrow();
        Map<String, Object> payload = objectMapper.readValue(payloadJson, Map.class);
        assertEquals("perQuestionAverage", payload.get("totalScoreSource"));
        assertEquals(4.0, ((Number) payload.get("totalScore")).doubleValue(), 0.0001);
        List<Map<String, Object>> perQ =
                (List<Map<String, Object>>) (List<?>) payload.get("perQuestion");
        assertNull(perQ.get(1).get("score"), "未作答的第 2 题分数必须保持 null，不能进入回算分母");
    }

    @Test
    @DisplayName("BR6：四维评分缺评语 → C2 证据校验失败，状态 FAILED 且绝不落分")
    void report_failsWhenEvidenceMissing() {
        stubItemsForReport();
        java.util.concurrent.atomic.AtomicReference<Report> inserted =
                new java.util.concurrent.atomic.AtomicReference<>();
        when(reportMapper.selectOne(any())).thenAnswer(inv -> inserted.get());
        when(reportMapper.insert(any(Report.class))).thenAnswer(inv -> {
            Report r = inv.getArgument(0, Report.class);
            r.setId(300L);
            inserted.set(r);
            return 1;
        });
        String bad = """
            {
              "totalScore": "9.0",
              "contentScores": {
                "correctness": {"score": 9, "comment": "准确"},
                "depth": {"score": 8, "comment": ""},
                "logic": {"score": 9, "comment": "清晰"},
                "match": {"score": 9, "comment": "匹配"}
              },
              "perQuestion": [{"questionIndex": 1, "category": "TECH", "score": 9, "comment": "好"}]
            }""";
        when(llmClient.generateReport(any())).thenReturn(bad);
        when(sessionMapper.update(any(), any())).thenReturn(1);
        when(reportMapper.update(any(), any())).thenReturn(1);
        // 异步执行完毕后 POST 末尾按 id 重读：失败行只有状态可看
        when(reportMapper.selectById(300L)).thenAnswer(inv -> {
            Report r = new Report();
            r.setId(300L);
            r.setSessionId(500L);
            r.setStatus(Report.STATUS_FAILED);
            return r;
        });

        SessionDto.ReportView v = service.generateReport(UID, 500L);

        assertEquals(Report.STATUS_FAILED, v.getStatus());
        // 失败仅 UPDATE status=FAILED：落库参数里只有这一个值，不写分数
        @SuppressWarnings("unchecked")
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<Report>> wCaptor =
                ArgumentCaptor.forClass((Class) com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class);
        verify(reportMapper).update(isNull(), wCaptor.capture());
        Collection<Object> setVals = wCaptor.getValue().getParamNameValuePairs().values();
        assertTrue(setVals.contains(Report.STATUS_FAILED), "FAILED 落库必须更新状态");
        assertTrue(setVals.stream().noneMatch(x -> x instanceof BigDecimal),
                "FAILED 落库不得带任何分数");
        // sessionMapper.update 仅收割 1 次，会话不转 COMPLETED（PENDING_REPORT 保留可重试）
        verify(sessionMapper, times(1)).update(any(), any());
    }

    @Test
    @DisplayName("D3：报告已 COMPLETED → 幂等命中直接返回，不再调 LLM")
    void report_idempotentHitOnCompleted() {
        when(sessionMapper.selectById(500L)).thenReturn(session(500, InterviewSession.STATUS_COMPLETED));
        when(reportMapper.selectOne(any())).thenReturn(completedRow());

        SessionDto.ReportView v = service.generateReport(UID, 500L);

        assertEquals(Report.STATUS_COMPLETED, v.getStatus());
        verify(llmClient, never()).generateReport(any());
    }

    private Report completedRow() {
        Report r = new Report();
        r.setId(300L); r.setSessionId(500L); r.setStatus(Report.STATUS_COMPLETED);
        r.setTotalScore(new BigDecimal("8.0")); r.setAnsweredCount(1);
        r.setGeneratedAt(LocalDateTime.now());
        r.setPayload("""
            {"totalScore":"8.0","perQuestion":[
              {"questionIndex":1,"category":"TECH","score":8,"comment":"回答到位"},
              {"questionIndex":2,"category":"PROJECT","score":null,"comment":"未作答（不计入平均分）"}]}
            """);
        return r;
    }

    // ==================== finish / 状态机 ====================

    @Test
    @DisplayName("B2：提前结束 → 状态转 PENDING_REPORT；重复结束 409")
    void finish_transitionsAndConflicts() {
        when(sessionMapper.selectById(500L)).thenReturn(session(500, InterviewSession.STATUS_IN_PROGRESS));
        when(sessionMapper.update(any(), any())).thenReturn(1);
        when(questionItemMapper.selectList(any())).thenReturn(List.of());

        SessionDto.SessionView v = service.finish(UID, 500L);
        assertEquals(500L, v.getId());
        // 收割（B1）+ finish 状态迁移，共 2 次
        verify(sessionMapper, times(2)).update(any(), any());

        // 已结束后再 finish：update 影响 0 行 → 409
        when(sessionMapper.update(any(), any())).thenReturn(0);
        assertThrows(BizException.class, () -> service.finish(UID, 500L));
    }
}
