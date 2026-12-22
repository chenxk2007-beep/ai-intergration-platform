package org.example.aiintergrationplatform.provider;

import org.example.aiintergrationplatform.dto.TokenUsage;

/**
 * 提供方一次调用的结果：正文 + 用量。
 */
public record ChatCompletion(String content, TokenUsage usage) {
}
