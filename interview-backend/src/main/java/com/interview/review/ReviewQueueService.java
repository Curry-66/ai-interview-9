package com.interview.review;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interview.audit.AuditService;
import com.interview.common.BizException;
import com.interview.entity.*;
import com.interview.mapper.*;
import com.interview.session.SessionDto;
import com.interview.session.SessionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 错题复习队列（第三条业务流程，V10）：
 * 报告弱题（≤2 分）一键入队 → 轻量 SM-2 间隔复习（掌握拉长间隔、延后缩短 ease）→ 到期一键转专项加练。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReviewQueueService {

    private static final double WEAK_THRESHOLD = 2.0;
    private static final List<Integer> INTERVAL_LADDER = List.of(1, 3, 7, 15, 30);

    private final ReviewQueueMapper reviewMapper;
    private final QuestionMapper questionMapper;
    private final QuestionItemMapper questionItemMapper;
    private final ReportMapper reportMapper;
    private final InterviewSessionMapper sessionMapper;
    private final PositionCompetencyMapper competencyMapper;
    private final ObjectMapper objectMapper;
    private final SessionService sessionService;

    @Autowired(required = false)
    private AuditService auditService;

    public List<ReviewQueueDto.ReviewItemView> list(Long userId, String status) {
        LambdaQueryWrapper<ReviewQueue> w = new LambdaQueryWrapper<ReviewQueue>()
                .eq(ReviewQueue::getUserId, userId);
        if (status != null && !status.isBlank()) {
            String s = status.trim().toUpperCase();
            if (!List.of(ReviewQueue.STATUS_DUE, ReviewQueue.STATUS_MASTERED).contains(s)) {
                throw BizException.badRequest("PARAM_INVALID", "status 必须是 DUE 或 MASTERED");
            }
            w.eq(ReviewQueue::getStatus, s);
        }
        w.orderByAsc(ReviewQueue::getDueAt).orderByAsc(ReviewQueue::getId);
        LocalDateTime now = LocalDateTime.now();
        return reviewMapper.selectList(w).stream().map(r -> {
            ReviewQueueDto.ReviewItemView v = toView(r);
            v.setDue(ReviewQueue.STATUS_DUE.equals(r.getStatus())
                    && r.getDueAt() != null && !r.getDueAt().isAfter(now));
            return v;
        }).toList();
    }

    /** 从本人已完成报告的弱题一键入队（幂等：同题已入队跳过） */
    @Transactional
    public ReviewQueueDto.ImportResult importWeakQuestions(Long userId) {
        List<InterviewSession> sessions = sessionMapper.selectList(new LambdaQueryWrapper<InterviewSession>()
                .eq(InterviewSession::getUserId, userId));
        if (sessions.isEmpty()) return importResult(0, 0, 0);
        Map<Long, InterviewSession> byId = new LinkedHashMap<>();
        for (InterviewSession s : sessions) byId.put(s.getId(), s);

        List<Report> reports = reportMapper.selectList(new LambdaQueryWrapper<Report>()
                .in(Report::getSessionId, byId.keySet())
                .eq(Report::getStatus, Report.STATUS_COMPLETED));

        List<WeakHit> hits = new ArrayList<>();
        for (Report r : reports) {
            Map<?, ?> payload = parse(r.getPayload());
            if (payload == null || !(payload.get("perQuestion") instanceof List<?> perQ)) continue;
            for (Object o : perQ) {
                if (!(o instanceof Map<?, ?> q)) continue;
                BigDecimal score = toScore(q.get("score"));
                if (score == null || score.doubleValue() > WEAK_THRESHOLD) continue;
                Integer idx = toInt(q.get("questionIndex"), -1);
                QuestionItem item = findItem(r.getSessionId(), idx);
                if (item == null || item.getQuestionId() == null) continue;
                InterviewSession s = byId.get(r.getSessionId());
                hits.add(new WeakHit(item.getQuestionId(), s.getPositionId(),
                        item.getCategory(), item.getStem(), r.getSessionId(), score));
            }
        }
        // 同题保留最近一次低分
        Map<Long, WeakHit> dedup = new LinkedHashMap<>();
        for (WeakHit h : hits) dedup.put(h.questionId(), h);

        int imported = 0, skipped = 0;
        LocalDateTime now = LocalDateTime.now();
        for (WeakHit h : dedup.values()) {
            if (reviewMapper.selectCount(new LambdaQueryWrapper<ReviewQueue>()
                    .eq(ReviewQueue::getUserId, userId)
                    .eq(ReviewQueue::getQuestionId, h.questionId())) > 0) {
                skipped++;
                continue;
            }
            ReviewQueue row = new ReviewQueue();
            row.setUserId(userId);
            row.setQuestionId(h.questionId());
            row.setPositionId(h.positionId());
            row.setCategory(h.category());
            row.setStemSnapshot(truncate(h.stem(), 1000));
            row.setSourceSessionId(h.sessionId());
            row.setLastScore(h.score());
            row.setDueAt(now);
            row.setIntervalDays(1);
            row.setEaseFactor(new BigDecimal("2.50"));
            row.setReviewCount(0);
            row.setStatus(ReviewQueue.STATUS_DUE);
            row.setCreatedAt(now);
            row.setUpdatedAt(now);
            try {
                reviewMapper.insert(row);
                imported++;
            } catch (DuplicateKeyException ignored) {
                skipped++;
            }
        }
        if (imported > 0) audit(userId, "REVIEW_IMPORT", "REVIEW_QUEUE", null, "imported=" + imported);
        return importResult(imported, skipped, dedup.size());
    }

    /** 标记掌握：SM-2 轻量调度，间隔按 1→3→7→15→30 天，ease +0.1；连续掌握 3 次自动 MASTERED */
    @Transactional
    public ReviewQueueDto.ReviewItemView master(Long userId, Long id) {
        ReviewQueue row = owned(userId, id);
        int count = (row.getReviewCount() == null ? 0 : row.getReviewCount()) + 1;
        int idx = Math.min(INTERVAL_LADDER.size() - 1, count - 1);
        int days = INTERVAL_LADDER.get(idx);
        BigDecimal ease = (row.getEaseFactor() == null ? new BigDecimal("2.50") : row.getEaseFactor())
                .add(new BigDecimal("0.10")).min(new BigDecimal("3.00"));
        String status = (count >= 3 && days >= 15) ? ReviewQueue.STATUS_MASTERED : ReviewQueue.STATUS_DUE;
        LocalDateTime now = LocalDateTime.now();
        reviewMapper.update(null, new LambdaUpdateWrapper<ReviewQueue>()
                .eq(ReviewQueue::getId, id)
                .eq(ReviewQueue::getUserId, userId)
                .set(ReviewQueue::getReviewCount, count)
                .set(ReviewQueue::getIntervalDays, days)
                .set(ReviewQueue::getEaseFactor, ease)
                .set(ReviewQueue::getDueAt, now.plusDays(days))
                .set(ReviewQueue::getStatus, status)
                .set(ReviewQueue::getUpdatedAt, now));
        audit(userId, "REVIEW_MASTER", "REVIEW_QUEUE", id, "interval=" + days);
        return toView(reviewMapper.selectById(id));
    }

    /** 延后复习：默认 +1 天，ease -0.2（下限 1.30） */
    @Transactional
    public ReviewQueueDto.ReviewItemView defer(Long userId, Long id, Integer days) {
        ReviewQueue row = owned(userId, id);
        int d = days == null ? 1 : Math.max(1, Math.min(30, days));
        BigDecimal ease = (row.getEaseFactor() == null ? new BigDecimal("2.50") : row.getEaseFactor())
                .subtract(new BigDecimal("0.20")).max(new BigDecimal("1.30"))
                .setScale(2, RoundingMode.HALF_UP);
        LocalDateTime base = row.getDueAt() != null && row.getDueAt().isAfter(LocalDateTime.now())
                ? row.getDueAt() : LocalDateTime.now();
        LocalDateTime now = LocalDateTime.now();
        reviewMapper.update(null, new LambdaUpdateWrapper<ReviewQueue>()
                .eq(ReviewQueue::getId, id)
                .eq(ReviewQueue::getUserId, userId)
                .set(ReviewQueue::getEaseFactor, ease)
                .set(ReviewQueue::getDueAt, base.plusDays(d))
                .set(ReviewQueue::getStatus, ReviewQueue.STATUS_DUE)
                .set(ReviewQueue::getUpdatedAt, now));
        audit(userId, "REVIEW_DEFER", "REVIEW_QUEUE", id, "days=" + d);
        return toView(reviewMapper.selectById(id));
    }

    /** 到期一键转专项加练：按该题分类开 SPECIAL 会话 */
    public SessionDto.SessionView drill(Long userId, Long id, boolean[] created) {
        return drill(userId, id, created, true);
    }

    /** P2：variant=true 时优先组「同能力、不同变式组」的陌生题复答会话 */
    public SessionDto.SessionView drill(Long userId, Long id, boolean[] created, boolean variant) {
        ReviewQueue row = owned(userId, id);
        SessionDto.CreateReq req = new SessionDto.CreateReq();
        req.setPositionId(row.getPositionId());
        req.setMode(InterviewSession.MODE_SPECIAL);
        req.setFocusCategory(row.getCategory());
        if (variant) {
            Question source = questionMapper.selectById(row.getQuestionId());
            if (source != null && source.getCompetencyCode() != null) {
                List<Question> variants = questionMapper.selectList(new LambdaQueryWrapper<Question>()
                        .eq(Question::getPositionId, row.getPositionId())
                        .eq(Question::getDeleted, 0L)
                        .eq(Question::getCompetencyCode, source.getCompetencyCode())
                        .ne(Question::getId, source.getId())
                        .orderByAsc(Question::getId));
                List<Long> ids = variants.stream()
                        .filter(q -> source.getVariantGroup() == null || !source.getVariantGroup().equals(q.getVariantGroup()))
                        .map(Question::getId).limit(3).toList();
                if (!ids.isEmpty()) req.setVariantQuestionIds(ids);
            }
        }
        SessionDto.SessionView view = sessionService.create(userId, req, created);
        audit(userId, variant ? "REVIEW_VARIANT_DRILL" : "REVIEW_DRILL", "REVIEW_QUEUE", id,
                "category=" + row.getCategory() + ",variant=" + (req.getVariantQuestionIds() != null));
        return view;
    }

    private ReviewQueue owned(Long userId, Long id) {
        ReviewQueue row = reviewMapper.selectOne(new LambdaQueryWrapper<ReviewQueue>()
                .eq(ReviewQueue::getId, id)
                .eq(ReviewQueue::getUserId, userId)
                .last("LIMIT 1"));
        if (row == null) throw BizException.notFound("复习条目不存在");
        return row;
    }

    private ReviewQueueDto.ReviewItemView toView(ReviewQueue r) {
        ReviewQueueDto.ReviewItemView v = new ReviewQueueDto.ReviewItemView();
        v.setId(r.getId());
        v.setQuestionId(r.getQuestionId());
        v.setPositionId(r.getPositionId());
        v.setCategory(r.getCategory());
        v.setStemSnapshot(r.getStemSnapshot());
        v.setSourceSessionId(r.getSourceSessionId());
        v.setLastScore(r.getLastScore());
        v.setDueAt(r.getDueAt());
        v.setIntervalDays(r.getIntervalDays());
        v.setEaseFactor(r.getEaseFactor());
        v.setReviewCount(r.getReviewCount());
        v.setStatus(r.getStatus());
        v.setDue(ReviewQueue.STATUS_DUE.equals(r.getStatus())
                && r.getDueAt() != null && !r.getDueAt().isAfter(LocalDateTime.now()));
        v.setUpdatedAt(r.getUpdatedAt());
        Question source = r.getQuestionId() == null ? null : questionMapper.selectById(r.getQuestionId());
        v.setVariantAvailable(false);
        v.setVariantCount(0);
        if (source != null && source.getCompetencyCode() != null && !source.getCompetencyCode().isBlank()) {
            v.setCompetencyCode(source.getCompetencyCode());
            PositionCompetency comp = competencyMapper.selectOne(new LambdaQueryWrapper<PositionCompetency>()
                    .eq(PositionCompetency::getPositionId, r.getPositionId())
                    .eq(PositionCompetency::getCode, source.getCompetencyCode()).last("LIMIT 1"));
            if (comp != null) v.setCompetencyName(comp.getName());
            List<Question> variants = questionMapper.selectList(new LambdaQueryWrapper<Question>()
                    .eq(Question::getPositionId, r.getPositionId())
                    .eq(Question::getDeleted, 0L)
                    .eq(Question::getCompetencyCode, source.getCompetencyCode())
                    .ne(Question::getId, source.getId()));
            List<Question> usable = variants.stream()
                    .filter(q -> source.getVariantGroup() == null || q.getVariantGroup() == null
                            ? source.getVariantGroup() == null && q.getVariantGroup() != null
                            : !source.getVariantGroup().equals(q.getVariantGroup()))
                    .toList();
            v.setVariantCount(usable.size());
            v.setVariantAvailable(!usable.isEmpty());
        }
        return v;
    }

    private QuestionItem findItem(Long sessionId, Integer idx) {
        if (idx == null || idx < 1) return null;
        return questionItemMapper.selectOne(new LambdaQueryWrapper<QuestionItem>()
                .eq(QuestionItem::getSessionId, sessionId)
                .eq(QuestionItem::getQuestionIndex, idx)
                .last("LIMIT 1"));
    }

    private Map<?, ?> parse(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            return objectMapper.readValue(json, Map.class);
        } catch (Exception ex) {
            log.warn("复习队列跳过无法解析的报告 payload: {}", ex.getMessage());
            return null;
        }
    }

    private static BigDecimal toScore(Object o) {
        if (o instanceof Number n) return BigDecimal.valueOf(n.doubleValue()).setScale(1, RoundingMode.HALF_UP);
        if (o instanceof String s) {
            try { return new BigDecimal(s).setScale(1, RoundingMode.HALF_UP); } catch (Exception ignored) {}
        }
        return null;
    }

    private static int toInt(Object o, int fallback) {
        if (o instanceof Number n) return n.intValue();
        if (o instanceof String s) {
            try { return Integer.parseInt(s); } catch (Exception ignored) {}
        }
        return fallback;
    }

    private static String truncate(String s, int max) {
        return s == null ? "" : (s.length() <= max ? s : s.substring(0, max));
    }

    private void audit(Long userId, String action, String type, Long id, String detail) {
        if (auditService != null) auditService.log(userId, action, type, id, detail);
    }

    private static ReviewQueueDto.ImportResult importResult(int imported, int skipped, int totalWeak) {
        ReviewQueueDto.ImportResult out = new ReviewQueueDto.ImportResult();
        out.setImported(imported);
        out.setSkipped(skipped);
        out.setTotalWeak(totalWeak);
        return out;
    }

    private record WeakHit(Long questionId, Long positionId, String category, String stem,
                           Long sessionId, BigDecimal score) {}
}
