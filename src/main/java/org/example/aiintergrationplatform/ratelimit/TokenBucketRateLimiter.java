package org.example.aiintergrationplatform.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 分布式令牌桶限流（Redis + Lua，按密钥分桶）。
 *
 * 每个 apiKey 一个桶（key = ratelimit:key:{apiKeyId}）：
 *   capacity            桶容量（允许的突发上限）
 *   refillPerSecond     每秒补充令牌数
 * 每次请求消耗 1 个令牌；拿不到 → 调用方返回 429。
 *
 * Redis 挂了：fail-open（放行 + 记 warn）——保护机制不能反过来把业务打挂。
 */
@Component
public class TokenBucketRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(TokenBucketRateLimiter.class);
    private static final String KEY_PREFIX = "ratelimit:key:";

    private final StringRedisTemplate redis;
    private final DefaultRedisScript<Long> script;

    @Value("${ratelimit.enabled:true}")
    private boolean enabled;

    @Value("${ratelimit.capacity:20}")
    private long capacity;

    @Value("${ratelimit.refill-per-second:5}")
    private double refillPerSecond;

    public TokenBucketRateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
        this.script = new DefaultRedisScript<>();
        this.script.setLocation(new ClassPathResource("lua/token_bucket.lua"));
        this.script.setResultType(Long.class);
    }

    /**
     * 尝试为这个密钥取 1 个令牌。
     * @return true = 放行；false = 被限流（调用方抛 429）
     */
    public boolean tryAcquire(Long apiKeyId) {
        if (!enabled) {
            return true;
        }
        String key = KEY_PREFIX + apiKeyId;
        try {
            Long allowed = redis.execute(
                    script,
                    List.of(key),
                    String.valueOf(capacity),
                    String.valueOf(refillPerSecond),
                    String.valueOf(System.currentTimeMillis()),
                    "1"
            );
            return allowed != null && allowed == 1L;
        } catch (Exception e) {
            // Redis 异常 → fail-open
            log.warn("限流 Redis 异常，fail-open 放行：{}", e.getMessage());
            return true;
        }
    }
}
