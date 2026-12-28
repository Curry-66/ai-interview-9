package com.interview.session;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interview.common.BizException;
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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * R1 证据包（需求基线 15.1）：只读展开一场会话的问答原话、追问轮次、报告评语与 KB 引用。
 *
 * 红线：仅本人；越权 404；未作答不等于答错（score=null）；报告未完成时只返回原话，不编造评分。
 * 本服务不写库，也不触发 B1 懒判定——进行中会话恢复仍走既有 SessionService.detail。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EvidenceService {

    private static final Map<String, String> DIM_LABELS = Map.of(
            "correctness", "准确性",
            "depth", "深度",
            "logic", "逻辑性",
            "match", "岗位匹配度"
    );

    private final InterviewSessionMapper sessionMapper;
    private final QuestionItemMapper questionItemMapper;
    private final QaRoundMapper qaRoundMapper;
    private final ReportMapper reportMapper;
    private final ObjectMapper objectMapper;

    public Map<String, Object> evidence(Long userId, Long sessionId) {
        InterviewSession session = sessionMapper.selectById(sessionId);
        if (session == null || !session.getUserId().equals(userId)) {
            throw BizException.notFound("会话不存在");
        }

        List<QuestionItem> items = questionItemMapper.selectList(new LambdaQueryWrapper<QuestionItem>()
                .eq(QuestionItem::getSessionId, sessionId)
                .orderByAsc(QuestionItem::getQuestionIndex));
        Map<Long, List<QaRound>> roundsByItem = loadRounds(items);

        Report report = reportMapper.selectOne(new LambdaQueryWrapper<Report>()
                .eq(Report::getSessionId, sessionId).last("LIMIT 1"));
        Map<?, ?> payload = parsePayload(report);
        boolean reportReady = report != null && Report.STATUS_COMPLETED.equals(report.getStatus()) && payload != null;
        Map<Integer, Map<?, ?>> perQuestion = indexPerQuestion(payload);

        Set<String> allKbRefs = new LinkedHashSet<>();
        List<Map<String, Object>> dimensions = dimensions(payload, allKbRefs);

        List<Map<String, Object>> questions = new ArrayList<>();
        int answeredCount = 0;
        int unansweredCount = 0;
        int roundCount = 0;
        int quotedFollowUpCount = 0;
        int supersededRoundCount = 0;
        int revisionCount = 0;
        int failedFollowUpCount = 0;

        for (QuestionItem item : items) {
            List<QaRound> rounds = roundsByItem.getOrDefault(item.getId(), List.of());
            roundCount += rounds.size();

            Map<String, Object> q = new LinkedHashMap<>();
            q.put("questionItemId", item.getId());
            q.put("questionId", item.getQuestionId());
            q.put("questionIndex", item.getQuestionIndex());
            q.put("stem", item.getStem());
            q.put("category", item.getCategory());
            q.put("difficulty", item.getDifficulty());
            q.put("status", item.getStatus());
            q.put("followUpCount", item.getFollowUpCount());

            Map<?, ?> scored = perQuestion.get(item.getQuestionIndex());
            Object score = scored == null ? null : scored.get("score");
            Object comment = scored == null ? null : scored.get("comment");
            Object highlight = scored == null ? null : scored.get("highlight");
            List<String> kbRefs = strList(scored == null ? null : scored.get("kbRefs"));
            allKbRefs.addAll(kbRefs);

            q.put("score", score);
            q.put("comment", comment);
            q.put("highlight", highlight);
            q.put("kbRefs", kbRefs);

            boolean unanswered = QuestionItem.STATUS_UNANSWERED.equals(item.getStatus());
            boolean hasUserRound = false;
            boolean questionQuoted = false;
            List<Map<String, Object>> roundViews = new ArrayList<>();
            for (int i = 0; i < rounds.size(); i++) {
                QaRound r = rounds.get(i);
                boolean user = QaRound.ROLE_USER.equals(r.getRole());
                if (user) hasUserRound = true;

                Map<String, Object> rv = new LinkedHashMap<>();
                rv.put("seq", r.getSeq());
                rv.put("role", r.getRole());
                rv.put("followUpIndex", followUpIndex(r));
                rv.put("content", r.getContent());
                rv.put("finalizedAt", text(r.getFinalizedAt()));
                rv.put("followUpState", r.getFollowUpState());
                String evStatus = r.getEvidenceStatus() == null ? QaRound.EVIDENCE_VALID : r.getEvidenceStatus();
                rv.put("evidenceStatus", evStatus);
                rv.put("revisionNote", r.getRevisionNote());
                rv.put("supersedesSeq", r.getSupersedesSeq());
                rv.put("supersededBySeq", r.getSupersededBySeq());
                rv.put("retryCount", r.getRetryCount());
                rv.put("lastError", r.getLastError());
                if (QaRound.EVIDENCE_SUPERSEDED.equals(evStatus)) supersededRoundCount++;
                if (r.getRevisionNote() != null && !r.getRevisionNote().isBlank()) revisionCount++;
                if (QaRound.FUP_FAILED.equals(r.getFollowUpState())) failedFollowUpCount++;
                rv.put("quotedInNextFollowUp", false);
                rv.put("quoteMatches", List.of());

                if (user && i + 1 < rounds.size()) {
                    QaRound next = rounds.get(i + 1);
                    if (QaRound.ROLE_INTERVIEWER.equals(next.getRole()) && followUpIndex(next) > 0) {
                        List<String> matches = EvidenceText.quoteMatches(r.getContent(), next.getContent());
                        rv.put("quotedInNextFollowUp", !matches.isEmpty());
                        rv.put("quoteMatches", matches);
                        if (!matches.isEmpty()) {
                            questionQuoted = true;
                            quotedFollowUpCount++;
                        }
                    }
                }
                roundViews.add(rv);
            }
            q.put("rounds", roundViews);
            q.put("quotedInFollowUp", questionQuoted);

            boolean scoreOk = unanswered ? score == null : score != null;
            boolean chainOk = unanswered ? !hasUserRound : hasUserRound;
            boolean commentOk = comment != null && !String.valueOf(comment).isBlank();
            q.put("evidenceComplete", reportReady && scoreOk && chainOk && commentOk);

            if (unanswered) unansweredCount++;
            else answeredCount++;
            questions.add(q);
        }

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("sessionId", session.getId());
        root.put("positionId", session.getPositionId());
        root.put("positionName", session.getPositionName());
        root.put("status", session.getStatus());
        root.put("startedAt", text(session.getStartedAt()));
        root.put("finishedAt", text(session.getFinishedAt()));
        root.put("readiness", reportReady ? "READY" : "REPORT_NOT_READY");

        Map<String, Object> reportView = new LinkedHashMap<>();
        reportView.put("status", report == null ? null : report.getStatus());
        reportView.put("generatedAt", report == null ? null : text(report.getGeneratedAt()));
        reportView.put("totalScore", report == null ? null : report.getTotalScore());
        reportView.put("answeredCount", report == null ? null : report.getAnsweredCount());
        root.put("report", reportView);
        root.put("contentScores", dimensions);
        root.put("questions", questions);
        root.put("kbEvidence", payload != null && payload.get("kbEvidence") instanceof List<?> kbEv ? kbEv : List.of());

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("questionCount", items.size());
        summary.put("answeredCount", answeredCount);
        summary.put("unansweredCount", unansweredCount);
        summary.put("roundCount", roundCount);
        summary.put("quotedFollowUpCount", quotedFollowUpCount);
        summary.put("kbRefCount", allKbRefs.size());
        summary.put("supersededRoundCount", supersededRoundCount);
        summary.put("revisionCount", revisionCount);
        summary.put("failedFollowUpCount", failedFollowUpCount);
        root.put("summary", summary);
        root.put("retryRecovery", Map.of(
                "failedFollowUps", failedFollowUpCount,
                "revisions", revisionCount,
                "rule", "追问超时/失败仅置 FAILED，答案不丢；重试复用同一 qa_round 且 seq 不变；"
                        + "跨轮改口旧 USER 轮及旧追问标 SUPERSEDED，报告只引用 VALID 轮；"
                        + "kbEvidence 将引用编号反查到轮次并标注是否作废"));
        return root;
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

    @SuppressWarnings("unchecked")
    private Map<?, ?> parsePayload(Report report) {
        if (report == null || !Report.STATUS_COMPLETED.equals(report.getStatus()) || report.getPayload() == null) {
            return null;
        }
        try {
            return objectMapper.readValue(report.getPayload(), Map.class);
        } catch (Exception e) {
            log.warn("evidence: 报告 {} payload 无法解析，按未完成处理：{}", report.getSessionId(), e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private Map<Integer, Map<?, ?>> indexPerQuestion(Map<?, ?> payload) {
        Map<Integer, Map<?, ?>> byIndex = new LinkedHashMap<>();
        if (payload == null || !(payload.get("perQuestion") instanceof List<?> list)) return byIndex;
        for (Object o : list) {
            if (!(o instanceof Map<?, ?> q)) continue;
            int idx = numberInt(q.get("questionIndex"));
            if (idx > 0) byIndex.put(idx, q);
        }
        return byIndex;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> dimensions(Map<?, ?> payload, Set<String> allKbRefs) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (payload == null || !(payload.get("contentScores") instanceof Map<?, ?> scores)) return out;
        for (Map.Entry<?, ?> e : scores.entrySet()) {
            String dim = String.valueOf(e.getKey());
            Map<?, ?> v = e.getValue() instanceof Map<?, ?> m ? m : Map.of();
            List<String> refs = strList(v.get("kbRefs"));
            allKbRefs.addAll(refs);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("dim", dim);
            row.put("label", DIM_LABELS.getOrDefault(dim, dim));
            row.put("score", v.get("score"));
            row.put("comment", v.get("comment"));
            row.put("kbRefs", refs);
            out.add(row);
        }
        return out;
    }

    /** seq: 0=主问，1=主答，2=追问1，3=追问1答，4=追问2，5=追问2答 */
    private static int followUpIndex(QaRound r) {
        int seq = numberInt(r.getSeq());
        if (QaRound.ROLE_INTERVIEWER.equals(r.getRole())) {
            return seq <= 0 ? 0 : (seq + 1) / 2;
        }
        return seq <= 1 ? 0 : (seq - 1) / 2;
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

    private static String text(Object v) {
        return v == null ? null : String.valueOf(v);
    }
}
