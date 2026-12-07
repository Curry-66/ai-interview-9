package com.interview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 题目快照行（设计 1.2）：stem/category/difficulty 为创建会话时固化，管理端改题不影响历史 */
@Data
@TableName("question_item")
public class QuestionItem {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long sessionId;
    private Long questionId;       // 追溯用，可为 null
    private Integer questionIndex; // 1–5
    private String stem;
    private String category;
    private String difficulty;
    private String status;         // UNANSWERED / ANSWERED（只进不退，BR4）
    private Integer followUpCount; // 0–2（B4）
    private Integer version;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public static final String STATUS_UNANSWERED = "UNANSWERED";
    public static final String STATUS_ANSWERED = "ANSWERED";
}
