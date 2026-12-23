-- =============================================================
-- ai-intergration-platform 数据库结构
-- 数据库：ai_intergration（MySQL 8.x，字符集 utf8mb4）
-- 版本：v1.0（2026-12-22）· 第一张表：api_key
-- =============================================================

-- MySQL 8.4 的 mysql 命令行客户端默认连接字符集是 latin1，
-- 不加这行的话用 `mysql < schema.sql`（含 Docker 首次初始化）导入时，种子数据里的中文会变成乱码。
SET NAMES utf8mb4;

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

-- =============================================================
-- 表 3：ai_task（任务表）—— 状态机的持久化
-- state 字段把“任务走到哪一步”写进数据库；重启后能续跑
-- =============================================================

CREATE TABLE IF NOT EXISTS ai_task
(
    id                  BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    task_id             VARCHAR(64)   NOT NULL COMMENT '对外任务编号 task-xxxxxxxx',
    api_key_id          BIGINT        NOT NULL COMMENT '所属密钥 id（api_key.id）',
    goal                VARCHAR(2000) NOT NULL COMMENT '任务目标',
    state               VARCHAR(32)   NOT NULL COMMENT '当前状态（8 个枚举之一）',
    retry_count         INT           NOT NULL DEFAULT 0 COMMENT '已重写次数',
    max_retry           INT           NOT NULL DEFAULT 3 COMMENT '最多重写次数（不超过 3）',
    draft_content       TEXT          NULL COMMENT '初稿内容',
    final_content       TEXT          NULL COMMENT '定稿内容',
    last_error          VARCHAR(500)  NULL COMMENT '最近一次错误摘要（脱敏）',
    last_review_comment VARCHAR(500)  NULL COMMENT '最近一次审查意见',
    created_at          DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间（UTC）',
    updated_at          DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '最近更新时间（UTC）',
    lease_until         DATETIME(6)   NULL COMMENT '租约到期时间（UTC）：worker 心跳续租，过期视为僵尸任务',
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_task_task_id (task_id),
    KEY idx_ai_task_state (state),
    KEY idx_ai_task_api_key (api_key_id),
    CONSTRAINT fk_ai_task_api_key FOREIGN KEY (api_key_id) REFERENCES api_key (id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci COMMENT = '多步任务表';

-- =============================================================
-- 表 4：task_state_log（状态流转日志）—— 任务的“行车记录仪”
-- 只追加、不修改；每次状态变化都记一行
-- =============================================================

CREATE TABLE IF NOT EXISTS task_state_log
(
    id         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    task_id    VARCHAR(64)  NOT NULL COMMENT '任务编号',
    from_state VARCHAR(32)  NULL COMMENT '从哪个状态来（第一条为 NULL）',
    to_state   VARCHAR(32)  NOT NULL COMMENT '到哪个状态去',
    event      VARCHAR(32)  NOT NULL COMMENT '触发事件（CREATE/START/GENERATED/...）',
    detail     VARCHAR(500) NULL COMMENT '说明',
    created_at DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '时间（UTC）',
    PRIMARY KEY (id),
    KEY idx_task_state_log_task (task_id, id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci COMMENT = '任务状态流转日志表';

-- =============================================================
-- 表 5：ai_task_step（任务步骤表）—— 两级状态机的“步骤级”
-- 每步状态 + 文本产物实时落库 → 断点续跑（已 SUCCEEDED 的步骤跳过）
-- =============================================================

CREATE TABLE IF NOT EXISTS ai_task_step
(
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    task_id     VARCHAR(64)  NOT NULL COMMENT '任务编号',
    seq         INT          NOT NULL COMMENT '步骤顺序（1,2,3...）',
    step_name   VARCHAR(32)  NOT NULL COMMENT '步骤名（generate / review / finalize）',
    status      VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT '状态：PENDING / RUNNING / SUCCEEDED / FAILED',
    attempt     INT          NOT NULL DEFAULT 0 COMMENT '本步骤已执行次数',
    output      TEXT         NULL COMMENT '步骤产物（落库，续跑时直接读）',
    error       VARCHAR(500) NULL COMMENT '失败原因摘要',
    started_at  DATETIME(6)  NULL COMMENT '本次开始时间（UTC）',
    finished_at DATETIME(6)  NULL COMMENT '本次完成时间（UTC）',
    updated_at  DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_task_step (task_id, step_name),
    KEY idx_task_step_task (task_id, seq)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci COMMENT = '任务步骤表（步骤级状态机）';
