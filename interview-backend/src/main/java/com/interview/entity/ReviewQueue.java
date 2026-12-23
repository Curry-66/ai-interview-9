package com.interview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 错题复习队列：轻量 SM-2 间隔复习（V10） */
@Data
@TableName("review_queue")
public class ReviewQueue {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long questionId;
    private Long positionId;
    private String category;
    private String stemSnapshot;
    private Long sourceSessionId;
    private BigDecimal lastScore;
    private LocalDateTime dueAt;
    private Integer intervalDays;
    private BigDecimal easeFactor;
    private Integer reviewCount;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public static final String STATUS_DUE = "DUE";
    public static final String STATUS_MASTERED = "MASTERED";
}
