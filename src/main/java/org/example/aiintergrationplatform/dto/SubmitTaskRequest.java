package org.example.aiintergrationplatform.dto;

/**
 * 提交任务的请求体（契约 03-tasks.md 2.3）：
 *   { "goal": "写一篇介绍新产品的推广文章" }
 */
public record SubmitTaskRequest(String goal) {
}
