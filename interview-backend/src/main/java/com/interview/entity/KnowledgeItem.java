package com.interview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("knowledge_item")
public class KnowledgeItem {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String kbCode;       // KB-001…（报告证据引用编号）
    private Long positionId;
    private String category;     // TECH/PROJECT/SCENARIO/BEHAVIOR：检索硬过滤分类
    private String topic;
    private String content;      // RAG 检索语料
    private String aliases;      // 同义表达/别名（参与召回）
    private Long deleted;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
