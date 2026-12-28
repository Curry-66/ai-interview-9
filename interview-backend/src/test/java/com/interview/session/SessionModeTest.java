package com.interview.session;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interview.common.BizException;
import com.interview.config.InterviewProperties;
import com.interview.entity.*;
import com.interview.llm.LlmClient;
import com.interview.llm.LlmProperties;
import com.interview.mapper.*;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 发起会话模式（2026-12-21）：STANDARD / QUICK / STRESS / SPECIAL 的组卷与校验 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SessionModeTest {

    @Mock InterviewSessionMapper sessionMapper;
    @Mock QuestionItemMapper questionItemMapper;
    @Mock QaRoundMapper qaRoundMapper;
    @Mock QuestionMapper questionMapper;
    @Mock PositionMapper positionMapper;
    @Mock ReportMapper reportMapper;
    @Mock KnowledgeItemMapper knowledgeItemMapper;
    @Mock LlmClient llmClient;
    @Mock PlatformTransactionManager txManager;
    @Mock org.springframework.beans.factory.ObjectProvider<ReportAsyncRunner> reportRunner;

    private InterviewProperties props;
    private SessionService service;
    private final List<QuestionItem> insertedItems = new ArrayList<>();
    private InterviewSession savedSession;

    private static final Long UID = 1L;
    private static final Long POS = 1L;

    @BeforeAll
    static void initTableInfoCache() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        assistant.setCurrentNamespace("test");
        for (Class<?> e : List.of(Question.class, InterviewSession.class, QuestionItem.class,
                QaRound.class, Position.class, Report.class)) {
            TableInfoHelper.initTableInfo(assistant, e);
        }
    }

    @BeforeEach
    void setUp() {
        insertedItems.clear();
        savedSession = null;
        props = new InterviewProperties();
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new SessionService(sessionMapper, questionItemMapper, qaRoundMapper,
                questionMapper, positionMapper, reportMapper, new KnowledgeRetriever(knowledgeItemMapper), llmClient,
                new LlmProperties(), props, txManager, new ObjectMapper(), reportRunner);
        when(llmClient.isAvailable()).thenReturn(true);

        Position p = new Position();
        p.setId(POS);
        p.setName("Java 后端开发工程师");
        p.setEnabled(true);
        when(positionMapper.selectById(POS)).thenReturn(p);
        when(sessionMapper.selectOne(any())).thenReturn(null);
        when(sessionMapper.selectCount(any())).thenReturn(0L);
        when(sessionMapper.insert(any(InterviewSession.class))).thenAnswer(inv -> {
            savedSession = inv.getArgument(0);
            savedSession.setId(500L);
            return 1;
        });
        when(sessionMapper.selectById(any())).thenAnswer(inv -> savedSession);
        when(questionItemMapper.insert(any(QuestionItem.class))).thenAnswer(inv -> {
            QuestionItem it = inv.getArgument(0);
            it.setId(1000L + insertedItems.size());
            insertedItems.add(it);
            return 1;
        });
        when(questionItemMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(insertedItems));
        when(qaRoundMapper.insert(any(QaRound.class))).thenReturn(1);
        when(qaRoundMapper.selectList(any())).thenReturn(List.of());
    }

    private static Question q(long id, String cat, String diff) {
        Question q = new Question();
        q.setId(id);
        q.setPositionId(POS);
        q.setCategory(cat);
        q.setDifficulty(diff);
        q.setStem("题 " + id);
        q.setDeleted(0L);
        return q;
    }

    private void stubPool(Question... qs) {
        when(questionMapper.selectList(any())).thenReturn(List.of(qs));
    }

    private static SessionDto.CreateReq req(String mode, String focus) {
        SessionDto.CreateReq r = new SessionDto.CreateReq();
        r.setPositionId(POS);
        r.setMode(mode);
        r.setFocusCategory(focus);
        return r;
    }

    @Test
    @DisplayName("默认模式 STANDARD：5 题、四类各 ≥1、mode=STANDARD")
    void defaultStandard() {
        stubPool(
                q(1, "TECH", "MEDIUM"), q(2, "TECH", "HARD"),
                q(3, "PROJECT", "MEDIUM"), q(4, "PROJECT", "HARD"),
                q(5, "SCENARIO", "MEDIUM"), q(6, "SCENARIO", "HARD"),
                q(7, "BEHAVIOR", "EASY"), q(8, "BEHAVIOR", "MEDIUM")
        );
        boolean[] created = new boolean[1];
        SessionDto.SessionView v = service.create(UID, req(null, null), created);
        assertTrue(created[0]);
        assertEquals("STANDARD", v.getMode());
        assertNull(v.getFocusCategory());
        assertEquals(5, v.getQuestionItems().size());
        assertTrue(v.getQuestionItems().stream().map(SessionDto.ItemView::getCategory).distinct().count() >= 4);
    }

    @Test
    @DisplayName("QUICK：3 题，最多覆盖三类，mode=QUICK")
    void quickThreeQuestions() {
        stubPool(
                q(1, "TECH", "MEDIUM"), q(2, "PROJECT", "MEDIUM"),
                q(3, "SCENARIO", "MEDIUM"), q(4, "BEHAVIOR", "EASY"),
                q(5, "TECH", "HARD")
        );
        SessionDto.SessionView v = service.create(UID, req("quick", null), new boolean[1]);
        assertEquals("QUICK", v.getMode());
        assertEquals(3, v.getQuestionItems().size());
    }

    @Test
    @DisplayName("STRESS：5 题按难度优先（HARD → MEDIUM → EASY）")
    void stressPrefersHard() {
        stubPool(
                q(1, "TECH", "EASY"), q(2, "BEHAVIOR", "EASY"),
                q(3, "TECH", "MEDIUM"), q(4, "PROJECT", "MEDIUM"),
                q(5, "TECH", "HARD"), q(6, "SCENARIO", "HARD"), q(7, "PROJECT", "HARD")
        );
        SessionDto.SessionView v = service.create(UID, req("STRESS", null), new boolean[1]);
        assertEquals("STRESS", v.getMode());
        assertEquals(5, v.getQuestionItems().size());
        List<String> diffs = v.getQuestionItems().stream().map(SessionDto.ItemView::getDifficulty).toList();
        assertEquals(List.of("HARD", "HARD", "HARD", "MEDIUM", "MEDIUM"), diffs);
    }

    @Test
    @DisplayName("SPECIAL：只取指定分类题，分类题不足 5 道时按实际题数成卷")
    void specialOnlyFocusCategory() {
        // 真实库由 wrapper 的 category 条件过滤；纯 Mockito 下返回该分类的结果集
        stubPool(q(3, "BEHAVIOR", "EASY"), q(4, "BEHAVIOR", "MEDIUM"));
        SessionDto.SessionView v = service.create(UID, req("SPECIAL", "BEHAVIOR"), new boolean[1]);
        assertEquals("SPECIAL", v.getMode());
        assertEquals("BEHAVIOR", v.getFocusCategory());
        assertEquals(2, v.getQuestionItems().size());
        assertTrue(v.getQuestionItems().stream().allMatch(i -> "BEHAVIOR".equals(i.getCategory())));
    }

    @Test
    @DisplayName("SPECIAL 分类题足够时取 5 题（封顶标准题数）")
    void specialCappedAtFive() {
        stubPool(
                q(1, "TECH", "HARD"), q(2, "TECH", "MEDIUM"), q(3, "TECH", "MEDIUM"),
                q(4, "TECH", "MEDIUM"), q(5, "TECH", "MEDIUM"), q(6, "TECH", "MEDIUM")
        );
        SessionDto.SessionView v = service.create(UID, req("SPECIAL", "TECH"), new boolean[1]);
        assertEquals(5, v.getQuestionItems().size());
        assertTrue(v.getQuestionItems().stream().allMatch(i -> "TECH".equals(i.getCategory())));
    }

    @Test
    @DisplayName("SPECIAL 缺分类 / 非法分类 / 分类无题 → 400")
    void specialValidation() {
        BizException noCat = assertThrows(BizException.class,
                () -> service.create(UID, req("SPECIAL", null), new boolean[1]));
        assertEquals(400, noCat.getStatus().value());
        assertEquals("PARAM_INVALID", noCat.getCode());

        BizException badCat = assertThrows(BizException.class,
                () -> service.create(UID, req("SPECIAL", "UNKNOWN"), new boolean[1]));
        assertEquals(400, badCat.getStatus().value());

        stubPool(); // 该分类下没有题目
        BizException empty = assertThrows(BizException.class,
                () -> service.create(UID, req("SPECIAL", "BEHAVIOR"), new boolean[1]));
        assertEquals(400, empty.getStatus().value());
        verify(sessionMapper, never()).insert(any(InterviewSession.class));
    }

    @Test
    @DisplayName("非法 mode → 400 PARAM_INVALID；STANDARD 题库不足 5 道 → 400")
    void invalidModeAndInsufficientPool() {
        BizException bad = assertThrows(BizException.class,
                () -> service.create(UID, req("TURBO", null), new boolean[1]));
        assertEquals(400, bad.getStatus().value());
        assertEquals("PARAM_INVALID", bad.getCode());

        stubPool(q(1, "TECH", "EASY"), q(2, "PROJECT", "EASY"));
        BizException few = assertThrows(BizException.class,
                () -> service.create(UID, req("STANDARD", null), new boolean[1]));
        assertEquals(400, few.getStatus().value());
        verify(sessionMapper, never()).insert(any(InterviewSession.class));
    }

    @Test
    @DisplayName("旧的三参 create 仍按 STANDARD 工作（兼容既有调用）")
    void legacyCreateDefaultsToStandard() {
        stubPool(
                q(1, "TECH", "MEDIUM"), q(2, "PROJECT", "MEDIUM"),
                q(3, "SCENARIO", "MEDIUM"), q(4, "BEHAVIOR", "EASY"),
                q(5, "TECH", "HARD")
        );
        boolean[] created = new boolean[1];
        SessionDto.SessionView v = service.create(UID, POS, created);
        assertTrue(created[0]);
        assertEquals("STANDARD", v.getMode());
        assertEquals(5, v.getQuestionItems().size());
    }
}
