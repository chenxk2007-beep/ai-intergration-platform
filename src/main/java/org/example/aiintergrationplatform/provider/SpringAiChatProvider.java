package org.example.aiintergrationplatform.provider;

import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import org.example.aiintergrationplatform.config.ChatProperties;
import org.example.aiintergrationplatform.dto.ChatRequest;
import org.example.aiintergrationplatform.dto.TokenUsage;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;

import java.util.List;
import java.util.function.Consumer;

/**
 * Spring AI 适配器（type=spring-ai）：
 *   基于 Spring AI 2.x 的 OpenAiChatModel + ChatClient 调 OpenAI 兼容厂商。
 *   和 OpenAiCompatibleProvider 的区别：这里走 Spring AI 的抽象（ChatClient），
 *   用来展示“掌握 Spring AI”的落地 —— 与手写 HttpClient 适配器二选一即可（都在 ChatProvider 统一接口下）。
 *
 * 默认配置里 enabled=false，设置 SPRING_AI_PROVIDER_ENABLED=true + LLM_API_KEY 后启用。
 */
public class SpringAiChatProvider implements ChatProvider {

    private final String name;
    private final List<String> models;
    private final ChatClient chatClient;

    public SpringAiChatProvider(ChatProperties.ProviderConfig cfg) {
        this.name = cfg.getName();
        this.models = List.copyOf(cfg.getModels());

        OpenAIClient openAiClient = OpenAIOkHttpClient.builder()
                .apiKey(cfg.getApiKey())
                .baseUrl(cfg.getBaseUrl())
                .build();

        // 用 Builder 逐项设置（避免链式调用返回父类 Builder 的类型问题）
        OpenAiChatOptions.Builder ob = OpenAiChatOptions.builder();
        ob.model(models.isEmpty() ? "deepseek-chat" : models.get(0));
        // Spring AI 2.x：OpenAiChatModel 还会用 options 里的 apiKey/baseUrl 建异步客户端，必须一并设置
        ob.apiKey(cfg.getApiKey());
        ob.baseUrl(cfg.getBaseUrl());
        OpenAiChatOptions options = ob.build();

        OpenAiChatModel chatModel = OpenAiChatModel.builder()
                .openAiClient(openAiClient)
                .options(options)
                .build();

        this.chatClient = ChatClient.create(chatModel);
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
        String user = ChatUtils.lastUserContent(request);
        try {
            String content = chatClient.prompt().user(user).call().content();
            if (content == null) {
                content = "";
            }
            int p = ChatUtils.estimateTokens(user);
            int c = ChatUtils.estimateTokens(content);
            return new ChatCompletion(content, new TokenUsage(p, c, p + c));
        } catch (ClientAbortException e) {
            throw e;
        } catch (Exception e) {
            throw new ProviderException("Spring AI 调用失败：" + e.getMessage(), true);
        }
    }

    @Override
    public ChatCompletion stream(String model, ChatRequest request, Consumer<String> onDelta) {
        String user = ChatUtils.lastUserContent(request);
        StringBuilder emitted = new StringBuilder();
        try {
            chatClient.prompt().user(user).stream().content()
                    .toIterable()
                    .forEach(chunk -> {
                        if (chunk != null && !chunk.isEmpty()) {
                            onDelta.accept(chunk);
                            emitted.append(chunk);
                        }
                    });
            int p = ChatUtils.estimateTokens(user);
            int c = ChatUtils.estimateTokens(emitted.toString());
            return new ChatCompletion(emitted.toString(), new TokenUsage(p, c, p + c));
        } catch (ClientAbortException e) {
            throw e;
        } catch (Exception e) {
            throw new ProviderException("Spring AI 流式调用失败：" + e.getMessage(), true);
        }
    }
}
