package com.interview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 首答与同能力陌生变式题复答对照（V13）：区分复述与迁移 */
@Data
@TableName("answer_comparison")
public class AnswerComparison {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long positionId;
    private String competencyCode;
    private Long firstQuestionId;
    private Long variantQuestionId;
    private String firstAnswer;
    private String variantAnswer;
    private String rubricJson;
    private String answerASource;
    private String answerBSource;
    private String judgmentsJson;
    private String keptPointsJson;
    private String missingPointsJson;
    private String verdict;
    private String explanation;
    private Long reviewerId;
    private LocalDateTime reviewedAt;
    private Long firstSessionId;
    private Long variantSessionId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public static final String PENDING = "PENDING";
    public static final String TRANSFER = "TRANSFER";
    public static final String MEMORIZED = "MEMORIZED";
    public static final String SOURCE_ORIGINAL = "ORIGINAL";
    public static final String SOURCE_VARIANT = "VARIANT";
}
