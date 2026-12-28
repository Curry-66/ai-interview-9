package com.interview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 岗位能力项（V13）：盲评任务清单与同能力变式题分组基准 */
@Data
@TableName("position_competency")
public class PositionCompetency {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long positionId;
    private String code;
    private String name;
    private String description;
    private String rubricJson;
    private Integer sortOrder;
}
