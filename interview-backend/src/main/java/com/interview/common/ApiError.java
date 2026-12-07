package com.interview.common;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 统一错误体（openapi.yaml #/components/schemas/Error）。
 * details 定位到「哪道题、哪一轮」，延续项目一「拒绝必须具体到行」纪律。
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ApiError {
    private String code;
    private String message;
    private List<Detail> details;

    public static ApiError of(String code, String message) {
        return new ApiError(code, message, null);
    }

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class Detail {
        private Integer questionIndex;  // 第几题（1 起）
        private Integer followUpIndex;  // 第几轮追问（0=主问）
        private String field;
        private String reason;
    }
}
