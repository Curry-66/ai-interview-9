package com.interview.competency;

import com.interview.common.LoginContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** P1 岗位能力标注与定制卷盲评 + P2 同能力变式题复答（V13） */
@RestController
@RequiredArgsConstructor
public class CompetencyController {

    private final CompetencyService competencyService;

    @GetMapping("/api/v1/admin/positions/{positionId}/competencies")
    public CompetencyDto.AdminView adminView(@PathVariable Long positionId) {
        return competencyService.adminView(positionId);
    }

    @PutMapping("/api/v1/admin/positions/{positionId}/competencies")
    public CompetencyDto.AdminView save(@PathVariable Long positionId,
                                        @Valid @RequestBody CompetencyDto.SaveReq req) {
        return competencyService.save(LoginContext.userId(), positionId, req);
    }

    @GetMapping("/api/v1/admin/positions/{positionId}/blind-review")
    public CompetencyDto.BlindPaperView createBlindPaper(@PathVariable Long positionId) {
        return competencyService.createBlindPaper(LoginContext.userId(), positionId);
    }

    @PostMapping("/api/v1/admin/positions/{positionId}/blind-review")
    public CompetencyDto.BlindResultView submitBlindReview(@PathVariable Long positionId,
                                                           @RequestParam Long reviewId,
                                                           @Valid @RequestBody CompetencyDto.BlindSubmitReq req) {
        return competencyService.submitBlindReview(LoginContext.userId(), positionId, reviewId, req);
    }

    @GetMapping("/api/v1/admin/positions/{positionId}/blind-review/records")
    public List<CompetencyDto.BlindRecordView> blindRecords(@PathVariable Long positionId) {
        return competencyService.blindRecords(positionId);
    }

    @GetMapping("/api/v1/positions/{positionId}/variants")
    public List<CompetencyDto.VariantGroupView> variants(@PathVariable Long positionId) {
        return competencyService.variants(positionId);
    }

    @GetMapping("/api/v1/me/answer-comparisons")
    public List<CompetencyDto.ComparisonView> comparisons() {
        return competencyService.comparisons(LoginContext.userId());
    }

    @PostMapping("/api/v1/me/answer-comparisons")
    public CompetencyDto.ComparisonView createComparison(@Valid @RequestBody CompetencyDto.ComparisonReq req) {
        return competencyService.createComparison(LoginContext.userId(), req);
    }

    @PostMapping("/api/v1/me/answer-comparisons/{id}/review")
    public CompetencyDto.ComparisonView reviewComparison(@PathVariable Long id,
                                                         @Valid @RequestBody CompetencyDto.ComparisonReviewReq req) {
        return competencyService.reviewComparison(LoginContext.userId(), id, req);
    }
}
