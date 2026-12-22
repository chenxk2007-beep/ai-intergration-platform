package org.example.aiintergrationplatform.provider;

import org.example.aiintergrationplatform.config.ChatProperties;
import org.example.aiintergrationplatform.dto.ChatMessage;
import org.example.aiintergrationplatform.dto.ChatRequest;
import org.example.aiintergrationplatform.dto.TokenUsage;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * OpenAI 兼容协议的提供方适配器（DeepSeek / 通义 / 智谱 / Kimi / vLLM 等都用这套协议）。
 *
 * 协议转换层：把网关统一的 ChatRequest 翻译成 /chat/completions 报文，
 * 再把响应/流式 SSE 翻译回 ChatCompletion；业务层不感知厂商差异。
 *
 * 超时分层（内 → 外递增）：
 *   HttpClient.connectTimeout = connectTimeoutMs（TCP 建连）
 *   HttpRequest.timeout       = timeoutMs（单次调用）
 *   chat.route.total-budget-ms（整条降级链总预算，在 ChatService 里控制）
 */
public class OpenAiCompatibleProvider implements ChatProvider {

    private final String name;
    private final List<String> models;
    private final String baseUrl;
    private final String apiKey;
    private final long timeoutMs;
    private final HttpClient httpClient;
    private final ObjectMapper json;

    public OpenAiCompatibleProvider(ChatProperties.ProviderConfig cfg, ObjectMapper json) {
        this.name = cfg.getName();
        this.models = List.copyOf(cfg.getModels());
        this.baseUrl = cfg.getBaseUrl() == null ? "" : cfg.getBaseUrl().replaceAll("/+$", "");
        this.apiKey = cfg.getApiKey();
        this.timeoutMs = cfg.getTimeoutMs();
        this.json = json;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(cfg.getConnectTimeoutMs()))
                .build();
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
        HttpRequest httpReq = buildRequest(model, request, false);
        try {
            HttpResponse<String> resp = httpClient.send(httpReq, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 400) {
                throw toProviderException(resp.statusCode(), resp.body());
            }
            JsonNode root;
            try {
                root = json.readTree(resp.body());
            } catch (Exception e) {
                throw new ProviderException("上游响应解析失败", false);
            }
            String content = root.path("choices").path(0).path("message").path("content").asText("");
            TokenUsage usage = parseUsage(root);
            if (usage.totalTokens() == 0) {
                usage = estimateUsage(request, content);
            }
            return new ChatCompletion(content, usage);
        } catch (HttpTimeoutException e) {
            throw new ProviderException("上游超时（" + timeoutMs + "ms）", true);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderException("上游调用被中断", true);
        } catch (IOException e) {
            throw new ProviderException("上游连接失败：" + e.getMessage(), true);
        }
    }

    @Override
    public ChatCompletion stream(String model, ChatRequest request, Consumer<String> onDelta) {
        HttpRequest httpReq = buildRequest(model, request, true);
        try {
            HttpResponse<InputStream> resp = httpClient.send(httpReq, HttpResponse.BodyHandlers.ofInputStream());
            if (resp.statusCode() >= 400) {
                String body = new String(resp.body().readAllBytes(), StandardCharsets.UTF_8);
                throw toProviderException(resp.statusCode(), body);
            }
            StringBuilder emitted = new StringBuilder();
            AtomicReference<TokenUsage> usageRef = new AtomicReference<>();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(resp.body(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.startsWith("data:")) {
                        continue;               // 忽略注释行 / 心跳行
                    }
                    String data = line.substring(5).trim();
                    if (data.isEmpty()) {
                        continue;
                    }
                    if ("[DONE]".equals(data)) {
                        break;
                    }
                    JsonNode node;
                    try {
                        node = json.readTree(data);
                    } catch (Exception e) {
                        continue;               // 单个坏分片跳过，不中断整条流
                    }
                    JsonNode usageNode = node.get("usage");
                    if (usageNode != null && !usageNode.isNull()) {
                        usageRef.set(parseUsage(node));
                    }
                    JsonNode delta = node.path("choices").path(0).path("delta").path("content");
                    if (!delta.isMissingNode() && !delta.isNull()) {
                        String text = delta.asText("");
                        if (!text.isEmpty()) {
                            onDelta.accept(text);   // 客户端断开会抛 ClientAbortException，向上冒泡
                            emitted.append(text);
                        }
                    }
                }
            }
            TokenUsage usage = usageRef.get();
            if (usage == null || usage.totalTokens() == 0) {
                usage = estimateUsage(request, emitted.toString());
            }
            return new ChatCompletion(emitted.toString(), usage);
        } catch (ClientAbortException e) {
            throw e;
        } catch (HttpTimeoutException e) {
            throw new ProviderException("上游超时（" + timeoutMs + "ms）", true);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderException("上游调用被中断", true);
        } catch (IOException e) {
            throw new ProviderException("上游连接失败：" + e.getMessage(), true);
        }
    }

    private HttpRequest buildRequest(String model, ChatRequest request, boolean stream) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);

        List<Map<String, String>> msgs = new ArrayList<>();
        if (request.messages() != null) {
            for (ChatMessage m : request.messages()) {
                Map<String, String> mm = new LinkedHashMap<>();
                mm.put("role", m.role());
                mm.put("content", m.content());
                msgs.add(mm);
            }
        }
        body.put("messages", msgs);
        if (request.temperature() != null) {
            body.put("temperature", request.temperature());
        }
        if (request.maxTokens() != null) {
            body.put("max_tokens", request.maxTokens());
        }
        body.put("stream", stream);

        String payload;
        try {
            payload = json.writeValueAsString(body);
        } catch (Exception e) {
            throw new ProviderException("构造上游请求失败", false);
        }
        return HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/chat/completions"))
                .timeout(Duration.ofMillis(timeoutMs))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .header("Accept", stream ? "text/event-stream" : "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                .build();
    }

    /** 错误分类：429 / 408 / 5xx = 可重试（换一家可能好）；其它 4xx = 不可重试（参数/密钥问题） */
    private ProviderException toProviderException(int status, String body) {
        boolean retryable = status == 429 || status == 408 || status >= 500;
        String snippet = body == null ? "" : (body.length() > 200 ? body.substring(0, 200) : body);
        return new ProviderException("上游返回 HTTP " + status + "：" + snippet, retryable);
    }

    private TokenUsage parseUsage(JsonNode root) {
        JsonNode u = root.path("usage");
        int p = u.path("prompt_tokens").asInt(0);
        int c = u.path("completion_tokens").asInt(0);
        int t = u.path("total_tokens").asInt(p + c);
        return new TokenUsage(p, c, t);
    }

    private TokenUsage estimateUsage(ChatRequest request, String completion) {
        StringBuilder sb = new StringBuilder();
        if (request.messages() != null) {
            for (ChatMessage m : request.messages()) {
                if (m != null && m.content() != null) {
                    sb.append(m.content());
                }
            }
        }
        int p = ChatUtils.estimateTokens(sb.toString());
        int c = ChatUtils.estimateTokens(completion);
        return new TokenUsage(p, c, p + c);
    }
}
