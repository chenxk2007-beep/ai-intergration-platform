package org.example.aiintergrationplatform.dto;

/**
 * 普通对话响应体（契约 04-chat.md 1.4 ChatResponse）。
 */
public record ChatResponse(
        String requestId,
        String content,
        String model,
        String provider,
        TokenUsage usage,
        boolean fallbackUsed,
        int attemptCount,
        long latencyMs
) {
}
