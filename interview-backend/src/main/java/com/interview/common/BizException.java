package com.interview.common;

import lombok.Getter;
import org.springframework.http.HttpStatus;

import java.util.List;

/** 业务异常：携带 HTTP 状态与机器可读错误码（openapi.yaml 各接口 4xx/5xx 语义的唯一来源） */
@Getter
public class BizException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final transient ApiError body;

    public BizException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
        this.body = ApiError.of(code, message);
    }

    public BizException(HttpStatus status, String code, String message, List<ApiError.Detail> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.body = new ApiError(code, message, details);
    }

    // 常用快捷构造
    public static BizException unauthorized(String msg) { return new BizException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", msg); }
    public static BizException forbidden(String msg)   { return new BizException(HttpStatus.FORBIDDEN, "FORBIDDEN", msg); }
    public static BizException notFound(String msg)    { return new BizException(HttpStatus.NOT_FOUND, "NOT_FOUND", msg); }
    public static BizException conflict(String code, String msg) { return new BizException(HttpStatus.CONFLICT, code, msg); }
    public static BizException badRequest(String msg)  { return new BizException(HttpStatus.BAD_REQUEST, "PARAM_INVALID", msg); }
    public static BizException badRequest(String code, String msg) { return new BizException(HttpStatus.BAD_REQUEST, code, msg); }
    public static BizException aiUnavailable(String msg) { return new BizException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", msg); }
}
