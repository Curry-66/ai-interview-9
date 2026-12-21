package com.interview.session;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.interview.common.BizException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 报告导出（P18）：JSON 原样快照 + Markdown 人读版，均为只读，不写库 */
@Service
@RequiredArgsConstructor
public class ReportExportService {

    private final SessionService sessionService;
    private final ObjectMapper objectMapper;

    public String export(Long userId, Long sessionId, String format) {
        String f = format == null || format.isBlank() ? "json" : format.toLowerCase();
        SessionDto.ReportView report = sessionService.getReport(userId, sessionId);
        if (!"COMPLETED".equals(report.getStatus())) {
            throw BizException.badRequest("REPORT_NOT_READY", "报告尚未完成，暂不可导出");
        }
        if ("json".equals(f)) {
            Map<String, Object> root = new LinkedHashMap<>();
            root.put("sessionId", report.getSessionId());
            root.put("status", report.getStatus());
            root.put("generatedAt", report.getGeneratedAt() == null ? null : report.getGeneratedAt().toString());
            root.put("totalScore", report.getTotalScore());
            root.put("answeredCount", report.getAnsweredCount());
            root.put("payload", report.getPayload());
            try {
                return objectMapper.copy()
                        .enable(SerializationFeature.INDENT_OUTPUT)
                        .writeValueAsString(root);
            } catch (Exception e) {
                throw BizException.badRequest("EXPORT_FAILED", "报告 JSON 序列化失败");
            }
        }
        if ("md".equals(f) || "markdown".equals(f)) return markdown(report);
        throw BizException.badRequest("PARAM_INVALID", "format 只支持 json 或 md");
    }

    @SuppressWarnings("unchecked")
    private String markdown(SessionDto.ReportView report) {
        StringBuilder sb = new StringBuilder();
        sb.append("# AI 模拟面试报告\n\n");
        sb.append("- 会话 ID：").append(report.getSessionId()).append('\n');
        sb.append("- 生成时间：").append(report.getGeneratedAt()).append('\n');
        sb.append("- 总分：").append(report.getTotalScore()).append('\n');
        sb.append("- 计分题数：").append(report.getAnsweredCount()).append("\n\n");

        Map<?, ?> payload = report.getPayload();
        if (payload == null) return sb.toString();

        sb.append("## 维度评分\n\n");
        sb.append("| 维度 | 分数 | 评语 | 知识引用 |\n|---|---:|---|---|\n");
        if (payload.get("contentScores") instanceof Map<?, ?> scores) {
            for (Map.Entry<?, ?> e : scores.entrySet()) {
                Map<?, ?> v = e.getValue() instanceof Map<?, ?> m ? m : Map.of();
                sb.append("| ").append(cell(e.getKey()))
                        .append(" | ").append(cell(v.get("score")))
                        .append(" | ").append(cell(v.get("comment")))
                        .append(" | ").append(cell(join(v.get("kbRefs"))))
                        .append(" |\n");
            }
        }
        sb.append("\n## 逐题反馈\n\n");
        if (payload.get("perQuestion") instanceof List<?> questions) {
            int idx = 1;
            for (Object o : questions) {
                if (!(o instanceof Map<?, ?> q)) continue;
                sb.append("### 第 ").append(idx++).append(" 题");
                if (q.get("category") != null) sb.append("（").append(cell(q.get("category"))).append("）");
                sb.append("\n\n- 得分：").append(cell(q.get("score") == null ? "未作答" : q.get("score"))).append('\n');
                sb.append("- 评语：").append(cell(q.get("comment"))).append("\n\n");
            }
        }
        return sb.toString();
    }

    private static String join(Object value) {
        if (value instanceof List<?> list) {
            return String.join(", ", list.stream().map(String::valueOf).toList());
        }
        return value == null ? "" : String.valueOf(value);
    }

    private static String cell(Object value) {
        if (value == null) return "—";
        return String.valueOf(value).replace("|", "\\|").replace('\n', ' ').replace('\r', ' ');
    }
}
