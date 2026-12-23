package com.interview.paper;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 收藏夹与自建套卷视图与请求（V11） */
public class PaperDto {

    @Data
    public static class FavoriteReq {
        @NotNull private Long questionId;
        @Size(max = 300) private String note;
    }

    @Data
    public static class FavoriteView {
        private Long id;
        private Long questionId;
        private String note;
        private Long positionId;
        private String positionName;
        private String category;
        private String difficulty;
        private String stem;
        private LocalDateTime createdAt;
    }

    @Data
    public static class PaperReq {
        @NotBlank @Size(max = 80) private String title;
        @NotNull private Long positionId;
        @Size(max = 300) private String description;
        @NotEmpty @Size(max = 20) private List<Long> questionIds;
    }

    @Data
    public static class PaperView {
        private Long id;
        private String title;
        private Long positionId;
        private String positionName;
        private String description;
        private Integer questionCount;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
        private List<PaperItemView> items;
    }

    @Data
    public static class PaperItemView {
        private Long questionId;
        private String stem;
        private String category;
        private String difficulty;
        private Integer sortOrder;
    }
}
