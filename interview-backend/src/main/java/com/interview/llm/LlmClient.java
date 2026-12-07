package com.interview.llm;

/**
 * LLM 客户端统一接口（基线硬性要求：至少一个大模型，对话管理/内容理解/报告生成三处复用）。
 * 铁律（基线第 8 节）：所有调用方必须「先查库再调用」，本接口不做任何缓存/幂等职责。
 */
public interface LlmClient {

    /** 生成追问：基于定稿答案 + RAG 检索片段（C1 超时由调用方按配置重试 1 次） */
    String generateFollowUp(FollowUpRequest request);

    /** 评估单轮答案：要求返回 JSON（四维分数+评语+kbRefs），解析失败按 C2 处理 */
    String evaluateAnswer(EvaluateRequest request);

    /** 生成整场报告：要求返回 JSON（Report 结构，openapi #/components/schemas/Report） */
    String generateReport(ReportRequest request);

    /** AI 服务整体可用性（C4：发起新面试前检查） */
    boolean isAvailable();

    record FollowUpRequest(String positionName, String questionStem, String answer,
                           java.util.List<String> followUpHints, int followUpIndex,
                           java.util.List<String> ragSnippets) {}

    record EvaluateRequest(String positionName, String questionStem, String answer,
                           java.util.List<String> ragSnippets) {}

    record ReportRequest(String positionName,
                         java.util.List<QaSnapshot> qaChain,
                         java.util.List<Integer> unansweredIndexes,
                         java.util.List<Kb> knowledge) {
        public record QaSnapshot(int questionIndex, String category, String stem,
                                 java.util.List<String> rounds) {}

        /**
         * 岗位知识库条目 = 引用池。kb_code 是对外引用编号（报告里的 kbRefs/kbRef 只能取自这里）。
         * 岗位知识库规模在 3–11 条量级，全量注入既够准也够便宜；
         * 若将来单岗位超过约 50 条，再引入向量/BM25 检索做 top-k 裁剪。
         */
        public record Kb(String code, String topic, String content) {}
    }
}
