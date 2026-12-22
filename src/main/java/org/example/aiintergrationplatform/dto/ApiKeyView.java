package org.example.aiintergrationplatform.dto;

import org.example.aiintergrationplatform.entity.ApiKey;

import java.time.Instant;
import java.time.ZoneOffset;

/**
 * 密钥对外视图（对应契约 01-keys.md 第 1 节 ApiKeyView）。
 *
 * 为什么不直接返回实体 ApiKey？
 *   1. 实体是"数据库的样子"，对外要的是"契约定的样子"（比如这里要算 remainingTokens / usageRatio）；
 *   2. 实体里的 updatedAt 不对外暴露；
 *   3. 以后加内部字段（如 last_used_at）不会误伤接口。
 */
public record ApiKeyView(
        Long id,
        String keyValue,
        String displayName,
        boolean enabled,
        long quotaTokens,
        long usedTokens,
        long remainingTokens,
        double usageRatio,
        Instant createdAt
) {

    public static ApiKeyView from(ApiKey key) {
        long quota = key.getQuotaTokens() == null ? 0L : key.getQuotaTokens();
        long used = key.getUsedTokens() == null ? 0L : key.getUsedTokens();

        // 剩余额度 = max(0, quota - used)
        long remaining = Math.max(0L, quota - used);

        // 使用率 0~1：quota <= 0 时按 1.0（已用完）；否则 min(1, used / quota)
        double ratio = quota <= 0 ? 1.0 : Math.min(1.0, (double) used / quota);

        // 库里存的是 UTC 时间（LocalDateTime），转成带 Z 的 Instant（ISO-8601 UTC）
        Instant createdAt = key.getCreatedAt() == null
                ? null
                : key.getCreatedAt().toInstant(ZoneOffset.UTC);

        return new ApiKeyView(
                key.getId(),
                key.getKeyValue(),
                key.getDisplayName(),
                Boolean.TRUE.equals(key.getEnabled()),
                quota,
                used,
                remaining,
                ratio,
                createdAt
        );
    }
}
