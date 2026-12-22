package org.example.aiintergrationplatform.domain;

/**
 * 非法的状态迁移：当前状态不能响应某个事件（例如给已 COMPLETED 的任务发 START）。
 * 由 GlobalExceptionHandler 翻译成 HTTP 409。
 */
public class IllegalTaskTransitionException extends RuntimeException {

    private final TaskState from;
    private final TaskEvent event;

    public IllegalTaskTransitionException(TaskState from, TaskEvent event) {
        super("非法的状态迁移：当前状态 " + from + " 不能处理事件 " + event);
        this.from = from;
        this.event = event;
    }

    public TaskState getFrom() {
        return from;
    }

    public TaskEvent getEvent() {
        return event;
    }
}
