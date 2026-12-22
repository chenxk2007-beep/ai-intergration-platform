package org.example.aiintergrationplatform.provider;

import org.example.aiintergrationplatform.config.ChatProperties;
import org.example.aiintergrationplatform.dto.ChatRequest;
import org.example.aiintergrationplatform.dto.TokenUsage;

import java.util.List;
import java.util.function.Consumer;

/**
 * Mock 模型提供方（不需要网络/密钥）。
 * 约定：model=mock-fail 时抛可重试的 ProviderException（用来演示降级链 / 熔断）。
 */
public class MockChatProvider implements ChatProvider {

    private final String name;
    private final List<String> models;

    public MockChatProvider(ChatProperties.ProviderConfig cfg) {
        this.name = cfg.getName();
        this.models = List.copyOf(cfg.getModels());
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public List<String> models() {
        return models;
    }

    @Override
    public ChatCompletion complete(String model, ChatRequest request) {
        if ("mock-fail".equals(model)) {
            throw new ProviderException("模拟上游失败（mock-fail）", true);
        }
        String user = ChatUtils.lastUserContent(request);
        String reply = ChatUtils.mockReply(model, user);
        int p = ChatUtils.estimateTokens(user);
        int c = ChatUtils.estimateTokens(reply);
        return new ChatCompletion(reply, new TokenUsage(p, c, p + c));
    }

    @Override
    public ChatCompletion stream(String model, ChatRequest request, Consumer<String> onDelta) {
        if ("mock-fail".equals(model)) {
            throw new ProviderException("模拟上游失败（mock-fail）", true);
        }
        String user = ChatUtils.lastUserContent(request);
        String reply = ChatUtils.mockReply(model, user);
        StringBuilder emitted = new StringBuilder();
        for (int i = 0; i < reply.length(); i += 2) {
            String chunk = reply.substring(i, Math.min(i + 2, reply.length()));
            onDelta.accept(chunk);
            emitted.append(chunk);
            try {
                Thread.sleep(60);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        int p = ChatUtils.estimateTokens(user);
        int c = ChatUtils.estimateTokens(emitted.toString());
        return new ChatCompletion(emitted.toString(), new TokenUsage(p, c, p + c));
    }
}
