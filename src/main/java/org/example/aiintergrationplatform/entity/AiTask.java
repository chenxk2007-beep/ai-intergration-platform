package org.example.aiintergrationplatform.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 数据库表 ai_task 对应的实体。
 */
@Data
@TableName("ai_task")
public class AiTask {

    private Long id;

    /** 对外任务编号：task-xxxxxxxxxxxxxxxx */
    private String taskId;

    /** 所属密钥 id */
    private Long apiKeyId;

    /** 任务目标 */
    private String goal;

    /** 当前状态（TaskState 的名字） */
    private String state;

    /** 已重写次数 */
    private Integer retryCount;

    /** 最多重写次数（默认 3，上限 3） */
    private Integer maxRetry;

    /** 初稿 */
    private String draftContent;

    /** 定稿 */
    private String finalContent;

    /** 最近一次错误摘要（脱敏） */
    private String lastError;

    /** 最近一次审查意见 */
    private String lastReviewComment;

    /** 创建时间（UTC） */
    private LocalDateTime createdAt;

    /** 最近更新时间（UTC） */
    private LocalDateTime updatedAt;

    /** 租约到期时间（UTC）：worker 心跳续租，过期视为僵尸任务 */
    private LocalDateTime leaseUntil;
}
