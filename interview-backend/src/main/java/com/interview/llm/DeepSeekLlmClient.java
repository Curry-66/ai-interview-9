package com.interview.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * DeepSeek 真实实现（OpenAI 兼容协议 /chat/completions）。
 * C1 超时/重试由调用方（SessionService）负责，本类只做单次调用并抛出失败；
 * 所有请求启用 JSON 输出模式，解析/校验失败由调用方按 C2 降级（绝不造分）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "interview.llm.provider", havingValue = "deepseek")
public class DeepSeekLlmClient implements LlmClient {

    private final LlmProperties props;
    private final ObjectMapper mapper = new ObjectMapper();

    private HttpClient httpClient() {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(props.getConnectTimeoutMs()))
                .build();
    }

    /** 统一对话入口：messages → 首选回复文本（仅取 choices[0].message.content） */
    private String chat(String system, String user, int readTimeoutMs) {
        try {
            ObjectNode body = mapper.createObjectNode();
            body.put("model", props.getModel());
            body.put("stream", false);
            body.put("temperature", 0.7);
            body.putObject("response_format").put("type", "json_object");
            ArrayNode messages = body.putArray("messages");
            messages.addObject().put("role", "system").put("content", system);
            messages.addObject().put("role", "user").put("content", user);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(props.getBaseUrl() + "/chat/completions"))
                    .timeout(Duration.ofMillis(readTimeoutMs))
                    .header("Authorization", "Bearer " + props.getApiKey())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                    .build();

            HttpResponse<String> resp = httpClient().send(request, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                throw new IllegalStateException("LLM HTTP " + resp.statusCode() + ": "
                        + resp.body().substring(0, Math.min(300, resp.body().length())));
            }
            JsonNode root = mapper.readTree(resp.body());
            String content = root.path("choices").path(0).path("message").path("content").asText("");
            if (content.isBlank()) throw new IllegalStateException("LLM 返回空内容");
            return content;
        } catch (java.io.IOException | InterruptedException e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new IllegalStateException("LLM 调用失败: " + e.getMessage(), e);
        }
    }

    private static String ragBlock(java.util.List<String> snippets) {
        if (snippets == null || snippets.isEmpty()) return "（无检索片段）";
        StringBuilder sb = new StringBuilder("知识库参考片段：\n");
        for (int i = 0; i < snippets.size(); i++) sb.append('[').append(i + 1).append("] ").append(snippets.get(i)).append('\n');
        return sb.toString();
    }

    @Override
    public String generateFollowUp(FollowUpRequest r) {
        String system = """
                你是严格的中文技术面试官。基于候选人刚给出的回答生成一个追问，追问要聚焦回答中尚未展开的技术点。
                可参考追问考点提示与知识库片段，但不要照抄。只输出 JSON：{"followUp": "追问内容"}
                """;
        String user = """
                目标岗位：%s
                面试题目：%s
                候选人回答：%s
                这是第 %d 次追问（此前已有 %d 次）。
                追问考点提示：%s
                %s
                """.formatted(r.positionName(), r.questionStem(), r.answer(),
                r.followUpIndex() + 1, r.followUpIndex(), String.join("；", r.followUpHints()), ragBlock(r.ragSnippets()));
        return chat(system, user, props.getReadTimeoutMs());
    }

    @Override
    public String evaluateAnswer(EvaluateRequest r) {
        String system = """
                你是严格的中文技术面试评分官。对单轮答案做四维评分（1-5 整数）：correctness 技术正确性、depth 知识深度、
                logic 逻辑严谨性、match 岗位匹配度。每维给分必须有依据；comment 必写具体评语（引用回答内容）；kbRefs 给出支撑评分的
                知识库条目编号（可空数组）。证据不足时给低分，禁止编造 kbRefs 编号。
                只输出 JSON：{"correctness":n,"depth":n,"logic":n,"match":n,"comment":"...","kbRefs":["KB-xxx"]}
                """;
        String user = """
                目标岗位：%s
                面试题目：%s
                候选人回答：%s
                %s
                """.formatted(r.positionName(), r.questionStem(), r.answer(), ragBlock(r.ragSnippets()));
        return chat(system, user, props.getReadTimeoutMs());
    }

    @Override
    public String generateReport(ReportRequest r) {
        StringBuilder qa = new StringBuilder();
        java.util.Set<Integer> unanswered = new java.util.HashSet<>(r.unansweredIndexes());
        for (LlmClient.ReportRequest.QaSnapshot q : r.qaChain()) {
            qa.append("题").append(q.questionIndex()).append('（').append(q.category()).append("）：")
              .append(q.stem()).append('\n');
            for (String round : q.rounds()) qa.append("  - ").append(round).append('\n');
            if (unanswered.contains(q.questionIndex())) qa.append("  （该题未作答，不得给分）\n");
        }
        String system = """
                你是中文技术面试评估官，基于整场问答生成评估报告 JSON，结构如下（严格遵守，不得添加字段）：
                {"totalScore": <1-5 保留 1 位小数，=有作答题平均分>,
                 "answeredCount": <有作答题数>,
                 "contentScores": {"correctness":{"score":n,"comment":"...","kbRefs":["KB-xxx"]},
                                   "depth":{...},"logic":{...},"match":{...}},
                 "expression": {"speedWpm":null,"clarity":null,"confidence":null},
                 "perQuestion": [{"questionIndex":n,"category":"TECH|PROJECT|SCENARIO|BEHAVIOR","score":n或null,
                                   "comment":"...","highlight":"..."}],
                 "highlights": ["..."],
                 "weaknesses": ["..."],
                 "plan": [{"topic":"...","kbRef":"KB-xxx","suggestion":"..."}]}
                规则：未作答题 score=null、comment 写"未作答（不计入平均分）"；totalScore 只按有作答题平均；
                每个评分必须带评语；kbRefs 与 plan.kbRef 只能引用下方「知识库清单」里出现过的编号，禁止编造编号；
                若清单为空则 kbRefs 一律 []、plan.kbRef 一律空字符串；plan 至少 2 条。
                """;
        return chat(system, "目标岗位：" + r.positionName() + "\n\n" + kbBlock(r.knowledge())
                        + "\n整场问答记录：\n" + qa,
                props.getReportTimeoutMs());
    }

    /** 报告用：把岗位知识库摊成清单，模型只能从里面挑编号回来，否则 kbRefs 永远是空数组 */
    private static String kbBlock(java.util.List<LlmClient.ReportRequest.Kb> list) {
        if (list == null || list.isEmpty()) return "知识库清单：（本岗位未配置知识库）\n";
        StringBuilder sb = new StringBuilder("知识库清单（编号 | 主题 | 要点）：\n");
        for (LlmClient.ReportRequest.Kb k : list) {
            sb.append("- ").append(k.code()).append(" | ").append(k.topic()).append(" | ")
              .append(k.content() == null ? "" : k.content().replace('\n', ' ')).append('\n');
        }
        return sb.toString();
    }

    @Override
    public boolean isAvailable() {
        return props.isAvailable();
    }
}
