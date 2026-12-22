package org.example.aiintergrationplatform.domain;

import java.util.EnumMap;
import java.util.Map;

/**
 * 任务状态机：一张迁移表（from + event -> to）。
 *
 * 非法迁移（表里没有的组合）直接抛 IllegalTaskTransitionException（HTTP 409）。
 */
public final class TaskStateMachine {

    private static final Map<TaskState, Map<TaskEvent, TaskState>> TRANSITIONS =
            new EnumMap<>(TaskState.class);

    static {
        Map<TaskEvent, TaskState> created = new EnumMap<>(TaskEvent.class);
        created.put(TaskEvent.START, TaskState.GENERATING);
        created.put(TaskEvent.CANCEL, TaskState.CANCELLED);
        TRANSITIONS.put(TaskState.CREATED, created);

        Map<TaskEvent, TaskState> generating = new EnumMap<>(TaskEvent.class);
        generating.put(TaskEvent.GENERATED, TaskState.REVIEWING);
        generating.put(TaskEvent.FAIL, TaskState.FAILED);
        generating.put(TaskEvent.CANCEL, TaskState.CANCELLED);
        TRANSITIONS.put(TaskState.GENERATING, generating);

        Map<TaskEvent, TaskState> reviewing = new EnumMap<>(TaskEvent.class);
        reviewing.put(TaskEvent.REVIEW_PASS, TaskState.FINALIZING);
        reviewing.put(TaskEvent.REVIEW_REJECT, TaskState.RETRYING);
        reviewing.put(TaskEvent.FAIL, TaskState.FAILED);
        // REVIEWING 不可取消
        TRANSITIONS.put(TaskState.REVIEWING, reviewing);

        Map<TaskEvent, TaskState> retrying = new EnumMap<>(TaskEvent.class);
        retrying.put(TaskEvent.RETRY, TaskState.GENERATING);
        retrying.put(TaskEvent.FAIL, TaskState.FAILED);
        retrying.put(TaskEvent.CANCEL, TaskState.CANCELLED);
        TRANSITIONS.put(TaskState.RETRYING, retrying);

        Map<TaskEvent, TaskState> finalizing = new EnumMap<>(TaskEvent.class);
        finalizing.put(TaskEvent.FINALIZE, TaskState.COMPLETED);
        finalizing.put(TaskEvent.FAIL, TaskState.FAILED);
        // FINALIZING 不可取消
        TRANSITIONS.put(TaskState.FINALIZING, finalizing);

        // COMPLETED / FAILED / CANCELLED 没有出边（终态不可逆）
    }

    private TaskStateMachine() {
    }

    /**
     * 查迁移表：from 状态遇到 event 应该变成什么状态。
     * 查不到（非法迁移）→ 抛 IllegalTaskTransitionException。
     */
    public static TaskState next(TaskState from, TaskEvent event) {
        TaskState to = TRANSITIONS.getOrDefault(from, Map.of()).get(event);
        if (to == null) {
            throw new IllegalTaskTransitionException(from, event);
        }
        return to;
    }

    public static boolean canFire(TaskState from, TaskEvent event) {
        return TRANSITIONS.getOrDefault(from, Map.of()).containsKey(event);
    }
}
