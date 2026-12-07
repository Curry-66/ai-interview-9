package com.interview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 状态机（基线 6.1）：IN_PROGRESS→PENDING_REPORT→COMPLETED；IN_PROGRESS 超 24h 懒判定→ABANDONED */
@Data
@TableName("interview_session")
public class InterviewSession {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long positionId;
    private String positionName;   // 快照
    private String status;
    private Integer version;       // 乐观锁（D5）
    private LocalDateTime startedAt;
    private LocalDateTime lastActiveAt;
    private LocalDateTime finishedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public static final String STATUS_IN_PROGRESS = "IN_PROGRESS";
    public static final String STATUS_PENDING_REPORT = "PENDING_REPORT";
    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_ABANDONED = "ABANDONED";
}
