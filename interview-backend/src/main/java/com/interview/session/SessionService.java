package com.interview.session;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interview.audit.AuditService;
import com.interview.common.ApiError;
import com.interview.common.BizException;
import com.interview.config.InterviewProperties;
import com.interview.entity.*;
import com.interview.llm.LlmClient;
import com.interview.llm.LlmProperties;
import com.interview.mapper.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 面试会话核心服务。
 * 红线落点：D1 answerToken UNIQUE / D2 先查库再调 LLM / D3 report.session_id UNIQUE /
 *          D5 乐观锁 / B1 懒判定 / BR3 未作答不计分 / BR4 提交即定稿 / C1-C3 AI 兜底。
 */
@Slf4j
@Service
public class SessionService {

    private final InterviewSessionMapper sessionMapper;
    private final QuestionItemMapper questionItemMapper;
    private final QaRoundMapper qaRoundMapper;
    private final QuestionMapper questionMapper;
    private final PositionMapper positionMapper;
    private final ReportMapper reportMapper;
    private final KnowledgeRetriever knowledgeRetriever;
    private final LlmClient llmClient;
    private final LlmProperties llmProps;
    private final InterviewProperties props;
    private final TransactionTemplate tx;
    private final ObjectMapper objectMapper;
    /** 报告异步执行器：ObjectProvider 延迟查找，避免 Runner↔Service 构造器循环依赖 */
    private final ObjectProvider<ReportAsyncRunner> reportRunner;

    /** 审计旁路：单测直接构造服务时为 null */
    @Autowired(required = false)
    private AuditService auditService;

    /** 自建套卷 / JD 关键词依赖：单测直接构造服务时为 null，仅 PAPER / JD_MATCH 模式使用 */
    @Autowired(required = false)
    private CustomPaperMapper customPaperMapper;
    @Autowired(required = false)
    private CustomPaperItemMapper customPaperItemMapper;
    @Autowired(required = false)
    private PositionKeywordMapper positionKeywordMapper;

    private static final List<String> CATEGORIES = List.of("TECH", "PROJECT", "SCENARIO", "BEHAVIOR");
    /** 报告知识引用池上限：超过则按相关度裁剪，控制 prompt 长度 */
    private static final int KB_POOL_LIMIT = 8;

    public SessionService(InterviewSessionMapper sessionMapper, QuestionItemMapper questionItemMapper,
                          QaRoundMapper qaRoundMapper, QuestionMapper questionMapper,
                          PositionMapper positionMapper, ReportMapper reportMapper,
                          KnowledgeRetriever knowledgeRetriever,
                          LlmClient llmClient, LlmProperties llmProps,
                          InterviewProperties props, PlatformTransactionManager txManager,
                          ObjectMapper objectMapper,
                          ObjectProvider<ReportAsyncRunner> reportRunner) {
        this.sessionMapper = sessionMapper;
        this.questionItemMapper = questionItemMapper;
        this.qaRoundMapper = qaRoundMapper;
        this.questionMapper = questionMapper;
        this.positionMapper = positionMapper;
        this.reportMapper = reportMapper;
        this.knowledgeRetriever = knowledgeRetriever;
        this.llmClient = llmClient;
        this.llmProps = llmProps;
        this.props = props;
        this.tx = new TransactionTemplate(txManager);
        this.objectMapper = objectMapper;
        this.reportRunner = reportRunner;
    }

    // ==================== 发起会话（S03） ====================

    /** @param created 输出参数：false = D4 防双击幂等命中（HTTP 200），true = 新建（201） */
    public SessionDto.SessionView create(Long userId, Long positionId, boolean[] created) {
        SessionDto.CreateReq req = new SessionDto.CreateReq();
        req.setPositionId(positionId);
        return create(userId, req, created);
    }

    /**
     * 发起会话（S03 + 2026-12-21 模式扩展）：
     * STANDARD 标准 5 题（四类各≥1）/ QUICK 快速 3 题 / STRESS 压力面（难题优先，按难度降序取 5 题）/
     * SPECIAL 专项加练（只取 focusCategory 分类题，可不足 5 题；至少 1 题）。
     */
    @Transactional
    public SessionDto.SessionView create(Long userId, SessionDto.CreateReq req, boolean[] created) {
        if (!llmClient.isAvailable()) {
            throw BizException.aiUnavailable("AI 服务暂不可用，暂无法发起新面试");
        }
        Long positionId = req.getPositionId();
        String mode = normalizeMode(req.getMode());
        String focusCategory = null;
        Long paperId = null;
        if (InterviewSession.MODE_SPECIAL.equals(mode)) {
            focusCategory = req.getFocusCategory();
            if (focusCategory == null || !CATEGORIES.contains(focusCategory)) {
                throw BizException.badRequest("PARAM_INVALID", "专项加练需指定题型分类（TECH/PROJECT/SCENARIO/BEHAVIOR）");
            }
        }
        if (InterviewSession.MODE_PAPER.equals(mode)) {
            paperId = req.getPaperId();
            if (paperId == null) throw BizException.badRequest("PARAM_INVALID", "自建套卷模式需指定 paperId");
        }
        boolean jdMatched = InterviewSession.MODE_JD_MATCH.equals(mode);
        Position p = positionMapper.selectById(positionId);
        if (p == null || !Boolean.TRUE.equals(p.getEnabled())) {
            throw BizException.badRequest("岗位不存在或已停用");
        }
        LocalDateTime now = LocalDateTime.now();

        // D4：同用户同岗位 + 同模式（专项还要同分类）时间窗去重——返回已创建的会话
        LambdaQueryWrapper<InterviewSession> dedupW = new LambdaQueryWrapper<InterviewSession>()
                .eq(InterviewSession::getUserId, userId)
                .eq(InterviewSession::getPositionId, positionId)
                .eq(InterviewSession::getMode, mode)
                .gt(InterviewSession::getStartedAt, now.minusSeconds(props.getSession().getDedupWindowSeconds()))
                .orderByDesc(InterviewSession::getId)
                .last("LIMIT 1");
        if (focusCategory != null) dedupW.eq(InterviewSession::getFocusCategory, focusCategory);
        if (paperId != null) dedupW.eq(InterviewSession::getPaperId, paperId);
        if (jdMatched) dedupW.eq(InterviewSession::getJdMatched, true);
        boolean variantDrill = req.getVariantQuestionIds() != null && !req.getVariantQuestionIds().isEmpty();
        InterviewSession dedup = variantDrill ? null : sessionMapper.selectOne(dedupW);
        if (dedup != null) {
            created[0] = false;
            return detailOf(dedup.getId());
        }

        // 每日限额（A5）
        Long today = sessionMapper.selectCount(new LambdaQueryWrapper<InterviewSession>()
                .eq(InterviewSession::getUserId, userId)
                .ge(InterviewSession::getStartedAt, LocalDate.now().atStartOfDay()));
        if (today >= props.getQuota().getDailySessionLimit()) {
            throw new BizException(HttpStatus.TOO_MANY_REQUESTS, "DAILY_QUOTA_EXCEEDED",
                    "今日发起次数已达上限（" + props.getQuota().getDailySessionLimit() + " 场）");
        }

        // 同岗位 24h 内进行中 → 409（先恢复或放弃）
        Long inProgress = sessionMapper.selectCount(new LambdaQueryWrapper<InterviewSession>()
                .eq(InterviewSession::getUserId, userId)
                .eq(InterviewSession::getPositionId, positionId)
                .eq(InterviewSession::getStatus, InterviewSession.STATUS_IN_PROGRESS)
                .gt(InterviewSession::getLastActiveAt, now.minusHours(props.getSession().getResumeWindowHours())));
        if (inProgress > 0) {
            throw BizException.conflict("SESSION_EXISTS",
                    "已有进行中的同岗位会话（24 小时内），请先在历史列表恢复或放弃");
        }

        int count = InterviewSession.MODE_QUICK.equals(mode) ? 3 : props.getSession().getQuestionCount();
        List<Question> picked;
        if (variantDrill) {
            picked = pickByIds(positionId, req.getVariantQuestionIds(), count);
            count = picked.size();
        } else if (InterviewSession.MODE_PAPER.equals(mode)) {
            picked = pickByPaper(userId, paperId, positionId);
            if (picked.isEmpty()) {
                throw BizException.badRequest("自建套卷暂无可用题目，请先添加题目");
            }
            count = picked.size();
        } else if (InterviewSession.MODE_SPECIAL.equals(mode)) {
            picked = pickByCategory(positionId, focusCategory, count);
            if (picked.isEmpty()) {
                throw BizException.badRequest("该专项分类暂无可用题目，请换一类或联系管理员补充题库");
            }
        } else if (InterviewSession.MODE_STRESS.equals(mode)) {
            picked = pickStress(positionId, count);
            if (picked.size() < count) {
                throw BizException.badRequest("该岗位题库题目不足 " + count + " 道，请联系管理员补充");
            }
        } else if (jdMatched) {
            picked = pickByJdKeywords(positionId, count);
            if (picked.size() < count) {
                throw BizException.badRequest("该岗位题库题目不足 " + count + " 道，请联系管理员补充");
            }
        } else {
            picked = pickQuestions(positionId, count);
            if (picked.size() < count) {
                throw BizException.badRequest("该岗位题库题目不足 " + count + " 道，请联系管理员补充");
            }
        }

        InterviewSession s = new InterviewSession();
        s.setUserId(userId);
        s.setPositionId(positionId);
        s.setPositionName(p.getName());
        s.setMode(mode);
        s.setFocusCategory(focusCategory);
        s.setPaperId(paperId);
        s.setJdMatched(jdMatched);
        s.setStatus(InterviewSession.STATUS_IN_PROGRESS);
        s.setVersion(1);
        s.setStartedAt(now);
        s.setLastActiveAt(now);
        s.setCreatedAt(now);
        sessionMapper.insert(s);

        int idx = 1;
        for (Question q : picked) {
            QuestionItem item = new QuestionItem();
            item.setSessionId(s.getId());
            item.setQuestionId(q.getId());
            item.setQuestionIndex(idx++);
            item.setStem(q.getStem());              // 题目快照（设计 1.2，历史不可变）
            item.setCategory(q.getCategory());
            item.setDifficulty(q.getDifficulty());
            item.setStatus(QuestionItem.STATUS_UNANSWERED);
            item.setFollowUpCount(0);
            item.setVersion(1);
            item.setCreatedAt(now);
            questionItemMapper.insert(item);
            // 主问轮（设计 3.7：seq 0 = INTERVIEWER 主问）
            QaRound main = new QaRound();
            main.setQuestionItemId(item.getId());
            main.setSeq(0);
            main.setRole(QaRound.ROLE_INTERVIEWER);
            main.setContent(q.getStem());
            main.setCreatedAt(now);
            qaRoundMapper.insert(main);
        }
        audit(userId, "CREATE_SESSION", "INTERVIEW_SESSION", s.getId(), mode);
        created[0] = true;
        return detailOf(s.getId());
    }

    private static String normalizeMode(String raw) {
        if (raw == null || raw.isBlank()) return InterviewSession.MODE_STANDARD;
        String m = raw.trim().toUpperCase();
        if (!List.of(InterviewSession.MODE_STANDARD, InterviewSession.MODE_QUICK,
                InterviewSession.MODE_STRESS, InterviewSession.MODE_SPECIAL,
                InterviewSession.MODE_PAPER, InterviewSession.MODE_JD_MATCH).contains(m)) {
            throw BizException.badRequest("PARAM_INVALID", "mode 必须是 STANDARD/QUICK/STRESS/SPECIAL/PAPER/JD_MATCH");
        }
        return m;
    }

    /** BR2：四类题型各 ≥1，其余随机补足，共 count 道（QUICK 取 3 道时按分类顺序截断前 3 类） */
    private List<Question> pickQuestions(Long positionId, int count) {
        List<Question> all = questionMapper.selectList(new LambdaQueryWrapper<Question>()
                .eq(Question::getPositionId, positionId)
                .eq(Question::getDeleted, 0L));
        if (all.size() < count) return List.of();
        Map<String, List<Question>> byCat = all.stream()
                .collect(Collectors.groupingBy(Question::getCategory));
        List<Question> picked = new ArrayList<>();
        for (String cat : CATEGORIES) {
            if (picked.size() >= count) break;
            List<Question> pool = byCat.getOrDefault(cat, List.of());
            if (!pool.isEmpty()) {
                picked.add(pool.get(new Random().nextInt(pool.size())));
            }
        }
        for (Question q : all) {
            if (picked.size() >= count) break;
            if (picked.stream().noneMatch(x -> x.getId().equals(q.getId()))) picked.add(q);
        }
        return picked;
    }

    /** P2 变式复答：严格按指定变式题 ID 取题，保证「同能力、陌生题干」 */
    private List<Question> pickByIds(Long positionId, List<Long> ids, int limit) {
        List<Question> all = questionMapper.selectList(new LambdaQueryWrapper<Question>()
                .eq(Question::getPositionId, positionId)
                .eq(Question::getDeleted, 0L)
                .in(Question::getId, ids));
        Map<Long, Question> byId = all.stream().collect(Collectors.toMap(Question::getId, q -> q, (a, b) -> a));
        List<Question> out = new ArrayList<>();
        for (Long id : ids) {
            Question q = byId.get(id);
            if (q != null && out.stream().noneMatch(x -> x.getId().equals(q.getId()))) out.add(q);
            if (out.size() >= limit) break;
        }
        if (out.isEmpty()) throw BizException.badRequest("变式题不存在或不属于该岗位");
        return out;
    }

    /** 压力面：难题优先（HARD → MEDIUM → EASY），同难度按 id 稳定选取 */
    private List<Question> pickStress(Long positionId, int count) {
        List<Question> all = questionMapper.selectList(new LambdaQueryWrapper<Question>()
                .eq(Question::getPositionId, positionId)
                .eq(Question::getDeleted, 0L));
        if (all.size() < count) return List.of();
        Map<String, Integer> rank = Map.of("HARD", 0, "MEDIUM", 1, "EASY", 2);
        return all.stream()
                .sorted(Comparator.comparingInt((Question q) -> rank.getOrDefault(q.getDifficulty(), 9))
                        .thenComparing(Question::getId))
                .limit(count)
                .toList();
    }

    /** 专项加练：只取指定分类题，取满 count 或分类题用尽为止（可不足 5 题） */
    private List<Question> pickByCategory(Long positionId, String category, int count) {
        List<Question> pool = questionMapper.selectList(new LambdaQueryWrapper<Question>()
                .eq(Question::getPositionId, positionId)
                .eq(Question::getCategory, category)
                .eq(Question::getDeleted, 0L)
                .orderByAsc(Question::getId));
        return pool.stream().limit(count).toList();
    }

    /** 自建套卷：按卷内固定题序取题，校验归属与岗位一致（V11） */
    private List<Question> pickByPaper(Long userId, Long paperId, Long positionId) {
        if (customPaperMapper == null || customPaperItemMapper == null) {
            throw BizException.badRequest("自建套卷服务不可用");
        }
        CustomPaper paper = customPaperMapper.selectById(paperId);
        if (paper == null || !userId.equals(paper.getUserId())) {
            throw BizException.notFound("套卷不存在");
        }
        if (!positionId.equals(paper.getPositionId())) {
            throw BizException.badRequest("套卷与所选岗位不一致");
        }
        List<CustomPaperItem> items = customPaperItemMapper.selectList(new LambdaQueryWrapper<CustomPaperItem>()
                .eq(CustomPaperItem::getPaperId, paperId)
                .orderByAsc(CustomPaperItem::getSortOrder)
                .orderByAsc(CustomPaperItem::getId));
        List<Question> out = new ArrayList<>();
        for (CustomPaperItem it : items) {
            Question q = questionMapper.selectById(it.getQuestionId());
            if (q != null && (q.getDeleted() == null || q.getDeleted() == 0L)
                    && positionId.equals(q.getPositionId())) {
                out.add(q);
            }
        }
        return out;
    }

    /** JD 定向组卷：按 JD 关键词命中题干加权排序，不足部分用常规组卷补齐（V12） */
    private List<Question> pickByJdKeywords(Long positionId, int count) {
        List<PositionKeyword> keywords = positionKeywordMapper == null ? List.of()
                : positionKeywordMapper.selectList(new LambdaQueryWrapper<PositionKeyword>()
                        .eq(PositionKeyword::getPositionId, positionId)
                        .orderByDesc(PositionKeyword::getWeight));
        if (keywords.isEmpty()) {
            throw BizException.badRequest("该岗位尚未录入 JD，请先由管理员录入岗位 JD");
        }
        List<Question> all = questionMapper.selectList(new LambdaQueryWrapper<Question>()
                .eq(Question::getPositionId, positionId)
                .eq(Question::getDeleted, 0L));
        Map<Long, Double> score = new HashMap<>();
        for (Question q : all) {
            String stem = q.getStem() == null ? "" : q.getStem().toLowerCase(Locale.ROOT);
            double s = 0;
            for (PositionKeyword kw : keywords) {
                String word = kw.getKeyword() == null ? "" : kw.getKeyword().toLowerCase(Locale.ROOT);
                if (!word.isBlank() && stem.contains(word)) {
                    s += kw.getWeight() == null ? 1.0 : kw.getWeight().doubleValue();
                }
            }
            score.put(q.getId(), s);
        }
        List<Question> ranked = all.stream()
                .filter(q -> score.getOrDefault(q.getId(), 0.0) > 0)
                .sorted(Comparator.comparingDouble((Question q) -> -score.getOrDefault(q.getId(), 0.0))
                        .thenComparing(Question::getId))
                .limit(count)
                .collect(Collectors.toCollection(ArrayList::new));
        if (ranked.size() < count) {
            for (Question q : pickQuestions(positionId, count)) {
                if (ranked.size() >= count) break;
                if (ranked.stream().noneMatch(x -> x.getId().equals(q.getId()))) ranked.add(q);
            }
        }
        return ranked;
    }

    // ==================== 提交答案（S04/S05，D1/D2/D5） ====================

    /**
     * 不加外层 @Transactional：答案 + PENDING 追问必须在事务段提交后才调用 LLM。
     * 否则慢 Provider 会一直占着未提交行，SSE 永远看不到 PENDING、也无法在超时后驱动同轮重试。
     */
    public SessionDto.AnswerResult submitAnswer(Long userId, Long sessionId, SessionDto.AnswerReq req) {
        InterviewSession s = ownedSession(userId, sessionId);
        if (!InterviewSession.STATUS_IN_PROGRESS.equals(s.getStatus())) {
            throw BizException.conflict("SESSION_STATE_CONFLICT", "会话已不在进行中");
        }
        QuestionItem item = questionItemMapper.selectById(req.getQuestionItemId());
        if (item == null || !item.getSessionId().equals(sessionId)) {
            throw BizException.notFound("题目不存在或不属于该会话");
        }

        // 幂等命中（D1）：同 token 已落库 → 返回首次结果
        QaRound dup = qaRoundMapper.selectOne(new LambdaQueryWrapper<QaRound>()
                .eq(QaRound::getAnswerToken, req.getAnswerToken()).last("LIMIT 1"));
        if (dup != null) {
            SessionDto.AnswerResult replayed = rebuildResult(item, dup);
            replayed.setReplay(true);
            return replayed;
        }

        if (req.getContent() == null || req.getContent().isBlank() || req.getContent().length() > 2000) {
            throw new BizException(HttpStatus.BAD_REQUEST, "ANSWER_INVALID", "答案长度必须在 1–2000 字符",
                    List.of(new ApiError.Detail(item.getQuestionIndex(), item.getFollowUpCount(), "content",
                            "长度 " + (req.getContent() == null ? 0 : req.getContent().length()))));
        }
        // 定稿纪律（BR4）在「轮次」级：题目最后一轮是 USER = 该题已闭环，不可再答；
        // 最后一轮是 INTERVIEWER = 追问待答，允许作答；无轮次 = 主问待答
        QaRound latest = latestRoundOf(item.getId());
        if (latest != null && QaRound.ROLE_USER.equals(latest.getRole())) {
            throw BizException.conflict("ANSWER_ALREADY_FINAL",
                    "第 " + item.getQuestionIndex() + " 题问答链已闭环，答案不可修改");
        }
        // 顺序约束：只能答最早的「未闭环」题（主问未答，或追问链未答完）
        List<QuestionItem> ordered = questionItemMapper.selectList(new LambdaQueryWrapper<QuestionItem>()
                .eq(QuestionItem::getSessionId, sessionId)
                .orderByAsc(QuestionItem::getQuestionIndex));
        QuestionItem firstOpen = null;
        for (QuestionItem it : ordered) {
            QaRound last = latestRoundOf(it.getId());
            boolean closed = last != null && QaRound.ROLE_USER.equals(last.getRole());
            if (!closed) { firstOpen = it; break; }
        }
        if (firstOpen == null || !firstOpen.getId().equals(item.getId())) {
            throw BizException.conflict("ANSWER_ORDER_INVALID",
                    "只能回答当前题目（第 "
                            + (firstOpen == null ? "-" : firstOpen.getQuestionIndex()) + " 题）");
        }

        LocalDateTime now = LocalDateTime.now();
        // P3 跨轮改口：显式声明优先，兼容「更正/澄清」等确定性措辞；旧说法及被旧说法带偏的追问一并作废
        boolean explicitCorrection = Boolean.TRUE.equals(req.getCorrectsPrevious());
        Integer priorUserSeq = latestValidUserSeq(item.getId());
        boolean correction = explicitCorrection || isCrossRoundCorrection(latest, priorUserSeq, req.getContent());
        if (explicitCorrection && (priorUserSeq == null || latest == null
                || !QaRound.ROLE_INTERVIEWER.equals(latest.getRole()) || latest.getSeq() == null || latest.getSeq() == 0)) {
            throw BizException.badRequest("只有回答追问时才能声明更正前文；主问阶段没有可更正的说法");
        }
        boolean willFollowUp = !correction && item.getFollowUpCount() < props.getSession().getMaxFollowUp();

        // —— 事务段：乐观锁前进 + 定稿轮落库 + 追问轮 PENDING 落库（BR4，设计 3.7 写入流程）——
        QaRound fupRow;
        try {
            fupRow = tx.execute(status -> {
            int updated = sessionMapper.update(null, new LambdaUpdateWrapper<InterviewSession>()
                    .eq(InterviewSession::getId, sessionId)
                    .eq(InterviewSession::getVersion, req.getClientVersion())
                    .eq(InterviewSession::getStatus, InterviewSession.STATUS_IN_PROGRESS)
                    .set(InterviewSession::getVersion, req.getClientVersion() + 1)
                    .set(InterviewSession::getLastActiveAt, now));
            if (updated == 0) {
                throw BizException.conflict("VERSION_CONFLICT", "会话已被其他请求处理，请刷新后重试");
            }
            Integer maxSeq = maxSeqOf(item.getId());
            QaRound answer = new QaRound();
            answer.setQuestionItemId(item.getId());
            answer.setSeq(maxSeq + 1);
            answer.setRole(QaRound.ROLE_USER);
            answer.setContent(req.getContent());
            answer.setEvidenceStatus(QaRound.EVIDENCE_VALID);
            if (correction) {
                String note = "被后续更正轮 Q" + item.getQuestionIndex() + "-R" + (maxSeq + 1) + " 作废";
                qaRoundMapper.update(null, new LambdaUpdateWrapper<QaRound>()
                        .eq(QaRound::getQuestionItemId, item.getId())
                        .lt(QaRound::getSeq, maxSeq + 1)
                        .and(w -> w.eq(QaRound::getRole, QaRound.ROLE_USER)
                                .or().eq(QaRound::getRole, QaRound.ROLE_INTERVIEWER).gt(QaRound::getSeq, 0))
                        .set(QaRound::getEvidenceStatus, QaRound.EVIDENCE_SUPERSEDED)
                        .set(QaRound::getRevisionNote, note)
                        .set(QaRound::getSupersededBySeq, maxSeq + 1));
                answer.setSupersedesSeq(priorUserSeq);
                answer.setRevisionNote("跨轮改口：以 Q" + item.getQuestionIndex() + "-R" + (maxSeq + 1)
                        + " 更正 Q" + item.getQuestionIndex() + "-R" + priorUserSeq + " 的事实，旧说法不再进入后续追问与报告结论");
            }
            answer.setAnswerToken(req.getAnswerToken());
            answer.setRetryCount(0);
            // 截断到秒：DB DATETIME 会把小数秒四舍五入，写入前对齐避免重放比对差 1 秒
            answer.setFinalizedAt(now.truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
            answer.setCreatedAt(now);
            qaRoundMapper.insert(answer);   // answer_token UNIQUE 兜底 D1
            if (willFollowUp) {
                QaRound fup = new QaRound();
                fup.setQuestionItemId(item.getId());
                fup.setSeq(maxSeq + 2);
                fup.setRole(QaRound.ROLE_INTERVIEWER);
                fup.setFollowUpState(QaRound.FUP_PENDING);
                fup.setEvidenceStatus(QaRound.EVIDENCE_VALID);
                fup.setRetryCount(0);
                fup.setCreatedAt(now);
                qaRoundMapper.insert(fup);
                questionItemMapper.update(null, new LambdaUpdateWrapper<QuestionItem>()
                        .eq(QuestionItem::getId, item.getId())
                        .set(QuestionItem::getStatus, QuestionItem.STATUS_ANSWERED)
                        .set(QuestionItem::getFollowUpCount, item.getFollowUpCount() + 1));
                return fup;
            }
            questionItemMapper.update(null, new LambdaUpdateWrapper<QuestionItem>()
                    .eq(QuestionItem::getId, item.getId())
                    .set(QuestionItem::getStatus, QuestionItem.STATUS_ANSWERED));
            return null;
        });
        } catch (DuplicateKeyException e) {
            // 并发双击同 token：事务已回滚（version 不消耗），回查首次结果
            QaRound first = qaRoundMapper.selectOne(new LambdaQueryWrapper<QaRound>()
                    .eq(QaRound::getAnswerToken, req.getAnswerToken()).last("LIMIT 1"));
            SessionDto.AnswerResult replayed = rebuildResult(item, first);
            replayed.setReplay(true);
            return replayed;
        }

        String followUpState = null;
        String followUpContent = null;
        Long nextItemId = null;
        boolean sessionFinished = false;

        if (fupRow != null) {
            // —— 事务外调 LLM（D2：轮次已落库，失败只置 FAILED，答案不丢 C1）——
            followUpState = generateFollowUp(item, fupRow);
            if (QaRound.FUP_READY.equals(followUpState)) {
                followUpContent = qaRoundMapper.selectById(fupRow.getId()).getContent();
            }
            nextItemId = item.getId();
        } else {
            Long[] next = advanceOrFinish(sessionId);
            nextItemId = next[0];
            sessionFinished = next[1] != null;
        }

        InterviewSession fresh = sessionMapper.selectById(sessionId);
        SessionDto.AnswerResult r = new SessionDto.AnswerResult();
        r.setQuestionItemId(item.getId());
        r.setAnswerToken(req.getAnswerToken());
        r.setFinalizedAt(now);
        r.setFollowUpState(followUpState);
        r.setFollowUpContent(followUpContent);
        r.setNextQuestionItemId(nextItemId);
        r.setSessionFinished(sessionFinished);
        r.setReplay(false);
        r.setSessionVersion(fresh.getVersion());
        return r;
    }

    /**
     * P3 跨轮改口的确定性兜底：只在「回答旧追问」且本题存在前序有效 USER 轮时生效。
     * 显式 correctsPrevious=true 不依赖措辞；关键词只收强更正语义，避免把正常补充误判为改口。
     */
    private boolean isCrossRoundCorrection(QaRound latest, Integer priorUserSeq, String content) {
        if (priorUserSeq == null || latest == null || !QaRound.ROLE_INTERVIEWER.equals(latest.getRole())
                || latest.getSeq() == null || latest.getSeq() == 0
                || content == null || content.isBlank()) return false;
        return List.of("更正一下", "我更正", "纠正一下", "我纠正", "我修正", "修正一下",
                "重新说明一下", "前面说错了", "刚才说错了", "收回刚才",
                "改为只参与", "只参与", "仅参与", "实际上我没有", "其实我没有",
                "不是负责", "并不负责", "不负责", "没有负责", "不是我负责", "并非我负责")
                .stream().anyMatch(content::contains);
    }

    private Integer latestValidUserSeq(Long itemId) {
        QaRound r = qaRoundMapper.selectOne(new LambdaQueryWrapper<QaRound>()
                .eq(QaRound::getQuestionItemId, itemId)
                .eq(QaRound::getRole, QaRound.ROLE_USER)
                .and(w -> w.isNull(QaRound::getEvidenceStatus)
                        .or().ne(QaRound::getEvidenceStatus, QaRound.EVIDENCE_SUPERSEDED))
                .orderByDesc(QaRound::getSeq).last("LIMIT 1"));
        return r == null ? null : r.getSeq();
    }

    /** 调 LLM 生成追问并落库。调用前提：轮次已存在且为 PENDING（D2 先查库原则由调用方保证） */
    private String generateFollowUp(QuestionItem item, QaRound fup) {
        try {
            // 岗位名不能传 null：提示词里会渲染成「目标岗位：null」，追问容易跑偏
            InterviewSession sess = sessionMapper.selectById(item.getSessionId());
            String positionName = sess == null ? "" : sess.getPositionName();
            String json = llmClient.generateFollowUp(new LlmClient.FollowUpRequest(
                    positionName, item.getStem(), lastUserAnswer(item.getId()),
                    parseHints(item), item.getFollowUpCount(),
                    sess == null ? List.of() : retrieveKb(sess.getPositionId(), item.getStem(), 2, item.getCategory())));
            String content = extractString(json, "followUp");
            if (content == null || content.isBlank()) throw new IllegalStateException("empty followUp");
            int updated = qaRoundMapper.update(null, new LambdaUpdateWrapper<QaRound>()
                    .eq(QaRound::getId, fup.getId())
                    .ne(QaRound::getEvidenceStatus, QaRound.EVIDENCE_SUPERSEDED)
                    .set(QaRound::getFollowUpState, QaRound.FUP_READY)
                    .set(QaRound::getContent, content)
                    .set(QaRound::getLastError, null));
            if (updated == 0) return null; // 生成期间已被跨轮改口作废：旧追问不得复活
            return QaRound.FUP_READY;
        } catch (Exception e) {
            log.warn("follow-up generation failed for item {}: {}", item.getId(), e.getMessage());
            qaRoundMapper.update(null, new LambdaUpdateWrapper<QaRound>()
                    .eq(QaRound::getId, fup.getId())
                    .ne(QaRound::getEvidenceStatus, QaRound.EVIDENCE_SUPERSEDED)
                    .set(QaRound::getFollowUpState, QaRound.FUP_FAILED)
                    .set(QaRound::getLastError, truncate("FOLLOW_UP_FAILED: " + e.getMessage(), 240)));
            return QaRound.FUP_FAILED;
        }
    }

    // ==================== 知识库（RAG） ====================

    /**
     * 引用编号兜底过滤：模型只被「要求」不编造，这里做硬校验——
     * 不属于该岗位知识库池的编号一律剔除，宁可没有引用也不把假编号展示给用户。
     */
    @SuppressWarnings("unchecked")
    private void sanitizeKbRefs(Map<String, Object> payload, List<LlmClient.ReportRequest.Kb> pool) {
        Set<String> valid = new HashSet<>();
        for (LlmClient.ReportRequest.Kb k : pool) valid.add(k.code());
        Map<String, Object> scores = (Map<String, Object>) payload.get("contentScores");
        if (scores != null) {
            for (Object v : scores.values()) {
                if (!(v instanceof Map<?, ?> dim)) continue;
                Map<String, Object> d = (Map<String, Object>) dim;
                Object refs = d.get("kbRefs");
                if (refs instanceof List<?> list) {
                    List<String> kept = list.stream().map(String::valueOf)
                            .filter(valid::contains).distinct().toList();
                    if (kept.size() != list.size()) {
                        log.info("report kbRefs 过滤掉 {} 个不在引用池内的编号", list.size() - kept.size());
                    }
                    d.put("kbRefs", kept);
                }
            }
        }
        if (payload.get("plan") instanceof List<?> plan) {
            for (Object o : plan) {
                if (!(o instanceof Map<?, ?> p)) continue;
                Map<String, Object> item = (Map<String, Object>) p;
                Object ref = item.get("kbRef");
                if (ref != null && !valid.contains(String.valueOf(ref))) item.put("kbRef", "");
            }
        }
    }

    /**
     * 追问轻量检索（P4）：岗位硬隔离 + 题目分类硬过滤 + IDF 加权，取最相关的 k 条。
     * 检索不到相关条目时返回空，宁缺毋滥（空列表渲染成「无检索片段」，模型不会编造编号）。
     */
    private List<String> retrieveKb(Long positionId, String query, int k, String category) {
        return knowledgeRetriever.search(positionId, query, category, k).stream()
                .map(s -> s.item().getKbCode() + " " + s.item().getTopic() + "：" + s.item().getContent())
                .toList();
    }

    /** 报告里每个被保留的 kbRef 都反查到轮次；A/B 之外的作废轮也保留状态供复核 */
    @SuppressWarnings("unchecked")
    private void collectCitedKbRefs(Map<String, Object> payload, Map<String, List<String>> cited) {
        if (payload.get("contentScores") instanceof Map<?, ?> scores) {
            for (Map.Entry<?, ?> e : scores.entrySet()) {
                if (!(e.getValue() instanceof Map<?, ?> dim)) continue;
                addCitations(cited, "contentScores." + e.getKey(), dim.get("kbRefs"));
            }
        }
        if (payload.get("perQuestion") instanceof List<?> perQ) {
            for (Object o : perQ) {
                if (!(o instanceof Map<?, ?> q)) continue;
                addCitations(cited, "perQuestion[" + q.get("questionIndex") + "].kbRefs", q.get("kbRefs"));
            }
        }
        if (payload.get("plan") instanceof List<?> plan) {
            for (int i = 0; i < plan.size(); i++) {
                if (!(plan.get(i) instanceof Map<?, ?> p)) continue;
                addCitations(cited, "plan[" + i + "].kbRef", List.of(p.get("kbRef") == null ? "" : p.get("kbRef")));
            }
        }
    }

    private static void addCitations(Map<String, List<String>> cited, String scope, Object refs) {
        if (!(refs instanceof List<?> list)) return;
        for (Object o : list) {
            if (o == null) continue;
            String code = String.valueOf(o);
            if (code.isBlank()) continue;
            List<String> scopes = cited.computeIfAbsent(code, k -> new ArrayList<>());
            if (!scopes.contains(scope)) scopes.add(scope);
        }
    }

    private static String evidenceStatusOf(QaRound r) {
        return r.getEvidenceStatus() == null ? QaRound.EVIDENCE_VALID : r.getEvidenceStatus();
    }

    private static String roundKey(Integer questionIndex, Integer seq) {
        return "Q" + questionIndex + "-R" + seq;
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private record ReportRound(QuestionItem item, QaRound round, String key, String status) {}

    /** 追问手动重试（C1）：先查库，PENDING/READY 直接返回，仅 FAILED 才真调 LLM */
    public SessionDto.AnswerResult retryFollowUp(Long userId, Long sessionId, Long itemId) {
        ownedSession(userId, sessionId);
        QuestionItem item = questionItemMapper.selectById(itemId);
        if (item == null || !item.getSessionId().equals(sessionId)) {
            throw BizException.notFound("题目不存在或不属于该会话");
        }
        QaRound fup = latestFollowUpRound(itemId);
        if (fup == null) throw BizException.badRequest("该题没有待生成的追问");
        if (QaRound.EVIDENCE_SUPERSEDED.equals(fup.getEvidenceStatus())) {
            throw BizException.conflict("FOLLOW_UP_SUPERSEDED", "该追问已随跨轮改口作废，不可再次生成");
        }
        if (QaRound.FUP_PENDING.equals(fup.getFollowUpState())) {
            return simpleResult(item, QaRound.FUP_PENDING, null);
        }
        if (QaRound.FUP_READY.equals(fup.getFollowUpState())) {
            return simpleResult(item, QaRound.FUP_READY, fup.getContent());   // 幂等命中
        }
        if (!llmClient.isAvailable()) {
            throw BizException.aiUnavailable("AI 服务仍不可用，请稍后再试");
        }
        // 同轮重试：FAILED → PENDING 的条件更新兼作抢占，不新增 qa_round；超时/失败后的 seq 保持不变
        int claimed = qaRoundMapper.update(null, new LambdaUpdateWrapper<QaRound>()
                .eq(QaRound::getId, fup.getId())
                .eq(QaRound::getFollowUpState, QaRound.FUP_FAILED)
                .set(QaRound::getFollowUpState, QaRound.FUP_PENDING)
                .set(QaRound::getLastError, null)
                .setSql("retry_count = retry_count + 1"));
        if (claimed == 0) {
            QaRound now = qaRoundMapper.selectById(fup.getId());
            return simpleResult(item, now == null ? fup.getFollowUpState() : now.getFollowUpState(),
                    now != null && QaRound.FUP_READY.equals(now.getFollowUpState()) ? now.getContent() : null);
        }
        String state = generateFollowUp(item, fup);
        return simpleResult(item, state,
                QaRound.FUP_READY.equals(state) ? qaRoundMapper.selectById(fup.getId()).getContent() : null);
    }

    /** SSE 订阅追问（A6）：READY→409（直接取详情）；PENDING→轮询推送；FAILED→error 事件 */
    public SseEmitter openFollowUpStream(Long userId, Long sessionId, Long itemId) {
        ownedSession(userId, sessionId);
        QuestionItem item = questionItemMapper.selectById(itemId);
        if (item == null || !item.getSessionId().equals(sessionId)) {
            throw BizException.notFound("题目不存在或不属于该会话");
        }
        QaRound fup = latestFollowUpRound(itemId);
        if (fup == null) throw BizException.badRequest("该题没有待生成的追问");
        if (QaRound.FUP_READY.equals(fup.getFollowUpState())) {
            throw BizException.conflict("FOLLOW_UP_ALREADY_READY", "追问已就绪，请从会话详情获取");
        }
        SseEmitter emitter = new SseEmitter(llmProps.getReadTimeoutMs() + 5_000L);
        Thread poller = new Thread(() -> {
            try {
                long deadline = System.currentTimeMillis() + llmProps.getReadTimeoutMs();
                while (System.currentTimeMillis() < deadline) {
                    QaRound cur = qaRoundMapper.selectById(fup.getId());
                    if (QaRound.FUP_READY.equals(cur.getFollowUpState())) {
                        emitter.send(SseEmitter.event().name("follow_up")
                                .data(objectMapper.writeValueAsString(Map.of(
                                        "content", cur.getContent() == null ? "" : cur.getContent(),
                                        "roundId", cur.getId(), "seq", cur.getSeq(),
                                        "retryCount", cur.getRetryCount() == null ? 0 : cur.getRetryCount()))));
                        emitter.send(SseEmitter.event().name("done"));
                        emitter.complete();
                        return;
                    }
                    if (QaRound.FUP_FAILED.equals(cur.getFollowUpState())) {
                        Map<String, Object> err = new LinkedHashMap<>();
                        err.put("code", "FOLLOW_UP_FAILED");
                        err.put("roundId", cur.getId());
                        err.put("seq", cur.getSeq());
                        err.put("message", cur.getLastError() == null ? "追问生成失败，答案已保存，可重试" : cur.getLastError());
                        emitter.send(SseEmitter.event().name("error").data(objectMapper.writeValueAsString(err)));
                        emitter.complete();
                        return;
                    }
                    Thread.sleep(300);
                }
                // SSE 等待超时：同一 qa_round 标 FAILED 并记录原因，客户端重试走同轮生成，不新增轮次
                int timedOut = qaRoundMapper.update(null, new LambdaUpdateWrapper<QaRound>()
                        .eq(QaRound::getId, fup.getId())
                        .eq(QaRound::getFollowUpState, QaRound.FUP_PENDING)
                        .set(QaRound::getFollowUpState, QaRound.FUP_FAILED)
                        .set(QaRound::getLastError, "FOLLOW_UP_TIMEOUT: SSE 等待追问超时"));
                Map<String, Object> err = new LinkedHashMap<>();
                err.put("code", "FOLLOW_UP_TIMEOUT");
                err.put("roundId", fup.getId());
                err.put("seq", fup.getSeq());
                err.put("stateChanged", timedOut > 0);
                err.put("message", "等待追问超时，答案已保存；可对同一轮重试");
                emitter.send(SseEmitter.event().name("error").data(objectMapper.writeValueAsString(err)));
                emitter.complete();
            } catch (Exception e) {
                emitter.completeWithError(e);
            }
        });
        poller.setDaemon(true);
        poller.start();
        return emitter;
    }

    // ==================== 提前结束（S07/B2/BR3） ====================

    @Transactional
    public SessionDto.SessionView finish(Long userId, Long sessionId) {
        ownedSession(userId, sessionId);
        int updated = sessionMapper.update(null, new LambdaUpdateWrapper<InterviewSession>()
                .eq(InterviewSession::getId, sessionId)
                .eq(InterviewSession::getStatus, InterviewSession.STATUS_IN_PROGRESS)
                .set(InterviewSession::getStatus, InterviewSession.STATUS_PENDING_REPORT)
                .set(InterviewSession::getFinishedAt, LocalDateTime.now())
                .setSql("version = version + 1"));
        if (updated == 0) {
            throw BizException.conflict("SESSION_STATE_CONFLICT", "会话已不在进行中");
        }
        audit(userId, "FINISH_SESSION", "INTERVIEW_SESSION", sessionId, null);
        return detailOf(sessionId);   // 未答题保持 UNANSWERED（BR3：不计分不记 0）
    }

    // ==================== 报告（S09/S10，D3/C3/BR6） ====================

    /**
     * 触发报告生成（2026-12-23 异步化）：同步段在独立事务里做 D3 建行/状态分流，
     * 【事务提交后】才移交 reportExecutor 线程池——否则异步线程读不到未提交行，
     * 报告会永远停在 GENERATING。本方法立即返回；前端轮询 GET /report。
     */
    public SessionDto.ReportView generateReport(Long userId, Long sessionId) {
        ReportTrigger t = tx.execute(st -> prepareReportTrigger(userId, sessionId));
        if (t.trigger()) {
            reportRunner.getObject().run(t.sessionId());
            return buildReportView(reportMapper.selectById(t.reportId()));
        }
        return buildReportView(t.row());   // 幂等命中：直接用事务内读到的行
    }

    /** 同步段产物：触发生成 + 报告行（幂等命中时 row 非空且不触发） */
    private record ReportTrigger(Long sessionId, Long reportId, boolean trigger, Report row) {}

    @Transactional
    protected ReportTrigger prepareReportTrigger(Long userId, Long sessionId) {
        InterviewSession s = ownedSession(userId, sessionId);
        Report row = reportMapper.selectOne(new LambdaQueryWrapper<Report>()
                .eq(Report::getSessionId, sessionId).last("LIMIT 1"));

        if (InterviewSession.STATUS_COMPLETED.equals(s.getStatus())) {
            if (row != null && Report.STATUS_COMPLETED.equals(row.getStatus())) {
                return new ReportTrigger(sessionId, row.getId(), false, row);   // D3 幂等命中
            }
            throw BizException.conflict("SESSION_STATE_CONFLICT", "会话状态异常（已完成但无报告），请联系检查数据");
        }
        if (!InterviewSession.STATUS_PENDING_REPORT.equals(s.getStatus())) {
            throw BizException.conflict("SESSION_STATE_CONFLICT", "会话尚未结束答题，无法生成报告");
        }
        boolean freshlyCreated = false;
        if (row == null) {
            row = new Report();
            row.setSessionId(sessionId);
            row.setStatus(Report.STATUS_GENERATING);
            row.setCreatedAt(LocalDateTime.now());
            try {
                reportMapper.insert(row);   // session_id UNIQUE = D3 数据层互斥
                freshlyCreated = true;
            } catch (DuplicateKeyException e) {
                // 并发首次生成：本事务前面的普通 SELECT 已建立 REPEATABLE READ 快照，
                // 唯一键等待后普通 SELECT 仍可能看不到对方刚提交的行；必须用当前读 FOR UPDATE。
                row = reportMapper.selectOne(new LambdaQueryWrapper<Report>()
                        .eq(Report::getSessionId, sessionId).last("FOR UPDATE"));
                if (row == null) {
                    throw BizException.conflict("REPORT_GENERATING", "报告正在生成或刚被其他请求创建，请稍候查询");
                }
            }
        }
        if (!freshlyCreated) {
            // 已有行：按状态分流（自己刚插的行不走这里）
            if (Report.STATUS_GENERATING.equals(row.getStatus())) {
                throw BizException.conflict("REPORT_GENERATING", "报告正在生成中，请稍候查询");
            }
            if (Report.STATUS_COMPLETED.equals(row.getStatus())) {
                return new ReportTrigger(sessionId, row.getId(), false, row);    // D3 幂等命中
            }
            // FAILED → C3 重试：UPDATE 同一行，不产生第二份
            reportMapper.update(null, new LambdaUpdateWrapper<Report>()
                    .eq(Report::getId, row.getId())
                    .set(Report::getStatus, Report.STATUS_GENERATING));
        }
        return new ReportTrigger(sessionId, row.getId(), true, null);
    }

    /** 异步线程入口：加载最新行后执行生成（失败在 doGenerate 内落 FAILED，可重试） */
    public void finishReportGeneration(Long sessionId) {
        InterviewSession s = sessionMapper.selectById(sessionId);
        Report row = reportMapper.selectOne(new LambdaQueryWrapper<Report>()
                .eq(Report::getSessionId, sessionId).last("LIMIT 1"));
        if (s == null || row == null || !Report.STATUS_GENERATING.equals(row.getStatus())) {
            return;   // 行不存在或状态已漂移（幂等），什么都不做
        }
        doGenerate(s, row);
    }

    private SessionDto.ReportView doGenerate(InterviewSession s, Report row) {
        try {
            List<QuestionItem> items = questionItemMapper.selectList(new LambdaQueryWrapper<QuestionItem>()
                    .eq(QuestionItem::getSessionId, s.getId())
                    .orderByAsc(QuestionItem::getQuestionIndex));
            List<Integer> unanswered = items.stream()
                    .filter(i -> QuestionItem.STATUS_UNANSWERED.equals(i.getStatus()))
                    .map(QuestionItem::getQuestionIndex).toList();
            List<LlmClient.ReportRequest.QaSnapshot> chain = new ArrayList<>();
            List<ReportRound> reportRounds = new ArrayList<>();
            Map<Integer, List<String>> allRoundKeys = new LinkedHashMap<>();
            Map<Integer, List<String>> validRoundKeys = new LinkedHashMap<>();
            Map<String, List<String>> refsByRound = new LinkedHashMap<>();
            Map<String, List<Map<String, Object>>> codeRoundRefs = new LinkedHashMap<>();
            int failedFollowUps = 0, readyFollowUps = 0, supersededRounds = 0, revisionCount = 0, retriedRounds = 0;
            for (QuestionItem item : items) {
                List<QaRound> allRounds = qaRoundMapper.selectList(new LambdaQueryWrapper<QaRound>()
                        .eq(QaRound::getQuestionItemId, item.getId())
                        .orderByAsc(QaRound::getSeq));
                List<String> keys = new ArrayList<>();
                List<String> validKeys = new ArrayList<>();
                for (QaRound r : allRounds) {
                    String st = evidenceStatusOf(r);
                    String key = roundKey(item.getQuestionIndex(), r.getSeq());
                    reportRounds.add(new ReportRound(item, r, key, st));
                    keys.add(key);
                    if (QaRound.EVIDENCE_VALID.equals(st)) validKeys.add(key);
                    if (QaRound.EVIDENCE_SUPERSEDED.equals(st)) supersededRounds++;
                    if (r.getRevisionNote() != null && !r.getRevisionNote().isBlank()) revisionCount++;
                    if (QaRound.FUP_FAILED.equals(r.getFollowUpState())) failedFollowUps++;
                    if (QaRound.FUP_READY.equals(r.getFollowUpState())) readyFollowUps++;
                    if (r.getRetryCount() != null && r.getRetryCount() > 0) retriedRounds++;
                }
                allRoundKeys.put(item.getQuestionIndex(), keys);
                validRoundKeys.put(item.getQuestionIndex(), validKeys);
                if (QuestionItem.STATUS_UNANSWERED.equals(item.getStatus())) continue;  // BR3 分母
                // P3：跨轮改口后旧 USER 轮与其带偏的旧追问均标 SUPERSEDED，不进入评分上下文
                List<String> rounds = allRounds.stream()
                        .filter(r -> QaRound.EVIDENCE_VALID.equals(evidenceStatusOf(r)))
                        .map(r -> r.getRole() + "[" + roundKey(item.getQuestionIndex(), r.getSeq()) + "]: " + r.getContent()).toList();
                chain.add(new LlmClient.ReportRequest.QaSnapshot(
                        item.getQuestionIndex(), item.getCategory(), item.getStem(), rounds));
            }

            // P4：每道已答题的每个有效 USER 轮按题目分类检索；引用池取各轮 top3 的并集再按 IDF 分数取前 8
            Map<String, KnowledgeRetriever.Hit> poolByCode = new LinkedHashMap<>();
            for (ReportRound rr : reportRounds) {
                if (!QaRound.ROLE_USER.equals(rr.round().getRole())) continue;
                if (!QaRound.EVIDENCE_VALID.equals(rr.status()) && !QaRound.EVIDENCE_SUPERSEDED.equals(rr.status())) continue;
                if (QuestionItem.STATUS_UNANSWERED.equals(rr.item().getStatus())) continue;
                List<KnowledgeRetriever.Hit> hits = knowledgeRetriever.search(s.getPositionId(),
                        nullToEmpty(rr.item().getStem()) + "\n" + nullToEmpty(rr.round().getContent()),
                        rr.item().getCategory(), 3);
                List<String> codes = new ArrayList<>();
                for (KnowledgeRetriever.Hit h : hits) {
                    String code = h.item().getKbCode();
                    codes.add(code);
                    Map<String, Object> ref = new LinkedHashMap<>();
                    ref.put("roundKey", rr.key());
                    ref.put("questionIndex", rr.item().getQuestionIndex());
                    ref.put("seq", rr.round().getSeq());
                    ref.put("role", rr.round().getRole());
                    ref.put("evidenceStatus", rr.status());
                    ref.put("retryCount", rr.round().getRetryCount() == null ? 0 : rr.round().getRetryCount());
                    codeRoundRefs.computeIfAbsent(code, k -> new ArrayList<>()).add(ref);
                    if (QaRound.EVIDENCE_VALID.equals(rr.status())) {
                        poolByCode.merge(code, h, (a, b) -> a.score() >= b.score() ? a : b);
                    }
                }
                refsByRound.put(rr.key(), codes);
            }
            List<KnowledgeRetriever.Hit> chosenHits = poolByCode.values().stream()
                    .sorted(Comparator.comparingDouble((KnowledgeRetriever.Hit h) -> -h.score())
                            .thenComparing(h -> h.item().getId()))
                    .limit(KB_POOL_LIMIT).toList();
            List<LlmClient.ReportRequest.Kb> kb = chosenHits.stream()
                    .map(h -> new LlmClient.ReportRequest.Kb(
                            h.item().getKbCode(), h.item().getTopic(), h.item().getContent()))
                    .toList();

            List<Map<String, Object>> evidenceRounds = new ArrayList<>();
            for (ReportRound rr : reportRounds) {
                QaRound r = rr.round();
                Map<String, Object> er = new LinkedHashMap<>();
                er.put("roundId", r.getId());
                er.put("roundKey", rr.key());
                er.put("questionIndex", rr.item().getQuestionIndex());
                er.put("seq", r.getSeq());
                er.put("role", r.getRole());
                er.put("evidenceStatus", rr.status());
                er.put("followUpState", r.getFollowUpState());
                er.put("revisionNote", r.getRevisionNote());
                er.put("supersedesSeq", r.getSupersedesSeq());
                er.put("supersededBySeq", r.getSupersededBySeq());
                er.put("retryCount", r.getRetryCount() == null ? 0 : r.getRetryCount());
                er.put("lastError", r.getLastError());
                er.put("kbRefs", refsByRound.getOrDefault(rr.key(), List.of()));
                er.put("content", r.getContent());
                evidenceRounds.add(er);
            }

            String json = llmClient.generateReport(new LlmClient.ReportRequest(
                    s.getPositionName(), chain, unanswered, kb));
            Map<String, Object> payload = objectMapper.readValue(json, Map.class);
            sanitizeKbRefs(payload, kb);

            // BR6 证据校验：四维评分必须带非空评语；缺失即 C2 生成失败，绝不造分数
            Map<String, Object> scores = (Map<String, Object>) payload.get("contentScores");
            List<String> missing = new ArrayList<>();
            for (String k : List.of("correctness", "depth", "logic", "match")) {
                Map<String, Object> dim = scores == null ? null : (Map<String, Object>) scores.get(k);
                if (dim == null || dim.get("comment") == null || String.valueOf(dim.get("comment")).isBlank()) {
                    missing.add(k);
                }
            }
            if (!missing.isEmpty()) {
                throw new IllegalStateException("评分缺证据维度: " + missing);
            }

            // BR3 归一化：perQuestion 必须覆盖全部题目；未作答行强制 score=null。
            // LLM 是参考引擎，确定性不变量在应用层强制（绝不造分；宁可缺分不编造）
            List<Map<String, Object>> perQ = new ArrayList<>(
                    (List<Map<String, Object>>) payload.getOrDefault("perQuestion", new ArrayList<>()));
            Map<Integer, Map<String, Object>> byIdx = new LinkedHashMap<>();
            for (Map<String, Object> r : perQ) {
                Object idx = r.get("questionIndex");
                if (idx instanceof Number n) byIdx.put(n.intValue(), r);
            }
            for (QuestionItem it : items) {
                int idx = it.getQuestionIndex();
                boolean un = unanswered.contains(idx);
                Map<String, Object> r = byIdx.get(idx);
                if (r == null) {
                    r = new LinkedHashMap<>();
                    r.put("questionIndex", idx);
                    r.put("category", it.getCategory());
                    r.put("score", null);
                    r.put("comment", un ? "未作答（不计入平均分）" : "该题评分缺失（不计入平均分）");
                    perQ.add(r);
                } else if (un) {
                    r.put("score", null);
                    r.put("comment", "未作答（不计入平均分）");
                    r.remove("highlight");
                }
            }
            payload.put("perQuestion", perQ);
            for (Map<String, Object> pq : perQ) {
                int idx = pq.get("questionIndex") instanceof Number n ? n.intValue() : -1;
                pq.put("evidenceRoundKeys", allRoundKeys.getOrDefault(idx, List.of()));
                pq.put("validRoundKeys", validRoundKeys.getOrDefault(idx, List.of()));
            }

            // P3/P4：报告评分回指有效轮次；kbRefs 保持字符串兼容，同时给出逐编号→轮次/作废状态映射
            Map<String, List<String>> citedIn = new LinkedHashMap<>();
            collectCitedKbRefs(payload, citedIn);
            List<Map<String, Object>> kbEvidence = new ArrayList<>();
            citedIn.forEach((code, scopes) -> {
                List<Map<String, Object>> refs = codeRoundRefs.getOrDefault(code, List.of());
                Map<String, Object> ev = new LinkedHashMap<>();
                ev.put("code", code);
                ev.put("inPool", true);
                ev.put("citedIn", scopes);
                ev.put("rounds", refs);
                ev.put("validRoundKeys", refs.stream().filter(x -> QaRound.EVIDENCE_VALID.equals(x.get("evidenceStatus")))
                        .map(x -> x.get("roundKey")).toList());
                ev.put("supersededRoundKeys", refs.stream().filter(x -> QaRound.EVIDENCE_SUPERSEDED.equals(x.get("evidenceStatus")))
                        .map(x -> x.get("roundKey")).toList());
                kbEvidence.add(ev);
            });

            // P3：轮次证据映射与 SSE 追问超时/重试恢复口径随报告固化，可逐轮核验
            payload.put("evidenceRounds", evidenceRounds);
            payload.put("kbEvidence", kbEvidence);
            payload.put("retryRecovery", Map.of(
                    "failedFollowUps", failedFollowUps,
                    "readyFollowUps", readyFollowUps,
                    "supersededRounds", supersededRounds,
                    "revisionCount", revisionCount,
                    "retriedRounds", retriedRounds,
                    "rule", "追问超时/失败仅置轮次 FAILED，答案不丢；重试复用同一 qa_round；"
                            + "跨轮改口将旧 USER 轮及旧追问标 SUPERSEDED，报告仅引用 VALID 轮；"
                            + "kbRefs 逐编号映射到有效/作废轮次，池外编号仍被硬过滤"));

            // 真实模型偶尔把 totalScore 输出成 "NaN"/"N/A" 等不可解析值。
            // 不编造分数：优先取模型数字；只有无法解析时才用“已作答逐题分的算术平均”回算，并标明来源。
            BigDecimal parsedTotal = parseTotalScore(payload.get("totalScore"));
            BigDecimal totalScore;
            if (parsedTotal != null) {
                totalScore = parsedTotal;
                payload.put("totalScoreSource", "llm");
            } else {
                totalScore = averageAnsweredScore(perQ);
                if (totalScore == null) {
                    throw new IllegalStateException("评分无法解析且没有可回算的已作答逐题分数");
                }
                payload.put("totalScoreSource", "perQuestionAverage");
                payload.put("totalScoreNormalization", "LLM 总分缺失或不是数字，按已作答逐题分数均值回算");
            }
            payload.put("totalScore", totalScore);

            int answered = items.size() - unanswered.size();
            reportMapper.update(null, new LambdaUpdateWrapper<Report>()
                    .eq(Report::getId, row.getId())
                    .set(Report::getStatus, Report.STATUS_COMPLETED)
                    .set(Report::getTotalScore, totalScore)
                    .set(Report::getAnsweredCount, answered)   // BR3：分母只含 ANSWERED
                    .set(Report::getPayload, objectMapper.writeValueAsString(payload))
                    .set(Report::getGeneratedAt, LocalDateTime.now()));
            sessionMapper.update(null, new LambdaUpdateWrapper<InterviewSession>()
                    .eq(InterviewSession::getId, s.getId())
                    .eq(InterviewSession::getStatus, InterviewSession.STATUS_PENDING_REPORT)
                    .set(InterviewSession::getStatus, InterviewSession.STATUS_COMPLETED)
                    .setSql("version = version + 1"));
            audit(s.getUserId(), "GENERATE_REPORT", "REPORT", row.getId(), "会话=" + s.getId());
            return buildReportView(reportMapper.selectById(row.getId()));
        } catch (Exception e) {
            log.warn("report generation failed for session {}: {}", s.getId(), e.getMessage());
            // C3：FAILED 停留 PENDING_REPORT，可重试（UPDATE 同一行，不产生第二份）
            reportMapper.update(null, new LambdaUpdateWrapper<Report>()
                    .eq(Report::getId, row.getId())
                    .set(Report::getStatus, Report.STATUS_FAILED));
            SessionDto.ReportView v = new SessionDto.ReportView();
            v.setSessionId(s.getId());
            v.setStatus(Report.STATUS_FAILED);
            v.setPayload(Map.of("failReason", "报告生成失败：AI 输出未通过证据校验或服务异常，可重新生成"));
            return v;
        }
    }

    /** 兼容数字、"8.0"、"8/10" 等文本；NaN/Infinity/无数字返回 null，交给逐题分回算。 */
    private static BigDecimal parseTotalScore(Object raw) {
        if (raw == null) return null;
        if (raw instanceof Number n) {
            double d = n.doubleValue();
            if (!Double.isFinite(d)) return null;
            return BigDecimal.valueOf(d);
        }
        String s = String.valueOf(raw).trim();
        if (s.isEmpty()) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("-?\\d+(?:\\.\\d+)?").matcher(s);
        if (!m.find()) return null;
        try {
            return new BigDecimal(m.group());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 回算只使用归一化后的已作答逐题分（未作答 score 已清为 null），绝不把未作答算进分母。 */
    private static BigDecimal averageAnsweredScore(List<Map<String, Object>> perQ) {
        BigDecimal sum = BigDecimal.ZERO;
        int n = 0;
        for (Map<String, Object> row : perQ) {
            Object score = row.get("score");
            if (!(score instanceof Number num)) continue;
            double d = num.doubleValue();
            if (!Double.isFinite(d)) continue;
            sum = sum.add(BigDecimal.valueOf(d));
            n++;
        }
        if (n == 0) return null;
        return sum.divide(BigDecimal.valueOf(n), 2, java.math.RoundingMode.HALF_UP);
    }

    public SessionDto.ReportView getReport(Long userId, Long sessionId) {
        InterviewSession s = ownedSession(userId, sessionId);
        Report row = reportMapper.selectOne(new LambdaQueryWrapper<Report>()
                .eq(Report::getSessionId, sessionId).last("LIMIT 1"));
        if (row != null && Report.STATUS_COMPLETED.equals(row.getStatus())) {
            return buildReportView(row);
        }
        SessionDto.ReportView v = new SessionDto.ReportView();
        v.setSessionId(sessionId);
        v.setStatus(row == null ? Report.STATUS_GENERATING : row.getStatus());
        return v;
    }

    @SuppressWarnings("unchecked")
    private SessionDto.ReportView buildReportView(Report row) {
        SessionDto.ReportView v = new SessionDto.ReportView();
        v.setSessionId(row.getSessionId());
        v.setStatus(row.getStatus());
        v.setGeneratedAt(row.getGeneratedAt());
        v.setTotalScore(row.getTotalScore());
        v.setAnsweredCount(row.getAnsweredCount());
        try {
            v.setPayload(row.getPayload() == null ? null : objectMapper.readValue(row.getPayload(), Map.class));
        } catch (Exception e) {
            v.setPayload(null);
        }
        return v;
    }

    // ==================== 历史/详情（S08/S12，B1 懒判定） ====================

    public List<SessionDto.SummaryView> history(Long userId) {
        harvestAbandoned(userId);
        List<InterviewSession> sessions = sessionMapper.selectList(new LambdaQueryWrapper<InterviewSession>()
                .eq(InterviewSession::getUserId, userId)
                .orderByDesc(InterviewSession::getStartedAt));
        Map<Long, Report> reports = reportsBySessionIds(
                sessions.stream().map(InterviewSession::getId).toList());
        return sessions.stream().map(s -> toSummary(s, reports)).toList();
    }

    /** 可选分页：不传 page/size 时保持原 List 响应，避免破坏既有前端与冒烟脚本 */
    public Object history(Long userId, Integer page, Integer size) {
        if (page == null && size == null) return history(userId);
        int p = page == null ? 1 : page;
        int s = size == null ? 20 : size;
        if (p < 1 || s < 1 || s > 100) throw BizException.badRequest("page 从 1 起，size 范围 1–100");
        harvestAbandoned(userId);
        Page<InterviewSession> result = sessionMapper.selectPage(new Page<>(p, s),
                new LambdaQueryWrapper<InterviewSession>()
                        .eq(InterviewSession::getUserId, userId)
                        .orderByDesc(InterviewSession::getStartedAt));
        Map<Long, Report> reports = reportsBySessionIds(
                result.getRecords().stream().map(InterviewSession::getId).toList());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("records", result.getRecords().stream().map(x -> toSummary(x, reports)).toList());
        out.put("total", result.getTotal());
        out.put("page", p);
        out.put("size", s);
        return out;
    }

    private SessionDto.SummaryView toSummary(InterviewSession s, Map<Long, Report> reports) {
        SessionDto.SummaryView v = new SessionDto.SummaryView();
        v.setId(s.getId());
        v.setPositionId(s.getPositionId());
        v.setPositionName(s.getPositionName());
        v.setMode(s.getMode());
        v.setFocusCategory(s.getFocusCategory());
        v.setPaperId(s.getPaperId());
        v.setJdMatched(s.getJdMatched());
        v.setStatus(s.getStatus());
        v.setStartedAt(s.getStartedAt());
        v.setLastActiveAt(s.getLastActiveAt());
        Report r = reports.get(s.getId());
        if (r != null && Report.STATUS_COMPLETED.equals(r.getStatus())) {
            v.setTotalScore(r.getTotalScore());
        }
        return v;
    }

    public SessionDto.SessionView detail(Long userId, Long sessionId) {
        ownedSession(userId, sessionId);
        return detailOf(sessionId);
    }

    // ==================== 用户自主清理（S10 扩展） ====================

    /**
     * 删除本人的一场历史（含轮次/题目/报告，物理删除）。
     * 红线澄清：「历史不可变」约束的是**存在期间的内容**（快照/报告不被改写）；
     * 用户主动清除自己的数据是产品功能，走硬删且仅限本人。
     */
    @Transactional
    public void deleteSession(Long userId, Long sessionId) {
        ownedSession(userId, sessionId);
        deleteCascade(sessionId);
        audit(userId, "DELETE_SESSION", "INTERVIEW_SESSION", sessionId, null);
    }

    /** 清空本人全部历史场次，返回删除的场次数 */
    @Transactional
    public int clearSessions(Long userId) {
        List<InterviewSession> mine = sessionMapper.selectList(new LambdaQueryWrapper<InterviewSession>()
                .eq(InterviewSession::getUserId, userId));
        mine.forEach(s -> deleteCascade(s.getId()));
        audit(userId, "CLEAR_HISTORY", "INTERVIEW_SESSION", null, "删除 " + mine.size() + " 场");
        return mine.size();
    }

    private void audit(Long userId, String action, String targetType, Long targetId, String detail) {
        if (auditService != null) auditService.log(userId, action, targetType, targetId, detail);
    }

    /** 删除顺序：子表 → 父表（qa_round → question_item → report → interview_session） */
    private void deleteCascade(Long sessionId) {
        List<Long> itemIds = questionItemMapper.selectList(new LambdaQueryWrapper<QuestionItem>()
                        .eq(QuestionItem::getSessionId, sessionId)).stream()
                .map(QuestionItem::getId).toList();
        if (!itemIds.isEmpty()) {
            qaRoundMapper.delete(new LambdaQueryWrapper<QaRound>()
                    .in(QaRound::getQuestionItemId, itemIds));
        }
        questionItemMapper.delete(new LambdaQueryWrapper<QuestionItem>()
                .eq(QuestionItem::getSessionId, sessionId));
        reportMapper.delete(new LambdaQueryWrapper<Report>()
                .eq(Report::getSessionId, sessionId));
        sessionMapper.deleteById(sessionId);
    }

    // ==================== 私有工具 ====================

    /** 归属校验（越权一律 404）+ 懒判定收割（B1：读时收割，无定时任务） */
    private InterviewSession ownedSession(Long userId, Long sessionId) {
        harvestAbandoned(userId);
        InterviewSession s = sessionMapper.selectById(sessionId);
        if (s == null || !s.getUserId().equals(userId)) {
            throw BizException.notFound("会话不存在");
        }
        return s;
    }

    private void harvestAbandoned(Long userId) {
        sessionMapper.update(null, new LambdaUpdateWrapper<InterviewSession>()
                .eq(InterviewSession::getUserId, userId)
                .eq(InterviewSession::getStatus, InterviewSession.STATUS_IN_PROGRESS)
                .lt(InterviewSession::getLastActiveAt,
                        LocalDateTime.now().minusHours(props.getSession().getResumeWindowHours()))
                .set(InterviewSession::getStatus, InterviewSession.STATUS_ABANDONED));
    }

    private Integer maxSeqOf(Long itemId) {
        QaRound last = qaRoundMapper.selectOne(new LambdaQueryWrapper<QaRound>()
                .eq(QaRound::getQuestionItemId, itemId)
                .orderByDesc(QaRound::getSeq).last("LIMIT 1"));
        return last == null ? -1 : last.getSeq();
    }

    private QaRound latestFollowUpRound(Long itemId) {
        return qaRoundMapper.selectOne(new LambdaQueryWrapper<QaRound>()
                .eq(QaRound::getQuestionItemId, itemId)
                .eq(QaRound::getRole, QaRound.ROLE_INTERVIEWER)
                .gt(QaRound::getSeq, 0)
                .orderByDesc(QaRound::getSeq).last("LIMIT 1"));
    }

    /** 题内最新一轮（null = 主问未答）。role=USER 即闭环（BR4 轮次级定稿） */
    private QaRound latestRoundOf(Long itemId) {
        return qaRoundMapper.selectOne(new LambdaQueryWrapper<QaRound>()
                .eq(QaRound::getQuestionItemId, itemId)
                .orderByDesc(QaRound::getSeq).last("LIMIT 1"));
    }

    private String lastUserAnswer(Long itemId) {
        QaRound a = qaRoundMapper.selectOne(new LambdaQueryWrapper<QaRound>()
                .eq(QaRound::getQuestionItemId, itemId)
                .eq(QaRound::getRole, QaRound.ROLE_USER)
                .orderByDesc(QaRound::getSeq).last("LIMIT 1"));
        return a == null ? "" : a.getContent();
    }

    @SuppressWarnings("unchecked")
    private List<String> parseHints(QuestionItem item) {
        try {
            Question q = item.getQuestionId() == null ? null : questionMapper.selectById(item.getQuestionId());
            if (q == null || q.getFollowUpHints() == null) return List.of();
            return objectMapper.readValue(q.getFollowUpHints(), List.class);
        } catch (Exception e) {
            return List.of();
        }
    }

    private String extractString(String json, String key) {
        try {
            Map<?, ?> m = objectMapper.readValue(json, Map.class);
            Object v = m.get(key);
            return v == null ? null : String.valueOf(v);
        } catch (Exception e) {
            return null;
        }
    }

    private Map<Long, Report> reportsBySessionIds(List<Long> sessionIds) {
        if (sessionIds.isEmpty()) return Map.of();
        return reportMapper.selectList(new LambdaQueryWrapper<Report>()
                        .in(Report::getSessionId, sessionIds)).stream()
                .collect(Collectors.toMap(Report::getSessionId, r -> r, (a, b) -> a));
    }

    private SessionDto.AnswerResult simpleResult(QuestionItem item, String state, String content) {
        SessionDto.AnswerResult r = new SessionDto.AnswerResult();
        r.setQuestionItemId(item.getId());
        r.setFollowUpState(state);
        r.setFollowUpContent(content);
        r.setNextQuestionItemId(item.getId());
        r.setSessionFinished(false);
        return r;
    }

    /** 幂等命中（D1）：重建「首次提交时刻」的结果 */
    private SessionDto.AnswerResult rebuildResult(QuestionItem item, QaRound userRound) {
        QaRound nextFup = qaRoundMapper.selectOne(new LambdaQueryWrapper<QaRound>()
                .eq(QaRound::getQuestionItemId, item.getId())
                .eq(QaRound::getRole, QaRound.ROLE_INTERVIEWER)
                .gt(QaRound::getSeq, userRound.getSeq())
                .orderByAsc(QaRound::getSeq).last("LIMIT 1"));
        InterviewSession s = sessionMapper.selectById(item.getSessionId());
        SessionDto.AnswerResult r = new SessionDto.AnswerResult();
        r.setQuestionItemId(item.getId());
        r.setAnswerToken(userRound.getAnswerToken());
        r.setFinalizedAt(userRound.getFinalizedAt());
        r.setSessionVersion(s.getVersion());
        if (nextFup != null) {
            // 该轮之后本题还有追问轮：首次提交的结果是「继续在本题作答」
            r.setFollowUpState(nextFup.getFollowUpState());
            r.setFollowUpContent(QaRound.FUP_READY.equals(nextFup.getFollowUpState())
                    ? nextFup.getContent() : null);
            r.setNextQuestionItemId(item.getId());
            r.setSessionFinished(false);
        } else {
            // 本轮即闭环：首次提交的结果指向下一未闭环题；会话已收尾则报 finished
            if (InterviewSession.STATUS_IN_PROGRESS.equals(s.getStatus())) {
                QuestionItem next = firstOpenItem(s.getId(), item.getQuestionIndex());
                r.setNextQuestionItemId(next == null ? null : next.getId());
                r.setSessionFinished(false);
            } else {
                r.setNextQuestionItemId(null);
                r.setSessionFinished(true);
            }
        }
        return r;
    }

    /** 找 questionIndex &gt; minIndex 的第一个未闭环题（幂等重建用） */
    private QuestionItem firstOpenItem(Long sessionId, Integer afterIndex) {
        List<QuestionItem> ordered = questionItemMapper.selectList(new LambdaQueryWrapper<QuestionItem>()
                .eq(QuestionItem::getSessionId, sessionId)
                .gt(QuestionItem::getQuestionIndex, afterIndex)
                .orderByAsc(QuestionItem::getQuestionIndex));
        for (QuestionItem it : ordered) {
            QaRound last = latestRoundOf(it.getId());
            boolean closed = last != null && QaRound.ROLE_USER.equals(last.getRole());
            if (!closed) return it;
        }
        return null;
    }

    /** 追问链关闭后：找下一未答题；没有则转 PENDING_REPORT。@return [nextItemId, finishedFlag] */
    private Long[] advanceOrFinish(Long sessionId) {
        QuestionItem next = questionItemMapper.selectOne(new LambdaQueryWrapper<QuestionItem>()
                .eq(QuestionItem::getSessionId, sessionId)
                .eq(QuestionItem::getStatus, QuestionItem.STATUS_UNANSWERED)
                .orderByAsc(QuestionItem::getQuestionIndex).last("LIMIT 1"));
        if (next != null) return new Long[]{next.getId(), null};
        sessionMapper.update(null, new LambdaUpdateWrapper<InterviewSession>()
                .eq(InterviewSession::getId, sessionId)
                .eq(InterviewSession::getStatus, InterviewSession.STATUS_IN_PROGRESS)
                .set(InterviewSession::getStatus, InterviewSession.STATUS_PENDING_REPORT)
                .set(InterviewSession::getFinishedAt, LocalDateTime.now())
                .setSql("version = version + 1"));
        return new Long[]{null, 1L};
    }

    private Map<Long, List<QaRound>> roundsByItem(List<QuestionItem> items) {
        List<Long> ids = items.stream().map(QuestionItem::getId).toList();
        if (ids.isEmpty()) return Map.of();
        return qaRoundMapper.selectList(new LambdaQueryWrapper<QaRound>()
                        .in(QaRound::getQuestionItemId, ids)
                        .orderByAsc(QaRound::getSeq)).stream()
                .collect(Collectors.groupingBy(QaRound::getQuestionItemId));
    }

    private SessionDto.SessionView detailOf(Long sessionId) {
        InterviewSession s = sessionMapper.selectById(sessionId);
        List<QuestionItem> items = questionItemMapper.selectList(new LambdaQueryWrapper<QuestionItem>()
                .eq(QuestionItem::getSessionId, sessionId)
                .orderByAsc(QuestionItem::getQuestionIndex));
        Map<Long, List<QaRound>> byItem = roundsByItem(items);
        SessionDto.SessionView v = new SessionDto.SessionView();
        v.setId(s.getId());
        v.setPositionId(s.getPositionId());
        v.setPositionName(s.getPositionName());
        v.setMode(s.getMode());
        v.setFocusCategory(s.getFocusCategory());
        v.setPaperId(s.getPaperId());
        v.setJdMatched(s.getJdMatched());
        v.setStatus(s.getStatus());
        v.setVersion(s.getVersion());
        v.setStartedAt(s.getStartedAt());
        v.setLastActiveAt(s.getLastActiveAt());
        v.setQuestionItems(items.stream().map(i -> {
            SessionDto.ItemView iv = new SessionDto.ItemView();
            iv.setId(i.getId());
            iv.setQuestionId(i.getQuestionId());
            iv.setQuestionIndex(i.getQuestionIndex());
            iv.setCategory(i.getCategory());
            iv.setDifficulty(i.getDifficulty());
            iv.setStatus(i.getStatus());
            iv.setFollowUpCount(i.getFollowUpCount());
            iv.setRounds(byItem.getOrDefault(i.getId(), List.of()).stream().map(r -> {
                SessionDto.RoundView rv = new SessionDto.RoundView();
                rv.setSeq(r.getSeq());
                rv.setRole(r.getRole());
                rv.setContent(r.getContent());
                rv.setFinalizedAt(r.getFinalizedAt());
                rv.setFollowUpState(r.getFollowUpState());
                rv.setEvidenceStatus(evidenceStatusOf(r));
                rv.setRevisionNote(r.getRevisionNote());
                rv.setSupersedesSeq(r.getSupersedesSeq());
                rv.setSupersededBySeq(r.getSupersededBySeq());
                rv.setRetryCount(r.getRetryCount());
                rv.setLastError(r.getLastError());
                return rv;
            }).toList());
            return iv;
        }).toList());
        return v;
    }
}
