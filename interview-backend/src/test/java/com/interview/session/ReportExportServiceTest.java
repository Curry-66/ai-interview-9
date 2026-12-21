package com.interview.session;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interview.common.BizException;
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
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/** 报告导出（P18）：MD 人读版、JSON 快照版与格式/状态校验 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ReportExportServiceTest {

    @Mock SessionService sessionService;

    private ReportExportService service;

    @BeforeEach
    void setUp() {
        service = new ReportExportService(sessionService, new ObjectMapper());
        SessionDto.ReportView v = new SessionDto.ReportView();
        v.setSessionId(42L);
        v.setStatus("COMPLETED");
        v.setGeneratedAt(LocalDateTime.of(2026, 12, 21, 10, 0));
        v.setTotalScore(new BigDecimal("3.5"));
        v.setAnsweredCount(4);
        v.setPayload(Map.of(
                "contentScores", Map.of(
                        "depth", Map.of("score", 2.5, "comment", "深度不足 | 需展开", "kbRefs", List.of("KB-001"))),
                "perQuestion", List.of(Map.of("questionIndex", 1, "category", "TECH", "score", 4, "comment", "回答完整"))));
        when(sessionService.getReport(1L, 42L)).thenReturn(v);
    }

    @Test
    @DisplayName("Markdown 导出含总分、维度表与逐题反馈，竖线被转义")
    void markdownExport() {
        String md = service.export(1L, 42L, "md");
        assertTrue(md.contains("# AI 模拟面试报告"));
        assertTrue(md.contains("3.5"));
        assertTrue(md.contains("depth"));
        assertTrue(md.contains("深度不足 \\| 需展开"));
        assertTrue(md.contains("KB-001"));
        assertTrue(md.contains("第 1 题"));
    }

    @Test
    @DisplayName("JSON 导出保留原始 payload 与元信息")
    void jsonExport() {
        String json = service.export(1L, 42L, "json");
        assertTrue(json.contains("\"sessionId\" : 42"));
        assertTrue(json.contains("\"contentScores\""));
        assertTrue(json.contains("\"perQuestion\""));
    }

    @Test
    @DisplayName("非法 format 返回 PARAM_INVALID")
    void rejectsUnknownFormat() {
        BizException e = assertThrows(BizException.class, () -> service.export(1L, 42L, "pdf"));
        assertEquals("PARAM_INVALID", e.getCode());
    }

    @Test
    @DisplayName("未完成的报告拒绝导出")
    void rejectsUnfinishedReport() {
        SessionDto.ReportView pending = new SessionDto.ReportView();
        pending.setStatus("GENERATING");
        when(sessionService.getReport(2L, 43L)).thenReturn(pending);
        BizException e = assertThrows(BizException.class, () -> service.export(2L, 43L, "md"));
        assertEquals("REPORT_NOT_READY", e.getCode());
    }
}
