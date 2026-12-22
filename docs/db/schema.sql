-- =============================================================
-- ai-intergration-platform 数据库结构
-- 数据库：ai_intergration（MySQL 8.x，字符集 utf8mb4）
-- 版本：v1.0（2026-12-22）· 第一张表：api_key
-- =============================================================

CREATE TABLE IF NOT EXISTS api_key
(
    id           BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    key_value    VARCHAR(64) NOT NULL COMMENT '虚拟密钥：sk- + 24 位十六进制',
    display_name VARCHAR(64) NOT NULL COMMENT '名称',
    enabled      TINYINT(1)  NOT NULL DEFAULT 1 COMMENT '是否启用：1 启用 / 0 禁用',
    quota_tokens BIGINT      NOT NULL DEFAULT 1000000 COMMENT '总额度（token）',
    used_tokens  BIGINT      NOT NULL DEFAULT 0 COMMENT '已用 token',
    created_at   DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间（UTC）',
    updated_at   DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_api_key_value (key_value)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci COMMENT = '虚拟密钥表';

-- 开发用种子数据（key_value 唯一约束，重复执行会被忽略）
INSERT IGNORE INTO api_key (key_value, display_name, quota_tokens, created_at, updated_at)
VALUES ('sk-4db5f72afd454ef8a1b2c3d4', '演示密钥', 1000000, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6));

-- =============================================================
-- 表 2：usage_log（调用日志 / 账单）
-- 一次模型调用一行：排查（requestId）+ 计费（token）+ 观测（成功/降级/耗时）
-- =============================================================

CREATE TABLE IF NOT EXISTS usage_log
(
    id                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    request_id        VARCHAR(64)  NOT NULL COMMENT '一次用户请求编号（同一次请求的重试/降级多行共用）',
    api_key_id        BIGINT       NULL COMMENT '密钥 id（关联 api_key.id）',
    provider_name     VARCHAR(32)  NULL COMMENT '服务提供方',
    model             VARCHAR(64)  NULL COMMENT '模型名',
    prompt_tokens     INT          NOT NULL DEFAULT 0 COMMENT '输入 token',
    completion_tokens INT          NOT NULL DEFAULT 0 COMMENT '输出 token',
    total_tokens      INT          NOT NULL DEFAULT 0 COMMENT '合计 token',
    latency_ms        BIGINT       NOT NULL DEFAULT 0 COMMENT '调用耗时（毫秒）',
    success           TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否成功：1 成功 / 0 失败',
    fallback_used     TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '是否发生降级',
    error_message     VARCHAR(500) NULL COMMENT '失败原因摘要（脱敏，不存原始异常/上游报文）',
    created_at        DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '调用时间（UTC）',
    PRIMARY KEY (id),
    KEY idx_usage_log_created_at (created_at),
    KEY idx_usage_log_api_key (api_key_id),
    KEY idx_usage_log_provider (provider_name),
    CONSTRAINT fk_usage_log_api_key FOREIGN KEY (api_key_id) REFERENCES api_key (id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci COMMENT = '调用日志表（一次模型调用一行）';
