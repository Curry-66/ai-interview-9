package com.interview.plan;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 练习计划与打卡的契约载体（V7） */
public class PlanDto {

    @Data
    public static class CreateReq {
        /** 指定来源报告会话；不传则取本人最近一场 COMPLETED 报告 */
        private Long sessionId;
        /** 可选：仅用于校验来源会话岗位，缺省从报告会话读 */
        private Long positionId;
    }

    @Data
    public static class CheckinReq {
        @NotNull
        private Long taskId;
        @Size(max = 300)
        private String note;
    }

    @Data
    public static class PlanView {
        private Long id;
        private Long positionId;
        private String positionName;
        private Long sourceSessionId;
        private String title;
        private String status;
        private LocalDateTime createdAt;
        private Integer taskCount;
        private Integer doneCount;
        private Integer checkinCount;
        private List<TaskView> tasks = new ArrayList<>();
    }

    @Data
    public static class TaskView {
        private Long id;
        private String dim;
        private String label;
        private BigDecimal currentScore;
        private BigDecimal targetScore;
        private Integer targetCheckins;
        private Integer checkinCount;
        private String status;
        private LocalDate dueDate;
        private Boolean todayCheckedIn;
    }

    @Data
    public static class CheckinResult {
        private Long planId;
        private Long taskId;
        private LocalDate checkinDate;
        private Integer checkinCount;
        private String taskStatus;
        private String planStatus;
        /** true = 当日已打卡，重复提交返回第一次结果（HTTP 200） */
        private Boolean replay;
    }

    @Data
    public static class StatsView {
        private Integer totalPlans;
        private Integer activePlans;
        private Integer completedPlans;
        private Integer totalTasks;
        private Integer doneTasks;
        private Integer totalCheckins;
        private Integer todayCheckins;
        private BigDecimal completionRate;
    }
}
