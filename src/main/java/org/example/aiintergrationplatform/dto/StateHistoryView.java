package org.example.aiintergrationplatform.dto;

import org.example.aiintergrationplatform.entity.TaskStateLog;

import java.time.Instant;
import java.time.ZoneOffset;

/**
 * 一条状态变迁记录（契约 03-tasks.md 2.2 StateHistoryView）。
 */
public record StateHistoryView(
        Long id,
        String fromState,
        String toState,
        String event,
        String detail,
        Instant createdAt
) {

    public static StateHistoryView from(TaskStateLog log) {
        return new StateHistoryView(
                log.getId(),
                log.getFromState(),
                log.getToState(),
                log.getEvent(),
                log.getDetail(),
                log.getCreatedAt() == null ? null : log.getCreatedAt().toInstant(ZoneOffset.UTC)
        );
    }
}
