package org.example.aiintergrationplatform.domain;

/**
 * 任务状态（契约 03-tasks.md 第 1 节）：8 个状态，其中 3 个终态。
 */
public enum TaskState {

    CREATED("已创建"),
    GENERATING("生成中"),
    REVIEWING("审查中"),
    RETRYING("待重写"),
    FINALIZING("定稿中"),
    COMPLETED("已完成"),
    FAILED("已失败"),
    CANCELLED("已取消");

    private final String label;

    TaskState(String label) {
        this.label = label;
    }

    /** 中文名（TaskView.stateLabel） */
    public String label() {
        return label;
    }

    /** 是否终态（终态之后不能再去任何状态） */
    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED || this == CANCELLED;
    }

    /** 把字符串解析成枚举；不认识的值返回 null（避免抛异常） */
    public static TaskState parse(String value) {
        if (value == null) {
            return null;
        }
        try {
            return TaskState.valueOf(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
