package com.interview.position;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/positions")
@RequiredArgsConstructor
public class PositionController {

    private final PositionService positionService;

    @GetMapping
    public List<PositionService.PositionView> list() {
        return positionService.listEnabled();
    }

    /** 自建套卷选题：列出该岗位可用题目（题干与分类难度） */
    @GetMapping("/{positionId}/questions")
    public List<PositionService.QuestionView> questions(@PathVariable Long positionId) {
        return positionService.listQuestions(positionId);
    }
}
