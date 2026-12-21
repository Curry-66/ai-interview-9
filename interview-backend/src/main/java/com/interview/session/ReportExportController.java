package com.interview.session;

import com.interview.common.LoginContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

/** 只读导出：GET /sessions/{id}/report/export?format=json|md（P18） */
@RestController
@RequestMapping("/api/v1/sessions")
@RequiredArgsConstructor
public class ReportExportController {

    private final ReportExportService exportService;

    @GetMapping("/{sessionId}/report/export")
    public ResponseEntity<String> export(@PathVariable Long sessionId,
                                         @RequestParam(defaultValue = "json") String format) {
        String body = exportService.export(LoginContext.userId(), sessionId, format);
        boolean md = "md".equalsIgnoreCase(format) || "markdown".equalsIgnoreCase(format);
        String contentType = md ? "text/markdown;charset=UTF-8" : MediaType.APPLICATION_JSON_VALUE;
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"interview-report-" + sessionId + (md ? ".md" : ".json") + "\"")
                .contentType(MediaType.parseMediaType(contentType))
                .body(new String(body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8));
    }
}
