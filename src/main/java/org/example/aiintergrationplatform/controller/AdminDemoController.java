package org.example.aiintergrationplatform.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import org.example.aiintergrationplatform.common.ApiResponse;
import org.example.aiintergrationplatform.config.ChatProperties;
import org.example.aiintergrationplatform.config.RabbitConfig;
import org.example.aiintergrationplatform.dto.ApiKeyView;
import org.example.aiintergrationplatform.dto.TaskStepView;
import org.example.aiintergrationplatform.entity.ApiKey;
import org.example.aiintergrationplatform.mapper.ApiKeyMapper;
import org.example.aiintergrationplatform.mapper.TaskMapper;
import org.example.aiintergrationplatform.mapper.TaskStateLogMapper;
import org.example.aiintergrationplatform.mapper.TaskStepMapper;
import org.example.aiintergrationplatform.mapper.UsageLogMapper;
import org.example.aiintergrationplatform.provider.ChatProvider;
import org.example.aiintergrationplatform.provider.ChatProviderRegistry;
import org.example.aiintergrationplatform.ratelimit.DailyBudgetService;
import org.example.aiintergrationplatform.route.ProviderCircuitBreaker;
import org.example.aiintergrationplatform.service.ApiKeyService;
import org.example.aiintergrationplatform.service.TaskService;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 验收演示辅助接口（仅管理员，/api/v1/admin/** 由 AdminAuthInterceptor 校验 X-Admin-Token）。
 *
 * 只做「验收按钮」需要的辅助动作，不改变业务契约：
 *   - GET  /status                 运行时自检：技术栈/配置/注册提供方/熔断状态/表行数/Redis/RabbitMQ
 *   - POST /circuit/reset          清空所有提供方熔断状态（熔断演示后一键恢复 CLOSED）
 *   - POST /budget/fill            把「验收演示专用」密钥今日预算记为已用满（演示每日预算 402）
 *   - POST /budget/reset           清掉该密钥今日预算计数（恢复正常）
 *   - POST /tasks/breakpoint       构造断点任务（generate 已完成 + 租约过期）并立即回扫续跑
 *   - GET  /tasks/{taskId}/steps   查看任务步骤表 ai_task_step（步骤级状态机）
 */
@RestController
@RequestMapping("/api/v1/admin/demo")
public class AdminDemoController {

    /** 验收演示专用密钥（额度足，演示用；自动创建，不污染业务密钥） */
    public static final String DEMO_KEY_NAME = "验收演示专用";
    private static final long DEMO_KEY_QUOTA = 1_000_000L;

    /** 小额度密钥（额度 30，用来演示「额度不足 402」） */
    public static final String DEMO_SMALL_KEY_NAME = "验收演示-小额度";
    private static final long DEMO_SMALL_KEY_QUOTA = 30L;

    private final ApiKeyService apiKeyService;
    private final ApiKeyMapper apiKeyMapper;
    private final UsageLogMapper usageLogMapper;
    private final TaskMapper taskMapper;
    private final TaskStepMapper taskStepMapper;
    private final TaskStateLogMapper taskStateLogMapper;
    private final TaskService taskService;
    private final ChatProperties chatProperties;
    private final ChatProviderRegistry providerRegistry;
    private final ProviderCircuitBreaker circuitBreaker;
    private final DailyBudgetService dailyBudgetService;
    private final StringRedisTemplate redis;
    private final ConnectionFactory connectionFactory;

    @Value("${ratelimit.enabled:true}")
    private boolean rateLimitEnabled;
    @Value("${ratelimit.capacity:20}")
    private long rateLimitCapacity;
    @Value("${ratelimit.refill-per-second:5}")
    private double rateLimitRefillPerSecond;
    @Value("${task.lease-seconds:6}")
    private long leaseSeconds;
    @Value("${task.heartbeat-interval-ms:2000}")
    private long heartbeatIntervalMs;
    @Value("${task.recovery-scan-interval-ms:30000}")
    private long recoveryScanIntervalMs;
    @Value("${task.mq.enabled:false}")
    private boolean mqEnabled;

    public AdminDemoController(ApiKeyService apiKeyService,
                               ApiKeyMapper apiKeyMapper,
                               UsageLogMapper usageLogMapper,
                               TaskMapper taskMapper,
                               TaskStepMapper taskStepMapper,
                               TaskStateLogMapper taskStateLogMapper,
                               TaskService taskService,
                               ChatProperties chatProperties,
                               ChatProviderRegistry providerRegistry,
                               ProviderCircuitBreaker circuitBreaker,
                               DailyBudgetService dailyBudgetService,
                               StringRedisTemplate redis,
                               ConnectionFactory connectionFactory) {
        this.apiKeyService = apiKeyService;
        this.apiKeyMapper = apiKeyMapper;
        this.usageLogMapper = usageLogMapper;
        this.taskMapper = taskMapper;
        this.taskStepMapper = taskStepMapper;
        this.taskStateLogMapper = taskStateLogMapper;
        this.taskService = taskService;
        this.chatProperties = chatProperties;
        this.providerRegistry = providerRegistry;
        this.circuitBreaker = circuitBreaker;
        this.dailyBudgetService = dailyBudgetService;
        this.redis = redis;
        this.connectionFactory = connectionFactory;
    }

    // ===================== 运行时自检 =====================

    @GetMapping("/status")
    public ApiResponse<Map<String, Object>> status() {
        ApiKey main = ensureDemoKey(DEMO_KEY_NAME, DEMO_KEY_QUOTA);
        ApiKey small = ensureDemoKey(DEMO_SMALL_KEY_NAME, DEMO_SMALL_KEY_QUOTA);

        Map<String, Object> out = new LinkedHashMap<>();

        Map<String, Object> demoKeys = new LinkedHashMap<>();
        demoKeys.put("main", ApiKeyView.from(main));
        demoKeys.put("small", ApiKeyView.from(small));
        out.put("demoKeys", demoKeys);

        // 提供方配置 vs 已注册（没配 api-key 的 OpenAI 兼容 / Spring AI 会被跳过）
        List<Map<String, Object>> providers = new ArrayList<>();
        for (ChatProperties.ProviderConfig cfg : chatProperties.getProviders()) {
            boolean registered = providerRegistry.all().stream()
                    .anyMatch(p -> p.name().equals(cfg.getName()));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", cfg.getName());
            m.put("type", cfg.getType());
            m.put("priority", cfg.getPriority());
            m.put("models", cfg.getModels());
            m.put("enabled", cfg.isEnabled());
            m.put("registered", registered);
            m.put("apiKeyConfigured", cfg.getApiKey() != null && !cfg.getApiKey().isBlank());
            m.put("baseUrl", cfg.getBaseUrl());
            m.put("connectTimeoutMs", cfg.getConnectTimeoutMs());
            m.put("timeoutMs", cfg.getTimeoutMs());
            providers.add(m);
        }
        out.put("providers", providers);

        Map<String, Object> chat = new LinkedHashMap<>();
        chat.put("maxAttempts", chatProperties.getRoute().getMaxAttempts());
        chat.put("failureThreshold", chatProperties.getRoute().getFailureThreshold());
        chat.put("cooldownSeconds", chatProperties.getRoute().getCooldownSeconds());
        chat.put("totalBudgetMs", chatProperties.getRoute().getTotalBudgetMs());
        chat.put("dailyBudgetTokens", chatProperties.getDailyBudgetTokens());
        out.put("chat", chat);

        Map<String, Object> rateLimit = new LinkedHashMap<>();
        rateLimit.put("enabled", rateLimitEnabled);
        rateLimit.put("capacity", rateLimitCapacity);
        rateLimit.put("refillPerSecond", rateLimitRefillPerSecond);
        out.put("rateLimit", rateLimit);

        Map<String, Object> task = new LinkedHashMap<>();
        task.put("leaseSeconds", leaseSeconds);
        task.put("heartbeatIntervalMs", heartbeatIntervalMs);
        task.put("recoveryScanIntervalMs", recoveryScanIntervalMs);
        task.put("maxRetry", 3);
        task.put("mqEnabled", mqEnabled);
        out.put("task", task);

        // 熔断状态（每个已注册提供方）
        List<Map<String, Object>> circuits = new ArrayList<>();
        for (ChatProvider p : providerRegistry.all()) {
            circuits.add(circuitBreaker.status(p.name()));
        }
        out.put("circuits", circuits);

        // Redis / MySQL
        out.put("redisReachable", redisReachable());
        Map<String, Object> tables = new LinkedHashMap<>();
        boolean mysqlOk = true;
        try {
            tables.put("api_key", apiKeyMapper.selectCount(null));
            tables.put("usage_log", usageLogMapper.selectCount(null));
            tables.put("ai_task", taskMapper.selectCount(null));
            tables.put("ai_task_step", taskStepMapper.selectCount(null));
            tables.put("task_state_log", taskStateLogMapper.selectCount(null));
        } catch (Exception e) {
            mysqlOk = false;
        }
        out.put("mysqlReachable", mysqlOk);
        out.put("tables", tables);

        // RabbitMQ 高可靠投递拓扑与队列状态
        out.put("rabbit", rabbitStatus());

        return ApiResponse.ok(out);
    }

    /** 熔断演示后一键恢复：清空所有提供方的熔断状态（CLOSED） */
    @PostMapping("/circuit/reset")
    public ApiResponse<List<Map<String, Object>>> resetCircuit() {
        for (ChatProvider p : providerRegistry.all()) {
            circuitBreaker.reset(p.name());
        }
        List<Map<String, Object>> circuits = new ArrayList<>();
        for (ChatProvider p : providerRegistry.all()) {
            circuits.add(circuitBreaker.status(p.name()));
        }
        return ApiResponse.ok(circuits);
    }

    /** 每日预算演示：把「验收演示专用」密钥今日预算记为已用满（之后 /chat 会返回 402 今日预算已用完） */
    @PostMapping("/budget/fill")
    public ApiResponse<Map<String, Object>> fillBudget() {
        ApiKey main = ensureDemoKey(DEMO_KEY_NAME, DEMO_KEY_QUOTA);
        return ApiResponse.ok(dailyBudgetService.fillToLimit(main.getId()));
    }

    /** 每日预算演示收尾：清掉「验收演示专用」密钥今日预算计数 */
    @PostMapping("/budget/reset")
    public ApiResponse<Map<String, Object>> resetBudget() {
        ApiKey main = ensureDemoKey(DEMO_KEY_NAME, DEMO_KEY_QUOTA);
        return ApiResponse.ok(dailyBudgetService.reset(main.getId()));
    }

    /** 查看任务步骤表（步骤级状态机：generate / review / finalize 各自 status / attempt / output） */
    @GetMapping("/tasks/{taskId}/steps")
    public ApiResponse<List<TaskStepView>> taskSteps(@PathVariable String taskId) {
        List<TaskStepView> steps = taskService.stepsAdmin(taskId).stream()
                .map(TaskStepView::from)
                .toList();
        return ApiResponse.ok(steps);
    }

    /** 断点续跑演示：构造「generate 已完成、进程崩溃、租约过期」的任务并立即回扫续跑 */
    @PostMapping("/tasks/breakpoint")
    public ApiResponse<Map<String, Object>> breakpointTask(
            @RequestParam(required = false) String goal) {
        ApiKey main = ensureDemoKey(DEMO_KEY_NAME, DEMO_KEY_QUOTA);
        String g = (goal == null || goal.isBlank())
                ? "断点续跑演示：模拟 generate 步骤完成后进程崩溃，租约过期被回收后从断点继续"
                : goal.trim();
        if (g.length() > 2000) {
            g = g.substring(0, 2000);
        }
        String taskId = taskService.createBreakpointDemo(main.getId(), g);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("taskId", taskId);
        out.put("goal", g);
        return ApiResponse.ok(out);
    }

    // ===================== 内部工具 =====================

    /** 找到/创建验收演示专用密钥（禁用时会重新启用），保证演示按钮永远可用 */
    private ApiKey ensureDemoKey(String displayName, long quota) {
        List<ApiKey> existing = apiKeyMapper.selectList(
                new LambdaQueryWrapper<ApiKey>().eq(ApiKey::getDisplayName, displayName));
        if (!existing.isEmpty()) {
            ApiKey key = existing.get(0);
            if (!Boolean.TRUE.equals(key.getEnabled())) {
                apiKeyService.setEnabled(key.getId(), true);
                key = apiKeyMapper.selectById(key.getId());
            }
            return key;
        }
        ApiKeyView created = apiKeyService.create(displayName, quota);
        return apiKeyMapper.selectById(created.id());
    }

    private boolean redisReachable() {
        try {
            String pong = redis.execute((RedisCallback<String>) connection -> connection.ping());
            return pong != null;
        } catch (Exception e) {
            return false;
        }
    }

    private Map<String, Object> rabbitStatus() {
        Map<String, Object> mq = new LinkedHashMap<>();
        mq.put("enabled", mqEnabled);
        mq.put("exchange", RabbitConfig.TASK_EXCHANGE);
        mq.put("dispatchQueue", RabbitConfig.TASK_DISPATCH_QUEUE);
        mq.put("dlx", RabbitConfig.TASK_DLX_EXCHANGE);
        mq.put("dlq", RabbitConfig.TASK_DLQ);
        try {
            org.springframework.amqp.rabbit.connection.Connection conn = connectionFactory.createConnection();
            try {
                Channel ch = conn.createChannel(false);
                try {
                    AMQP.Queue.DeclareOk dispatch = ch.queueDeclarePassive(RabbitConfig.TASK_DISPATCH_QUEUE);
                    AMQP.Queue.DeclareOk dlq = ch.queueDeclarePassive(RabbitConfig.TASK_DLQ);
                    mq.put("reachable", true);
                    mq.put("dispatchMessages", dispatch.getMessageCount());
                    mq.put("dispatchConsumers", dispatch.getConsumerCount());
                    mq.put("dlqMessages", dlq.getMessageCount());
                } finally {
                    ch.close();
                }
            } finally {
                conn.close();
            }
        } catch (Exception e) {
            mq.put("reachable", false);
            mq.put("error", e.getClass().getSimpleName() + ": " + e.getMessage());
        }
        return mq;
    }
}
