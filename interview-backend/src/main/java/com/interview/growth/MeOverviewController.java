package com.interview.growth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interview.common.LoginContext;
import com.interview.config.InterviewProperties;
import com.interview.entity.InterviewSession;
import com.interview.entity.QuestionItem;
import com.interview.entity.Report;
import com.interview.mapper.InterviewSessionMapper;
import com.interview.mapper.QuestionItemMapper;
import com.interview.mapper.ReportMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 求职者端概览数据（右栏信息位）+ 错题本与薄弱点清单。
 * 额度口径与发起会话（A5）完全一致：自然日内 startedAt 计数。
 * 错题口径：COMPLETED 报告 perQuestion 中 score != null && score <= 2（5 分制）。
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class MeOverviewController {

    /** 错题判定阈值：5 分制下 ≤2 分记入错题本 */
    static final int WEAK_SCORE_THRESHOLD = 2;

    private static final Map<String, String> DIM_LABELS = Map.of(
            "correctness", "准确性",
            "depth", "深度",
            "logic", "逻辑性",
            "match", "岗位匹配度"
    );

    private final InterviewSessionMapper sessionMapper;
    private final ReportMapper reportMapper;
    private final QuestionItemMapper questionItemMapper;
    private final InterviewProperties props;
    private final ObjectMapper objectMapper;

    @GetMapping("/quota")
    public Map<String, Object> quota() {
        Long userId = LoginContext.userId();
        int limit = props.getQuota().getDailySessionLimit();
        Long used = sessionMapper.selectCount(new LambdaQueryWrapper<InterviewSession>()
                .eq(InterviewSession::getUserId, userId)
                .ge(InterviewSession::getStartedAt, LocalDate.now().atStartOfDay()));
        int u = used == null ? 0 : used.intValue();
        return Map.of(
                "used", u,
                "limit", limit,
                "remaining", Math.max(0, limit - u)
        );
    }

    /** 错题本：聚合用户全部 COMPLETED 报告的弱题（score≤2）与四维均值 */
    @GetMapping("/weaknesses")
    public Map<String, Object> weaknesses() {
        Long userId = LoginContext.userId();

        // 1. 用户全部 COMPLETED 会话（positionName/startedAt 用会话快照）
        List<InterviewSession> sessions = sessionMapper.selectList(
                new LambdaQueryWrapper<InterviewSession>()
                        .eq(InterviewSession::getUserId, userId)
                        .eq(InterviewSession::getStatus, InterviewSession.STATUS_COMPLETED)
                        .orderByDesc(InterviewSession::getStartedAt));
        if (sessions.isEmpty()) {
            return Map.of(
                    "weakQuestions", List.of(),
                    "dimensions", List.of(),
                    "summary", Map.of("weakCount", 0, "reportCount", 0)
            );
        }
        Map<Long, InterviewSession> sessionById = new LinkedHashMap<>();
        for (InterviewSession s : sessions) sessionById.put(s.getId(), s);

        // 2. 对应的 COMPLETED 报告
        List<Report> reports = reportMapper.selectList(new LambdaQueryWrapper<Report>()
                .in(Report::getSessionId, sessionById.keySet())
                .eq(Report::getStatus, Report.STATUS_COMPLETED));

        // 3. 解析 payload：收集弱题 + 累计四维分
        List<Map<String, Object>> weakQuestions = new ArrayList<>();
        Map<String, double[]> dimAgg = new LinkedHashMap<>(); // dim -> [sum, count]
        int weakCount = 0;

        for (Report r : reports) {
            InterviewSession s = sessionById.get(r.getSessionId());
            if (s == null) continue;
            Map<?, ?> payload = parsePayload(r.getPayload());
            if (payload == null) continue;

            accumulateDims(payload, dimAgg);

            Object perQObj = payload.get("perQuestion");
            if (!(perQObj instanceof List<?> perQ)) continue;
            for (Object o : perQ) {
                if (!(o instanceof Map<?, ?> q)) continue;
                BigDecimal score = toScore(q.get("score"));
                // 用 double 比较，避免 2.5 被 intValue() 截断成 2 误判为错题
                if (score == null || score.doubleValue() > WEAK_SCORE_THRESHOLD) continue;
                weakCount++;

                int qIdx = toInt(q.get("questionIndex"), -1);
                QuestionItem item = findItem(r.getSessionId(), qIdx);
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("sessionId", r.getSessionId());
                row.put("positionId", s.getPositionId());
                row.put("positionName", s.getPositionName());
                row.put("startedAt", s.getStartedAt() == null ? null : s.getStartedAt().toString());
                row.put("questionIndex", qIdx);
                row.put("questionId", item != null ? item.getQuestionId() : null);
                row.put("stem", item != null ? item.getStem() : null);
                row.put("category", item != null ? item.getCategory()
                        : (q.get("category") instanceof String c ? c : null));
                row.put("difficulty", item != null ? item.getDifficulty() : null);
                row.put("score", score.doubleValue() == Math.floor(score.doubleValue())
                        ? (Object) score.intValue() : score.doubleValue());
                row.put("comment", q.get("comment"));
                weakQuestions.add(row);
            }
        }

        // 4. 弱题按练习时间倒序
        weakQuestions.sort(Comparator.comparing(
                (Map<String, Object> m) -> String.valueOf(m.get("startedAt"))).reversed());

        // 5. 维度均值（只统计有分的维度）
        List<Map<String, Object>> dimensions = new ArrayList<>();
        for (Map.Entry<String, double[]> e : dimAgg.entrySet()) {
            double sum = e.getValue()[0], cnt = e.getValue()[1];
            if (cnt == 0) continue;
            double avg = new BigDecimal(sum / cnt).setScale(1, RoundingMode.HALF_UP).doubleValue();
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("dim", e.getKey());
            d.put("label", DIM_LABELS.getOrDefault(e.getKey(), e.getKey()));
            d.put("avg", avg);
            d.put("count", (int) cnt);
            dimensions.add(d);
        }
        dimensions.sort(Comparator.comparing(d -> ((Number) d.get("avg")).doubleValue()));

        return Map.of(
                "weakQuestions", weakQuestions,
                "dimensions", dimensions,
                "summary", Map.of(
                        "weakCount", weakCount,
                        "reportCount", reports.size()
                )
        );
    }

    private Map<?, ?> parsePayload(String json) {
        try {
            return objectMapper.readValue(json, Map.class);
        } catch (Exception ex) {
            log.warn("weaknesses: 跳过无法解析的报告 payload: {}", ex.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private void accumulateDims(Map<?, ?> payload, Map<String, double[]> dimAgg) {
        Object cs = payload.get("contentScores");
        if (!(cs instanceof Map)) return;
        for (Map.Entry<?, ?> e : ((Map<Object, Object>) cs).entrySet()) {
            if (!(e.getValue() instanceof Map<?, ?> v)) continue;
            BigDecimal score = toScore(v.get("score"));
            if (score == null) continue;
            double[] agg = dimAgg.computeIfAbsent(String.valueOf(e.getKey()),
                    k -> new double[2]);
            agg[0] += score.doubleValue();
            agg[1]++;
        }
    }

    private QuestionItem findItem(Long sessionId, Integer questionIndex) {
        if (sessionId == null || questionIndex == null || questionIndex < 1) return null;
        return questionItemMapper.selectOne(new LambdaQueryWrapper<QuestionItem>()
                .eq(QuestionItem::getSessionId, sessionId)
                .eq(QuestionItem::getQuestionIndex, questionIndex)
                .last("LIMIT 1"));
    }

    private static BigDecimal toScore(Object v) {
        if (v instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        return null;
    }

    private static int toInt(Object v, int def) {
        return v instanceof Number n ? n.intValue() : def;
    }
}
