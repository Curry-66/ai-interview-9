package com.interview.session;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public class SessionDto {

    @Data
    public static class CreateReq {
        @NotNull
        private Long positionId;
        /** 面试模式：STANDARD（默认）/ QUICK / STRESS / SPECIAL / PAPER / JD_MATCH */
        private String mode;
        /** 仅 SPECIAL 必填：专项加练的题型分类 TECH/PROJECT/SCENARIO/BEHAVIOR */
        private String focusCategory;
        /** 仅 PAPER 必填：自建套卷 ID */
        private Long paperId;
        /** 仅 P2 变式复答：指定同能力变式题 ID 列表（按序组卷，跳过分类随机抽题） */
        private java.util.List<Long> variantQuestionIds;
    }

    @Data
    public static class AnswerReq {
        @NotNull
        private Long questionItemId;
        @NotBlank @Size(min = 1, max = 2000)
        private String content;
        @NotBlank
        private String answerToken;     // 幂等键（D1）
        @NotNull
        private Integer clientVersion;  // 会话行乐观锁（D5）
        /** P3：用户显式声明本轮是在更正前文事实；为 true 时后端写改口作废链且不再多开追问 */
        private Boolean correctsPrevious;
    }

    @Data
    public static class AnswerResult {
        private Long questionItemId;
        private String answerToken;
        private LocalDateTime finalizedAt;
        private String followUpState;       // PENDING / READY / FAILED
        private String followUpContent;     // READY 时有值
        private Long nextQuestionItemId;
        private Boolean sessionFinished;    // true=已转 PENDING_REPORT（S09 触发点）
        private Boolean replay;             // true=幂等命中（D1，HTTP 200）；false/首次=201
        private Integer sessionVersion;     // 回传新版本号，供下一次提交
    }

    /** 会话详情 + 全量问答回放（S08 数据源） */
    @Data
    public static class SessionView {
        private Long id;
        private Long positionId;
        private String positionName;
        private String mode;
        private String focusCategory;
        private Long paperId;
        private Boolean jdMatched;
        private String status;
        private Integer version;
        private LocalDateTime startedAt;
        private LocalDateTime lastActiveAt;
        private List<ItemView> questionItems;
    }

    @Data
    public static class ItemView {
        private Long id;
        /** 题目 ID（原文题号；用于从变式会话回填迁移复答对照） */
        private Long questionId;
        private Integer questionIndex;
        private String category;
        private String difficulty;
        private String status;          // UNANSWERED / ANSWERED
        private Integer followUpCount;
        private List<RoundView> rounds;
    }

    @Data
    public static class RoundView {
        private Integer seq;
        private String role;            // INTERVIEWER / USER
        private String content;
        private LocalDateTime finalizedAt;
        private String followUpState;   // 仅 INTERVIEWER 追问轮
        private String evidenceStatus;  // VALID / SUPERSEDED
        private String revisionNote;
        private Integer supersedesSeq;
        private Integer supersededBySeq;
        private Integer retryCount;
        private String lastError;
    }

    @Data
    public static class SummaryView {
        private Long id;
        private Long positionId;
        private String positionName;
        private String mode;
        private String focusCategory;
        private Long paperId;
        private Boolean jdMatched;
        private String status;
        private LocalDateTime startedAt;
        private LocalDateTime lastActiveAt;
        private java.math.BigDecimal totalScore; // 仅 COMPLETED
    }

    /** 报告响应：payload JSON 解析后的完整结构（含 GENERATEDATING/FAILED 轻量形态） */
    @Data
    public static class ReportView {
        private Long sessionId;
        private String status;              // GENERATING / COMPLETED / FAILED
        private LocalDateTime generatedAt;
        private java.math.BigDecimal totalScore;
        private Integer answeredCount;
        private Map<String, Object> payload;
    }
}
