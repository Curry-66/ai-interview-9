package com.interview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 计划任务：一个弱项维度一条，累计打卡达 targetCheckins 后 DONE（V7） */
@Data
@TableName("plan_task")
public class PlanTask {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long planId;
    private String dim;
    private String label;
    private BigDecimal currentScore;
    private BigDecimal targetScore;
    private Integer targetCheckins;
    private Integer checkinCount;
    private String status;
    private LocalDate dueDate;
    private Integer sortOrder;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_DONE = "DONE";
}
