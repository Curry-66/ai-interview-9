package com.interview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

/** JD 关键词与权重（V12） */
@Data
@TableName("position_keyword")
public class PositionKeyword {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long positionId;
    private String keyword;
    private BigDecimal weight;
}
