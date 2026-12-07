package com.interview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 问答链逐轮记录；answer_token UNIQUE 仅 USER 轮有值（D1 数据层兜底，设计 1.4） */
@Data
@TableName("qa_round")
public class QaRound {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long questionItemId;
    private Integer seq;            // 题内序号：0=主问,1=答,2=追问…
    private String role;            // INTERVIEWER / USER
    private String content;
    private String followUpState;   // 仅 INTERVIEWER 追问轮：PENDING/READY/FAILED（C1/C2）
    private String answerToken;     // 幂等键（仅 USER 轮）
    private LocalDateTime finalizedAt;
    private LocalDateTime createdAt;

    public static final String ROLE_INTERVIEWER = "INTERVIEWER";
    public static final String ROLE_USER = "USER";
    public static final String FUP_PENDING = "PENDING";
    public static final String FUP_READY = "READY";
    public static final String FUP_FAILED = "FAILED";
}
