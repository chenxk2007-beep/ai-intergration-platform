package org.example.aiintergrationplatform.dto;

import org.example.aiintergrationplatform.entity.UsageLog;

import java.time.Instant;
import java.time.ZoneOffset;

/**
 * 调用日志对外视图（对应契约 02-logs.md 第 1 节 UsageLogView）。
 */
public record UsageLogView(
        Long id,
        String requestId,
        Long apiKeyId,
        String providerName,
        String model,
        int promptTokens,
        int completionTokens,
        int totalTokens,
        long latencyMs,
        boolean success,
        boolean fallbackUsed,
        String errorMessage,
        Instant createdAt
) {

    public static UsageLogView from(UsageLog log) {
        return new UsageLogView(
                log.getId(),
                log.getRequestId(),
                log.getApiKeyId(),
                log.getProviderName(),
                log.getModel(),
                log.getPromptTokens() == null ? 0 : log.getPromptTokens(),
                log.getCompletionTokens() == null ? 0 : log.getCompletionTokens(),
                log.getTotalTokens() == null ? 0 : log.getTotalTokens(),
                log.getLatencyMs() == null ? 0L : log.getLatencyMs(),
                Boolean.TRUE.equals(log.getSuccess()),
                Boolean.TRUE.equals(log.getFallbackUsed()),
                log.getErrorMessage(),
                log.getCreatedAt() == null ? null : log.getCreatedAt().toInstant(ZoneOffset.UTC)
        );
    }
}
