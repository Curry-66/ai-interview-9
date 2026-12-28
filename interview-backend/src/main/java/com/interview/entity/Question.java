package com.interview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** deleted: 0=有效 / 自身 id=已删（设计 1.5） */
@Data
@TableName("question")
public class Question {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long positionId;
    private String category;       // TECH / PROJECT / SCENARIO / BEHAVIOR
    private String competencyCode; // V13 岗位能力项编码（P1/P2）
    private String variantGroup;   // V13 同能力变式组（P2）
    private String difficulty;     // EASY / MEDIUM / HARD
    private String stem;
    private String followUpHints;  // JSON 数组字符串
    private Long deleted;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
