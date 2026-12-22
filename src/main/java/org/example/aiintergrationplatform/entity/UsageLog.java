package org.example.aiintergrationplatform.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 数据库表 usage_log 对应的实体（一行 = 一次模型调用）。
 */
@Data
@TableName("usage_log")
public class UsageLog {

    /** 主键 */
    private Long id;

    /** 一次用户请求的编号（同一次请求的重试/降级多行共用） */
    private String requestId;

    /** 密钥 id（api_key.id） */
    private Long apiKeyId;

    /** 服务提供方 */
    private String providerName;

    /** 模型名 */
    private String model;

    /** 输入 token */
    private Integer promptTokens;

    /** 输出 token */
    private Integer completionTokens;

    /** 合计 token */
    private Integer totalTokens;

    /** 调用耗时（毫秒） */
    private Long latencyMs;

    /** 是否成功 */
    private Boolean success;

    /** 是否发生降级 */
    private Boolean fallbackUsed;

    /** 失败原因摘要（脱敏） */
    private String errorMessage;

    /** 调用时间（库里存 UTC） */
    private LocalDateTime createdAt;
}
