package com.interview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 定制卷盲评记录（V13）：匿名判断→揭晓来源→统计能力覆盖 */
@Data
@TableName("blind_review_record")
public class BlindReviewRecord {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long positionId;
    private Long reviewerId;
    private String paperASource;
    private String paperBSource;
    private String paperAIdsJson;
    private String paperBIdsJson;
    private String status;
    private String judgmentsJson;
    private String summaryJson;
    private LocalDateTime createdAt;
    private LocalDateTime submittedAt;

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_REVEALED = "REVEALED";
}
