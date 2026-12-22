package org.example.aiintergrationplatform.provider;

import org.example.aiintergrationplatform.config.ChatProperties;
import org.example.aiintergrationplatform.dto.ModelOption;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 提供方注册表：启动时按配置实例化所有启用的提供方（priority 升序 = 主备顺序）。
 *   type=mock              → MockChatProvider
 *   type=openai-compatible → OpenAiCompatibleProvider（没配 api-key 的自动跳过）
 */
@Component
public class ChatProviderRegistry {

    private static final Logger log = LoggerFactory.getLogger(ChatProviderRegistry.class);

    private final List<ChatProvider> providers;

    public ChatProviderRegistry(ChatProperties props, ObjectMapper json) {
        List<ChatProperties.ProviderConfig> cfgs = new ArrayList<>(props.getProviders());
        cfgs.sort(Comparator.comparingInt(ChatProperties.ProviderConfig::getPriority));

        List<ChatProvider> list = new ArrayList<>();
        for (ChatProperties.ProviderConfig cfg : cfgs) {
            if (!cfg.isEnabled()) {
                continue;
            }
            String type = cfg.getType() == null ? "mock" : cfg.getType().toLowerCase();
            switch (type) {
                case "mock" -> list.add(new MockChatProvider(cfg));
                case "openai-compatible" -> {
                    if (cfg.getApiKey() == null || cfg.getApiKey().isBlank()) {
                        log.warn("提供方 [{}] 未配置 api-key，已跳过（配置 LLM_API_KEY 后重启启用）", cfg.getName());
                        continue;
                    }
                    if (cfg.getBaseUrl() == null || cfg.getBaseUrl().isBlank()) {
                        log.warn("提供方 [{}] 未配置 base-url，已跳过", cfg.getName());
                        continue;
                    }
                    list.add(new OpenAiCompatibleProvider(cfg, json));
                }
                case "spring-ai" -> {
                    if (cfg.getApiKey() == null || cfg.getApiKey().isBlank()) {
                        log.warn("提供方 [{}] 未配置 api-key，已跳过（配置 LLM_API_KEY 后重启启用）", cfg.getName());
                        continue;
                    }
                    if (cfg.getBaseUrl() == null || cfg.getBaseUrl().isBlank()) {
                        log.warn("提供方 [{}] 未配置 base-url，已跳过", cfg.getName());
                        continue;
                    }
                    list.add(new SpringAiChatProvider(cfg));
                }
                default -> log.warn("提供方 [{}] 未知类型 {}，已跳过", cfg.getName(), type);
            }
        }
        if (list.isEmpty()) {
            throw new IllegalStateException("没有可用的模型提供方，请检查 chat.providers 配置");
        }
        this.providers = List.copyOf(list);
        log.info("已注册 {} 个模型提供方（按优先级）：{}", providers.size(),
                providers.stream().map(ChatProvider::name).toList());
    }

    public List<ChatProvider> all() {
        return providers;
    }

    /** /api/v1/models 的数据：把各提供方的 models 摊平成 {name, provider} */
    public List<ModelOption> listModels() {
        List<ModelOption> out = new ArrayList<>();
        for (ChatProvider p : providers) {
            for (String m : p.models()) {
                out.add(new ModelOption(m, p.name()));
            }
        }
        return out;
    }

    /** 是否是已知模型（mock-fail / mock-fail-all 是测试用的特殊模型名） */
    public boolean isKnownModel(String model) {
        if (model == null) {
            return false;
        }
        if ("mock-fail".equals(model) || "mock-fail-all".equals(model)) {
            return true;
        }
        for (ChatProvider p : providers) {
            if (p.models().contains(model)) {
                return true;
            }
        }
        return false;
    }
}
