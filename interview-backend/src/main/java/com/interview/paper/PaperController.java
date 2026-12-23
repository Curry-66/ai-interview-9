package com.interview.paper;

import com.interview.common.LoginContext;
import com.interview.session.SessionDto;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 收藏夹与自建套卷（第四条业务流程，V11） */
@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class PaperController {

    private final PaperService paperService;

    @GetMapping("/favorites")
    public List<PaperDto.FavoriteView> favorites() {
        return paperService.listFavorites(LoginContext.userId());
    }

    @PostMapping("/favorites")
    public ResponseEntity<Map<String, Object>> favorite(@Valid @RequestBody PaperDto.FavoriteReq req) {
        boolean[] created = new boolean[1];
        paperService.favorite(LoginContext.userId(), req, created);
        return ResponseEntity.status(created[0] ? HttpStatus.CREATED : HttpStatus.OK)
                .body(Map.of("questionId", req.getQuestionId(), "created", created[0]));
    }

    @DeleteMapping("/favorites/{questionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unfavorite(@PathVariable Long questionId) {
        paperService.unfavorite(LoginContext.userId(), questionId);
    }

    @GetMapping("/papers")
    public List<PaperDto.PaperView> papers() {
        return paperService.listPapers(LoginContext.userId());
    }

    @PostMapping("/papers")
    public ResponseEntity<PaperDto.PaperView> create(@Valid @RequestBody PaperDto.PaperReq req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(paperService.create(LoginContext.userId(), req));
    }

    @GetMapping("/papers/{paperId}")
    public PaperDto.PaperView detail(@PathVariable Long paperId) {
        return paperService.detail(LoginContext.userId(), paperId);
    }

    @DeleteMapping("/papers/{paperId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long paperId) {
        paperService.delete(LoginContext.userId(), paperId);
    }

    @PostMapping("/papers/{paperId}/sessions")
    public ResponseEntity<SessionDto.SessionView> startSession(@PathVariable Long paperId) {
        boolean[] created = new boolean[1];
        SessionDto.SessionView view = paperService.startSession(LoginContext.userId(), paperId, created);
        return ResponseEntity.status(created[0] ? HttpStatus.CREATED : HttpStatus.OK).body(view);
    }
}
