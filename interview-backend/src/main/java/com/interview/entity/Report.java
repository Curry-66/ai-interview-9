package com.interview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 报告：payload JSON 快照生成后只读（BR5）；session_id UNIQUE 即生成互斥（D3，设计 1.3） */
@Data
@TableName("report")
public class Report {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long sessionId;        // UNIQUE
    private String status;         // GENERATING / COMPLETED / FAILED
    private BigDecimal totalScore;
    private Integer answeredCount;
    private String payload;        // JSON 快照
    private LocalDateTime generatedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public static final String STATUS_GENERATING = "GENERATING";
    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_FAILED = "FAILED";
}
