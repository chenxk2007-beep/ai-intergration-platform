package org.example.aiintergrationplatform.service;

import org.example.aiintergrationplatform.common.BizException;
import org.example.aiintergrationplatform.config.ChatProperties;
import org.example.aiintergrationplatform.dto.ChatMessage;
import org.example.aiintergrationplatform.dto.ChatRequest;
import org.example.aiintergrationplatform.dto.ChatResponse;
import org.example.aiintergrationplatform.dto.ModelOption;
import org.example.aiintergrationplatform.dto.TokenUsage;
import org.example.aiintergrationplatform.entity.ApiKey;
import org.example.aiintergrationplatform.entity.UsageLog;
import org.example.aiintergrationplatform.mapper.ApiKeyMapper;
import org.example.aiintergrationplatform.mapper.UsageLogMapper;
import org.example.aiintergrationplatform.ratelimit.TokenBucketRateLimiter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;

/**
 * 调试台对话（契约 04-chat.md —— 最小实现）：
 *   - 目前只有 Mock 模型（application.yaml 的 chat.models；model=mock-fail 用来模拟“所有上游失败”→503）
 *   - 每次调用写 usage_log + 累加 api_key.used_tokens
 *   - 暂未实现：配额检查 402、限流 429、真实上游（后面再补）
 */
@Service
public class ChatService {

    private static final String PROVIDER = "mock";
    /** 约定用它触发“所有模型提供方均调用失败”（503 / error 事件），方便测试 */
    private static final String FAIL_MODEL = "mock-fail";

    private final ApiKeyService apiKeyService;
    private final UsageLogMapper usageLogMapper;
    private final ApiKeyMapper apiKeyMapper;
    private final ChatProperties chatProperties;
    private final TokenBucketRateLimiter rateLimiter;
    private final Executor taskExecutor;

    public ChatService(ApiKeyService apiKeyService,
                       UsageLogMapper usageLogMapper,
                       ApiKeyMapper apiKeyMapper,
                       ChatProperties chatProperties,
                       TokenBucketRateLimiter rateLimiter,
                       @Qualifier("taskWorkerExecutor") Executor taskExecutor) {
        this.apiKeyService = apiKeyService;
        this.usageLogMapper = usageLogMapper;
        this.apiKeyMapper = apiKeyMapper;
        this.chatProperties = chatProperties;
        this.rateLimiter = rateLimiter;
        this.taskExecutor = taskExecutor;
    }

    /** GET /api/v1/models：选项来自 application.yaml 的 chat.models，provider 固定 mock */
    public List<ModelOption> listModels(String apiKeyValue) {
        apiKeyService.authenticate(apiKeyValue);
        return chatProperties.getModels().stream()
                .map(name -> new ModelOption(name, PROVIDER))
                .toList();
    }

    /** POST /api/v1/chat：普通对话，一次性返回 */
    public ChatResponse chat(String apiKeyValue, ChatRequest request) {
        ApiKey key = apiKeyService.authenticate(apiKeyValue);
        String userContent = validateAndGetPrompt(request);
        String model = resolveModel(request.model());
        checkAccess(key);   // 限流 429 → 配额 402

        long start = System.currentTimeMillis();
        String requestId = newRequestId();

        if (FAIL_MODEL.equals(model)) {
            long latency = Math.max(1, System.currentTimeMillis() - start);
            recordUsage(key.getId(), requestId, model, 0, 0, latency, false, "所有模型提供方均调用失败");
            throw BizException.serviceUnavailable("所有模型提供方均调用失败");
        }

        String reply = mockReply(model, userContent);
        int promptTokens = estimateTokens(userContent);
        int completionTokens = estimateTokens(reply);
        long latency = Math.max(1, System.currentTimeMillis() - start);

        recordUsage(key.getId(), requestId, model, promptTokens, completionTokens, latency, true, null);

        return new ChatResponse(
                requestId,
                reply,
                model,
                PROVIDER,
                new TokenUsage(promptTokens, completionTokens, promptTokens + completionTokens),
                false,
                1,
                latency
        );
    }

    /** POST /api/v1/chat/stream：流式对话，返回 SSE（delta... → done / error） */
    public SseEmitter stream(String apiKeyValue, ChatRequest request) {
        ApiKey key = apiKeyService.authenticate(apiKeyValue);
        String userContent = validateAndGetPrompt(request);
        String model = resolveModel(request.model());
        checkAccess(key);   // 限流 429 → 配额 402（在开始推流之前返回普通 JSON）

        SseEmitter emitter = new SseEmitter(5 * 60 * 1000L);   // 5 分钟超时
        String requestId = newRequestId();
        taskExecutor.execute(() -> runStream(emitter, key.getId(), requestId, model, userContent));
        return emitter;
    }

    private void runStream(SseEmitter emitter, Long apiKeyId, String requestId, String model, String userContent) {
        long start = System.currentTimeMillis();
        int promptTokens = estimateTokens(userContent);

        if (FAIL_MODEL.equals(model)) {
            try {
                emitter.send(SseEmitter.event().name("error")
                        .data(Map.of("message", "所有模型提供方均调用失败", "alreadyEmitted", false),
                                MediaType.APPLICATION_JSON));
                emitter.complete();
            } catch (Exception ignored) {
            }
            recordUsage(apiKeyId, requestId, model, 0, 0, Math.max(1, System.currentTimeMillis() - start),
                    false, "所有模型提供方均调用失败");
            return;
        }

        String reply = mockReply(model, userContent);
        StringBuilder emitted = new StringBuilder();
        try {
            // 每 2 个字符一块，60ms 一块（模拟打字机；让客户端有足够时间看到流式 & 测试中断）
            for (int i = 0; i < reply.length(); i += 2) {
                String chunk = reply.substring(i, Math.min(i + 2, reply.length()));
                emitter.send(SseEmitter.event().name("delta")
                        .data(Map.of("text", chunk), MediaType.APPLICATION_JSON));
                emitted.append(chunk);
                Thread.sleep(60);
            }

            int completionTokens = estimateTokens(emitted.toString());
            long latency = Math.max(1, System.currentTimeMillis() - start);

            Map<String, Object> done = new LinkedHashMap<>();
            done.put("requestId", requestId);
            done.put("provider", PROVIDER);
            done.put("model", model);
            done.put("fallbackUsed", false);
            done.put("attemptCount", 1);
            done.put("latencyMs", latency);
            done.put("promptTokens", promptTokens);
            done.put("completionTokens", completionTokens);
            done.put("totalTokens", promptTokens + completionTokens);

            emitter.send(SseEmitter.event().name("done").data(done, MediaType.APPLICATION_JSON));
            emitter.complete();
            recordUsage(apiKeyId, requestId, model, promptTokens, completionTokens, latency, true, null);
        } catch (IOException | IllegalStateException e) {
            // 客户端断开（停止按钮 / 关页面）→ 记 CLIENT_ABORTED（已产生的 token 照实记）
            int partial = estimateTokens(emitted.toString());
            long latency = Math.max(1, System.currentTimeMillis() - start);
            recordUsage(apiKeyId, requestId, model, promptTokens, partial, latency, false, "CLIENT_ABORTED");
            try {
                emitter.complete();
            } catch (Exception ignored) {
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ===================== 辅助 =====================

    /**
     * 三道闸门的后两道（顺序：鉴权 401 → 校验 400 → 限流 429 → 配额 402）。
     *   限流：每个密钥一个 Redis 令牌桶（容量 capacity，每秒补 refill）。
     *   配额：usedTokens >= quotaTokens → 402 额度不足（请求被拒）。
     */
    private void checkAccess(ApiKey key) {
        if (!rateLimiter.tryAcquire(key.getId())) {
            throw BizException.rateLimited("请求过于频繁，请稍后重试");
        }
        long quota = key.getQuotaTokens() == null ? 0L : key.getQuotaTokens();
        long used = key.getUsedTokens() == null ? 0L : key.getUsedTokens();
        if (used >= quota) {
            throw BizException.quotaExceeded("额度不足");
        }
    }

    private String validateAndGetPrompt(ChatRequest request) {
        if (request == null || request.messages() == null || request.messages().isEmpty()) {
            throw BizException.badRequest("messages 不能为空");
        }
        ChatMessage lastUser = null;
        for (ChatMessage m : request.messages()) {
            if (m != null && "user".equals(m.role())) {
                lastUser = m;
            }
        }
        if (lastUser == null || lastUser.content() == null || lastUser.content().isBlank()) {
            throw BizException.badRequest("messages 中缺少用户消息");
        }
        return lastUser.content();
    }

    private String resolveModel(String requested) {
        List<String> models = chatProperties.getModels();
        if (FAIL_MODEL.equals(requested)) {
            return FAIL_MODEL;
        }
        if (requested == null || requested.isBlank()) {
            return models.isEmpty() ? "mock-fast" : models.get(0);
        }
        if (!models.contains(requested)) {
            throw BizException.badRequest("未知模型：" + requested);
        }
        return requested;
    }

    private String mockReply(String model, String content) {
        return "【模拟回答 · " + model + "】针对「" + content
                + "」：这是一段由 mock 模型生成的演示回复，用于跑通对话接口与记账流程。";
    }

    /** 粗估 token：中文约 2 字符 / token（最小 1） */
    private int estimateTokens(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        return (text.length() + 1) / 2;
    }

    private String newRequestId() {
        return "req-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    /** 写一条 usage_log + 累加该密钥的 used_tokens（total > 0 时） */
    private void recordUsage(Long apiKeyId, String requestId, String model,
                             int promptTokens, int completionTokens, long latencyMs,
                             boolean success, String errorMessage) {
        int total = promptTokens + completionTokens;
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        UsageLog log = new UsageLog();
        log.setRequestId(requestId);
        log.setApiKeyId(apiKeyId);
        log.setProviderName(PROVIDER);
        log.setModel(model);
        log.setPromptTokens(promptTokens);
        log.setCompletionTokens(completionTokens);
        log.setTotalTokens(total);
        log.setLatencyMs(latencyMs);
        log.setSuccess(success);
        log.setFallbackUsed(false);
        log.setErrorMessage(errorMessage);
        log.setCreatedAt(now);
        usageLogMapper.insert(log);

        if (total > 0) {
            apiKeyMapper.addUsedTokens(apiKeyId, total, now);
        }
    }
}
