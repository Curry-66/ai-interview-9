package com.interview.admin;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 管理端契约实现（基线 9.2 最小范围）。
 * /admin/** 由 AuthInterceptor 服务端强制 ADMIN 角色（练习者 403）。
 */
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminController {

    private final AdminService adminService;
    private final AdminStatsService adminStatsService;

    // ---- 统计面板 ----

    @GetMapping("/stats")
    public java.util.Map<String, Object> stats() {
        return adminStatsService.stats();
    }

    // ---- 岗位 ----

    @GetMapping("/positions")
    public Object positions(@RequestParam(required = false) Integer page,
                            @RequestParam(required = false) Integer size) {
        return adminService.listPositions(page, size);
    }

    @PostMapping("/positions")
    public com.interview.entity.Position createPosition(@RequestBody AdminService.PositionUpsert req) {
        return adminService.createPosition(req.getName(), req.getDescription());
    }

    @PutMapping("/positions/{positionId}")
    public com.interview.entity.Position updatePosition(@PathVariable Long positionId,
                                                        @RequestBody AdminService.PositionUpsert req) {
        return adminService.updatePosition(positionId, req.getName(), req.getDescription(), req.getEnabled());
    }

    // ---- 题库 ----

    @GetMapping("/questions")
    public Object questions(@RequestParam(required = false) Long positionId,
                            @RequestParam(required = false) String category,
                            @RequestParam(required = false) String difficulty,
                            @RequestParam(required = false) Integer page,
                            @RequestParam(required = false) Integer size) {
        return adminService.listQuestions(positionId, category, difficulty, page, size);
    }

    @PostMapping("/questions")
    public com.interview.entity.Question createQuestion(@RequestBody AdminService.QuestionUpsert req) {
        return adminService.createQuestion(req.getPositionId(), req.getCategory(),
                req.getDifficulty(), req.getStem(), req.getFollowUpHints());
    }

    @PutMapping("/questions/{questionId}")
    public com.interview.entity.Question updateQuestion(@PathVariable Long questionId,
                                                        @RequestBody AdminService.QuestionUpsert req) {
        return adminService.updateQuestion(questionId, req.getPositionId(), req.getCategory(),
                req.getDifficulty(), req.getStem(), req.getFollowUpHints());
    }

    @DeleteMapping("/questions/{questionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteQuestion(@PathVariable Long questionId) {
        adminService.deleteQuestion(questionId);
    }

    // ---- 知识库 ----

    @GetMapping("/knowledge-items")
    public Object knowledgeItems(@RequestParam(required = false) Long positionId,
                                 @RequestParam(required = false) Integer page,
                                 @RequestParam(required = false) Integer size) {
        if (page == null && size == null) return adminService.listKnowledgeItems(positionId);
        return adminService.listKnowledgeItems(positionId, page, size);
    }

    @PostMapping("/knowledge-items")
    public com.interview.entity.KnowledgeItem createKnowledgeItem(@RequestBody AdminService.KnowledgeUpsert req) {
        return adminService.createKnowledgeItem(req.getPositionId(), req.getTopic(), req.getContent(),
                req.getCategory(), req.getAliases());
    }

    @PutMapping("/knowledge-items/{itemId}")
    public com.interview.entity.KnowledgeItem updateKnowledgeItem(@PathVariable Long itemId,
                                                                  @RequestBody AdminService.KnowledgeUpsert req) {
        return adminService.updateKnowledgeItem(itemId, req.getPositionId(), req.getTopic(), req.getContent(),
                req.getCategory(), req.getAliases());
    }

    @DeleteMapping("/knowledge-items/{itemId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteKnowledgeItem(@PathVariable Long itemId) {
        adminService.deleteKnowledgeItem(itemId);
    }
}
