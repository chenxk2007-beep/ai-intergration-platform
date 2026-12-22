package org.example.aiintergrationplatform.domain;

/**
 * 任务事件（契约 03-tasks.md 第 1 节）：状态变化的“原因”。
 */
public enum TaskEvent {
    START,          // 开始处理
    GENERATED,      // 初稿生成完成
    REVIEW_PASS,    // 审查通过
    REVIEW_REJECT,  // 审查不通过（打回重写）
    RETRY,          // 重写
    FINALIZE,       // 定稿
    FAIL,           // 失败
    CANCEL          // 取消
}
