package com.interview.admin;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interview.entity.InterviewSession;
import com.interview.entity.PlanCheckin;
import com.interview.entity.PlanTask;
import com.interview.entity.Position;
import com.interview.entity.Report;
import com.interview.entity.StudyPlan;
import com.interview.entity.SysUser;
import com.interview.mapper.InterviewSessionMapper;
import com.interview.mapper.PlanCheckinMapper;
import com.interview.mapper.PlanTaskMapper;
import com.interview.mapper.PositionMapper;
import com.interview.mapper.ReportMapper;
import com.interview.mapper.StudyPlanMapper;
import com.interview.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 管理端统计面板（GET /admin/stats）：
 * - 总览：会话总数 / 已完成报告数 / 用户数 / 启用岗位数；
 * - 岗位维度：各岗位会话数、报告数、平均分、弱题数（错题口径与练习者端一致：5 分制 ≤2 分）；
 * - 打卡：学习计划任务完成率与累计打卡次数；
 * - 近 7 日开场趋势 + 近 14 日报告平均分趋势（缺数日期补零，便于前端直接画折线）。
 * 全部内存聚合：平台数据量为教学项目量级，无需额外物化表。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminStatsService {

    /** 错题判定阈值：与 MeOverviewController.WEAK_SCORE_THRESHOLD 同口径（5 分制 ≤2 分） */
    static final BigDecimal WEAK_SCORE_THRESHOLD = BigDecimal.valueOf(2);

    private final InterviewSessionMapper sessionMapper;
    private final ReportMapper reportMapper;
    private final SysUserMapper userMapper;
    private final PositionMapper positionMapper;
    private final StudyPlanMapper planMapper;
    private final PlanTaskMapper taskMapper;
    private final PlanCheckinMapper checkinMapper;
    private final ObjectMapper objectMapper;

    public Map<String, Object> stats() {
        Map<String, Object> out = new LinkedHashMap<>();

        // ---------- 总览 ----------
        Long sessionTotal = sessionMapper.selectCount(null);
        Long userTotal = userMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getDeleted, 0));
        Long positionEnabled = positionMapper.selectCount(new LambdaQueryWrapper<Position>()
                .eq(Position::getEnabled, true));
        List<Report> reports = reportMapper.selectList(new LambdaQueryWrapper<Report>()
                .eq(Report::getStatus, Report.STATUS_COMPLETED));
        Map<String, Object> overview = new LinkedHashMap<>();
        overview.put("sessionTotal", sessionTotal == null ? 0 : sessionTotal);
        overview.put("reportCompleted", reports.size());
        overview.put("userTotal", userTotal == null ? 0 : userTotal);
        overview.put("positionEnabled", positionEnabled == null ? 0 : positionEnabled);
        out.put("overview", overview);

        // ---------- 会话全量（内存聚合：岗位维度 + 近 7 日趋势） ----------
        List<InterviewSession> sessions = sessionMapper.selectList(null);

        // ---------- 岗位维度统计 ----------
        Map<String, BigDecimal> scoreBySession = new LinkedHashMap<>();
        Map<String, Map<?, ?>> payloadBySession = new LinkedHashMap<>();
        for (Report r : reports) {
            Map<?, ?> payload = parsePayload(r.getPayload());
            if (payload != null) {
                payloadBySession.put(String.valueOf(r.getSessionId()), payload);
                if (r.getTotalScore() != null) {
                    scoreBySession.put(String.valueOf(r.getSessionId()), r.getTotalScore());
                }
            }
        }

        Map<Long, String> posName = new LinkedHashMap<>();
        Map<Long, int[]> posAgg = new LinkedHashMap<>();  // posId -> [sessionTotal, reportCount, weakCount]
        Map<Long, BigDecimal[]> posScore = new LinkedHashMap<>(); // posId -> [sum, count]
        for (InterviewSession s : sessions) {
            Long pid = s.getPositionId() == null ? 0L : s.getPositionId();
            posName.putIfAbsent(pid, s.getPositionName() == null ? "未知岗位" : s.getPositionName());
            int[] agg = posAgg.computeIfAbsent(pid, k -> new int[3]);
            agg[0]++;
            String sid = String.valueOf(s.getId());
            if (payloadBySession.containsKey(sid)) {
                agg[1]++;
                BigDecimal score = scoreBySession.get(sid);
                if (score != null) {
                    BigDecimal[] sc = posScore.computeIfAbsent(pid, k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
                    sc[0] = sc[0].add(score);
                    sc[1] = sc[1].add(BigDecimal.ONE);
                }
                agg[2] += countWeak(payloadBySession.get(sid));
            }
        }
        List<Map<String, Object>> positionStats = new ArrayList<>();
        for (Map.Entry<Long, int[]> e : posAgg.entrySet()) {
            int[] agg = e.getValue();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("positionId", e.getKey());
            row.put("positionName", posName.get(e.getKey()));
            row.put("sessionTotal", agg[0]);
            row.put("reportCount", agg[1]);
            BigDecimal[] sc = posScore.get(e.getKey());
            row.put("avgScore", (sc == null || sc[1] == null || sc[1].intValue() == 0) ? null
                    : sc[0].divide(sc[1], 1, RoundingMode.HALF_UP));
            row.put("weakCount", agg[2]);
            positionStats.add(row);
        }
        positionStats.sort((a, b) -> Long.compare((long) b.get("sessionTotal"), (long) a.get("sessionTotal")));
        out.put("positionStats", positionStats);

        // ---------- 打卡完成率 ----------
        Long planTotal = planMapper.selectCount(new LambdaQueryWrapper<StudyPlan>()
                .ne(StudyPlan::getStatus, StudyPlan.STATUS_ARCHIVED));
        Long taskTotal = taskMapper.selectCount(null);
        Long taskDone = taskMapper.selectCount(new LambdaQueryWrapper<PlanTask>()
                .eq(PlanTask::getStatus, PlanTask.STATUS_DONE));
        Long checkinTotal = checkinMapper.selectCount(new LambdaQueryWrapper<PlanCheckin>()
                .isNotNull(PlanCheckin::getCheckinDate));
        Map<String, Object> checkin = new LinkedHashMap<>();
        checkin.put("planTotal", planTotal == null ? 0 : planTotal);
        checkin.put("taskTotal", taskTotal == null ? 0 : taskTotal);
        checkin.put("taskDone", taskDone == null ? 0 : taskDone);
        checkin.put("checkinTotal", checkinTotal == null ? 0 : checkinTotal);
        checkin.put("completionRate", (taskTotal == null || taskTotal == 0) ? 0
                : new BigDecimal(taskDone == null ? 0 : taskDone * 100L)
                        .divide(new BigDecimal(taskTotal), 1, RoundingMode.HALF_UP));
        out.put("checkin", checkin);

        // ---------- 近 7 日开场趋势（缺数补零） ----------
        DateTimeFormatter fmt = DateTimeFormatter.ISO_LOCAL_DATE;
        Map<String, Integer> daySessions = new TreeMap<>();
        LocalDate today = LocalDate.now();
        for (int i = 6; i >= 0; i--) daySessions.put(today.minusDays(i).format(fmt), 0);
        LocalDate weekStart = today.minusDays(6);
        for (InterviewSession s : sessions) {
            if (s.getStartedAt() == null) continue;
            LocalDate d = s.getStartedAt().toLocalDate();
            if (d.isBefore(weekStart) || d.isAfter(today)) continue;
            daySessions.merge(d.format(fmt), 1, Integer::sum);
        }
        List<Map<String, Object>> last7Days = new ArrayList<>();
        daySessions.forEach((date, n) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", date);
            row.put("sessions", n);
            last7Days.add(row);
        });
        out.put("last7Days", last7Days);

        // ---------- 近 14 日报告平均分趋势 ----------
        Map<String, BigDecimal[]> trend = new TreeMap<>(); // date -> [sum, count]
        LocalDate trendStart = today.minusDays(13);
        for (Report r : reports) {
            if (r.getGeneratedAt() == null || r.getTotalScore() == null) continue;
            LocalDate d = r.getGeneratedAt().toLocalDate();
            if (d.isBefore(trendStart) || d.isAfter(today)) continue;
            BigDecimal[] agg = trend.computeIfAbsent(d.format(fmt), k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            agg[0] = agg[0].add(r.getTotalScore());
            agg[1] = agg[1].add(BigDecimal.ONE);
        }
        List<Map<String, Object>> scoreTrend = new ArrayList<>();
        for (int i = 13; i >= 0; i--) {
            String date = today.minusDays(i).format(fmt);
            BigDecimal[] agg = trend.get(date);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", date);
            row.put("avgScore", (agg == null) ? null
                    : agg[0].divide(agg[1], 1, RoundingMode.HALF_UP));
            row.put("reports", agg == null ? 0 : agg[1].intValue());
            scoreTrend.add(row);
        }
        out.put("scoreTrend", scoreTrend);

        return out;
    }

    /** 错题口径与练习者端错题本一致：perQuestion 中 score != null && score ≤ 2 */
    private int countWeak(Map<?, ?> payload) {
        Object perQ = payload.get("perQuestion");
        if (!(perQ instanceof List<?> list)) return 0;
        int weak = 0;
        for (Object o : list) {
            if (!(o instanceof Map<?, ?> q)) continue;
            Object score = q.get("score");
            if (!(score instanceof Number n)) continue;
            if (BigDecimal.valueOf(n.doubleValue()).compareTo(WEAK_SCORE_THRESHOLD) <= 0) weak++;
        }
        return weak;
    }

    private Map<?, ?> parsePayload(String json) {
        try {
            return objectMapper.readValue(json, Map.class);
        } catch (Exception ex) {
            log.warn("adminStats: 跳过无法解析的报告 payload: {}", ex.getMessage());
            return null;
        }
    }
}
