package com.interview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 每日打卡：task_id + checkin_date UNIQUE，重复提交由数据库兜底幂等（V7） */
@Data
@TableName("plan_checkin")
public class PlanCheckin {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long taskId;
    private Long planId;
    private Long userId;
    private LocalDate checkinDate;
    private String note;
    private LocalDateTime createdAt;
}
