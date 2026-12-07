package com.interview.growth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.interview.entity.InterviewSession;
import com.interview.entity.Report;
import com.interview.mapper.InterviewSessionMapper;
import com.interview.mapper.ReportMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 成长曲线（S13）：按岗位分线（BR7），仅 COMPLETED 计入，未作答不进分母（BR3 由报告生成时已保证） */
@Service
@RequiredArgsConstructor
public class GrowthService {

    private final InterviewSessionMapper sessionMapper;
    private final ReportMapper reportMapper;

    public List<GrowthLine> curve(Long userId, Long positionId) {
        List<InterviewSession> sessions = sessionMapper.selectList(new LambdaQueryWrapper<InterviewSession>()
                .eq(InterviewSession::getUserId, userId)
                .eq(positionId != null, InterviewSession::getPositionId, positionId)
                .orderByAsc(InterviewSession::getStartedAt));
        if (sessions.isEmpty()) return List.of();
        List<Report> reports = reportMapper.selectList(new LambdaQueryWrapper<Report>()
                .in(Report::getSessionId, sessions.stream().map(InterviewSession::getId).toList())
                .eq(Report::getStatus, Report.STATUS_COMPLETED));
        Map<Long, Report> bySession = new LinkedHashMap<>();
        reports.forEach(r -> bySession.put(r.getSessionId(), r));

        Map<Long, GrowthLine> lines = new LinkedHashMap<>();
        for (InterviewSession s : sessions) {
            Report r = bySession.get(s.getId());
            if (r == null) continue;   // 未出报告的会话不上曲线
            GrowthLine line = lines.computeIfAbsent(s.getPositionId(), k -> {
                GrowthLine l = new GrowthLine();
                l.setPositionId(s.getPositionId());
                l.setPositionName(s.getPositionName());
                return l;
            });
            GrowthPoint p = new GrowthPoint();
            p.setSessionId(s.getId());
            p.setFinishedAt(r.getGeneratedAt());
            p.setTotalScore(r.getTotalScore());
            p.setAnsweredCount(r.getAnsweredCount());
            line.getPoints().add(p);
        }
        return List.copyOf(lines.values());
    }

    @Data
    public static class GrowthLine {
        private Long positionId;
        private String positionName;
        private List<GrowthPoint> points = new java.util.ArrayList<>();
    }

    @Data
    public static class GrowthPoint {
        private Long sessionId;
        private LocalDateTime finishedAt;
        private BigDecimal totalScore;
        private Integer answeredCount;
    }
}
