package org.example.aiintergrationplatform.common;

/**
 * 业务异常：携带一个业务码（与 HTTP 状态码同值），由 GlobalExceptionHandler 统一翻译成 HTTP 响应。
 *
 * 抛异常的地方只关心“出了什么事、提示什么”，不用操心 HTTP 包装。
 */
public class BizException extends RuntimeException {

    private final int code;

    public BizException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }

    /** 参数错误（400） */
    public static BizException badRequest(String message) {
        return new BizException(400, message);
    }

    /** 资源不存在（404） */
    public static BizException notFound(String message) {
        return new BizException(404, message);
    }

    /** 未认证（401） */
    public static BizException unauthorized(String message) {
        return new BizException(401, message);
    }

    /** 额度不足（402） */
    public static BizException quotaExceeded(String message) {
        return new BizException(402, message);
    }

    /** 被限流（429） */
    public static BizException rateLimited(String message) {
        return new BizException(429, message);
    }

    /** 状态冲突（409）：参数没错，但当前状态不允许这个操作 */
    public static BizException conflict(String message) {
        return new BizException(409, message);
    }

    /** 服务不可用（503）：如所有模型提供方都调用失败 */
    public static BizException serviceUnavailable(String message) {
        return new BizException(503, message);
    }
}
