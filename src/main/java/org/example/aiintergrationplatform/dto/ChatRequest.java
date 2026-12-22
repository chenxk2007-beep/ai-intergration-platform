package org.example.aiintergrationplatform.dto;

import java.util.List;

/**
 * 对话请求体（契约 04-chat.md 1.2 ChatRequest）。
 * messages 必填（非空）；model / stream / temperature / maxTokens 可选。
 */
public record ChatRequest(
        List<ChatMessage> messages,
        String model,
        Boolean stream,
        Double temperature,
        Integer maxTokens
) {
}
