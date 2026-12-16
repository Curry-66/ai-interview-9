package com.interview.growth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interview.common.EvidenceText;
import com.interview.entity.InterviewSession;
import com.interview.entity.QaRound;
import com.interview.entity.QuestionItem;
import com.interview.entity.Report;
import com.interview.mapper.InterviewSessionMapper;
import com.interview.mapper.QaRoundMapper;
import com.interview.mapper.QuestionItemMapper;
import com.interview.mapper.ReportMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * R2 同题多轮一致性（需求基线 15.2）：只读聚合本人 COMPLETED 报告。
 *
 * 红线：仅本人；未作答不进分母；按岗位快照分组，不跨岗位平均；不改报告、不改题库、不改会话。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConsistencyService {

    private static final double WEAK_SCORE = 2.0;

    private final InterviewSessionMapper sessionMapper;
    private final QuestionItemMapper questionItemMapper;
    private final QaRoundMapper qaRoundMapper;
    private final ReportMapper reportMapper;
    private final ObjectMapper objectMapper;

    public Map<String, Object> consistency(Long userId, Long positionId, Long questionId) {
        LambdaQueryWrapper<InterviewSession> sw = new LambdaQueryWrapper<InterviewSession>()
                .eq(InterviewSession::getUserId, userId)
                .eq(InterviewSession::getStatus, InterviewSession.STATUS_COMPLETED);
        if (positionId != null) sw.eq(InterviewSession::getPositionId, positionId);
        sw.orderByAsc(InterviewSession::getStartedAt);
        List<InterviewSession> sessions = sessionMapper.selectList(sw);
        if (sessions.isEmpty()) return emptyView(positionId, questionId, 0, 0);

        List<Long> sessionIds = sessions.stream().map(InterviewSession::getId).toList();
        Map<Long, InterviewSession> sessionById = new LinkedHashMap<>();
        for (InterviewSession s : sessions) sessionById.put(s.getId(), s);

        List<Report> reports = reportMapper.selectList(new LambdaQueryWrapper<Report>()
                .in(Report::getSessionId, sessionIds)
                .eq(Report::getStatus, Report.STATUS_COMPLETED));

        LambdaQueryWrapper<QuestionItem> iw = new LambdaQueryWrapper<QuestionItem>()
                .in(QuestionItem::getSessionId, sessionIds);
        if (questionId != null) iw.eq(QuestionItem::getQuestionId, questionId);
        List<QuestionItem> items = questionItemMapper.selectList(iw);
        Map<Long, List<QuestionItem>> itemsBySession = new LinkedHashMap<>();
        for (QuestionItem item : items) {
            itemsBySession.computeIfAbsent(item.getSessionId(), k -> new ArrayList<>()).add(item);
        }
        Map<Long, List<QaRound>> roundsByItem = loadRounds(items);

        Map<String, LineAgg> groups = new LinkedHashMap<>();
        int unansweredAttempts = 0;

        for (Report report : reports) {
            InterviewSession session = sessionById.get(report.getSessionId());
            if (session == null) continue;
            Map<?, ?> payload = parsePayload(report);
            if (payload == null || !(payload.get("perQuestion") instanceof List<?> perQuestion)) continue;

            for (Object o : perQuestion) {
                if (!(o instanceof Map<?, ?> q)) continue;
                int questionIndex = numberInt(q.get("questionIndex"));
                if (questionIndex <= 0) continue;
                Object rawScore = q.get("score");
                Double score = toDoubleOrNull(rawScore);
                if (score == null) {
                    unansweredAttempts++;   // BR3：未作答或评估失败都不进趋势分母
                    continue;
                }

                QuestionItem item = findItem(itemsBySession.get(report.getSessionId()), questionIndex);
                Long itemQuestionId = item == null ? null : item.getQuestionId();
                if (questionId != null && !questionId.equals(itemQuestionId)) continue;

                String stem = item != null ? item.getStem() : null;
                String category = item != null ? item.getCategory()
                        : (q.get("category") instanceof String c ? c : null);
                String key = groupKey(session.getPositionId(), itemQuestionId, stem, category, questionIndex);

                List<QaRound> rounds = item == null ? List.of()
                        : roundsByItem.getOrDefault(item.getId(), List.of());
                List<String> kbRefs = strList(q.get("kbRefs"));
                Map<String, Object> attempt = new LinkedHashMap<>();
                attempt.put("sessionId", session.getId());
                attempt.put("positionId", session.getPositionId());
                attempt.put("positionName", session.getPositionName());
                attempt.put("startedAt", text(session.getStartedAt()));
                attempt.put("questionIndex", questionIndex);
                attempt.put("questionId", itemQuestionId);
                attempt.put("score", score);
                attempt.put("comment", q.get("comment"));
                attempt.put("followUpCount", followUpCount(item, rounds));
                attempt.put("answerCount", (int) rounds.stream()
                        .filter(r -> QaRound.ROLE_USER.equals(r.getRole())).count());
                attempt.put("quotedFollowUpCount", quoteCount(rounds));
                attempt.put("kbRefs", kbRefs);

                LineAgg agg = groups.computeIfAbsent(key, k -> new LineAgg(
                        k, session.getPositionId(), session.getPositionName(), itemQuestionId, stem, category));
                agg.attempts.add(attempt);
                for (String ref : kbRefs) agg.refCounts.merge(ref, 1, Integer::sum);
            }
        }

        List<Map<String, Object>> lines = new ArrayList<>();
        int comparable = 0;
        int repeatedWeak = 0;
        for (LineAgg agg : groups.values()) {
            Map<String, Object> line = buildLine(agg);
            if ("INSUFFICIENT".equals(line.get("trend")) == false) comparable++;
            if (Boolean.TRUE.equals(line.get("repeatWeak"))) repeatedWeak++;
            lines.add(line);
        }
        lines.sort(Comparator.comparing(
                (Map<String, Object> m) -> latestStart(m)).reversed());

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("filters", filters(positionId, questionId));
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("reportCount", reports.size());
        summary.put("questionLines", lines.size());
        summary.put("comparableLines", comparable);
        summary.put("repeatedWeakLines", repeatedWeak);
        summary.put("unansweredAttempts", unansweredAttempts);
        root.put("summary", summary);
        root.put("lines", lines);
        return root;
    }

    private Map<String, Object> emptyView(Long positionId, Long questionId, int reportCount, int unanswered) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("filters", filters(positionId, questionId));
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("reportCount", reportCount);
        summary.put("questionLines", 0);
        summary.put("comparableLines", 0);
        summary.put("repeatedWeakLines", 0);
        summary.put("unansweredAttempts", unanswered);
        root.put("summary", summary);
        root.put("lines", List.of());
        return root;
    }

    private Map<String, Object> filters(Long positionId, Long questionId) {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("positionId", positionId);
        f.put("questionId", questionId);
        return f;
    }

    @SuppressWarnings("unchecked")
    private Map<?, ?> parsePayload(Report report) {
        if (report.getPayload() == null) return null;
        try {
            return objectMapper.readValue(report.getPayload(), Map.class);
        } catch (Exception e) {
            log.warn("consistency: 报告 {} payload 无法解析，跳过：{}", report.getSessionId(), e.getMessage());
            return null;
        }
    }

    private Map<Long, List<QaRound>> loadRounds(List<QuestionItem> items) {
        Map<Long, List<QaRound>> byItem = new LinkedHashMap<>();
        if (items.isEmpty()) return byItem;
        List<Long> itemIds = items.stream().map(QuestionItem::getId).toList();
        List<QaRound> rounds = qaRoundMapper.selectList(new LambdaQueryWrapper<QaRound>()
                .in(QaRound::getQuestionItemId, itemIds)
                .orderByAsc(QaRound::getSeq));
        for (QaRound r : rounds) {
            byItem.computeIfAbsent(r.getQuestionItemId(), k -> new ArrayList<>()).add(r);
        }
        return byItem;
    }

    private QuestionItem findItem(List<QuestionItem> pool, int questionIndex) {
        if (pool == null) return null;
        return pool.stream()
                .filter(i -> questionIndex == numberInt(i.getQuestionIndex()))
                .findFirst().orElse(null);
    }

    private String groupKey(Long positionId, Long questionId, String stem, String category, int questionIndex) {
        String prefix = "p" + positionId + "|";
        if (questionId != null) return prefix + "q" + questionId;
        String normalized = EvidenceText.normalizeStem(stem);
        if (!normalized.isBlank()) return prefix + "s" + normalized;
        return prefix + "i" + questionIndex + ":" + (category == null ? "-" : category);
    }

    private int followUpCount(QuestionItem item, List<QaRound> rounds) {
        if (item != null && item.getFollowUpCount() != null) return item.getFollowUpCount();
        return (int) rounds.stream()
                .filter(r -> QaRound.ROLE_INTERVIEWER.equals(r.getRole()))
                .filter(r -> numberInt(r.getSeq()) > 0)
                .count();
    }

    private int quoteCount(List<QaRound> rounds) {
        int hits = 0;
        for (int i = 0; i + 1 < rounds.size(); i++) {
            QaRound user = rounds.get(i);
            QaRound follow = rounds.get(i + 1);
            if (!QaRound.ROLE_USER.equals(user.getRole())
                    || !QaRound.ROLE_INTERVIEWER.equals(follow.getRole())
                    || numberInt(follow.getSeq()) <= 0) continue;
            if (EvidenceText.hasQuote(user.getContent(), follow.getContent())) hits++;
        }
        return hits;
    }

    private Map<String, Object> buildLine(LineAgg agg) {
        List<Map<String, Object>> attempts = agg.attempts;
        attempts.sort(Comparator.comparing(a -> text(a.get("startedAt")) == null ? "" : String.valueOf(a.get("startedAt"))));

        double first = toDouble(attempts.get(0).get("score"));
        double last = toDouble(attempts.get(attempts.size() - 1).get("score"));
        double delta = BigDecimal.valueOf(last - first).setScale(1, RoundingMode.HALF_UP).doubleValue();
        double sum = 0;
        int weak = 0;
        for (Map<String, Object> a : attempts) {
            double s = toDouble(a.get("score"));
            sum += s;
            if (s <= WEAK_SCORE) weak++;
        }
        double avg = BigDecimal.valueOf(sum / attempts.size()).setScale(1, RoundingMode.HALF_UP).doubleValue();
        String trend = attempts.size() < 2 ? "INSUFFICIENT" : delta >= 0.5 ? "UP" : delta <= -0.5 ? "DOWN" : "STABLE";

        List<String> repeatedRefs = new ArrayList<>();
        agg.refCounts.entrySet().stream()
                .filter(e -> e.getValue() >= 2)
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
                        .thenComparing(Map.Entry.comparingByKey()))
                .forEach(e -> repeatedRefs.add(e.getKey()));

        Map<String, Object> line = new LinkedHashMap<>();
        line.put("key", agg.key);
        line.put("positionId", agg.positionId);
        line.put("positionName", agg.positionName);
        line.put("questionId", agg.questionId);
        line.put("stem", agg.stem);
        line.put("category", agg.category);
        line.put("attemptCount", attempts.size());
        line.put("firstScore", first);
        line.put("lastScore", last);
        line.put("scoreDelta", delta);
        line.put("avgScore", avg);
        line.put("trend", trend);
        line.put("repeatWeak", weak >= 2);
        line.put("weakAttemptCount", weak);
        line.put("repeatedKbRefs", repeatedRefs);
        line.put("attempts", attempts);
        return line;
    }

    private String latestStart(Map<String, Object> line) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> attempts = (List<Map<String, Object>>) line.get("attempts");
        if (attempts == null || attempts.isEmpty()) return "";
        return String.valueOf(attempts.get(attempts.size() - 1).get("startedAt"));
    }

    private static List<String> strList(Object v) {
        if (v instanceof List<?> list) {
            List<String> out = new ArrayList<>();
            for (Object o : list) {
                if (o != null && !String.valueOf(o).isBlank()) out.add(String.valueOf(o));
            }
            return out;
        }
        return List.of();
    }

    private static int numberInt(Object v) {
        return v instanceof Number n ? n.intValue() : -1;
    }

    private static Double toDoubleOrNull(Object v) {
        return v instanceof Number n ? n.doubleValue() : null;
    }

    private static double toDouble(Object v) {
        Double d = toDoubleOrNull(v);
        if (d == null) throw new IllegalArgumentException("score 不是数字: " + v);
        return d;
    }

    private static String text(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    private static final class LineAgg {
        final String key;
        final Long positionId;
        final String positionName;
        final Long questionId;
        final String stem;
        final String category;
        final List<Map<String, Object>> attempts = new ArrayList<>();
        final Map<String, Integer> refCounts = new LinkedHashMap<>();

        LineAgg(String key, Long positionId, String positionName, Long questionId, String stem, String category) {
            this.key = key;
            this.positionId = positionId;
            this.positionName = positionName;
            this.questionId = questionId;
            this.stem = stem;
            this.category = category;
        }
    }
}
