package com.interview.it;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interview.admin.AdminService;
import com.interview.common.BizException;
import com.interview.competency.CompetencyDto;
import com.interview.competency.CompetencyService;
import com.interview.entity.*;
import com.interview.jd.JdService;
import com.interview.llm.FakeLlmClient;
import com.interview.llm.LlmClient;
import com.interview.mapper.*;
import com.interview.review.ReviewQueueDto;
import com.interview.review.ReviewQueueService;
import com.interview.session.KnowledgeRetriever;
import com.interview.session.SessionDto;
import com.interview.session.SessionService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 第九组后续改进 P1–P4 行为级集成测试（MySQL interview_system_test + FakeLLM）。
 * P1 定制卷盲评有 3 项预设任务、普通/定制同题量、逐题证据、来源不提前泄露、第二评审人复核；
 * P2 一周排期与到期变式优先、匿名首答/变式答对照、揭示后才回填缺项；
 * P3 显式/措辞改口作废旧说法与旧追问、FAILED 同轮重试、SSE 超时同轮降级、报告轮次/kbRefs 证据；
 * P4 岗位内分类过滤、IDF、同义召回、报告引用池 top-K 与池外硬过滤。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://localhost:3306/interview_system_test?createDatabaseIfNotExist=true&useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai",
        "interview.llm.provider=fake",
        "interview.llm.read-timeout-ms=350",
})
class CompetencyFlowTest {

    @Autowired CompetencyService competencyService;
    @Autowired SessionService sessionService;
    @Autowired AdminService adminService;
    @Autowired JdService jdService;
    @Autowired KnowledgeRetriever knowledgeRetriever;
    @Autowired ReviewQueueService reviewQueueService;
    @Autowired QuestionMapper questionMapper;
    @Autowired QaRoundMapper qaRoundMapper;
    @Autowired KnowledgeItemMapper knowledgeItemMapper;
    @Autowired BlindReviewRecordMapper blindReviewMapper;
    @Autowired AnswerComparisonMapper comparisonMapper;
    @Autowired ReviewQueueMapper reviewQueueMapper;
    @Autowired ObjectMapper om;
    @SpyBean FakeLlmClient fakeLlm;

    // ==================== P1 ====================

    @Test
    @DisplayName("P1 三任务盲评：同题量、定制覆盖优于普通、每条覆盖指向具体题、第二评审人可复核同对卷")
    void p1BlindReviewWithThreeTasksAndTraceableEvidence() {
        long pid = adminService.createPosition("P1盲评基准-" + UUID.randomUUID(), "第九组验证用虚构岗位").getId();
        // 普通卷：先建 5 题且不命中 JD，四类均衡；只有 1 题带能力标注
        Question normalTech = adminService.createQuestion(pid, "TECH", "MEDIUM", "请用一个生活例子解释：为什么按顺序排列的数据更适合做范围查找？", List.of("有序性", "范围查找"));
        adminService.createQuestion(pid, "PROJECT", "MEDIUM", "介绍一次你参加过的校园志愿活动，以及你承担的部分。", List.of("职责"));
        adminService.createQuestion(pid, "SCENARIO", "MEDIUM", "如果原定行程突然改变，你会按什么顺序调整？", List.of("优先级"));
        adminService.createQuestion(pid, "BEHAVIOR", "MEDIUM", "请讲一次你接受他人不同意见的经历。", List.of("倾听"));
        adminService.createQuestion(pid, "TECH", "MEDIUM", "你平时怎样检查一份清单是否遗漏？", List.of("核对"));
        // 定制卷：题干命中 V12 JD 关键词，三项能力都被至少一道题验证
        Question qa = adminService.createQuestion(pid, "TECH", "HARD", "MySQL 索引与事务隔离级别如何配合，避免并发写入异常？", List.of("MVCC", "间隙锁"));
        Question qb = adminService.createQuestion(pid, "TECH", "HARD", "Spring 声明式事务在哪些边界会失效，JVM 代理机制如何影响它？", List.of("代理", "自调用"));
        Question qc = adminService.createQuestion(pid, "SCENARIO", "HARD", "高并发下的消息队列如何做限流与熔断，保证系统稳定？", List.of("可靠", "降级"));
        Question qd = adminService.createQuestion(pid, "TECH", "HARD", "MySQL 联合索引为什么会出现索引失效，如何用执行计划验证？", List.of("最左前缀", "EXPLAIN"));
        Question qe = adminService.createQuestion(pid, "TECH", "HARD", "JVM 频繁 Full GC 与高并发请求叠加时，如何做性能优化？", List.of("GC", "停顿"));
        jdService.upsert(1L, pid, "招聘 Java 后端工程师：精通 MySQL 索引与事务，熟悉 Spring 事务、JVM 性能优化、高并发、消息队列、限流与熔断。");

        CompetencyDto.SaveReq save = new CompetencyDto.SaveReq();
        save.setCompetencies(List.of(
                comp("DB-INDEX", "数据库与索引设计", "索引结构与事务隔离"),
                comp("SPRING-JVM", "Spring 与 JVM", "事务边界与 GC"),
                comp("TROUBLESHOOT", "线上排查与高并发", "消息可靠与限流")));
        save.setQuestions(List.of(
                tag(qa.getId(), "DB-INDEX", "BPLUS-TXN"),
                tag(qb.getId(), "SPRING-JVM", "TXN-PROXY"),
                tag(qc.getId(), "TROUBLESHOOT", "MQ-FLOOD"),
                tag(qd.getId(), "DB-INDEX", "LEFTMOST"),
                tag(qe.getId(), "SPRING-JVM", "GC-PAUSE"),
                // 普通卷只有这一题带能力标注：用来证明“普通卷覆盖少于定制卷”来自卷面任务适配差异
                tag(normalTech.getId(), "DB-INDEX", "NORMAL-BASIC")));
        competencyService.save(1L, pid, save);

        CompetencyDto.AdminView admin = competencyService.adminView(pid);
        assertTrue(admin.getJdConfigured());
        Map<Long, String> tags = new HashMap<>();
        admin.getQuestions().forEach(q -> { if (q.getCompetencyCode() != null) tags.put(q.getQuestionId(), q.getCompetencyCode()); });
        assertEquals(6, tags.size(), "定制候选 5 题 + 普通卷 1 题带能力标注");

        CompetencyDto.BlindPaperView paper = competencyService.createBlindPaper(1L, pid);
        assertFalse(paper.getRevealed(), "生成阶段不得泄露来源");
        assertEquals(3, paper.getTotalTasks());
        assertEquals(paper.getPaperA().getQuestions().size(), paper.getPaperB().getQuestions().size());
        assertEquals(5, paper.getPaperA().getQuestions().size(), "同岗位普通卷与定制卷必须同题量");
        assertNotNull(paper.getPairFingerprint());

        // 历史记录在提交前也不能泄露 A/B 来源
        CompetencyDto.BlindRecordView pending = competencyService.blindRecords(pid).stream()
                .filter(r -> r.getId().equals(paper.getReviewId())).findFirst().orElseThrow();
        assertFalse(pending.getRevealed());
        assertNull(pending.getPaperASource());
        assertNull(pending.getPaperBSource());
        assertNull(pending.getSummary());

        List<CompetencyDto.Judgment> judgments = fullJudgments(paper, tags);
        CompetencyDto.BlindSubmitReq submit = new CompetencyDto.BlindSubmitReq();
        submit.setJudgments(judgments);
        CompetencyDto.BlindResultView result = competencyService.submitBlindReview(1L, pid, paper.getReviewId(), submit);
        assertTrue(result.getRevealed());
        assertNotEquals(result.getPaperASource(), result.getPaperBSource());
        assertEquals(10, result.getQuestionCoverage().size());
        assertEquals(0, result.getDuplicateCount());
        assertEquals(3, result.getCustomCovered(), "定制卷应覆盖全部三项能力任务");
        assertEquals(1, result.getNormalCovered(), "普通卷只命中带标注的那一道题");
        assertEquals(2, result.getCoverageDelta(), "定制卷任务覆盖必须优于普通卷");
        assertEquals(0, result.getCustomMissedTaskCount());
        assertEquals(2, result.getNormalMissedTaskCount());
        assertEquals(3, result.getCoverage().size());
        for (CompetencyDto.CoverageView cv : result.getCoverage()) {
            assertEquals(1, cv.getCustomCovered());
            assertFalse(cv.getCustomEvidence().isEmpty(), "每个覆盖判断必须能指向具体一道题：" + cv.getCode());
            for (CompetencyDto.CoverageEvidence ev : cv.getCustomEvidence()) {
                assertNotNull(ev.getQuestionId());
                assertFalse(ev.getStem().isBlank());
                assertTrue(tags.containsKey(ev.getQuestionId()));
            }
        }
        assertFalse(result.getJdEvidence().isEmpty(), "揭晓后应给出 V12 JD 关键词与定制卷题目的命中关联");
        assertTrue(result.getJdEvidence().stream().allMatch(e -> !e.getHits().isEmpty()));
        assertThrows(BizException.class,
                () -> competencyService.submitBlindReview(1L, pid, paper.getReviewId(), submit),
                "同一评审记录不可覆盖，复核应新建独立记录");

        // 第二评审人独立记录：相同配对指纹/同一对卷，各自来源与统计独立
        CompetencyDto.BlindPaperView second = competencyService.createBlindPaper(2L, pid);
        assertEquals(paper.getPairFingerprint(), second.getPairFingerprint(), "第二名评审人复核的应是同一对匿名卷");
        CompetencyDto.BlindResultView secondResult = competencyService.submitBlindReview(2L, pid, second.getReviewId(), submit);
        assertEquals(2L, secondResult.getReviewerId());
        assertEquals(result.getCoverageDelta(), secondResult.getCoverageDelta());
        List<CompetencyDto.BlindRecordView> records = competencyService.blindRecords(pid);
        assertEquals(2, records.size());
        assertEquals(Set.of(1L, 2L), records.stream().map(CompetencyDto.BlindRecordView::getReviewerId).collect(java.util.stream.Collectors.toSet()));
        assertTrue(records.stream().allMatch(r -> Boolean.TRUE.equals(r.getRevealed()) && paper.getPairFingerprint().equals(r.getPairFingerprint())));
    }

    @Test
    @DisplayName("P1 覆盖判断防伪造：题号不属于该匿名卷或包含未定义能力项必须拒绝")
    void p1RejectsCoverageClaimPointingOutsidePaper() {
        CompetencyDto.BlindPaperView paper = competencyService.createBlindPaper(1L, 1L);
        CompetencyDto.BlindSubmitReq submit = new CompetencyDto.BlindSubmitReq();
        CompetencyDto.Judgment bad = new CompetencyDto.Judgment();
        bad.setPaper("A");
        bad.setQuestionId(paper.getPaperB().getQuestions().get(0).getQuestionId());
        bad.setCoveredCodes(List.of(paper.getTasks().get(0).getCode()));
        submit.setJudgments(List.of(bad));
        BizException ex = assertThrows(BizException.class,
                () -> competencyService.submitBlindReview(1L, 1L, paper.getReviewId(), submit));
        assertEquals(400, ex.getStatus().value());
        assertTrue(ex.getMessage().contains("不属于匿名卷"));
        CompetencyDto.BlindRecordView stillPending = competencyService.blindRecords(1L).stream()
                .filter(r -> r.getId().equals(paper.getReviewId())).findFirst().orElseThrow();
        assertFalse(stillPending.getRevealed(), "被拒绝的判断不能泄题或揭晓来源");
    }

    // ==================== P2 ====================

    @Test
    @DisplayName("P2 匿名复答对照：创建不露来源，盲评后按同一要点算首答缺项/复答命中，并拒绝重复揭晓")
    void p2AnonymousComparisonRevealsMissingAndKeptPoints() {
        CompetencyDto.VariantGroupView g = competencyService.variants(1L).get(0);
        assertTrue(g.getVariants().size() >= 2);
        assertTrue(g.getRubricPoints().size() >= 3, "能力项应有共用评分要点");
        CompetencyDto.QuestionTagView q1 = g.getVariants().get(0);
        CompetencyDto.QuestionTagView q2 = g.getVariants().stream()
                .filter(q -> !Objects.equals(q.getVariantGroup(), q1.getVariantGroup())).findFirst().orElseThrow();
        long uid = uniqueUser();
        CompetencyDto.ComparisonReq req = comparisonReq(g.getCompetencyCode(), q1.getQuestionId(), q2.getQuestionId(),
                "首答：只说出 B+ 树叶子节点有序。", "复答：在间隙锁场景里先判断锁范围，再解释幻读如何被阻止。");
        CompetencyDto.ComparisonView created = competencyService.createComparison(uid, req);
        assertEquals("PENDING", created.getStatus());
        assertEquals("PENDING", created.getVerdict());
        assertNull(created.getFirstQuestionId(), "盲评前不得返回首答/变式题 ID");
        assertNull(created.getVariantQuestionId());
        assertNull(created.getFirstAnswer(), "盲评前来源隐藏在 A/B 后");
        assertNull(created.getAnswerASource());
        assertNotNull(created.getAnswerA());
        assertNotNull(created.getAnswerB());
        assertEquals(Set.of(req.getFirstAnswer(), req.getVariantAnswer()), Set.of(created.getAnswerA(), created.getAnswerB()));
        assertEquals(g.getRubricPoints(), created.getRubricPoints());

        AnswerComparison row = comparisonMapper.selectById(created.getId());
        boolean aIsOriginal = AnswerComparison.SOURCE_ORIGINAL.equals(row.getAnswerASource());
        List<String> rubric = created.getRubricPoints();
        int n = rubric.size();
        assertTrue(n >= 3);
        List<CompetencyDto.PointJudgment> marks = new ArrayList<>();
        // 首答命中前 n-1 条，变式复答命中后 n-1 条：缺最后一条、复答命中 n-1 条、两者共同命中中间 n-2 条
        for (int i = 0; i < n; i++) {
            boolean orig = i < n - 1;
            boolean variant = i >= 1;
            CompetencyDto.PointJudgment p = new CompetencyDto.PointJudgment();
            p.setPoint(rubric.get(i));
            p.setHitA(aIsOriginal ? orig : variant);
            p.setHitB(aIsOriginal ? variant : orig);
            marks.add(p);
        }
        CompetencyDto.ComparisonReviewReq bad = new CompetencyDto.ComparisonReviewReq();
        bad.setPointJudgments(marks);
        bad.setVerdict("TRANSFER");
        assertThrows(BizException.class, () -> competencyService.reviewComparison(uid, created.getId(), bad), "缺解题思路不得揭晓");

        CompetencyDto.ComparisonReviewReq review = new CompetencyDto.ComparisonReviewReq();
        review.setPointJudgments(marks);
        review.setVerdict("TRANSFER");
        review.setExplanation("首答只会背定义；变式题换到间隙锁，复答仍先定锁范围再解释幻读，说明在同一能力要点上完成了迁移。");
        CompetencyDto.ComparisonView revealed = competencyService.reviewComparison(uid, created.getId(), review);
        assertEquals("REVEALED", revealed.getStatus());
        assertEquals("TRANSFER", revealed.getVerdict());
        assertEquals(q1.getQuestionId(), revealed.getFirstQuestionId());
        assertEquals(q2.getQuestionId(), revealed.getVariantQuestionId());
        assertEquals(req.getFirstAnswer(), revealed.getFirstAnswer());
        assertEquals(req.getVariantAnswer(), revealed.getVariantAnswer());
        assertEquals(List.of(rubric.get(n - 1)), revealed.getMissingPoints());
        assertEquals(rubric.subList(1, n), revealed.getKeptPoints());
        assertEquals(rubric.subList(1, n - 1), revealed.getBothHitPoints());
        assertEquals(n, revealed.getPointJudgments().size());
        assertTrue(revealed.getPointJudgments().stream().allMatch(p -> p.getHitOriginal() != null && p.getHitVariant() != null));
        assertNotNull(revealed.getExplanation());
        long reviewUid = uid;
        assertThrows(BizException.class, () -> competencyService.reviewComparison(reviewUid, created.getId(), review),
                "已揭晓的对照不得覆盖，保证盲评结论不可变");
        assertEquals("TRANSFER", competencyService.comparisons(uid).get(0).getVerdict());
    }

    @Test
    @DisplayName("P2 变式来源导入：两道真实会话回答可匿名入组，未命中要点时不允许硬判迁移应用")
    void p2SessionAnswersCanBeImportedAnonymously() {
        CompetencyDto.VariantGroupView g = competencyService.variants(1L).get(0);
        CompetencyDto.QuestionTagView q1 = g.getVariants().get(0);
        CompetencyDto.QuestionTagView q2 = g.getVariants().stream()
                .filter(q -> !Objects.equals(q.getVariantGroup(), q1.getVariantGroup())).findFirst().orElseThrow();
        long uid = uniqueUser();
        String firstText = "我在上一个项目里用索引解决了列表查询慢的问题，但当时更多是照着规范做。";
        String variantText = "这次换到订单超时场景，我会先看监控和慢日志，再用执行计划确认走了哪个索引，最后才调 SQL。";
        SessionDto.SessionView s1 = singleQuestionSession(uid, q1);
        SessionDto.AnswerResult r1 = submit(uid, s1, firstText, false);
        assertEquals("READY", r1.getFollowUpState());
        sessionService.finish(uid, s1.getId());
        SessionDto.SessionView s2 = singleQuestionSession(uid, q2);
        SessionDto.AnswerResult r2 = submit(uid, s2, variantText, false);
        assertEquals("READY", r2.getFollowUpState());
        sessionService.finish(uid, s2.getId());

        CompetencyDto.ComparisonReq req = comparisonReq(g.getCompetencyCode(), q1.getQuestionId(), q2.getQuestionId(), null, null);
        req.setFirstSessionId(s1.getId());
        req.setVariantSessionId(s2.getId());
        CompetencyDto.ComparisonView created = competencyService.createComparison(uid, req);
        assertEquals(Set.of(firstText, variantText), Set.of(created.getAnswerA(), created.getAnswerB()));
        assertEquals("PENDING", created.getStatus());

        // 所有要点均未命中陌生变式题时，“迁移应用”无证据，应拒绝
        List<CompetencyDto.PointJudgment> marks = new ArrayList<>();
        for (String point : created.getRubricPoints()) {
            CompetencyDto.PointJudgment p = new CompetencyDto.PointJudgment();
            p.setPoint(point);
            p.setHitA(false);
            p.setHitB(false);
            marks.add(p);
        }
        CompetencyDto.ComparisonReviewReq review = new CompetencyDto.ComparisonReviewReq();
        review.setPointJudgments(marks);
        review.setVerdict("TRANSFER");
        review.setExplanation("尝试强行判为迁移，但没有命中任何要点。");
        BizException ex = assertThrows(BizException.class,
                () -> competencyService.reviewComparison(uid, created.getId(), review));
        assertTrue(ex.getMessage().contains("至少命中一条"));
        review.setVerdict("MEMORIZED");
        CompetencyDto.ComparisonView revealed = competencyService.reviewComparison(uid, created.getId(), review);
        assertEquals("MEMORIZED", revealed.getVerdict());
        assertEquals(s1.getId(), revealed.getFirstSessionId());
        assertEquals(s2.getId(), revealed.getVariantSessionId());
    }

    @Test
    @DisplayName("P2 到期变式优先与一周排期：复习队列标记可复答变式，drill 默认换同能力陌生题，间隔 1→3→7→15 天")
    void p2ReviewQueuePrefersVariantAfterInterval() {
        CompetencyDto.VariantGroupView g = competencyService.variants(1L).get(0);
        CompetencyDto.QuestionTagView source = g.getVariants().get(0);
        long uid = uniqueUser();
        ReviewQueue row = new ReviewQueue();
        row.setUserId(uid);
        row.setQuestionId(source.getQuestionId());
        row.setPositionId(1L);
        row.setCategory(source.getCategory());
        row.setStemSnapshot(source.getStem());
        row.setLastScore(new BigDecimal("2.0"));
        row.setDueAt(LocalDateTime.now().minusMinutes(1));
        row.setIntervalDays(1);
        row.setEaseFactor(new BigDecimal("2.50"));
        row.setReviewCount(0);
        row.setStatus(ReviewQueue.STATUS_DUE);
        row.setCreatedAt(LocalDateTime.now());
        row.setUpdatedAt(LocalDateTime.now());
        reviewQueueMapper.insert(row);

        ReviewQueueDto.ReviewItemView view = reviewQueueService.list(uid, null).stream()
                .filter(x -> x.getId().equals(row.getId())).findFirst().orElseThrow();
        assertTrue(Boolean.TRUE.equals(view.getDue()));
        assertTrue(Boolean.TRUE.equals(view.getVariantAvailable()), "已标注能力的到期题必须提示可做陌生变式复答");
        assertEquals(source.getCompetencyCode(), view.getCompetencyCode());
        assertTrue(view.getVariantCount() >= 1);
        assertNotNull(view.getCompetencyName());

        boolean[] created = new boolean[1];
        SessionDto.SessionView drill = reviewQueueService.drill(uid, row.getId(), created);
        assertTrue(created[0]);
        assertEquals(InterviewSession.MODE_SPECIAL, drill.getMode());
        String sentStem = drill.getQuestionItems().get(0).getRounds().get(0).getContent();
        assertNotEquals(source.getStem(), sentStem, "到期复答应优先同能力陌生变式题而不是原题");
        assertTrue(g.getVariants().stream().anyMatch(q -> q.getStem().equals(sentStem)
                && Objects.equals(q.getCompetencyCode(), source.getCompetencyCode())));
        sessionService.finish(uid, drill.getId());

        int[] expectedIntervals = {1, 3, 7, 15};
        for (int i = 0; i < expectedIntervals.length; i++) {
            ReviewQueueDto.ReviewItemView mastered = reviewQueueService.master(uid, row.getId());
            assertEquals(expectedIntervals[i], mastered.getIntervalDays());
            assertEquals(i == expectedIntervals.length - 1 ? ReviewQueue.STATUS_MASTERED : ReviewQueue.STATUS_DUE, mastered.getStatus());
            assertNotNull(mastered.getDueAt());
        }
        ReviewQueueDto.ReviewItemView after = reviewQueueService.list(uid, null).stream()
                .filter(x -> x.getId().equals(row.getId())).findFirst().orElseThrow();
        assertEquals(4, after.getReviewCount());
        assertTrue(after.getDueAt().isAfter(LocalDateTime.now().plusDays(14)),
                "连续掌握一次后应排到约 15 天后，明显晚于一周");
    }

    // ==================== P3 ====================

    @Test
    @DisplayName("P3 跨轮改口：旧 USER 与旧追问一起 SUPERSEDED，不多开轮，报告上下文/轮次/ kbRefs 都不引用旧结论")
    void p3CrossRoundCorrectionSupersedesOldClaimAndFollowUp() throws Exception {
        boolean[] created = new boolean[1];
        long uid = uniqueUser();
        CompetencyDto.QuestionTagView seed = competencyService.variants(1L).get(0).getVariants().stream()
                .filter(v -> "TECH".equals(v.getCategory())).findFirst().orElseThrow();
        SessionDto.SessionView s = singleQuestionSession(uid, seed);
        created[0] = true;
        SessionDto.AnswerResult r1 = submit(uid, s, "我负责生产环境的部署与发布流程", false);
        assertEquals("READY", r1.getFollowUpState());
        Long itemId = s.getQuestionItems().get(0).getId();
        SessionDto.AnswerResult r2 = submit(uid, s, "澄清一下：我只参与测试，并不负责部署和生产发布", true);
        assertNull(r2.getFollowUpState(), "跨轮改口不应多开一轮追问");

        List<QaRound> rounds = qaRoundMapper.selectList(new LambdaQueryWrapper<QaRound>()
                .eq(QaRound::getQuestionItemId, itemId).orderByAsc(QaRound::getSeq));
        assertEquals(4, rounds.size(), "主问/旧答/旧追问/更正答：不能因改口多出第五轮");
        QaRound oldAnswer = rounds.get(1);
        QaRound oldFollowUp = rounds.get(2);
        QaRound correction = rounds.get(3);
        assertEquals(QaRound.EVIDENCE_SUPERSEDED, oldAnswer.getEvidenceStatus());
        assertEquals(3, oldAnswer.getSupersededBySeq());
        assertEquals(QaRound.EVIDENCE_SUPERSEDED, oldFollowUp.getEvidenceStatus(), "旧追问是在旧结论上生成的，也必须作废");
        assertEquals(3, oldFollowUp.getSupersededBySeq());
        assertEquals(QaRound.EVIDENCE_VALID, correction.getEvidenceStatus());
        assertEquals(1, correction.getSupersedesSeq());
        assertTrue(correction.getRevisionNote().contains("旧说法不再进入后续追问与报告结论"));
        BizException superseded = assertThrows(BizException.class,
                () -> sessionService.retryFollowUp(uid, s.getId(), itemId));
        assertEquals("FOLLOW_UP_SUPERSEDED", superseded.getCode());

        // 单题会话在改口后最后一题闭环，advanceOrFinish 已把会话直接翻到 PENDING_REPORT；仍在答题态才调用提前结束
        if (InterviewSession.STATUS_IN_PROGRESS.equals(sessionService.detail(uid, s.getId()).getStatus())) {
            sessionService.finish(uid, s.getId());
        }
        sessionService.generateReport(uid, s.getId());
        JsonNode report = awaitReport(uid, s.getId());
        assertEquals("COMPLETED", report.path("status").asText());
        JsonNode payload = report.path("payload");
        JsonNode evRounds = payload.path("evidenceRounds");
        Map<String, JsonNode> evByKey = new HashMap<>();
        evRounds.forEach(e -> evByKey.put(e.path("roundKey").asText(), e));
        assertEquals("SUPERSEDED", evByKey.get("Q1-R1").path("evidenceStatus").asText());
        assertEquals("SUPERSEDED", evByKey.get("Q1-R2").path("evidenceStatus").asText());
        assertEquals("VALID", evByKey.get("Q1-R3").path("evidenceStatus").asText());
        assertEquals(3, evByKey.get("Q1-R1").path("supersededBySeq").asInt());
        assertEquals(1, evByKey.get("Q1-R3").path("supersedesSeq").asInt());
        assertEquals(2, payload.path("retryRecovery").path("supersededRounds").asInt());
        assertTrue(payload.path("retryRecovery").path("rule").asText().contains("旧 USER 轮及旧追问"));
        JsonNode firstQ = null;
        for (JsonNode q : payload.path("perQuestion")) if (q.path("questionIndex").asInt() == 1) firstQ = q;
        assertNotNull(firstQ);
        List<String> validKeys = new ArrayList<>();
        firstQ.path("validRoundKeys").forEach(k -> validKeys.add(k.asText()));
        assertTrue(validKeys.contains("Q1-R3"));
        assertFalse(validKeys.contains("Q1-R1"));
        assertFalse(validKeys.contains("Q1-R2"));

        JsonNode kbEv = payload.path("kbEvidence");
        assertTrue(kbEv.isArray() && kbEv.size() > 0, "报告应固化 kbRefs 到轮次的映射");
        boolean mapped = false;
        for (JsonNode e : kbEv) {
            assertEquals(true, e.path("inPool").asBoolean());
            List<String> v = new ArrayList<>(), old = new ArrayList<>();
            e.path("validRoundKeys").forEach(x -> v.add(x.asText()));
            e.path("supersededRoundKeys").forEach(x -> old.add(x.asText()));
            if (e.path("code").asText().equals("KB-001")) {
                assertTrue(v.contains("Q1-R3"), "KB-001 必须回指到有效的更正轮");
                assertTrue(old.contains("Q1-R1") || old.contains("Q1-R2"), "旧轮即使命中同一知识，也只能标为作废");
                mapped = true;
            }
        }
        assertTrue(mapped, "Fake 报告引用的 KB-001 应能反查到有效/作废轮");
        assertFalse(payload.path("contentScores").toString().contains("负责生产环境"),
                "报告引用证据中不得把已更正旧说法继续作为依据");

        ArgumentCaptor<LlmClient.ReportRequest> cap = ArgumentCaptor.forClass(LlmClient.ReportRequest.class);
        verify(fakeLlm, atLeastOnce()).generateReport(cap.capture());
        LlmClient.ReportRequest sent = cap.getValue();
        String context = String.join("\n", sent.qaChain().get(0).rounds());
        assertFalse(context.contains("我负责生产环境"), "旧结论不能进入报告评分上下文");
        assertFalse(context.contains("Q1-R1") || context.contains("Q1-R2"), "作废轮次不得出现在上下文");
        assertTrue(context.contains("Q1-R3") && context.contains("只参与测试"));
    }

    @Test
    @DisplayName("P3 追问失败重试：同一 qa_round 原地重试，seq 不变不增轮，报告记录 retryCount=1")
    void p3FailedFollowUpRetriesSameRoundAndReportsRecovery() throws Exception {
        long uid = uniqueUser();
        SessionDto.SessionView s = sessionService.create(uid, 1L, new boolean[1]);
        doThrow(new RuntimeException("模拟 LLM 限流失败")).doCallRealMethod().when(fakeLlm).generateFollowUp(any());
        SessionDto.AnswerResult r1 = submit(uid, s, "我参与过订单服务的测试与回归。", false);
        assertEquals("FAILED", r1.getFollowUpState());
        Long itemId = s.getQuestionItems().get(0).getId();
        List<QaRound> before = qaRoundMapper.selectList(new LambdaQueryWrapper<QaRound>()
                .eq(QaRound::getQuestionItemId, itemId).orderByAsc(QaRound::getSeq));
        QaRound failed = before.stream().filter(r -> QaRound.ROLE_INTERVIEWER.equals(r.getRole()) && r.getSeq() > 0)
                .findFirst().orElseThrow();
        Long roundId = failed.getId();
        assertEquals(QaRound.FUP_FAILED, failed.getFollowUpState());
        assertEquals(0, failed.getRetryCount());
        assertTrue(failed.getLastError().contains("模拟 LLM 限流失败"));
        assertEquals(3, before.size());

        SessionDto.AnswerResult retried = sessionService.retryFollowUp(uid, s.getId(), itemId);
        assertEquals("READY", retried.getFollowUpState());
        assertNotNull(retried.getFollowUpContent());
        List<QaRound> after = qaRoundMapper.selectList(new LambdaQueryWrapper<QaRound>()
                .eq(QaRound::getQuestionItemId, itemId).orderByAsc(QaRound::getSeq));
        assertEquals(3, after.size(), "重试只能更新同一追问行，不能新增轮次");
        QaRound recovered = qaRoundMapper.selectById(roundId);
        assertEquals(2, recovered.getSeq());
        assertEquals(QaRound.FUP_READY, recovered.getFollowUpState());
        assertEquals(1, recovered.getRetryCount());
        assertNull(recovered.getLastError());
        assertEquals(roundId, after.get(2).getId());

        sessionService.finish(uid, s.getId());
        sessionService.generateReport(uid, s.getId());
        JsonNode report = awaitReport(uid, s.getId());
        JsonNode payload = report.path("payload");
        assertEquals(1, payload.path("retryRecovery").path("retriedRounds").asInt());
        assertEquals(1, payload.path("retryRecovery").path("readyFollowUps").asInt());
        assertEquals(0, payload.path("retryRecovery").path("failedFollowUps").asInt());
        JsonNode fupEvidence = null;
        for (JsonNode e : payload.path("evidenceRounds")) if (e.path("roundKey").asText().equals("Q1-R2")) fupEvidence = e;
        assertNotNull(fupEvidence);
        assertEquals("READY", fupEvidence.path("followUpState").asText());
        assertEquals(1, fupEvidence.path("retryCount").asInt());
        assertEquals(roundId.longValue(), fupEvidence.path("roundId").asLong());
    }

    @Test
    @DisplayName("P3 SSE 超时：等待超时把同一追问轮置 FAILED 并留错误码，不新增悬空证据或重复轮次")
    void p3SseTimeoutMarksSameRoundFailedWithoutNewRound() throws Exception {
        long uid = uniqueUser();
        SessionDto.SessionView s = sessionService.create(uid, 1L, new boolean[1]);
        Long itemId = s.getQuestionItems().get(0).getId();
        Long[] roundId = new Long[1];
        doAnswer(inv -> {
            Thread.sleep(3000);
            return "{\"followUp\":\"延迟返回的追问\"}";
        }).when(fakeLlm).generateFollowUp(any());
        int version = s.getVersion();
        CompletableFuture<SessionDto.AnswerResult> future = CompletableFuture.supplyAsync(() ->
                sessionService.submitAnswer(uid, s.getId(), answerReq(itemId, "我先说一个基本回答。", version, false)));
        // 等追问轮以 PENDING 落库，再订阅 SSE；350ms 等待超时应落到同一轮 FAILED
        QaRound fup = null;
        for (int i = 0; i < 80 && fup == null; i++) {
            List<QaRound> rounds = qaRoundMapper.selectList(new LambdaQueryWrapper<QaRound>()
                    .eq(QaRound::getQuestionItemId, itemId).orderByAsc(QaRound::getSeq));
            fup = rounds.stream().filter(r -> QaRound.ROLE_INTERVIEWER.equals(r.getRole()) && r.getSeq() > 0).findFirst().orElse(null);
            if (fup == null) Thread.sleep(25);
        }
        assertNotNull(fup, "提交线程应先落下 PENDING 追问轮");
        roundId[0] = fup.getId();
        SseEmitter emitter = sessionService.openFollowUpStream(uid, s.getId(), itemId);
        assertNotNull(emitter);
        Thread.sleep(700);
        QaRound timedOut = qaRoundMapper.selectById(roundId[0]);
        assertEquals(QaRound.FUP_FAILED, timedOut.getFollowUpState(), "SSE 超时应让同一轮进入可重试的 FAILED");
        assertTrue(timedOut.getLastError().contains("FOLLOW_UP_TIMEOUT"));
        assertEquals(2, timedOut.getSeq());
        assertEquals(0, timedOut.getRetryCount());
        List<QaRound> during = qaRoundMapper.selectList(new LambdaQueryWrapper<QaRound>()
                .eq(QaRound::getQuestionItemId, itemId));
        assertEquals(3, during.size(), "超时不能插入新的追问轮");

        SessionDto.AnswerResult submitted = future.get(6, TimeUnit.SECONDS);
        assertNotNull(submitted);
        QaRound finalRound = qaRoundMapper.selectById(roundId[0]);
        List<QaRound> after = qaRoundMapper.selectList(new LambdaQueryWrapper<QaRound>()
                .eq(QaRound::getQuestionItemId, itemId));
        assertEquals(3, after.size());
        assertEquals(2, finalRound.getSeq());
        assertTrue(Set.of(QaRound.FUP_READY, QaRound.FUP_FAILED).contains(finalRound.getFollowUpState()));
    }

    // ==================== P4 ====================

    @Test
    @DisplayName("P4 检索：同义表达查询卡顿能召回慢查询 KB-002，分类/岗位硬过滤不串库")
    void p4IdfCategoryAndSynonymRecall() {
        List<KnowledgeRetriever.Hit> hits = knowledgeRetriever.search(1L, "查询卡顿 怎么优化", "TECH", 8);
        assertFalse(hits.isEmpty());
        KnowledgeRetriever.Hit slow = hits.stream().filter(h -> "KB-002".equals(h.item().getKbCode())).findFirst().orElse(null);
        assertNotNull(slow, "同义表达“查询卡顿”应召回 TECH 下的慢查询条目 KB-002");
        assertTrue(slow.matchedTerms().contains("syn:slow_query"), "同义规范 token 应参与命中");
        assertTrue(hits.size() <= 8);
        assertTrue(hits.stream().allMatch(h -> "TECH".equals(h.item().getCategory())), "分类必须硬过滤");

        List<KnowledgeRetriever.Hit> behavior = knowledgeRetriever.search(1L, "接口突然变慢 查询卡顿 慢查询", "BEHAVIOR", 8);
        assertTrue(behavior.stream().noneMatch(h -> "KB-002".equals(h.item().getKbCode())), "TECH 知识不能串入行为题");

        List<KnowledgeRetriever.Hit> pos1 = knowledgeRetriever.search(1L, "Vue 浏览器事件循环 响应式", null, 20);
        assertTrue(pos1.stream().noneMatch(h -> "KB-006".equals(h.item().getKbCode()) || "KB-008".equals(h.item().getKbCode())),
                "岗位 1 的检索不得串入岗位 2 的前端知识");
        Set<String> pos1Codes = new HashSet<>();
        for (KnowledgeItem k : knowledgeItemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getPositionId, 1L).eq(KnowledgeItem::getDeleted, 0L))) pos1Codes.add(k.getKbCode());
        assertTrue(pos1.stream().allMatch(h -> pos1Codes.contains(h.item().getKbCode())));

        Map<String, Double> idf = knowledgeRetriever.idf(knowledgeRetriever.active(1L));
        assertTrue(idf.get("临键") > idf.get("接口"), "稀疏术语的 IDF 权重必须高于高频词");
        List<KnowledgeRetriever.Hit> limited = knowledgeRetriever.search(1L, "MySQL 索引 事务 Spring JVM 消息 缓存", "TECH", 3);
        assertEquals(3, limited.size());
    }

    @Test
    @DisplayName("P4 报告引用池：按轮次分类检索，最多 8 条进入 LLM，kbRefs 全部落在池内且逐编号有有效轮次")
    void p4ReportPoolIsBoundedAndEveryRefHasValidRound() throws Exception {
        // 直接取带能力标注的 TECH 题，确保报告只围绕该题一个业务背景
        Long qid = competencyService.variants(1L).get(0).getVariants().stream()
                .filter(v -> "TECH".equals(v.getCategory())).findFirst().orElseThrow().getQuestionId();
        long uid = uniqueUser();
        SessionDto.CreateReq req = new SessionDto.CreateReq();
        req.setPositionId(1L);
        req.setMode(InterviewSession.MODE_SPECIAL);
        Question source = questionMapper.selectById(qid);
        req.setFocusCategory(source.getCategory());
        req.setVariantQuestionIds(List.of(qid));
        SessionDto.SessionView s = sessionService.create(uid, req, new boolean[1]);
        submit(uid, s, "InnoDB 用 B+ 树做索引，非叶子节点存键，叶子节点存数据并用双向链表连接，所以范围查询高效。", false);
        sessionService.finish(uid, s.getId());
        sessionService.generateReport(uid, s.getId());
        JsonNode report = awaitReport(uid, s.getId());
        assertEquals("COMPLETED", report.path("status").asText());

        ArgumentCaptor<LlmClient.ReportRequest> cap = ArgumentCaptor.forClass(LlmClient.ReportRequest.class);
        verify(fakeLlm, atLeastOnce()).generateReport(cap.capture());
        LlmClient.ReportRequest sent = cap.getValue();
        assertTrue(sent.knowledge().size() <= 8, "top-K 上下文最多 8 条");
        Set<String> pool = new HashSet<>();
        sent.knowledge().forEach(k -> pool.add(k.code()));
        Set<String> pos1Codes = new HashSet<>();
        for (KnowledgeItem k : knowledgeItemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getPositionId, 1L).eq(KnowledgeItem::getDeleted, 0L))) pos1Codes.add(k.getKbCode());
        assertTrue(pos1Codes.containsAll(pool), "引用池必须全部来自岗位 1 知识库");

        JsonNode payload = report.path("payload");
        Set<String> cited = new HashSet<>();
        for (JsonNode dim : payload.path("contentScores")) dim.path("kbRefs").forEach(x -> cited.add(x.asText()));
        for (JsonNode plan : payload.path("plan")) if (!plan.path("kbRef").asText().isBlank()) cited.add(plan.path("kbRef").asText());
        assertTrue(pool.containsAll(cited), "报告实际引用的 kbRefs 必须全部落在本次引用池内");
        Set<String> mapped = new HashSet<>();
        for (JsonNode ev : payload.path("kbEvidence")) {
            assertEquals(true, ev.path("inPool").asBoolean());
            mapped.add(ev.path("code").asText());
            assertTrue(pool.contains(ev.path("code").asText()));
            assertTrue(ev.path("validRoundKeys").size() > 0, "保留的引用必须能指向至少一个有效轮次");
        }
        assertEquals(cited, mapped);
        assertFalse(cited.isEmpty(), "Fake 输出中的池内引用应被保留，便于验证 kbRefs 映射");
    }

    // ==================== helpers ====================

    private static CompetencyDto.CompetencyView comp(String code, String name, String desc) {
        CompetencyDto.CompetencyView c = new CompetencyDto.CompetencyView();
        c.setCode(code);
        c.setName(name);
        c.setDescription(desc);
        c.setRubricPoints(List.of("核心原理与边界说清楚", "能结合场景给出做法", "能说明取舍与验证方式"));
        return c;
    }

    private static CompetencyDto.QuestionTagUpdate tag(Long qid, String code, String group) {
        CompetencyDto.QuestionTagUpdate t = new CompetencyDto.QuestionTagUpdate();
        t.setQuestionId(qid);
        t.setCompetencyCode(code);
        t.setVariantGroup(group);
        return t;
    }

    private static List<CompetencyDto.Judgment> fullJudgments(CompetencyDto.BlindPaperView paper, Map<Long, String> tags) {
        Set<String> taskCodes = new HashSet<>();
        paper.getTasks().forEach(t -> taskCodes.add(t.getCode()));
        List<CompetencyDto.Judgment> judgments = new ArrayList<>();
        for (CompetencyDto.AnonymousPaper ap : List.of(paper.getPaperA(), paper.getPaperB())) {
            for (CompetencyDto.PaperQuestion q : ap.getQuestions()) {
                CompetencyDto.Judgment j = new CompetencyDto.Judgment();
                j.setPaper(ap.getLabel());
                j.setQuestionId(q.getQuestionId());
                String code = tags.get(q.getQuestionId());
                j.setCoveredCodes(code != null && taskCodes.contains(code) ? List.of(code) : List.of());
                judgments.add(j);
            }
        }
        return judgments;
    }

    private static CompetencyDto.ComparisonReq comparisonReq(String code, Long q1, Long q2, String a1, String a2) {
        CompetencyDto.ComparisonReq req = new CompetencyDto.ComparisonReq();
        req.setPositionId(1L);
        req.setCompetencyCode(code);
        req.setFirstQuestionId(q1);
        req.setVariantQuestionId(q2);
        req.setFirstAnswer(a1);
        req.setVariantAnswer(a2);
        return req;
    }

    private SessionDto.SessionView singleQuestionSession(long uid, CompetencyDto.QuestionTagView q) {
        SessionDto.CreateReq req = new SessionDto.CreateReq();
        req.setPositionId(1L);
        req.setMode(InterviewSession.MODE_SPECIAL);
        req.setFocusCategory(q.getCategory());
        req.setVariantQuestionIds(List.of(q.getQuestionId()));
        boolean[] created = new boolean[1];
        return sessionService.create(uid, req, created);
    }

    private static long uniqueUser() {
        return 1_000_000L + Math.abs(new java.util.Random().nextInt(900_000_000));
    }

    private SessionDto.AnswerResult submit(long userId, SessionDto.SessionView s, String content, boolean correctsPrevious) {
        SessionDto.SessionView fresh = sessionService.detail(userId, s.getId());
        return sessionService.submitAnswer(userId, s.getId(), answerReq(
                s.getQuestionItems().get(0).getId(), content, fresh.getVersion(), correctsPrevious));
    }

    private SessionDto.AnswerReq answerReq(Long itemId, String content, int version, boolean correctsPrevious) {
        SessionDto.AnswerReq req = new SessionDto.AnswerReq();
        req.setQuestionItemId(itemId);
        req.setContent(content);
        req.setAnswerToken(UUID.randomUUID().toString());
        req.setClientVersion(version);
        req.setCorrectsPrevious(correctsPrevious);
        return req;
    }

    private JsonNode awaitReport(long userId, Long sessionId) throws Exception {
        for (int i = 0; i < 100; i++) {
            SessionDto.ReportView v = sessionService.getReport(userId, sessionId);
            if ("COMPLETED".equals(v.getStatus()) || "FAILED".equals(v.getStatus())) {
                return om.readTree(om.writeValueAsString(v));
            }
            Thread.sleep(100);
        }
        fail("报告在 10 秒内未落定");
        return null;
    }
}
