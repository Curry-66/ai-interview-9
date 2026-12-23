package com.interview.jd;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** JD 匹配定制组卷视图与请求（V12） */
public class JdDto {

    @Data
    public static class JdUpsertReq {
        @NotBlank @Size(min = 10, max = 10000)
        private String jdText;
    }

    @Data
    public static class KeywordView {
        private String keyword;
        private BigDecimal weight;
    }

    @Data
    public static class JdView {
        private Long positionId;
        private String positionName;
        private Boolean hasJd;
        private String summary;
        private String jdText;
        private List<KeywordView> keywords;
        private LocalDateTime updatedAt;
    }

    @Data
    public static class MatchQuestionView {
        private Long questionId;
        private String stem;
        private String category;
        private String difficulty;
        private Double score;
        private List<String> hits;
    }

    @Data
    public static class MatchPreviewView {
        private Long positionId;
        private String positionName;
        private List<KeywordView> keywords;
        private List<MatchQuestionView> questions;
    }
}
