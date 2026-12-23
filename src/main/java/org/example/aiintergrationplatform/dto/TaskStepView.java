package org.example.aiintergrationplatform.dto;

import org.example.aiintergrationplatform.entity.AiTaskStep;

import java.time.Instant;
import java.time.ZoneOffset;

/**
 * 步骤级状态机对外视图（ai_task_step 一行）——验收演示 / 管理员排查用。
 * 时间统一转成 UTC Instant（ISO-8601 带 Z），与其它 View 一致。
 */
public record TaskStepView(
        Long id,
        int seq,
        String stepName,
        String status,
        int attempt,
        String output,
        String error,
        Instant startedAt,
        Instant finishedAt,
        Instant updatedAt
) {

    public static TaskStepView from(AiTaskStep s) {
        return new TaskStepView(
                s.getId(),
                s.getSeq() == null ? 0 : s.getSeq(),
                s.getStepName(),
                s.getStatus(),
                s.getAttempt() == null ? 0 : s.getAttempt(),
                s.getOutput(),
                s.getError(),
                s.getStartedAt() == null ? null : s.getStartedAt().toInstant(ZoneOffset.UTC),
                s.getFinishedAt() == null ? null : s.getFinishedAt().toInstant(ZoneOffset.UTC),
                s.getUpdatedAt() == null ? null : s.getUpdatedAt().toInstant(ZoneOffset.UTC)
        );
    }
}
