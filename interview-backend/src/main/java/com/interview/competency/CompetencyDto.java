package com.interview.competency;

import lombok.Data;

import java.util.List;

/** 岗位能力标注、定制卷盲评与变式题复答（V13–V15，P1/P2） */
public class CompetencyDto {

    @Data
    public static class CompetencyView {
        private String code;
        private String name;
        private String description;
        /** P2：同一能力在首答与陌生变式之间保持不变的评分要点 */
        private List<String> rubricPoints;
        private Integer sortOrder;
    }

    @Data
    public static class QuestionTagView {
        private Long questionId;
        private String stem;
        private String category;
        private String competencyCode;
        private String variantGroup;
    }

    @Data
    public static class KeywordBrief {
        private String keyword;
        private java.math.BigDecimal weight;
    }

    @Data
    public static class AdminView {
        private Long positionId;
        private String positionName;
        private Boolean jdConfigured;
        private List<KeywordBrief> jdKeywords;
        private List<CompetencyView> competencies;
        private List<QuestionTagView> questions;
    }

    @Data
    public static class SaveReq {
        private List<CompetencyView> competencies;
        private List<QuestionTagUpdate> questions;
    }

    @Data
    public static class QuestionTagUpdate {
        private Long questionId;
        private String competencyCode;
        private String variantGroup;
    }

    @Data
    public static class AnonymousPaper {
        private String label;               // A / B（揭晓前不暴露来源）
        private List<PaperQuestion> questions;
    }

    @Data
    public static class PaperQuestion {
        private Long questionId;
        private String stem;
        private String category;
    }

    /** GET /admin/positions/{positionId}/blind-review 的返回（仅匿名卷 + 任务清单） */
    @Data
    public static class BlindPaperView {
        private Long reviewId;
        private Long positionId;
        private String positionName;
        private Boolean revealed;
        private Integer totalTasks;
        private String pairFingerprint;
        private List<CompetencyView> tasks;
        private AnonymousPaper paperA;
        private AnonymousPaper paperB;
    }

    @Data
    public static class Judgment {
        private String paper;               // A / B
        private Long questionId;
        private List<String> coveredCodes;
    }

    @Data
    public static class BlindSubmitReq {
        private List<Judgment> judgments;
    }

    /** 每个被判定为“已覆盖”的能力项都必须能回溯到这一条逐题证据 */
    @Data
    public static class CoverageEvidence {
        private String paper;
        private Long questionId;
        private String stem;
    }

    @Data
    public static class CoverageView {
        private String code;
        private String name;
        private Integer normalCovered;
        private Integer customCovered;
        private Integer normalMissed;
        private Integer customMissed;
        private List<CoverageEvidence> normalEvidence;
        private List<CoverageEvidence> customEvidence;
    }

    @Data
    public static class QuestionCoverageView {
        private String paper;
        private String source;
        private Long questionId;
        private String stem;
        private List<String> coveredCodes;
    }

    @Data
    public static class JdEvidenceView {
        private Long questionId;
        private String stem;
        private List<String> hits;
    }

    /** POST 盲评判断后的揭晓结果 */
    @Data
    public static class BlindResultView {
        private Long reviewId;
        private Long positionId;
        private Boolean revealed;
        private String paperASource;        // NORMAL / CUSTOM
        private String paperBSource;
        private Integer judgmentCount;
        private Integer duplicateCount;
        private Integer totalTasks;
        private Integer normalCovered;
        private Integer customCovered;
        private Integer coverageDelta;      // customCovered - normalCovered
        private Integer normalMissedTaskCount;
        private Integer customMissedTaskCount;
        private List<String> normalMissingCodes;
        private List<String> customMissingCodes;
        private List<CoverageView> coverage;
        private List<QuestionCoverageView> questionCoverage;
        private List<Long> duplicateQuestionIds;
        private List<JdEvidenceView> jdEvidence;
        private String pairFingerprint;
        private Long reviewerId;
        private String submittedAt;
    }

    @Data
    public static class BlindRecordView {
        private Long id;
        private Long positionId;
        private Long reviewerId;
        /** 未揭晓前必须为 null，避免历史列表泄露分组 */
        private String paperASource;
        private String paperBSource;
        private Boolean revealed;
        private String status;
        private String pairFingerprint;
        private BlindResultView summary;
        private String createdAt;
        private String submittedAt;
    }

    /** 练习者可见的同能力变式题组 */
    @Data
    public static class VariantGroupView {
        private String competencyCode;
        private String competencyName;
        private List<String> rubricPoints;
        private List<QuestionTagView> variants;
    }

    @Data
    public static class ComparisonReq {
        private Long positionId;
        private String competencyCode;
        private Long firstQuestionId;
        private Long variantQuestionId;
        private String firstAnswer;
        private String variantAnswer;
        private Long firstSessionId;
        private Long variantSessionId;
    }

    @Data
    public static class PointJudgment {
        private String point;
        private Boolean hitA;
        private Boolean hitB;
        private Boolean hitOriginal;
        private Boolean hitVariant;
    }

    @Data
    public static class ComparisonReviewReq {
        private List<PointJudgment> pointJudgments;
        private String verdict;             // TRANSFER / MEMORIZED
        private String explanation;
    }

    @Data
    public static class ComparisonView {
        private Long id;
        private Long userId;
        private Long positionId;
        private String competencyCode;
        private String competencyName;
        private String status;              // PENDING / REVEALED
        private List<String> rubricPoints;
        /** 匿名槽位：A/B 对应的来源在揭晓前只保存在服务端 */
        private String answerA;
        private String answerB;
        private String createdAt;
        private String updatedAt;
        // ---- 以下仅揭晓后返回 ----
        private Long firstQuestionId;
        private Long variantQuestionId;
        private String firstStem;
        private String variantStem;
        private String firstAnswer;
        private String variantAnswer;
        private String answerASource;
        private String answerBSource;
        private List<PointJudgment> pointJudgments;
        private List<String> missingPoints;
        private List<String> keptPoints;
        private List<String> firstHitPoints;
        private List<String> variantHitPoints;
        private List<String> bothHitPoints;
        private String explanation;
        private String verdict;             // PENDING / TRANSFER / MEMORIZED
        private Long reviewerId;
        private String reviewedAt;
        private Long firstSessionId;
        private Long variantSessionId;
    }
}
