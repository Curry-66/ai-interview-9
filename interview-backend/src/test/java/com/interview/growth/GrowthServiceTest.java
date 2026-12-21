package com.interview.growth;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.interview.entity.InterviewSession;
import com.interview.entity.Report;
import com.interview.mapper.InterviewSessionMapper;
import com.interview.mapper.ReportMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** GrowthService：BR7 按岗位分线、未出报告的会话不上曲线、点序与字段映射 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GrowthServiceTest {

    @Mock InterviewSessionMapper sessionMapper;
    @Mock ReportMapper reportMapper;
    private GrowthService service;

    @BeforeAll
    static void initTableInfoCache() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        assistant.setCurrentNamespace("test");
        TableInfoHelper.initTableInfo(assistant, InterviewSession.class);
        TableInfoHelper.initTableInfo(assistant, Report.class);
    }

    @BeforeEach
    void setUp() {
        service = new GrowthService(sessionMapper, reportMapper);
    }

    private static InterviewSession session(long id, long posId, String posName, int day) {
        InterviewSession s = new InterviewSession();
        s.setId(id);
        s.setPositionId(posId);
        s.setPositionName(posName);
        s.setStartedAt(LocalDateTime.of(2026, 12, day, 10, 0));
        return s;
    }

    private static Report report(long sessionId, String score, int answered, int day) {
        Report r = new Report();
        r.setSessionId(sessionId);
        r.setStatus(Report.STATUS_COMPLETED);
        r.setTotalScore(new BigDecimal(score));
        r.setAnsweredCount(answered);
        r.setGeneratedAt(LocalDateTime.of(2026, 12, day, 11, 0));
        return r;
    }

    @Test
    @DisplayName("无会话直接返回空列表，不查报告表")
    void emptySessions() {
        when(sessionMapper.selectList(any())).thenReturn(List.of());
        assertTrue(service.curve(1L, null).isEmpty());
        verify(reportMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("按岗位分线（BR7）：不同岗位不合并，点按时间升序，未出报告的会话跳过")
    void groupsByPositionAndSkipsUnreported() {
        when(sessionMapper.selectList(any())).thenReturn(List.of(
                session(1, 1, "Java 后端开发工程师", 1),
                session(2, 2, "Web 前端开发工程师", 2),
                session(3, 1, "Java 后端开发工程师", 3),
                session(4, 1, "Java 后端开发工程师", 4)   // 无报告
        ));
        when(reportMapper.selectList(any())).thenReturn(List.of(
                report(1, "2.5", 5, 1),
                report(2, "3.5", 4, 2),
                report(3, "4.0", 5, 3)
        ));

        List<GrowthService.GrowthLine> lines = service.curve(1L, null);

        assertEquals(2, lines.size());
        GrowthService.GrowthLine java = lines.get(0);
        assertEquals(1L, java.getPositionId());
        assertEquals("Java 后端开发工程师", java.getPositionName());
        assertEquals(2, java.getPoints().size());
        assertEquals(1L, java.getPoints().get(0).getSessionId());
        assertEquals(3L, java.getPoints().get(1).getSessionId());
        assertEquals(0, new BigDecimal("2.5").compareTo(java.getPoints().get(0).getTotalScore()));
        assertEquals(5, java.getPoints().get(0).getAnsweredCount());
        assertEquals(LocalDateTime.of(2026, 12, 1, 11, 0), java.getPoints().get(0).getFinishedAt());
        // 未出报告的 session 4 不出现在任何一条线里
        assertTrue(lines.stream().flatMap(l -> l.getPoints().stream()).noneMatch(p -> p.getSessionId() == 4L));

        GrowthService.GrowthLine web = lines.get(1);
        assertEquals(2L, web.getPositionId());
        assertEquals(1, web.getPoints().size());
    }

    @Test
    @DisplayName("全部会话都没有报告时返回空线，但保留岗位分组为空")
    void allSessionsWithoutReport() {
        when(sessionMapper.selectList(any())).thenReturn(List.of(session(1, 1, "Java", 1)));
        when(reportMapper.selectList(any())).thenReturn(List.of());
        assertTrue(service.curve(1L, null).isEmpty());
    }
}
