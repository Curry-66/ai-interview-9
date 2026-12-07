package com.interview.llm;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 骨架期假实现：返回固定结构 JSON，让上层链路（追问/评估/报告）可先行联调。
 * provider=fake（默认）时装配；真实实现见 DeepSeekLlmClient。
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "interview.llm.provider", havingValue = "fake", matchIfMissing = true)
public class FakeLlmClient implements LlmClient {

    private final LlmProperties props;

    @Override
    public String generateFollowUp(FollowUpRequest r) {
        return """
                {"followUp": "（假实现追问）你能再展开讲讲'%s'这个点的具体细节吗？"}
                """.formatted(r.answer().substring(0, Math.min(30, r.answer().length())));
    }

    @Override
    public String evaluateAnswer(EvaluateRequest r) {
        return """
                {"correctness": 3, "depth": 3, "logic": 3, "match": 3,
                 "comment": "（假实现）回答结构完整，深度一般。",
                 "kbRefs": ["KB-001"]}
                """;
    }

    @Override
    public String generateReport(ReportRequest r) {
        StringBuilder perQuestion = new StringBuilder();
        java.util.Set<Integer> unanswered = new java.util.HashSet<>(r.unansweredIndexes());
        for (LlmClient.ReportRequest.QaSnapshot q : r.qaChain()) {
            if (perQuestion.length() > 0) perQuestion.append(',');
            perQuestion.append("{\"questionIndex\":").append(q.questionIndex())
                    .append(",\"category\":\"").append(q.category()).append('"')
                    .append(",\"score\":3,\"comment\":\"（假实现）回答覆盖了主要考点，追问环节保持了基本逻辑。\",\"highlight\":\"结构完整\"}");
        }
        for (Integer idx : r.unansweredIndexes()) {
            if (perQuestion.length() > 0) perQuestion.append(',');
            perQuestion.append("{\"questionIndex\":").append(idx)
                    .append(",\"category\":\"BEHAVIOR\",\"score\":null,\"comment\":\"未作答（不计入平均分）\"}");
        }
        int answered = r.qaChain().size();
        return """
                {"totalScore": 3.0, "answeredCount": %d,
                 "contentScores": {"correctness": {"score": 3, "comment": "（假实现）技术表述正确，未发现硬伤。", "kbRefs": ["KB-001"]},
                                   "depth": {"score": 3, "comment": "（假实现）深度一般，可再展开底层机制。", "kbRefs": []},
                                   "logic": {"score": 3, "comment": "（假实现）排查思路有层次。", "kbRefs": []},
                                   "match": {"score": 3, "comment": "（假实现）与岗位要求基本匹配。", "kbRefs": []}},
                 "expression": {"speedWpm": null, "clarity": null, "confidence": null},
                 "perQuestion": [%s],
                 "highlights": ["回答结构清晰，能先定位再展开"],
                 "weaknesses": ["技术深度不足，缺少底层机制展开（假实现占位）"],
                 "plan": [{"topic": "MySQL 索引与执行计划", "kbRef": "KB-001", "suggestion": "复习 KB-001，并准备一次 EXPLAIN 实例讲解"},
                          {"topic": "场景题专项", "kbRef": "KB-002", "suggestion": "按排查链路练习 3 道线上问题题"}]}
                """.formatted(answered, perQuestion);
    }

    @Override
    public boolean isAvailable() {
        return props.isAvailable();
    }
}
