package org.example.aiintergrationplatform.route;

import org.example.aiintergrationplatform.config.ChatProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 熔断器（Redis 共享，多实例一致；Redis 异常时 fail-open 放行）。
 *
 * 三态：
 *   CLOSED（正常）：放行；连续失败达到 failureThreshold → OPEN（拉黑 cooldownSeconds 秒）
 *   OPEN（熔断中）：直接拒绝，不再打坏掉的提供方（快速失败）
 *   冷却到期后的半开态（tripped 存在、open 已过期）：只放 1 个探测（SETNX probe 锁），
 *        探测成功 → CLOSED（清空所有 key）；探测失败 → 重新 OPEN（重新计冷却）
 */
@Component
public class ProviderCircuitBreaker {

    private static final Logger log = LoggerFactory.getLogger(ProviderCircuitBreaker.class);

    private final StringRedisTemplate redis;
    private final ChatProperties props;

    public ProviderCircuitBreaker(StringRedisTemplate redis, ChatProperties props) {
        this.redis = redis;
        this.props = props;
    }

    private String failures(String p) {
        return "circuit:" + p + ":failures";
    }

    private String open(String p) {
        return "circuit:" + p + ":open";
    }

    private String tripped(String p) {
        return "circuit:" + p + ":tripped";
    }

    private String probe(String p) {
        return "circuit:" + p + ":probe";
    }

    /** 是否允许请求打这个提供方（OPEN → 拒绝；半开 → 只放一个探测） */
    public boolean allow(String provider) {
        try {
            if (Boolean.TRUE.equals(redis.hasKey(open(provider)))) {
                return false;
            }
            if (Boolean.TRUE.equals(redis.hasKey(tripped(provider)))) {
                // 半开态：只放一个探测请求
                Boolean got = redis.opsForValue().setIfAbsent(probe(provider), "1", Duration.ofSeconds(5));
                return Boolean.TRUE.equals(got);
            }
            return true;
        } catch (Exception e) {
            log.warn("熔断器 Redis 异常，fail-open 放行：{}", e.getMessage());
            return true;
        }
    }

    /** 成功：清空失败计数 / 熔断标记（→ CLOSED） */
    public void onSuccess(String provider) {
        try {
            redis.delete(List.of(failures(provider), open(provider), tripped(provider), probe(provider)));
        } catch (Exception e) {
            log.warn("熔断器 Redis 异常：{}", e.getMessage());
        }
    }

    /** 失败：计数；到阈值 → OPEN；半开探测失败 → 重新 OPEN */
    public void onFailure(String provider) {
        int threshold = Math.max(1, props.getRoute().getFailureThreshold());
        long cooldown = Math.max(1, props.getRoute().getCooldownSeconds());
        try {
            if (Boolean.TRUE.equals(redis.hasKey(tripped(provider)))) {
                // 半开探测失败（或已打开）：重新拉黑一个冷却期
                redis.opsForValue().set(open(provider), "1", Duration.ofSeconds(cooldown));
                redis.expire(tripped(provider), Duration.ofSeconds(cooldown * 10));
                redis.delete(probe(provider));
                log.warn("提供方 [{}] 半开探测失败，重新熔断 {} 秒", provider, cooldown);
                return;
            }
            Long count = redis.opsForValue().increment(failures(provider));
            if (count != null && count >= threshold) {
                redis.opsForValue().set(open(provider), "1", Duration.ofSeconds(cooldown));
                redis.opsForValue().set(tripped(provider), "1", Duration.ofSeconds(cooldown * 10));
                redis.delete(failures(provider));
                log.warn("提供方 [{}] 连续失败 {} 次，熔断 {} 秒", provider, count, cooldown);
            }
        } catch (Exception e) {
            log.warn("熔断器 Redis 异常：{}", e.getMessage());
        }
    }

    /** 查询当前熔断状态（验收演示 / 自检用）：CLOSED / OPEN / HALF_OPEN + 连续失败次数 + 剩余冷却秒数 */
    public Map<String, Object> status(String provider) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("provider", provider);
        out.put("failureThreshold", props.getRoute().getFailureThreshold());
        out.put("cooldownSeconds", props.getRoute().getCooldownSeconds());
        try {
            boolean open = Boolean.TRUE.equals(redis.hasKey(open(provider)));
            boolean tripped = Boolean.TRUE.equals(redis.hasKey(tripped(provider)));
            String f = redis.opsForValue().get(failures(provider));
            int failures = f == null ? 0 : Integer.parseInt(f);
            long remaining = 0;
            if (open) {
                Long ttl = redis.getExpire(open(provider));
                remaining = ttl == null || ttl < 0 ? 0 : ttl;
            }
            out.put("state", open ? "OPEN" : (tripped ? "HALF_OPEN" : "CLOSED"));
            out.put("failures", failures);
            out.put("openRemainingSeconds", remaining);
        } catch (Exception e) {
            log.warn("熔断器状态查询 Redis 异常：{}", e.getMessage());
            out.put("state", "UNKNOWN");
            out.put("failures", 0);
            out.put("openRemainingSeconds", 0);
            out.put("error", "Redis 不可用");
        }
        return out;
    }

    /** 清空某个提供方的熔断状态（验收演示后一键恢复，回到 CLOSED） */
    public void reset(String provider) {
        try {
            redis.delete(List.of(failures(provider), open(provider), tripped(provider), probe(provider)));
        } catch (Exception e) {
            log.warn("熔断器重置 Redis 异常：{}", e.getMessage());
        }
    }
}
