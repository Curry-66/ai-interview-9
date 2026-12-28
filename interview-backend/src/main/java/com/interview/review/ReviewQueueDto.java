package com.interview.review;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 错题复习队列视图与请求（V10） */
public class ReviewQueueDto {

    @Data
    public static class ReviewItemView {
        private Long id;
        private Long questionId;
        private Long positionId;
        private String category;
        private String stemSnapshot;
        private Long sourceSessionId;
        private BigDecimal lastScore;
        private LocalDateTime dueAt;
        private Integer intervalDays;
        private BigDecimal easeFactor;
        private Integer reviewCount;
        private String status;
        private Boolean due;
        private LocalDateTime updatedAt;
        private String competencyCode;
        private String competencyName;
        /** P2：同能力存在不同变式组的陌生题时为 true，到期应优先推送变式复答 */
        private Boolean variantAvailable;
        private Integer variantCount;
    }

    @Data
    public static class ImportResult {
        private Integer imported;
        private Integer skipped;
        private Integer totalWeak;
    }

    @Data
    public static class DeferReq {
        private Integer days;
    }
}
