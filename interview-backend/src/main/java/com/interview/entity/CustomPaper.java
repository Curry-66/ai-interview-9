package com.interview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 自建套卷（V11） */
@Data
@TableName("custom_paper")
public class CustomPaper {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long positionId;
    private String title;
    private String description;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
