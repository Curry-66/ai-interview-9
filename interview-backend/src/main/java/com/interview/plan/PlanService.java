package com.interview.plan;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interview.audit.AuditService;
import com.interview.common.BizException;
import com.interview.entity.InterviewSession;
import com.interview.entity.PlanCheckin;
import com.interview.entity.PlanTask;
import com.interview.entity.Report;
import com.interview.entity.StudyPlan;
import com.interview.mapper.InterviewSessionMapper;
import com.interview.mapper.PlanCheckinMapper;
import com.interview.mapper.PlanTaskMapper;
import com.interview.mapper.ReportMapper;
import com.interview.mapper.StudyPlanMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 练习计划（第二条业务流程）：从 COMPLETED 报告的最弱两个维度生成计划，
 * 每个任务累计打卡 3 次完成（同一天可连续打卡，V8 起不再按日期限流）；
 * 全部任务完成后计划自动 COMPLETED。
 * 幂等：同一来源报告只保留一条 ACTIVE 计划；达目标的重复打卡返回 replay=true，
 * 并发双击由「checkin_count < target 才 +1」的条件更新兜底。
 */
@Service
@RequiredArgsConstructor
public class PlanService {

    private final StudyPlanMapper planMapper;
    private final PlanTaskMapper taskMapper;
    private final PlanCheckinMapper checkinMapper;
    private final InterviewSessionMapper sessionMapper;
    private final ReportMapper reportMapper;
    private final ObjectMapper objectMapper;

    /** 审计是旁路能力：审计写入失败不能让业务回滚 */
    @Autowired(required = false)
    private AuditService auditService;

    private static final Map<String, String> DIM_LABELS = Map.of(
            "correctness", "准确性", "depth", "深度", "logic", "逻辑性", "match", "岗位匹配度");

    private static final int TASK_LIMIT = 2;
    private static final int TARGET_CHECKINS = 3;
    private static final BigDecimal MAX_SCORE = new BigDecimal("5.0");

    /** @param created 输出参数：false = 幂等命中已有 ACTIVE 计划 */
    @Transactional
    public PlanDto.PlanView create(Long userId, PlanDto.CreateReq req, boolean[] created) {
        InterviewSession source = resolveSource(userId, req);
        Report report = reportMapper.selectOne(new LambdaQueryWrapper<Report>()
                .eq(Report::getSessionId, source.getId())
                .eq(Report::getStatus, Report.STATUS_COMPLETED)
                .last("LIMIT 1"));
        if (report == null) throw BizException.badRequest("REPORT_NOT_READY", "来源会话没有已完成报告");

        StudyPlan existing = planMapper.selectOne(new LambdaQueryWrapper<StudyPlan>()
                .eq(StudyPlan::getUserId, userId)
                .eq(StudyPlan::getSourceSessionId, source.getId())
                .eq(StudyPlan::getStatus, StudyPlan.STATUS_ACTIVE)
                .last("LIMIT 1"));
        if (existing != null) {
            created[0] = false;
            return detail(userId, existing.getId());
        }

        List<Map.Entry<String, BigDecimal>> weakest = weakestDims(report);
        if (weakest.isEmpty()) {
            throw BizException.badRequest("NO_DIMENSION_SCORE", "报告没有可用的维度评分，无法生成计划");
        }

        StudyPlan plan = new StudyPlan();
        plan.setUserId(userId);
        plan.setPositionId(source.getPositionId());
        plan.setPositionName(source.getPositionName());
        plan.setSourceSessionId(source.getId());
        plan.setTitle("「" + source.getPositionName() + "」弱项提升计划");
        plan.setStatus(StudyPlan.STATUS_ACTIVE);
        plan.setCreatedAt(LocalDateTime.now());
        planMapper.insert(plan);

        int order = 0;
        for (Map.Entry<String, BigDecimal> e : weakest) {
            PlanTask t = new PlanTask();
            t.setPlanId(plan.getId());
            t.setDim(e.getKey());
            t.setLabel(DIM_LABELS.getOrDefault(e.getKey(), e.getKey()));
            t.setCurrentScore(e.getValue());
            t.setTargetScore(e.getValue().add(BigDecimal.ONE).min(MAX_SCORE).setScale(1, RoundingMode.HALF_UP));
            t.setTargetCheckins(TARGET_CHECKINS);
            t.setCheckinCount(0);
            t.setStatus(PlanTask.STATUS_PENDING);
            t.setDueDate(LocalDate.now().plusDays(7));
            t.setSortOrder(order++);
            taskMapper.insert(t);
        }

        audit(userId, "PLAN_CREATE", "STUDY_PLAN", plan.getId(), "来源会话=" + source.getId());
        created[0] = true;
        return detail(userId, plan.getId());
    }

    public List<PlanDto.PlanView> list(Long userId) {
        List<StudyPlan> plans = planMapper.selectList(new LambdaQueryWrapper<StudyPlan>()
                .eq(StudyPlan::getUserId, userId)
                .ne(StudyPlan::getStatus, StudyPlan.STATUS_ARCHIVED)
                .orderByDesc(StudyPlan::getCreatedAt));
        if (plans.isEmpty()) return List.of();
        List<Long> planIds = plans.stream().map(StudyPlan::getId).toList();
        List<PlanTask> tasks = taskMapper.selectList(new LambdaQueryWrapper<PlanTask>()
                .in(PlanTask::getPlanId, planIds).orderByAsc(PlanTask::getSortOrder));
        Map<Long, List<PlanTask>> byPlan = new LinkedHashMap<>();
        tasks.forEach(t -> byPlan.computeIfAbsent(t.getPlanId(), k -> new ArrayList<>()).add(t));
        List<PlanCheckin> checkins = checkinMapper.selectList(new LambdaQueryWrapper<PlanCheckin>()
                .eq(PlanCheckin::getUserId, userId)
                .ge(PlanCheckin::getCheckinDate, LocalDate.now()));
        Map<Long, Long> todayByTask = new LinkedHashMap<>();
        checkins.forEach(c -> todayByTask.merge(c.getTaskId(), 1L, Long::sum));
        return plans.stream().map(p -> toView(p, byPlan.getOrDefault(p.getId(), List.of()), todayByTask)).toList();
    }

    public PlanDto.PlanView detail(Long userId, Long planId) {
        StudyPlan plan = ownedPlan(userId, planId);
        List<PlanTask> tasks = taskMapper.selectList(new LambdaQueryWrapper<PlanTask>()
                .eq(PlanTask::getPlanId, planId).orderByAsc(PlanTask::getSortOrder));
        List<PlanCheckin> checkins = checkinMapper.selectList(new LambdaQueryWrapper<PlanCheckin>()
                .eq(PlanCheckin::getUserId, userId)
                .eq(PlanCheckin::getPlanId, planId)
                .ge(PlanCheckin::getCheckinDate, LocalDate.now()));
        Map<Long, Long> todayByTask = new LinkedHashMap<>();
        checkins.forEach(c -> todayByTask.merge(c.getTaskId(), 1L, Long::sum));
        return toView(plan, tasks, todayByTask);
    }

    /** 达标后再打卡返回 replay=true（HTTP 200），首次 201；并发双击由条件更新兜底（V8：同一天可多次打卡） */
    @Transactional
    public PlanDto.CheckinResult checkIn(Long userId, Long planId, PlanDto.CheckinReq req) {
        StudyPlan plan = ownedPlan(userId, planId);
        PlanTask task = taskMapper.selectOne(new LambdaQueryWrapper<PlanTask>()
                .eq(PlanTask::getId, req.getTaskId())
                .eq(PlanTask::getPlanId, planId)
                .last("LIMIT 1"));
        if (task == null) throw BizException.badRequest("TASK_NOT_IN_PLAN", "任务不属于该计划");
        LocalDate today = LocalDate.now();
        int target = task.getTargetCheckins() == null ? TARGET_CHECKINS : task.getTargetCheckins();
        int current = task.getCheckinCount() == null ? 0 : task.getCheckinCount();
        if (current >= target || PlanTask.STATUS_DONE.equals(task.getStatus())) {
            return result(plan, task, today, true);
        }

        // 条件更新防并发双击：只有 count < target 时才 +1，保证打卡行数与计数一致
        int updated = taskMapper.update(null, new LambdaUpdateWrapper<PlanTask>()
                .eq(PlanTask::getId, task.getId())
                .lt(PlanTask::getCheckinCount, target)
                .setSql("checkin_count = checkin_count + 1")
                .set(PlanTask::getStatus, current + 1 >= target ? PlanTask.STATUS_DONE : PlanTask.STATUS_PENDING));
        if (updated == 0) {
            task.setCheckinCount(target);
            task.setStatus(PlanTask.STATUS_DONE);
            return result(plan, task, today, true);
        }

        PlanCheckin row = new PlanCheckin();
        row.setTaskId(task.getId());
        row.setPlanId(planId);
        row.setUserId(userId);
        row.setCheckinDate(today);
        row.setNote(req.getNote());
        row.setCreatedAt(LocalDateTime.now());
        checkinMapper.insert(row);

        task.setCheckinCount(current + 1);
        if (current + 1 >= target) task.setStatus(PlanTask.STATUS_DONE);

        List<PlanTask> all = taskMapper.selectList(new LambdaQueryWrapper<PlanTask>()
                .eq(PlanTask::getPlanId, planId));
        if (all.stream().allMatch(t -> PlanTask.STATUS_DONE.equals(
                t.getId().equals(task.getId()) ? task.getStatus() : t.getStatus()))) {
            planMapper.update(null, new LambdaUpdateWrapper<StudyPlan>()
                    .eq(StudyPlan::getId, planId)
                    .set(StudyPlan::getStatus, StudyPlan.STATUS_COMPLETED));
            plan.setStatus(StudyPlan.STATUS_COMPLETED);
        }
        audit(userId, "PLAN_CHECKIN", "PLAN_TASK", task.getId(), "计划=" + planId + " 日期=" + today);
        return result(plan, task, today, false);
    }

    /** 归档而不是物理删除：保留打卡历史用于统计 */
    @Transactional
    public void archive(Long userId, Long planId) {
        StudyPlan plan = ownedPlan(userId, planId);
        planMapper.update(null, new LambdaUpdateWrapper<StudyPlan>()
                .eq(StudyPlan::getId, plan.getId())
                .set(StudyPlan::getStatus, StudyPlan.STATUS_ARCHIVED));
        audit(userId, "PLAN_ARCHIVE", "STUDY_PLAN", planId, null);
    }

    public PlanDto.StatsView stats(Long userId) {
        List<StudyPlan> plans = planMapper.selectList(new LambdaQueryWrapper<StudyPlan>()
                .eq(StudyPlan::getUserId, userId));
        List<Long> ids = plans.stream().map(StudyPlan::getId).toList();
        List<PlanTask> tasks = ids.isEmpty() ? List.of() : taskMapper.selectList(
                new LambdaQueryWrapper<PlanTask>().in(PlanTask::getPlanId, ids));
        Long totalCheckins = checkinMapper.selectCount(new LambdaQueryWrapper<PlanCheckin>()
                .eq(PlanCheckin::getUserId, userId));
        Long todayCheckins = checkinMapper.selectCount(new LambdaQueryWrapper<PlanCheckin>()
                .eq(PlanCheckin::getUserId, userId)
                .eq(PlanCheckin::getCheckinDate, LocalDate.now()));

        PlanDto.StatsView v = new PlanDto.StatsView();
        v.setTotalPlans(plans.size());
        v.setActivePlans((int) plans.stream().filter(p -> StudyPlan.STATUS_ACTIVE.equals(p.getStatus())).count());
        v.setCompletedPlans((int) plans.stream().filter(p -> StudyPlan.STATUS_COMPLETED.equals(p.getStatus())).count());
        v.setTotalTasks(tasks.size());
        int done = (int) tasks.stream().filter(t -> PlanTask.STATUS_DONE.equals(t.getStatus())).count();
        v.setDoneTasks(done);
        v.setTotalCheckins(totalCheckins == null ? 0 : totalCheckins.intValue());
        v.setTodayCheckins(todayCheckins == null ? 0 : todayCheckins.intValue());
        v.setCompletionRate(tasks.isEmpty() ? BigDecimal.ZERO.setScale(1)
                : BigDecimal.valueOf(done * 100.0 / tasks.size()).setScale(1, RoundingMode.HALF_UP));
        return v;
    }

    // ---------- 私有 ----------

    private InterviewSession resolveSource(Long userId, PlanDto.CreateReq req) {
        InterviewSession source;
        if (req != null && req.getSessionId() != null) {
            source = sessionMapper.selectOne(new LambdaQueryWrapper<InterviewSession>()
                    .eq(InterviewSession::getId, req.getSessionId())
                    .eq(InterviewSession::getUserId, userId)
                    .last("LIMIT 1"));
            if (source == null) throw BizException.notFound("会话不存在");
            if (!InterviewSession.STATUS_COMPLETED.equals(source.getStatus())) {
                throw BizException.badRequest("REPORT_NOT_READY", "只有已完成的会话可以生成计划");
            }
        } else {
            source = sessionMapper.selectOne(new LambdaQueryWrapper<InterviewSession>()
                    .eq(InterviewSession::getUserId, userId)
                    .eq(InterviewSession::getStatus, InterviewSession.STATUS_COMPLETED)
                    .orderByDesc(InterviewSession::getStartedAt)
                    .last("LIMIT 1"));
            if (source == null) {
                throw BizException.badRequest("NO_COMPLETED_REPORT", "还没有已完成的面试报告，先完成一场面试吧");
            }
        }
        if (req != null && req.getPositionId() != null
                && !req.getPositionId().equals(source.getPositionId())) {
            throw BizException.badRequest("POSITION_MISMATCH", "岗位与来源报告不一致");
        }
        return source;
    }

    private List<Map.Entry<String, BigDecimal>> weakestDims(Report report) {
        Map<String, BigDecimal> scores = new LinkedHashMap<>();
        try {
            Map<?, ?> payload = objectMapper.readValue(report.getPayload(), Map.class);
            Object cs = payload == null ? null : payload.get("contentScores");
            if (cs instanceof Map<?, ?> map) {
                for (Map.Entry<?, ?> e : map.entrySet()) {
                    if (!(e.getValue() instanceof Map<?, ?> v)) continue;
                    Object score = v.get("score");
                    if (score instanceof Number n) {
                        scores.put(String.valueOf(e.getKey()),
                                BigDecimal.valueOf(n.doubleValue()).setScale(1, RoundingMode.HALF_UP));
                    }
                }
            }
        } catch (Exception ex) {
            throw BizException.badRequest("REPORT_PAYLOAD_INVALID", "报告内容无法解析");
        }
        return scores.entrySet().stream()
                .sorted(Comparator.comparing((Map.Entry<String, BigDecimal> e) -> e.getValue())
                        .thenComparing(e -> e.getKey()))
                .limit(TASK_LIMIT)
                .toList();
    }

    private StudyPlan ownedPlan(Long userId, Long planId) {
        StudyPlan plan = planMapper.selectOne(new LambdaQueryWrapper<StudyPlan>()
                .eq(StudyPlan::getId, planId)
                .eq(StudyPlan::getUserId, userId)
                .last("LIMIT 1"));
        if (plan == null) throw BizException.notFound("计划不存在");
        return plan;
    }

    private PlanDto.PlanView toView(StudyPlan plan, List<PlanTask> tasks, Map<Long, Long> todayByTask) {
        PlanDto.PlanView v = new PlanDto.PlanView();
        v.setId(plan.getId());
        v.setPositionId(plan.getPositionId());
        v.setPositionName(plan.getPositionName());
        v.setSourceSessionId(plan.getSourceSessionId());
        v.setTitle(plan.getTitle());
        v.setStatus(plan.getStatus());
        v.setCreatedAt(plan.getCreatedAt());
        v.setTaskCount(tasks.size());
        v.setDoneCount((int) tasks.stream().filter(t -> PlanTask.STATUS_DONE.equals(t.getStatus())).count());
        v.setCheckinCount(tasks.stream().mapToInt(t -> t.getCheckinCount() == null ? 0 : t.getCheckinCount()).sum());
        v.setTasks(tasks.stream().map(t -> {
            PlanDto.TaskView tv = new PlanDto.TaskView();
            tv.setId(t.getId());
            tv.setDim(t.getDim());
            tv.setLabel(t.getLabel());
            tv.setCurrentScore(t.getCurrentScore());
            tv.setTargetScore(t.getTargetScore());
            tv.setTargetCheckins(t.getTargetCheckins());
            tv.setCheckinCount(t.getCheckinCount());
            tv.setStatus(t.getStatus());
            tv.setDueDate(t.getDueDate());
            tv.setTodayCheckedIn(Boolean.TRUE.equals(todayByTask.containsKey(t.getId())));
            return tv;
        }).toList());
        return v;
    }

    private PlanDto.CheckinResult result(StudyPlan plan, PlanTask task, LocalDate today, boolean replay) {
        PlanDto.CheckinResult r = new PlanDto.CheckinResult();
        r.setPlanId(plan.getId());
        r.setTaskId(task.getId());
        r.setCheckinDate(today);
        r.setCheckinCount(task.getCheckinCount());
        r.setTaskStatus(task.getStatus());
        r.setPlanStatus(plan.getStatus());
        r.setReplay(replay);
        return r;
    }

    private void audit(Long userId, String action, String targetType, Long targetId, String detail) {
        if (auditService != null) auditService.log(userId, action, targetType, targetId, detail);
    }
}
