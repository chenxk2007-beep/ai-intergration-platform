package org.example.aiintergrationplatform.common;

/**
 * 统一响应外壳（对应契约 00-common.md 第 2 节）。
 *
 * <pre>
 * code = 0      成功，读 data
 * code != 0     失败，读 message
 * </pre>
 */
public record ApiResponse<T>(int code, String message, T data) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(0, "ok", data);
    }

    public static <T> ApiResponse<T> fail(int code, String message) {
        return new ApiResponse<>(code, message, null);
    }
}
