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
import org.example.aiintergrationplatform.provider.ChatCompletion;
import org.example.aiintergrationplatform.provider.ChatProviderRegistry;
import org.example.aiintergrationplatform.provider.ChatUtils;
import org.example.aiintergrationplatform.provider.ClientAbortException;
import org.example.aiintergrationplatform.provider.ProviderException;
import org.example.aiintergrationplatform.ratelimit.DailyBudgetService;
import org.example.aiintergrationplatform.ratelimit.TokenBucketRateLimiter;
import org.example.aiintergrationplatform.route.ProviderCircuitBreaker;
import org.example.aiintergrationplatform.route.RoutePlanner;
import org.example.aiintergrationplatform.route.RouteTarget;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 调试台对话（契约 04-chat.md）。
 *
 * 一次对话的完整链路：
 *   鉴权 401 → 校验 400 → 限流 429（Redis+Lua 令牌桶）→ 配额 402（总额度）
 *   → 路由规划（按 priority 排降级链）→ 逐家尝试（熔断器 allow/onSuccess/onFailure）
 *   → 提供方适配器（Mock / OpenAI 兼容）→ 记账（usage_log + used_tokens）
 *
 * 降级规则：
 *   - 提供方异常 retryable=true（超时/429/5xx/连接失败）→ 换下一家
 *   - retryable=false（400/401/403 参数或密钥问题）→ 直接失败，不浪费额度
 *   - 熔断中的提供方直接跳过（fail fast）
 *   - 流式：一旦已经向客户端吐出过内容（alreadyEmitted），不允许换模型，只能 error 终止
 */
@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private final ApiKeyService apiKeyService;
    private final UsageLogMapper usageLogMapper;
    private final ApiKeyMapper apiKeyMapper;
    private final ChatProperties chatProperties;
    private final TokenBucketRateLimiter rateLimiter;
    private final DailyBudgetService dailyBudgetService;
    private final ChatProviderRegistry providerRegistry;
    private final RoutePlanner routePlanner;
    private final ProviderCircuitBreaker circuitBreaker;
    private final Executor taskExecutor;

    public ChatService(ApiKeyService apiKeyService,
                       UsageLogMapper usageLogMapper,
                       ApiKeyMapper apiKeyMapper,
                       ChatProperties chatProperties,
                       TokenBucketRateLimiter rateLimiter,
                       DailyBudgetService dailyBudgetService,
                       ChatProviderRegistry providerRegistry,
                       RoutePlanner routePlanner,
                       ProviderCircuitBreaker circuitBreaker,
                       @Qualifier("taskWorkerExecutor") Executor taskExecutor) {
        this.apiKeyService = apiKeyService;
        this.usageLogMapper = usageLogMapper;
        this.apiKeyMapper = apiKeyMapper;
        this.chatProperties = chatProperties;
        this.rateLimiter = rateLimiter;
        this.dailyBudgetService = dailyBudgetService;
        this.providerRegistry = providerRegistry;
        this.routePlanner = routePlanner;
        this.circuitBreaker = circuitBreaker;
        this.taskExecutor = taskExecutor;
    }

    /** GET /api/v1/models：由已注册的提供方配置摊平而来 */
    public List<ModelOption> listModels(String apiKeyValue) {
        apiKeyService.authenticate(apiKeyValue);
        return providerRegistry.listModels();
    }

    /** POST /api/v1/chat：普通对话（带降级链与熔断）；@Transactional 保证 usage_log + used_tokens 两条 SQL 原子 */
    @Transactional
    public ChatResponse chat(String apiKeyValue, ChatRequest request) {
        ApiKey key = apiKeyService.authenticate(apiKeyValue);
        validateMessages(request);
        List<RouteTarget> candidates = routePlanner.plan(request.model());
        checkAccess(key);

        long start = System.currentTimeMillis();
        long budgetMs = chatProperties.getRoute().getTotalBudgetMs();
        int maxAttempts = Math.max(1, chatProperties.getRoute().getMaxAttempts());
        String requestId = newRequestId();
        int attempts = 0;
        boolean skipped = false;
        List<String> errors = new ArrayList<>();

        for (RouteTarget target : candidates) {
            if (attempts >= maxAttempts) {
                break;
            }
            if (System.currentTimeMillis() - start > budgetMs) {
                errors.add("总预算耗尽");
                break;
            }
            String providerName = target.provider().name();
            if (!circuitBreaker.allow(providerName)) {
                skipped = true;
                continue;
            }
            attempts++;
            ChatCompletion c;
            try {
                c = target.provider().complete(target.model(), request);
            } catch (ProviderException e) {
                circuitBreaker.onFailure(providerName);
                log.warn("提供方 [{}] 调用失败：{}", providerName, e.getMessage());
                errors.add(providerName + ": " + e.getMessage());
                if (!e.isRetryable()) {
                    break;   // 参数/密钥错：换一家也没用
                }
                continue;
            } catch (Exception e) {
                circuitBreaker.onFailure(providerName);
                log.warn("提供方 [{}] 调用异常：{}", providerName, e.getMessage(), e);
                errors.add(providerName + ": " + e.getMessage());
                continue;
            }
            // 成功：记账放在提供方调用之外，DB 异常不算到提供方头上（不触发熔断）
            circuitBreaker.onSuccess(providerName);
            long latency = Math.max(1, System.currentTimeMillis() - start);
            TokenUsage usage = c.usage();
            boolean fallbackUsed = skipped || attempts > 1;
            recordUsage(key.getId(), requestId, providerName, target.model(),
                    usage.promptTokens(), usage.completionTokens(), latency, true, fallbackUsed, null);
            return new ChatResponse(requestId, c.content(), target.model(), providerName,
                    usage, fallbackUsed, attempts, latency);
        }

        long latency = Math.max(1, System.currentTimeMillis() - start);
        String model = request.model() == null ? "auto" : request.model();
        recordUsage(key.getId(), requestId, "route", model, 0, 0, latency, false, false,
                "所有模型提供方均调用失败");
        throw BizException.serviceUnavailable("所有模型提供方均调用失败");
    }

    /** POST /api/v1/chat/stream：流式对话（带降级链与熔断；已吐字后不降级） */
    public SseEmitter stream(String apiKeyValue, ChatRequest request) {
        ApiKey key = apiKeyService.authenticate(apiKeyValue);
        validateMessages(request);
        List<RouteTarget> candidates = routePlanner.plan(request.model());
        checkAccess(key);

        SseEmitter emitter = new SseEmitter(5 * 60 * 1000L);
        String requestId = newRequestId();
        taskExecutor.execute(() -> runStream(emitter, key.getId(), requestId, candidates, request));
        return emitter;
    }

    private void runStream(SseEmitter emitter, Long apiKeyId, String requestId,
                           List<RouteTarget> candidates, ChatRequest request) {
        long start = System.currentTimeMillis();
        long budgetMs = chatProperties.getRoute().getTotalBudgetMs();
        int maxAttempts = Math.max(1, chatProperties.getRoute().getMaxAttempts());
        int attempts = 0;
        boolean skipped = false;
        List<String> errors = new ArrayList<>();
        AtomicBoolean emitted = new AtomicBoolean(false);
        AtomicInteger emittedChars = new AtomicInteger(0);

        for (RouteTarget target : candidates) {
            if (attempts >= maxAttempts) {
                break;
            }
            if (System.currentTimeMillis() - start > budgetMs) {
                errors.add("总预算耗尽");
                break;
            }
            String providerName = target.provider().name();
            if (!circuitBreaker.allow(providerName)) {
                skipped = true;
                continue;
            }
            attempts++;
            int attemptNo = attempts;
            ChatCompletion c;
            try {
                c = target.provider().stream(target.model(), request, chunk -> {
                    emitted.set(true);
                    emittedChars.addAndGet(chunk.length());
                    try {
                        emitter.send(SseEmitter.event().name("delta")
                                .data(Map.of("text", chunk), MediaType.APPLICATION_JSON));
                    } catch (IOException | IllegalStateException e) {
                        throw new ClientAbortException(e);   // 客户端断开 → 打断上游流
                    }
                });
            } catch (ClientAbortException e) {
                // 客户端断开：记录 CLIENT_ABORTED（已产生的 token 照实记）
                recordAbort(apiKeyId, requestId, providerName, target.model(), request, emittedChars.get(), start);
                try {
                    emitter.complete();
                } catch (Exception ignored) {
                }
                return;
            } catch (ProviderException e) {
                circuitBreaker.onFailure(providerName);
                log.warn("提供方 [{}] 流式调用失败：{}", providerName, e.getMessage());
                errors.add(providerName + ": " + e.getMessage());
                if (emitted.get()) {
                    // 已经吐过内容：不能降级换模型（上下文断裂），只能 error 终止
                    sendError(emitter, "上游生成中断（已输出部分内容，无法降级）", true);
                    recordUsage(apiKeyId, requestId, providerName, target.model(),
                            ChatUtils.estimateTokens(ChatUtils.lastUserContent(request)),
                            (emittedChars.get() + 1) / 2,
                            Math.max(1, System.currentTimeMillis() - start), false, false, "上游生成中断");
                    return;
                }
                if (!e.isRetryable()) {
                    break;
                }
                continue;
            } catch (Exception e) {
                circuitBreaker.onFailure(providerName);
                log.warn("提供方 [{}] 流式调用异常：{}", providerName, e.getMessage(), e);
                errors.add(providerName + ": " + e.getMessage());
                if (emitted.get()) {
                    sendError(emitter, "生成出错", true);
                    return;
                }
                continue;
            }

            // 成功：先推 done 再记账（记账的 DB 异常不算到提供方头上，不触发熔断）
            circuitBreaker.onSuccess(providerName);
            TokenUsage usage = c.usage();
            long latency = Math.max(1, System.currentTimeMillis() - start);
            boolean fallbackUsed = skipped || attemptNo > 1;

            Map<String, Object> done = new LinkedHashMap<>();
            done.put("requestId", requestId);
            done.put("provider", providerName);
            done.put("model", target.model());
            done.put("fallbackUsed", fallbackUsed);
            done.put("attemptCount", attemptNo);
            done.put("latencyMs", latency);
            done.put("promptTokens", usage.promptTokens());
            done.put("completionTokens", usage.completionTokens());
            done.put("totalTokens", usage.totalTokens());

            try {
                emitter.send(SseEmitter.event().name("done").data(done, MediaType.APPLICATION_JSON));
                emitter.complete();
            } catch (IOException | IllegalStateException e) {
                recordAbort(apiKeyId, requestId, providerName, target.model(), request, emittedChars.get(), start);
                return;
            }
            recordUsage(apiKeyId, requestId, providerName, target.model(),
                    usage.promptTokens(), usage.completionTokens(), latency, true, fallbackUsed, null);
            return;
        }

        String msg = "所有模型提供方均调用失败";
        sendError(emitter, msg, emitted.get());
        String model = request.model() == null ? "auto" : request.model();
        recordUsage(apiKeyId, requestId, "route", model, 0, 0,
                Math.max(1, System.currentTimeMillis() - start), false, false, msg);
    }

    // ===================== 辅助 =====================

    private void validateMessages(ChatRequest request) {
        if (request == null || request.messages() == null || request.messages().isEmpty()) {
            throw BizException.badRequest("messages 不能为空");
        }
        boolean hasUser = false;
        for (ChatMessage m : request.messages()) {
            if (m != null && "user".equals(m.role()) && m.content() != null && !m.content().isBlank()) {
                hasUser = true;
                break;
            }
        }
        if (!hasUser) {
            throw BizException.badRequest("messages 中缺少用户消息");
        }
    }

    /** 三道闸门的后两道（顺序：鉴权 401 → 校验 400 → 限流 429 → 配额 402） */
    private void checkAccess(ApiKey key) {
        if (!rateLimiter.tryAcquire(key.getId())) {
            throw BizException.rateLimited("请求过于频繁，请稍后重试");
        }
        long quota = key.getQuotaTokens() == null ? 0L : key.getQuotaTokens();
        long used = key.getUsedTokens() == null ? 0L : key.getUsedTokens();
        if (used >= quota) {
            throw BizException.quotaExceeded("额度不足");
        }
        if (!dailyBudgetService.hasBudget(key.getId())) {
            throw BizException.quotaExceeded("今日预算已用完");
        }
    }

    private void sendError(SseEmitter emitter, String message, boolean alreadyEmitted) {
        try {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("message", message);
            data.put("alreadyEmitted", alreadyEmitted);
            emitter.send(SseEmitter.event().name("error").data(data, MediaType.APPLICATION_JSON));
            emitter.complete();
        } catch (Exception ignored) {
        }
    }

    private void recordAbort(Long apiKeyId, String requestId, String providerName, String model,
                             ChatRequest request, int emittedChars, long start) {
        int prompt = ChatUtils.estimateTokens(ChatUtils.lastUserContent(request));
        int completion = (emittedChars + 1) / 2;
        long latency = Math.max(1, System.currentTimeMillis() - start);
        recordUsage(apiKeyId, requestId, providerName, model, prompt, completion, latency, false, false, "CLIENT_ABORTED");
    }

    private String newRequestId() {
        return "req-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    /** 写一条 usage_log + 累加该密钥的 used_tokens（total > 0 时） */
    private void recordUsage(Long apiKeyId, String requestId, String providerName, String model,
                             int promptTokens, int completionTokens, long latencyMs,
                             boolean success, boolean fallbackUsed, String errorMessage) {
        int total = promptTokens + completionTokens;
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        UsageLog log = new UsageLog();
        log.setRequestId(requestId);
        log.setApiKeyId(apiKeyId);
        log.setProviderName(providerName);
        log.setModel(model);
        log.setPromptTokens(promptTokens);
        log.setCompletionTokens(completionTokens);
        log.setTotalTokens(total);
        log.setLatencyMs(latencyMs);
        log.setSuccess(success);
        log.setFallbackUsed(fallbackUsed);
        log.setErrorMessage(errorMessage);
        log.setCreatedAt(now);

        // 锁顺序：先 UPDATE 父表 api_key（拿 X 锁），再 INSERT usage_log（FK 检查要拿父行 S 锁）。
        // 如果反过来，并发事务都先拿 S 锁再升级 X 锁，会触发 InnoDB 死锁。
        if (total > 0) {
            apiKeyMapper.addUsedTokens(apiKeyId, total, now);
            dailyBudgetService.addUsage(apiKeyId, total);
        }
        usageLogMapper.insert(log);
    }
}
