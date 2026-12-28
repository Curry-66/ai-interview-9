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
    private String evidenceStatus;  // V13 VALID/SUPERSEDED：跨轮改口后旧说法作废（P3）
    private String revisionNote;    // V13 跨轮改口说明（P3）
    private Integer supersedesSeq;  // V15 更正轮指向被更正的旧 USER seq
    private Integer supersededBySeq;// V15 旧轮指向发起更正的 USER seq
    private Integer retryCount;     // V15 追问同轮重试次数
    private String lastError;       // V15 最后失败原因（成功后清空）
    private String answerToken;     // 幂等键（仅 USER 轮）
    private LocalDateTime finalizedAt;
    private LocalDateTime createdAt;

    public static final String ROLE_INTERVIEWER = "INTERVIEWER";
    public static final String ROLE_USER = "USER";
    public static final String FUP_PENDING = "PENDING";
    public static final String FUP_READY = "READY";
    public static final String FUP_FAILED = "FAILED";
    public static final String EVIDENCE_VALID = "VALID";
    public static final String EVIDENCE_SUPERSEDED = "SUPERSEDED";
}
