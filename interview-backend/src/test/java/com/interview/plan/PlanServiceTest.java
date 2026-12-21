package com.interview.plan;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 练习计划（V7）：从报告弱项成卷、幂等生成、每日打卡幂等、完成态流转 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PlanServiceTest {

    @Mock StudyPlanMapper planMapper;
    @Mock PlanTaskMapper taskMapper;
    @Mock PlanCheckinMapper checkinMapper;
    @Mock InterviewSessionMapper sessionMapper;
    @Mock ReportMapper reportMapper;

    private PlanService service;
    private StudyPlan savedPlan;
    private final List<PlanTask> tasks = new ArrayList<>();

    private static final Long UID = 1L;
    private static final Long SID = 99L;

    @BeforeAll
    static void initTableInfoCache() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        assistant.setCurrentNamespace("test");
        for (Class<?> e : List.of(StudyPlan.class, PlanTask.class, PlanCheckin.class,
                InterviewSession.class, Report.class)) {
            TableInfoHelper.initTableInfo(assistant, e);
        }
    }

    @BeforeEach
    void setUp() {
        savedPlan = null;
        tasks.clear();
        service = new PlanService(planMapper, taskMapper, checkinMapper,
                sessionMapper, reportMapper, new ObjectMapper());

        InterviewSession s = new InterviewSession();
        s.setId(SID);
        s.setUserId(UID);
        s.setPositionId(7L);
        s.setPositionName("Java 后端开发工程师");
        s.setStatus(InterviewSession.STATUS_COMPLETED);
        when(sessionMapper.selectOne(any())).thenReturn(s);

        Report r = new Report();
        r.setSessionId(SID);
        r.setStatus(Report.STATUS_COMPLETED);
        r.setPayload("{\"contentScores\":{"
                + "\"correctness\":{\"score\":3.0},"
                + "\"depth\":{\"score\":1.5},"
                + "\"logic\":{\"score\":2.5},"
                + "\"match\":{\"score\":4.0}}}");
        when(reportMapper.selectOne(any())).thenReturn(r);

        when(planMapper.selectOne(any())).thenAnswer(inv -> savedPlan);
        when(planMapper.insert(any(StudyPlan.class))).thenAnswer(inv -> {
            savedPlan = inv.getArgument(0);
            savedPlan.setId(500L);
            return 1;
        });
        when(taskMapper.insert(any(PlanTask.class))).thenAnswer(inv -> {
            PlanTask t = inv.getArgument(0);
            t.setId((long) (600 + tasks.size()));
            tasks.add(t);
            return 1;
        });
        when(taskMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(tasks));
        when(taskMapper.selectOne(any())).thenAnswer(inv -> tasks.isEmpty() ? null : tasks.get(0));
        when(checkinMapper.selectOne(any())).thenReturn(null);
        when(checkinMapper.selectList(any())).thenReturn(List.of());
        when(checkinMapper.selectCount(any())).thenReturn(0L);
        // 打卡走条件更新（V8）：默认返回 1 行生效，模拟未达标的正常递增
        when(taskMapper.update(isNull(), any())).thenReturn(1);
    }

    @Test
    @DisplayName("从最近报告生成：取最弱两个维度，目标分为当前+1（封顶 5）")
    void createFromWeakestDims() {
        boolean[] created = new boolean[1];
        PlanDto.PlanView v = service.create(UID, new PlanDto.CreateReq(), created);

        assertTrue(created[0]);
        assertEquals("ACTIVE", v.getStatus());
        assertEquals(2, v.getTasks().size());
        assertEquals("depth", v.getTasks().get(0).getDim());
        assertEquals(new BigDecimal("1.5"), v.getTasks().get(0).getCurrentScore());
        assertEquals(new BigDecimal("2.5"), v.getTasks().get(0).getTargetScore());
        assertEquals("logic", v.getTasks().get(1).getDim());
        assertEquals(SID, v.getSourceSessionId());
        verify(planMapper, times(1)).insert(any(StudyPlan.class));
    }

    @Test
    @DisplayName("同一来源报告重复生成：复用 ACTIVE 计划，不重复插入")
    void createIsIdempotent() {
        StudyPlan existing = new StudyPlan();
        existing.setId(500L);
        existing.setUserId(UID);
        existing.setSourceSessionId(SID);
        existing.setPositionId(7L);
        existing.setPositionName("Java 后端开发工程师");
        existing.setStatus(StudyPlan.STATUS_ACTIVE);
        existing.setTitle("已存在的计划");
        savedPlan = existing;

        boolean[] created = new boolean[1];
        PlanDto.PlanView v = service.create(UID, new PlanDto.CreateReq(), created);

        assertFalse(created[0]);
        assertEquals("已存在的计划", v.getTitle());
        verify(planMapper, never()).insert(any(StudyPlan.class));
    }

    @Test
    @DisplayName("首次打卡：计数 +1，未达目标仍 PENDING")
    void firstCheckin() {
        seedTasks();
        PlanDto.CheckinReq req = new PlanDto.CheckinReq();
        req.setTaskId(600L);
        req.setNote("刷了三道同类题");

        PlanDto.CheckinResult r = service.checkIn(UID, 500L, req);

        assertFalse(r.getReplay());
        assertEquals(1, r.getCheckinCount());
        assertEquals(PlanTask.STATUS_PENDING, r.getTaskStatus());
        verify(checkinMapper, times(1)).insert(any(PlanCheckin.class));
    }

    @Test
    @DisplayName("同一天连续打卡也计数（V8）：第二次仍 replay=false")
    void repeatCheckinSameDayCounts() {
        seedTasks();
        PlanCheckin existing = new PlanCheckin();
        existing.setTaskId(600L);
        existing.setCheckinDate(LocalDate.now());
        when(checkinMapper.selectOne(any())).thenReturn(existing);
        tasks.get(0).setCheckinCount(1);
        PlanDto.CheckinReq req = new PlanDto.CheckinReq();
        req.setTaskId(600L);

        PlanDto.CheckinResult r = service.checkIn(UID, 500L, req);

        assertFalse(r.getReplay());
        assertEquals(2, r.getCheckinCount());
        verify(checkinMapper, times(1)).insert(any(PlanCheckin.class));
    }

    @Test
    @DisplayName("达到目标次数后再打卡：replay=true，不再新增打卡行")
    void overTargetCheckinReplays() {
        seedTasks();
        tasks.get(0).setCheckinCount(3);
        tasks.get(0).setStatus(PlanTask.STATUS_DONE);
        PlanDto.CheckinReq req = new PlanDto.CheckinReq();
        req.setTaskId(600L);

        PlanDto.CheckinResult r = service.checkIn(UID, 500L, req);

        assertTrue(r.getReplay());
        verify(checkinMapper, never()).insert(any(PlanCheckin.class));
        verify(taskMapper, never()).update(isNull(), any());
    }

    @Test
    @DisplayName("并发双击防护：条件更新未命中（返回 0 行）时按 replay 处理")
    void conditionalUpdateMissReplays() {
        seedTasks();
        when(taskMapper.update(isNull(), any())).thenReturn(0);
        PlanDto.CheckinReq req = new PlanDto.CheckinReq();
        req.setTaskId(600L);

        PlanDto.CheckinResult r = service.checkIn(UID, 500L, req);

        assertTrue(r.getReplay());
        verify(checkinMapper, never()).insert(any(PlanCheckin.class));
    }

    @Test
    @DisplayName("第三次打卡：任务 DONE 且计划自动 COMPLETED")
    void thirdCheckinCompletesPlan() {
        seedTasks();
        tasks.get(0).setCheckinCount(2);
        tasks.get(1).setCheckinCount(3);
        tasks.get(1).setStatus(PlanTask.STATUS_DONE);
        PlanDto.CheckinReq req = new PlanDto.CheckinReq();
        req.setTaskId(600L);

        PlanDto.CheckinResult r = service.checkIn(UID, 500L, req);

        assertEquals(3, r.getCheckinCount());
        assertEquals(PlanTask.STATUS_DONE, r.getTaskStatus());
        assertEquals(StudyPlan.STATUS_COMPLETED, r.getPlanStatus());
        verify(planMapper).update(any(), any());
    }

    @Test
    @DisplayName("无已完成报告时拒绝生成")
    void rejectsWithoutCompletedReport() {
        when(sessionMapper.selectOne(any())).thenReturn(null);
        assertThrows(BizException.class,
                () -> service.create(UID, new PlanDto.CreateReq(), new boolean[1]));
    }

    @Test
    @DisplayName("统计汇总：计划数、任务完成率与打卡数")
    void stats() {
        seedTasks();
        when(checkinMapper.selectCount(any())).thenReturn(4L);
        when(planMapper.selectList(any())).thenReturn(List.of(savedPlan));

        PlanDto.StatsView v = service.stats(UID);

        assertEquals(1, v.getTotalPlans());
        assertEquals(2, v.getTotalTasks());
        assertEquals(4, v.getTotalCheckins());
        assertEquals(new BigDecimal("0.0"), v.getCompletionRate());
    }

    private void seedTasks() {
        savedPlan = new StudyPlan();
        savedPlan.setId(500L);
        savedPlan.setUserId(UID);
        savedPlan.setPositionId(7L);
        savedPlan.setPositionName("Java 后端开发工程师");
        savedPlan.setStatus(StudyPlan.STATUS_ACTIVE);
        savedPlan.setTitle("测试计划");
        for (String dim : List.of("depth", "logic")) {
            PlanTask t = new PlanTask();
            t.setId((long) (600 + tasks.size()));
            t.setPlanId(500L);
            t.setDim(dim);
            t.setLabel(dim);
            t.setCheckinCount(0);
            t.setTargetCheckins(3);
            t.setStatus(PlanTask.STATUS_PENDING);
            tasks.add(t);
        }
    }
}
