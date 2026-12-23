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
    private String mode;          // STANDARD / QUICK / STRESS / SPECIAL / PAPER / JD_MATCH（V6·V11·V12）
    private String focusCategory; // SPECIAL 专项加练的分类（TECH/PROJECT/SCENARIO/BEHAVIOR）
    private Long paperId;         // PAPER 模式的自建套卷（V11）
    private Boolean jdMatched;    // JD_MATCH 模式标记（V12）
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

    public static final String MODE_STANDARD = "STANDARD";
    public static final String MODE_QUICK = "QUICK";
    public static final String MODE_STRESS = "STRESS";
    public static final String MODE_SPECIAL = "SPECIAL";
    public static final String MODE_PAPER = "PAPER";
    public static final String MODE_JD_MATCH = "JD_MATCH";
}
