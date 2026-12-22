package org.example.aiintergrationplatform.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 调试台配置（application.yaml 的 chat.*）：
 *   chat.providers : 模型提供方列表（priority 升序 = 主备顺序）
 *   chat.route     : 降级链 / 熔断 / 总预算
 */
@Component
@ConfigurationProperties(prefix = "chat")
@Data
public class ChatProperties {

    private List<ProviderConfig> providers = new ArrayList<>();
    private RouteConfig route = new RouteConfig();
    /** 每个密钥的每日预算硬上限（token，按 UTC 自然日重置） */
    private long dailyBudgetTokens = 100000;

    @Data
    public static class ProviderConfig {
        private String name;
        /** mock | openai-compatible */
        private String type = "mock";
        private String baseUrl;
        private String apiKey;
        private List<String> models = new ArrayList<>();
        /** 越小越优先（主备顺序） */
        private int priority = 100;
        private boolean enabled = true;
        /** 超时分层-内层：TCP 建连超时（毫秒） */
        private long connectTimeoutMs = 3000;
        /** 超时分层-中层：单次调用超时（毫秒） */
        private long timeoutMs = 30000;
    }

    @Data
    public static class RouteConfig {
        /** 一条降级链最多尝试几家提供方 */
        private int maxAttempts = 3;
        /** 连续失败几次触发熔断 */
        private int failureThreshold = 3;
        /** 熔断冷却秒数（到期后半开） */
        private int cooldownSeconds = 30;
        /** 超时分层-外层：整条降级链的总预算（毫秒） */
        private long totalBudgetMs = 60000;
    }
}
