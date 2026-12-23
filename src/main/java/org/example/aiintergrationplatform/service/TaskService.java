package org.example.aiintergrationplatform.service;

import org.example.aiintergrationplatform.common.BizException;
import org.example.aiintergrationplatform.common.PageResult;
import org.example.aiintergrationplatform.domain.TaskEvent;
import org.example.aiintergrationplatform.domain.TaskState;
import org.example.aiintergrationplatform.domain.TaskStateMachine;
import org.example.aiintergrationplatform.dto.StateHistoryView;
import org.example.aiintergrationplatform.dto.TaskView;
import org.example.aiintergrationplatform.entity.AiTask;
import org.example.aiintergrationplatform.entity.AiTaskStep;
import org.example.aiintergrationplatform.entity.ApiKey;
import org.example.aiintergrationplatform.entity.TaskStateLog;
import org.example.aiintergrationplatform.mapper.TaskMapper;
import org.example.aiintergrationplatform.mapper.TaskStateLogMapper;
import org.example.aiintergrationplatform.mapper.TaskStepMapper;
import org.example.aiintergrationplatform.messaging.TaskMessagePublisher;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * 任务编排（契约 03-tasks.md）：两级持久化状态机 + 断点续跑 + 心跳租约。
 *
 * 任务级：TaskStateMachine（8 状态 / 8 事件），ai_task.state + task_state_log 审计轨迹
 * 步骤级：ai_task_step（generate / review / finalize），每步状态 + 产物实时落库
 *
 *   - 断点续跑：worker 从当前 state 重新进入循环，已 SUCCEEDED 的步骤直接读 output 跳过
 *   - 并发防双跑：状态迁移用条件 UPDATE（WHERE state = fromState）CAS；租约 claimLease 也是 CAS
 *   - 心跳租约：runTask 期间由 activeTasks + @Scheduled 每 2s 续租 lease_until；
 *               进程挂了 → 心跳停 → 租约过期 → 定时扫描重新抢占并续跑（不是判失败）
 */
@Service
public class TaskService {

    /** 最大重试次数上限（已确认：不能超过 3 次） */
    private static final int MAX_RETRY = 3;

    /** 租约时长（秒）：默认 6 秒；心跳每 2 秒续一次 */
    @Value("${task.lease-seconds:6}")
    private long leaseSeconds = 6;

    private final TaskMapper taskMapper;
    private final TaskStateLogMapper stateLogMapper;
    private final TaskStepMapper stepMapper;
    private final TaskEventHub eventHub;
    private final ApiKeyService apiKeyService;
    private final Executor taskExecutor;
    private final TaskMessagePublisher taskMessagePublisher;

    /** RabbitMQ 派发开关：true = 走 RabbitMQ（高可靠投递）；false = 本机线程池（默认） */
    @Value("${task.mq.enabled:false}")
    private boolean mqEnabled = false;

    /** 本实例正在跑的任务（心跳只给它们续租） */
    private final Set<String> activeTasks = ConcurrentHashMap.newKeySet();

    public TaskService(TaskMapper taskMapper,
                       TaskStateLogMapper stateLogMapper,
                       TaskStepMapper stepMapper,
                       TaskEventHub eventHub,
                       ApiKeyService apiKeyService,
                       @Qualifier("taskWorkerExecutor") Executor taskExecutor,
                       TaskMessagePublisher taskMessagePublisher) {
        this.taskMapper = taskMapper;
        this.stateLogMapper = stateLogMapper;
        this.stepMapper = stepMapper;
        this.eventHub = eventHub;
        this.apiKeyService = apiKeyService;
        this.taskExecutor = taskExecutor;
        this.taskMessagePublisher = taskMessagePublisher;
    }

    // ===================== 业务接口（X-Api-Key，只能看自己的任务） =====================

    /** 3.1 提交任务：立刻返回（state=CREATED），后台异步执行 */
    public TaskView submit(String apiKeyValue, String goal) {
        ApiKey key = apiKeyService.authenticate(apiKeyValue);

        if (goal == null || goal.isBlank()) {
            throw BizException.badRequest("任务目标不能为空");
        }
        String trimmed = goal.trim();
        if (trimmed.length() > 2000) {
            throw BizException.badRequest("任务目标不能超过 2000 字");
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        AiTask task = new AiTask();
        task.setTaskId("task-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        task.setApiKeyId(key.getId());
        task.setGoal(trimmed);
        task.setState(TaskState.CREATED.name());
        task.setRetryCount(0);
        task.setMaxRetry(MAX_RETRY);
        task.setCreatedAt(now);
        task.setUpdatedAt(now);
        taskMapper.insert(task);

        // 第一条流转日志：∅ -> CREATED
        insertLog(task.getTaskId(), null, TaskState.CREATED.name(), "CREATE",
                "任务已创建：" + trimmed, now);

        // 两级状态机：为任务创建步骤行（步骤级状态机）
        insertStep(task.getTaskId(), 1, "generate", now);
        insertStep(task.getTaskId(), 2, "review", now);
        insertStep(task.getTaskId(), 3, "finalize", now);

        // 先抢占租约，再异步执行
        taskMapper.claimLease(task.getTaskId(), now.plusSeconds(leaseSeconds), now);

        String taskId = task.getTaskId();
        if (mqEnabled) {
            // RabbitMQ 高可靠投递：持久化消息 + 发布确认；由 TaskMessageConsumer 手动 ack 消费后执行
            taskMessagePublisher.publish(taskId);
        } else {
            // 默认：本机线程池异步执行（没有 RabbitMQ 也能跑）
            taskExecutor.execute(() -> runTask(taskId));
        }

        return TaskView.from(task);
    }

    /** 3.2 分页查询任务列表（只看本密钥的） */
    public PageResult<TaskView> listOwned(String apiKeyValue, int page, int size, String state) {
        ApiKey key = apiKeyService.authenticate(apiKeyValue);
        return query(key.getId(), state, page, size);
    }

    /** 3.3 单个任务详情 */
    public TaskView detailOwned(String apiKeyValue, String taskId) {
        ApiKey key = apiKeyService.authenticate(apiKeyValue);
        return TaskView.from(getOwnedTask(taskId, key.getId()));
    }

    /** 3.4 状态流转历史 */
    public List<StateHistoryView> historyOwned(String apiKeyValue, String taskId) {
        ApiKey key = apiKeyService.authenticate(apiKeyValue);
        getOwnedTask(taskId, key.getId());
        return historyOf(taskId);
    }

    /** 3.6 取消任务（仅 CREATED / GENERATING / RETRYING 可取消） */
    public TaskView cancel(String apiKeyValue, String taskId) {
        ApiKey key = apiKeyService.authenticate(apiKeyValue);
        AiTask task = getOwnedTask(taskId, key.getId());
        TaskState from = TaskState.parse(task.getState());
        if (from == null) {
            throw BizException.conflict("当前状态无法取消");
        }
        if (from.isTerminal()) {
            throw BizException.conflict("任务已结束，无法取消");
        }
        if (from != TaskState.CREATED && from != TaskState.GENERATING && from != TaskState.RETRYING) {
            throw BizException.conflict("当前状态无法取消");
        }
        boolean ok = transition(task, TaskEvent.CANCEL, "用户取消任务", null);
        if (!ok) {
            throw BizException.conflict("当前状态无法取消");
        }
        return TaskView.from(task);
    }

    /** 3.5 SSE 用：鉴权 + 归属校验，返回任务实体 */
    public AiTask requireOwnedTask(String apiKeyValue, String taskId) {
        ApiKey key = apiKeyService.authenticate(apiKeyValue);
        return getOwnedTask(taskId, key.getId());
    }

    // ===================== 管理端接口（管理员看全部） =====================

    public PageResult<TaskView> listAll(int page, int size, String state, Long apiKeyId) {
        return query(apiKeyId, state, page, size);
    }

    public TaskView detailAdmin(String taskId) {
        return TaskView.from(requireTask(taskId));
    }

    public List<StateHistoryView> historyAdmin(String taskId) {
        requireTask(taskId);
        return historyOf(taskId);
    }

    /** 管理员看某任务的步骤（两级状态机的步骤级）——排查“卡在哪一步”用 */
    public List<AiTaskStep> stepsAdmin(String taskId) {
        requireTask(taskId);
        return stepMapper.selectByTaskId(taskId);
    }

    /**
     * 管理员验收演示：构造一个「断点任务」——模拟 worker 在 generate 步骤成功落库后进程崩溃：
     *   - ai_task.state = GENERATING，lease_until 为空（视为租约已过期）
     *   - ai_task_step：generate = SUCCEEDED（attempt=1，output 为预置初稿），review / finalize = PENDING
     * 随后立即触发一次租约回扫（等价于定时扫描），回收后从断点续跑：
     *   runTask 看到 generate 已 SUCCEEDED → 直接复用落库产物（不重新生成，attempt 保持 1）→ 继续 review/finalize。
     */
    public String createBreakpointDemo(Long apiKeyId, String goal) {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        String taskId = "task-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);

        AiTask task = new AiTask();
        task.setTaskId(taskId);
        task.setApiKeyId(apiKeyId);
        task.setGoal(goal);
        task.setState(TaskState.GENERATING.name());
        task.setRetryCount(0);
        task.setMaxRetry(MAX_RETRY);
        task.setCreatedAt(now);
        task.setUpdatedAt(now);
        taskMapper.insert(task);

        // 崩溃前已经发生的流转：∅ → CREATED → GENERATING
        insertLog(taskId, null, TaskState.CREATED.name(), "CREATE", "任务已创建：" + goal, now);
        insertLog(taskId, TaskState.CREATED.name(), TaskState.GENERATING.name(), "START", "开始处理", now);

        // 步骤行：generate 已完成落库（attempt=1），其余 PENDING
        insertStep(taskId, 1, "generate", now);
        insertStep(taskId, 2, "review", now);
        insertStep(taskId, 3, "finalize", now);
        markStepRunning(taskId, "generate");
        markStepSucceeded(taskId, "generate",
                "【断点续跑·预置初稿】这是进程崩溃前已落库的 generate 步骤产物（attempt=1），"
                        + "续跑时直接复用、不会重新生成。任务目标：" + goal);

        // 租约为空 = 已过期 → 回收扫描会捡到它；立刻触发一次回收（不等 30 秒定时器）
        recoverStuckTasks();
        return taskId;
    }

    // ===================== 心跳 / 租约回收 =====================

    /** 心跳：每 2 秒给本实例正在跑的任务续租（进程挂了 → 心跳停 → 租约过期 → 被扫描到） */
    @Scheduled(fixedDelayString = "${task.heartbeat-interval-ms:2000}")
    public void heartbeat() {
        if (activeTasks.isEmpty()) {
            return;
        }
        LocalDateTime leaseUntil = LocalDateTime.now(ZoneOffset.UTC).plusSeconds(leaseSeconds);
        for (String taskId : activeTasks) {
            try {
                taskMapper.renewLease(taskId, leaseUntil);
            } catch (Exception ignored) {
            }
        }
    }

    /** 供 RabbitMQ 消费者调用：执行（或续跑）一个任务（幂等：终态直接返回；CAS 防双跑） */
    public void executeTask(String taskId) {
        runTask(taskId);
    }

    /**
     * 租约过期任务回收（定时器扫描）：
     *   非终态 且 租约不存在/已过期 → claimLease（CAS，只有一个实例抢到）→ 重新调度 runTask（断点续跑）
     */
    public int recoverStuckTasks() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        LocalDateTime leaseUntil = now.plusSeconds(leaseSeconds);
        List<AiTask> stuck = taskMapper.selectStuck(now);
        int resumed = 0;
        for (AiTask task : stuck) {
            TaskState st = TaskState.parse(task.getState());
            if (st == null || st.isTerminal()) {
                continue;
            }
            int claimed = taskMapper.claimLease(task.getTaskId(), leaseUntil, now);
            if (claimed == 1) {
                String taskId = task.getTaskId();
                taskExecutor.execute(() -> runTask(taskId));
                resumed++;
            }
        }
        return resumed;
    }

    // ===================== 内部工具 =====================

    private AiTask requireTask(String taskId) {
        AiTask task = taskMapper.selectByTaskId(taskId);
        if (task == null) {
            throw BizException.notFound("任务不存在：" + taskId);
        }
        return task;
    }

    private AiTask getOwnedTask(String taskId, Long apiKeyId) {
        AiTask task = taskMapper.selectByTaskId(taskId);
        // 不存在 或 不属于当前密钥 → 一律 404（不泄漏“存在但你没权限”）
        if (task == null || !apiKeyId.equals(task.getApiKeyId())) {
            throw BizException.notFound("任务不存在：" + taskId);
        }
        return task;
    }

    private PageResult<TaskView> query(Long apiKeyId, String stateParam, int page, int size) {
        if (page < 1) {
            throw BizException.badRequest("page 必须大于等于 1");
        }
        if (size < 1 || size > 100) {
            throw BizException.badRequest("size 取值范围 1~100");
        }
        String state = null;
        if (stateParam != null && !stateParam.isBlank()) {
            TaskState st = TaskState.parse(stateParam.trim());
            if (st == null) {
                throw BizException.badRequest("state 取值不合法：" + stateParam);
            }
            state = st.name();
        }

        long total = taskMapper.count(apiKeyId, state);
        if (total == 0) {
            return new PageResult<>(List.of(), 0);
        }
        long offset = (long) (page - 1) * size;
        List<TaskView> list = taskMapper.selectPage(apiKeyId, state, size, offset).stream()
                .map(TaskView::from)
                .toList();
        return new PageResult<>(list, total);
    }

    private List<StateHistoryView> historyOf(String taskId) {
        return stateLogMapper.selectByTaskId(taskId).stream()
                .map(StateHistoryView::from)
                .toList();
    }

    private void insertLog(String taskId, String fromState, String toState,
                           String event, String detail, LocalDateTime time) {
        TaskStateLog log = new TaskStateLog();
        log.setTaskId(taskId);
        log.setFromState(fromState);
        log.setToState(toState);
        log.setEvent(event);
        log.setDetail(detail);
        log.setCreatedAt(time);
        stateLogMapper.insert(log);
    }

    private void insertStep(String taskId, int seq, String stepName, LocalDateTime now) {
        AiTaskStep s = new AiTaskStep();
        s.setTaskId(taskId);
        s.setSeq(seq);
        s.setStepName(stepName);
        s.setStatus("PENDING");
        s.setAttempt(0);
        s.setUpdatedAt(now);
        stepMapper.insert(s);
    }

    private AiTaskStep getStep(String taskId, String stepName) {
        for (AiTaskStep s : stepMapper.selectByTaskId(taskId)) {
            if (stepName.equals(s.getStepName())) {
                return s;
            }
        }
        return null;
    }

    private void markStepRunning(String taskId, String stepName) {
        AiTaskStep s = getStep(taskId, stepName);
        if (s == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        s.setStatus("RUNNING");
        s.setAttempt((s.getAttempt() == null ? 0 : s.getAttempt()) + 1);
        s.setStartedAt(now);
        s.setFinishedAt(null);
        s.setError(null);
        s.setUpdatedAt(now);
        stepMapper.update(s);
    }

    private void markStepSucceeded(String taskId, String stepName, String output) {
        AiTaskStep s = getStep(taskId, stepName);
        if (s == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        s.setStatus("SUCCEEDED");
        s.setOutput(output);
        s.setFinishedAt(now);
        s.setUpdatedAt(now);
        s.setError(null);
        stepMapper.update(s);
    }

    /**
     * 状态机走一步：
     *   查表（from + event -> to）→ 条件 UPDATE（CAS）→ 写 state_log → 推 SSE 事件
     * 返回 false 表示 CAS 失败（状态已被别人改了，比如刚被取消），调用方应停止推进。
     */
    private boolean transition(AiTask task, TaskEvent event, String detail, Consumer<AiTask> mutator) {
        TaskState from = TaskState.parse(task.getState());
        if (from == null) {
            return false;
        }
        TaskState to = TaskStateMachine.next(from, event);   // 非法迁移 → IllegalTaskTransitionException
        String fromName = from.name();
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        task.setState(to.name());
        task.setUpdatedAt(now);
        if (mutator != null) {
            mutator.accept(task);
        }

        int rows = taskMapper.updateIfState(task, fromName);
        if (rows == 0) {
            return false;
        }

        insertLog(task.getTaskId(), fromName, to.name(), event.name(), detail, now);

        TaskView view = TaskView.from(task);
        if (to.isTerminal()) {
            eventHub.publish(task.getTaskId(), "done", view);
            eventHub.close(task.getTaskId());
        } else {
            eventHub.publish(task.getTaskId(), "state", view);
        }
        return true;
    }

    // ===================== 后台执行：步骤级状态机推进（断点续跑） =====================

    private void runTask(String taskId) {
        activeTasks.add(taskId);
        try {
            while (true) {
                AiTask task = taskMapper.selectByTaskId(taskId);
                if (task == null) {
                    return;
                }
                TaskState state = TaskState.parse(task.getState());
                if (state == null || state.isTerminal()) {
                    return;
                }

                switch (state) {
                    case CREATED -> {
                        if (!transition(task, TaskEvent.START, "开始处理", null)) return;
                    }
                    case GENERATING -> {
                        AiTaskStep step = getStep(taskId, "generate");
                        String draft;
                        if (step != null && "SUCCEEDED".equals(step.getStatus()) && step.getOutput() != null) {
                            // 断点续跑：这一步已经成功过 → 直接用落库的产物，不重算
                            draft = step.getOutput();
                        } else {
                            markStepRunning(taskId, "generate");
                            sleep(300);
                            draft = mockGenerate(task.getGoal());
                            markStepSucceeded(taskId, "generate", draft);
                        }
                        if (!transition(task, TaskEvent.GENERATED, "初稿生成完成",
                                t -> t.setDraftContent(draft))) return;
                    }
                    case REVIEWING -> {
                        AiTaskStep step = getStep(taskId, "review");
                        ReviewResult review;
                        if (step != null && "SUCCEEDED".equals(step.getStatus()) && step.getOutput() != null) {
                            // 断点续跑：审查步骤已完成 → 读库里的结论
                            review = parseReviewOutput(step.getOutput());
                        } else {
                            markStepRunning(taskId, "review");
                            sleep(200);
                            review = mockReview(task.getGoal(), task.getDraftContent());
                            markStepSucceeded(taskId, "review",
                                    (review.passed() ? "PASS" : "REJECT") + "|" + review.comment());
                        }
                        if (review.passed()) {
                            if (!transition(task, TaskEvent.REVIEW_PASS, "审查通过：" + review.comment(),
                                    t -> t.setLastReviewComment(review.comment()))) return;
                        } else if (task.getRetryCount() < task.getMaxRetry()) {
                            if (!transition(task, TaskEvent.REVIEW_REJECT, "审查不通过：" + review.comment(),
                                    t -> t.setLastReviewComment(review.comment()))) return;
                            AiTask retryTask = taskMapper.selectByTaskId(taskId);
                            if (retryTask == null) return;
                            int nextRetry = retryTask.getRetryCount() + 1;
                            // 重写：把 generate / review 两个步骤重置为 PENDING，下一轮重新执行
                            stepMapper.resetGenerateAndReview(taskId, LocalDateTime.now(ZoneOffset.UTC));
                            if (!transition(retryTask, TaskEvent.RETRY, "第 " + nextRetry + " 次重写",
                                    t -> t.setRetryCount(nextRetry))) return;
                        } else {
                            String msg = "重写 " + task.getMaxRetry() + " 次后仍未通过审查：" + review.comment();
                            if (!transition(task, TaskEvent.FAIL, "重写次数用尽，任务失败",
                                    t -> {
                                        t.setLastError(msg);
                                        t.setLastReviewComment(review.comment());
                                    })) return;
                        }
                    }
                    case FINALIZING -> {
                        AiTaskStep step = getStep(taskId, "finalize");
                        if (step == null || !"SUCCEEDED".equals(step.getStatus())) {
                            markStepRunning(taskId, "finalize");
                            markStepSucceeded(taskId, "finalize", task.getDraftContent());
                        }
                        if (!transition(task, TaskEvent.FINALIZE, "定稿完成",
                                t -> t.setFinalContent(t.getDraftContent()))) return;
                    }
                    default -> {
                        return;
                    }
                }

                // 每完成一步续一次租（另外心跳每 2 秒也会续）
                try {
                    taskMapper.renewLease(taskId, LocalDateTime.now(ZoneOffset.UTC).plusSeconds(leaseSeconds));
                } catch (Exception ignored) {
                }
            }
        } catch (Exception e) {
            // 兜底：执行异常 → 尽量把任务置 FAILED（只有状态机允许 FAIL 的状态才做）
            try {
                AiTask task = taskMapper.selectByTaskId(taskId);
                TaskState st = task == null ? null : TaskState.parse(task.getState());
                if (task != null && st != null && !st.isTerminal() && TaskStateMachine.canFire(st, TaskEvent.FAIL)) {
                    transition(task, TaskEvent.FAIL, "执行异常：" + e.getMessage(),
                            t -> t.setLastError("执行异常"));
                }
            } catch (Exception ignored) {
            }
        } finally {
            activeTasks.remove(taskId);
        }
    }

    private String mockGenerate(String goal) {
        return "【模拟草稿】针对任务「" + goal + "」生成的初稿："
                + "这是一段用于演示任务状态机的模拟内容。".repeat(2);
    }

    private ReviewResult mockReview(String goal, String draft) {
        if (goal != null && goal.contains("驳回")) {
            return new ReviewResult(false, "模拟审查不通过（任务目标含「驳回」）");
        }
        if (draft == null || draft.length() < 10) {
            return new ReviewResult(false, "内容过短");
        }
        return new ReviewResult(true, "内容符合要求");
    }

    private ReviewResult parseReviewOutput(String output) {
        boolean passed = output.startsWith("PASS");
        int idx = output.indexOf('|');
        String comment = idx >= 0 ? output.substring(idx + 1) : "";
        return new ReviewResult(passed, comment);
    }

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private record ReviewResult(boolean passed, String comment) {
    }
}
