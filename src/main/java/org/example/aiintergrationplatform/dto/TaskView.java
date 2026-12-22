package org.example.aiintergrationplatform.dto;

import org.example.aiintergrationplatform.domain.TaskState;
import org.example.aiintergrationplatform.entity.AiTask;

import java.time.Instant;
import java.time.ZoneOffset;

/**
 * 任务对外视图（契约 03-tasks.md 2.1 TaskView）。
 */
public record TaskView(
        String taskId,
        Long apiKeyId,
        String goal,
        String state,
        String stateLabel,
        boolean finished,
        int retryCount,
        int maxRetry,
        String draftContent,
        String finalContent,
        String lastError,
        String lastReviewComment,
        Instant createdAt,
        Instant updatedAt
) {

    public static TaskView from(AiTask task) {
        TaskState st = TaskState.parse(task.getState());
        return new TaskView(
                task.getTaskId(),
                task.getApiKeyId(),
                task.getGoal(),
                task.getState(),
                st == null ? task.getState() : st.label(),
                st != null && st.isTerminal(),
                task.getRetryCount() == null ? 0 : task.getRetryCount(),
                task.getMaxRetry() == null ? 0 : task.getMaxRetry(),
                task.getDraftContent(),
                task.getFinalContent(),
                task.getLastError(),
                task.getLastReviewComment(),
                task.getCreatedAt() == null ? null : task.getCreatedAt().toInstant(ZoneOffset.UTC),
                task.getUpdatedAt() == null ? null : task.getUpdatedAt().toInstant(ZoneOffset.UTC)
        );
    }
}
