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
