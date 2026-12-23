package org.example.aiintergrationplatform.ratelimit;

import org.example.aiintergrationplatform.config.ChatProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 每日预算硬上限（按密钥、按 UTC 自然日）：
 *   Redis key = budget:key:{apiKeyId}:{yyyyMMdd}
 *   - 每次调用前 hasBudget()：今日已用 >= 每日预算 → 拒绝（402 今日预算已用完）
 *   - 每次调用记账 addUsage()：INCRBY token；TTL 设到次日 UTC 之后 1 小时（自动翻篇）
 *   - Redis 异常 fail-open（放行 + 记 warn）
 *
 * 与「总额度 quotaTokens」的区别：总额度是整个生命周期的，每日预算是按天重置的硬上限。
 */
@Component
public class DailyBudgetService {

    private static final Logger log = LoggerFactory.getLogger(DailyBudgetService.class);
    private static final DateTimeFormatter DAY_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final StringRedisTemplate redis;
    private final ChatProperties chatProperties;

    public DailyBudgetService(StringRedisTemplate redis, ChatProperties chatProperties) {
        this.redis = redis;
        this.chatProperties = chatProperties;
    }

    private String key(Long apiKeyId) {
        String day = LocalDate.now(ZoneOffset.UTC).format(DAY_FMT);
        return "budget:key:" + apiKeyId + ":" + day;
    }

    /** 今日预算是否还有剩余（>= 上限 → false） */
    public boolean hasBudget(Long apiKeyId) {
        try {
            String v = redis.opsForValue().get(key(apiKeyId));
            long used = v == null ? 0L : Long.parseLong(v);
            return used < chatProperties.getDailyBudgetTokens();
        } catch (Exception e) {
            log.warn("每日预算 Redis 异常，fail-open 放行：{}", e.getMessage());
            return true;
        }
    }

    /** 记账：累加今日已用 token，并设置到次日 UTC 后 1 小时过期的 TTL */
    public void addUsage(Long apiKeyId, long tokens) {
        if (tokens <= 0) {
            return;
        }
        try {
            String k = key(apiKeyId);
            redis.opsForValue().increment(k, tokens);
            long ttl = secondsUntilEndOfUtcDay() + 3600;
            redis.expire(k, Duration.ofSeconds(ttl));
        } catch (Exception e) {
            log.warn("每日预算 Redis 异常：{}", e.getMessage());
        }
    }

    private long secondsUntilEndOfUtcDay() {
        Instant now = Instant.now();
        Instant tomorrow = LocalDate.now(ZoneOffset.UTC).plusDays(1)
                .atStartOfDay(ZoneOffset.UTC).toInstant();
        return Math.max(60, Duration.between(now, tomorrow).getSeconds());
    }

    // ===================== 验收演示辅助（管理员接口调用） =====================

    /**
     * 验收演示：把某密钥「今日预算」直接标记为已用满（等价于当天已经消耗了达到上限的 token）。
     * 之后该密钥再调用 /chat → hasBudget() 返回 false → 402「今日预算已用完」；
     * 演示结束用 reset() 清掉即可恢复正常。
     */
    public Map<String, Object> fillToLimit(Long apiKeyId) {
        long limit = chatProperties.getDailyBudgetTokens();
        String k = key(apiKeyId);
        long ttl = secondsUntilEndOfUtcDay() + 3600;
        redis.opsForValue().set(k, String.valueOf(limit), Duration.ofSeconds(ttl));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("apiKeyId", apiKeyId);
        out.put("redisKey", k);
        out.put("used", limit);
        out.put("limit", limit);
        out.put("ttlSeconds", ttl);
        return out;
    }

    /** 验收演示：清掉某密钥今日预算计数（恢复正常） */
    public Map<String, Object> reset(Long apiKeyId) {
        String k = key(apiKeyId);
        Boolean deleted = redis.delete(k);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("apiKeyId", apiKeyId);
        out.put("redisKey", k);
        out.put("deleted", Boolean.TRUE.equals(deleted));
        return out;
    }
}
