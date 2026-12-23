package com.interview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 岗位 JD 原文与关键词快照（V12） */
@Data
@TableName("position_jd")
public class PositionJd {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long positionId;
    private String jdText;
    private String keywordsJson;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
