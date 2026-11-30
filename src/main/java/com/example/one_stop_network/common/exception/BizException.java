package com.example.one_stop_network.common.exception;

/**
 * 业务异常：携带 HTTP 状态码与用户可读信息，
 * 由 GlobalExceptionHandler 统一转换为响应体。
 */
public class BizException extends RuntimeException {

    private final int code;

    public BizException(int code, String message) {
        super(message);
        this.code = code;
    }

    public static BizException notFound(String what) {
        return new BizException(404, what + "不存在");
    }

    public static BizException forbidden(String what) {
        return new BizException(403, what);
    }

    public static BizException badRequest(String what) {
        return new BizException(400, what);
    }

    public static BizException unauthorized(String what) {
        return new BizException(401, what);
    }

    /** 资源当前状态不允许该操作，例如水印尚未生成时预览材料。 */
    public static BizException conflict(String what) {
        return new BizException(409, what);
    }

    public int getCode() {
        return code;
    }
}
