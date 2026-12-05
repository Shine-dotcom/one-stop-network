package com.example.one_stop_network.common.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.util.Map;

/**
 * 统一异常出口：BizException 按 code 返回，其余异常记录日志并兜底为 500。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(PasswordChangeRequiredException.class)
    public ResponseEntity<Map<String, Object>> handlePasswordChangeRequired(PasswordChangeRequiredException ex) {
        // 与其它 403 区分：codes 带上 PASSWORD_CHANGE_REQUIRED，前端据此强制跳转改密页。
        return ResponseEntity.status(ex.getCode())
                .body(Map.of("code", ex.getCode(), "message", ex.getMessage(),
                        "codes", java.util.List.of("PASSWORD_CHANGE_REQUIRED")));
    }

    @ExceptionHandler(BizException.class)
    public ResponseEntity<Map<String, Object>> handleBiz(BizException ex) {
        return ResponseEntity.status(ex.getCode())
                .body(Map.of("code", ex.getCode(), "message", ex.getMessage()));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, Object>> handleUploadTooLarge(MaxUploadSizeExceededException ex) {
        return ResponseEntity.status(400)
                .body(Map.of("code", 400, "message", "文件过大，单个文件不能超过 15MB"));
    }

    /** Content-Type 不被接口支持（例如给 JSON 接口发 text/plain）：415，不是 500。 */
    @ExceptionHandler(org.springframework.web.HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Map<String, Object>> handleUnsupportedMediaType(
            org.springframework.web.HttpMediaTypeNotSupportedException ex) {
        return ResponseEntity.status(415)
                .body(Map.of("code", 415, "message", "请求格式不支持，请使用 application/json"));
    }

    /** 参数缺失/类型不匹配/JSON 解析失败属于客户端错误，不应伪装成 500 服务器故障。 */
    @ExceptionHandler({
            org.springframework.web.bind.MissingServletRequestParameterException.class,
            org.springframework.web.bind.MissingPathVariableException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
            org.springframework.http.converter.HttpMessageNotReadableException.class})
    public ResponseEntity<Map<String, Object>> handleBadRequest(Exception ex) {
        log.warn("请求参数不合法: {}", ex.getMessage());
        return ResponseEntity.status(400)
                .body(Map.of("code", 400, "message", "请求参数不合法"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleOther(Exception ex) {
        log.error("未处理异常", ex);
        return ResponseEntity.status(500)
                .body(Map.of("code", 500, "message", "服务器内部错误"));
    }
}
