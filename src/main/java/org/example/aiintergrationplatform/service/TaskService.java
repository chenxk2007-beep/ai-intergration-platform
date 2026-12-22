package org.example.aiintergrationplatform.service;

import org.example.aiintergrationplatform.common.BizException;
import org.example.aiintergrationplatform.common.PageResult;
import org.example.aiintergrationplatform.domain.TaskEvent;
import org.example.aiintergrationplatform.domain.TaskState;
import org.example.aiintergrationplatform.domain.TaskStateMachine;
import org.example.aiintergrationplatform.dto.StateHistoryView;
import org.example.aiintergrationplatform.dto.TaskView;
import org.example.aiintergrationplatform.entity.AiTask;
import org.example.aiintergrationplatform.entity.ApiKey;
import org.example.aiintergrationplatform.entity.TaskStateLog;
import org.example.aiintergrationplatform.mapper.TaskMapper;
import org.example.aiintergrationplatform.mapper.TaskStateLogMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * 任务状态机业务逻辑（契约 03-tasks.md）。
 *
 * 关键点：
 *   1. 状态只能通过 TaskStateMachine.next(from, event) 查表迁移（非法迁移抛异常 → 409）
 *   2. 每次迁移用“条件 UPDATE（WHERE state = fromState）”做 CAS，天然防并发（比如取消和 worker 抢）
 *   3. 每次迁移都写一条 task_state_log（行车记录仪）+ 推 SSE 事件
 *   4. 提交后丢线程池异步执行（runTask）
 */
@Service
public class TaskService {

    /** 最大重试次数上限（已确认：不能超过 3 次） */
    private static final int MAX_RETRY = 3;

    /** 卡住判定阈值（秒）：任务非终态且超过这么久没更新 → 判为卡住（默认 300 秒 = 5 分钟） */
    @org.springframework.beans.factory.annotation.Value("${task.stuck-timeout-seconds:300}")
    private long stuckTimeoutSeconds = 300;

    private final TaskMapper taskMapper;
    private final TaskStateLogMapper stateLogMapper;
    private final TaskEventHub eventHub;
    private final ApiKeyService apiKeyService;
    private final Executor taskExecutor;

    public TaskService(TaskMapper taskMapper,
                       TaskStateLogMapper stateLogMapper,
                       TaskEventHub eventHub,
                       ApiKeyService apiKeyService,
                       @Qualifier("taskWorkerExecutor") Executor taskExecutor) {
        this.taskMapper = taskMapper;
        this.stateLogMapper = stateLogMapper;
        this.eventHub = eventHub;
        this.apiKeyService = apiKeyService;
        this.taskExecutor = taskExecutor;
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

        // 后台异步执行状态机
        String taskId = task.getTaskId();
        taskExecutor.execute(() -> runTask(taskId));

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

    // ===================== 后台执行：模拟生成/审查，推进状态机 =====================

    private void runTask(String taskId) {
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
                        // CREATED --START--> GENERATING
                        if (!transition(task, TaskEvent.START, "开始处理", null)) return;
                    }
                    case GENERATING -> {
                        sleep(300);
                        String draft = mockGenerate(task.getGoal());
                        // GENERATING --GENERATED--> REVIEWING
                        if (!transition(task, TaskEvent.GENERATED, "初稿生成完成",
                                t -> t.setDraftContent(draft))) return;
                    }
                    case REVIEWING -> {
                        sleep(200);
                        ReviewResult review = mockReview(task.getGoal(), task.getDraftContent());
                        if (review.passed()) {
                            // REVIEWING --REVIEW_PASS--> FINALIZING
                            if (!transition(task, TaskEvent.REVIEW_PASS, "审查通过：" + review.comment(),
                                    t -> t.setLastReviewComment(review.comment()))) return;
                        } else if (task.getRetryCount() < task.getMaxRetry()) {
                            // 审查不通过：REVIEWING --REVIEW_REJECT--> RETRYING
                            if (!transition(task, TaskEvent.REVIEW_REJECT, "审查不通过：" + review.comment(),
                                    t -> t.setLastReviewComment(review.comment()))) return;
                            // 重新读一遍（此时 state=RETRYING），RETRYING --RETRY--> GENERATING，重写次数 +1
                            AiTask retryTask = taskMapper.selectByTaskId(taskId);
                            if (retryTask == null) return;
                            int nextRetry = retryTask.getRetryCount() + 1;
                            if (!transition(retryTask, TaskEvent.RETRY, "第 " + nextRetry + " 次重写",
                                    t -> t.setRetryCount(nextRetry))) return;
                        } else {
                            // 重写次数用尽：REVIEWING --FAIL--> FAILED
                            String msg = "重写 " + task.getMaxRetry() + " 次后仍未通过审查：" + review.comment();
                            if (!transition(task, TaskEvent.FAIL, "重写次数用尽，任务失败",
                                    t -> {
                                        t.setLastError(msg);
                                        t.setLastReviewComment(review.comment());
                                    })) return;
                        }
                    }
                    case FINALIZING -> {
                        // FINALIZING --FINALIZE--> COMPLETED（定稿 = 初稿）
                        if (!transition(task, TaskEvent.FINALIZE, "定稿完成",
                                t -> t.setFinalContent(t.getDraftContent()))) return;
                    }
                    default -> {
                        return;
                    }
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
        }
    }

    /** 模拟生成：没接真模型前先用固定模板 */
    private String mockGenerate(String goal) {
        return "【模拟草稿】针对任务「" + goal + "」生成的初稿："
                + "这是一段用于演示任务状态机的模拟内容。".repeat(2);
    }

    /**
     * 模拟审查（已确认的规则）：
     *   - goal 里含「驳回」→ 不通过（方便演示重试回环）
     *   - 草稿太短 → 不通过
     *   - 其它 → 通过
     */
    private ReviewResult mockReview(String goal, String draft) {
        if (goal != null && goal.contains("驳回")) {
            return new ReviewResult(false, "模拟审查不通过（任务目标含「驳回」）");
        }
        if (draft == null || draft.length() < 10) {
            return new ReviewResult(false, "内容过短");
        }
        return new ReviewResult(true, "内容符合要求");
    }

    /**
     * 卡住任务回收（定时器每 30 秒调一次）：
     *   非终态 + updated_at 早于 now(UTC) - stuckTimeoutSeconds → 置 FAILED + 写日志 + 推 SSE done
     * CREATED 状态按状态机不能直接 FAIL：先补一个 START 到 GENERATING 再 FAIL。
     */
    public int recoverStuckTasks() {
        LocalDateTime threshold = LocalDateTime.now(ZoneOffset.UTC).minusSeconds(stuckTimeoutSeconds);
        List<AiTask> stuck = taskMapper.selectStuck(threshold);
        int recovered = 0;
        for (AiTask task : stuck) {
            TaskState st = TaskState.parse(task.getState());
            if (st == null || st.isTerminal()) {
                continue;
            }
            if (!TaskStateMachine.canFire(st, TaskEvent.FAIL)) {
                if (st == TaskState.CREATED && TaskStateMachine.canFire(st, TaskEvent.START)) {
                    if (!transition(task, TaskEvent.START, "恢复扫描：开始处理", null)) {
                        continue;
                    }
                    task = taskMapper.selectByTaskId(task.getTaskId());
                    if (task == null) {
                        continue;
                    }
                    st = TaskState.parse(task.getState());
                    if (st == null || !TaskStateMachine.canFire(st, TaskEvent.FAIL)) {
                        continue;
                    }
                } else {
                    continue;
                }
            }
            String msg = "任务长时间未更新，已判定卡住并终止";
            if (transition(task, TaskEvent.FAIL, "卡住回收：" + msg, t -> t.setLastError(msg))) {
                recovered++;
            }
        }
        return recovered;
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
