package com.interview.common;

import lombok.extern.slf4j.Slf4j;
import org.apache.catalina.connector.ClientAbortException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiError> onBiz(BizException e) {
        return ResponseEntity.status(e.getStatus()).body(e.getBody());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> onValid(MethodArgumentNotValidException e) {
        String msg = e.getBindingResult().getFieldErrors().isEmpty()
                ? "参数不合法"
                : e.getBindingResult().getFieldErrors().get(0).getField() + ": "
                  + e.getBindingResult().getFieldErrors().get(0).getDefaultMessage();
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiError.of("PARAM_INVALID", msg));
    }

    /** PathVariable/RequestParam 类型不匹配（如 /sessions/abc）→ 400，原先裸 500 */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> onTypeMismatch(MethodArgumentTypeMismatchException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiError.of("PARAM_INVALID", "路径参数类型不正确：" + e.getName()));
    }

    /** 请求体缺失/JSON 格式错 → 400 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> onUnreadable(HttpMessageNotReadableException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiError.of("PARAM_INVALID", "请求体缺失或 JSON 格式不正确"));
    }

    /** 不存在的路径 → 404（静态资源兜底），原先裸 500 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiError> onNoResource(NoResourceFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiError.of("NOT_FOUND", "接口路径不存在：" + e.getResourcePath()));
    }

    /** 方法不支持 → 405 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiError> onMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(ApiError.of("METHOD_NOT_ALLOWED", "该接口不支持 " + e.getMethod() + " 请求"));
    }

    /**
     * 客户端主动断开连接（浏览器刷新/关页、Playwright 关窗）——不是服务端故障。
     *
     * <p>此前它会落到 onOther：① 被记成 ERROR「unexpected error」并刷整屏堆栈；
     * ② 更糟的是静态资源响应已经带了 Content-Type（如 image/png），
     * 再往里写 JSON 错误体会抛二次异常 HttpMessageNotWritableException。
     *
     * <p>连接已断，写什么状态码都无意义，直接静默吞掉。
     */
    @ExceptionHandler(ClientAbortException.class)
    public void onClientAbort(ClientAbortException e) {
        log.debug("client aborted connection: {}", e.getMessage());
    }

    /**
     * 响应体写不进去（如响应头已定为 image/png，却要写 JSON 错误体）。
     * 这时再抛一次只会掩盖原始异常，记 warn 后放弃写体。
     */
    @ExceptionHandler(HttpMessageNotWritableException.class)
    public void onNotWritable(HttpMessageNotWritableException e) {
        log.warn("response body not writable: {}", e.getMessage());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> onOther(Exception e) {
        log.error("unexpected error", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiError.of("INTERNAL_ERROR", "服务器内部错误，请稍后重试"));
    }
}
