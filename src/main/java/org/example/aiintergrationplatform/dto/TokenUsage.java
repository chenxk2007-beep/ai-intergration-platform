package org.example.aiintergrationplatform.dto;

/**
 * 用量（契约 04-chat.md 1.3）。
 */
public record TokenUsage(int promptTokens, int completionTokens, int totalTokens) {
}
