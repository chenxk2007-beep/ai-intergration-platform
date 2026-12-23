# ai-intergration-platform

一个从零开始搭建的 **AI 接入平台**（契约先行）：后端 Spring Boot + MyBatis-Plus + MySQL + Redis + RabbitMQ（+ Spring AI 适配器），前端 Vue3 + Vite + TS + Element Plus；支持 `docker compose up -d --build` 一条命令起全栈（单端口 8080 同时提供页面 + API）。

- [接口契约（docs/contract/README.md）](docs/contract/README.md) —— **v1.0**（00-common / 01-keys / 02-logs / 03-tasks / 04-chat 共 5 个模块全部已确认）
- [数据库结构（docs/db/schema.sql）](docs/db/schema.sql)

## 当前进度

- ✅ 契约：5 个模块 v1.0（17 个接口）
- ✅ 数据库：`api_key` / `usage_log` / `ai_task` / `ai_task_step` / `task_state_log` 五张表 + 种子数据
- ✅ 后端：密钥管理 4 个接口（`GET/POST /api/v1/admin/keys`、`POST /api/v1/admin/keys/{id}/enabled`、`POST /api/v1/admin/keys/{id}/reset`）+ 全局异常处理 + 参数校验
- ✅ 后端：调用日志 `GET /api/v1/admin/logs`（分页 + provider / success / apiKeyId / startTime / endTime 筛选）
- ✅ 后端：任务状态机（03-tasks）：提交 / 列表 / 详情 / 历史 / SSE 订阅 / 取消 + 管理端 3 个接口（Mock 生成与审查，maxRetry=3）
- ✅ 后端：管理接口鉴权（`X-Admin-Token` 静态 Token）
- ✅ 后端：调试台 04-chat（`/api/v1/models`、`/api/v1/chat`、`/api/v1/chat/stream` SSE、usage_log 记账、CLIENT_ABORTED）
- ✅ 后端：多厂商适配（`ChatProvider` 抽象 + Mock + OpenAI 兼容适配器；分层超时 connect < 单次 < 总预算；错误分类 retryable）
- ✅ 后端：主备降级链 + 熔断（Redis 共享：连续失败 3 次 → 熔断 30s → 半开单探测恢复）
- ✅ 后端：限流（Redis+Lua 令牌桶 20/5s）+ 配额（总额度 402）+ 每日预算硬上限（按天 Redis 计数，402 今日预算已用完）
- ✅ 后端：任务两级状态机（`ai_task_step` 步骤表）+ 断点续跑（跳过已 SUCCEEDED 步骤）+ 心跳租约（lease_until 6s / 2s 心跳 / 过期重新调度）
- ✅ 后端：简历对齐补充——MyBatis-Plus（`BaseMapper` + `LambdaQueryWrapper`）、Spring AI 适配器（type: `spring-ai`，`OpenAiChatModel` + `ChatClient`）、RabbitMQ 高可靠投递（持久化消息 + 发布确认 + 手动 ack + 死信队列，`TASK_MQ_ENABLED=true` 启用）、`@Transactional` 事务
- ✅ 前端 `web/`：Vue3 + Vite + TypeScript + Element Plus + Vue Router + Pinia + Axios（管理台：密钥 / 日志 / 任务；业务方：对话调试台 / 我的任务；两个登录页 + 路由守卫；统一请求封装 + SSE 流式）

## 技术栈

| 组件 | 版本 |
| --- | --- |
| JDK | 21 |
| Spring Boot | 4.1.4 |
| MyBatis-Plus | 3.5.19（mybatis-plus-spring-boot4-starter） |
| Spring AI | 2.1.1（spring-ai-openai / spring-ai-client-chat） |
| Redis | 7（令牌桶 / 熔断 / 每日预算） |
| RabbitMQ | 3（任务派发：高可靠投递，可选启用） |
| MySQL | 8.4 |
| Maven | 3.9+ |
| 前端 | Vue 3 + Vite 8 + TypeScript + Element Plus（Node 20+） |
| 部署 | Docker 多阶段构建（单镜像单端口 8080） + docker compose 一键全栈 |

## 目录结构

```
ai-intergration-platform/
├─ src/main/java/org/example/aiintergrationplatform/
│  ├─ common/       ApiResponse / PageResult / BizException / GlobalExceptionHandler
│  ├─ config/       AsyncConfig / WebConfig / AdminAuthInterceptor / RabbitConfig / ChatProperties
│  ├─ domain/       TaskState / TaskEvent / TaskStateMachine / 非法迁移异常
│  ├─ provider/     ChatProvider + Mock + OpenAiCompatible + SpringAiChatProvider + Registry
│  ├─ route/        RoutePlanner（降级链）/ ProviderCircuitBreaker（熔断）
│  ├─ ratelimit/    TokenBucketRateLimiter（Redis+Lua 令牌桶）/ DailyBudgetService（每日预算）
│  ├─ messaging/    TaskMessagePublisher / TaskMessageConsumer（RabbitMQ 高可靠投递）
│  ├─ controller/   AdminKey / AdminLog / Task / AdminTask / Chat Controller + SpaForwardController（单端口刷新前端路由）
│  ├─ service/      ApiKeyService / UsageLogService / TaskService / TaskEventHub / ChatService
│  ├─ mapper/       MyBatis-Plus Mapper（5 张表）
│  ├─ entity/       ApiKey / UsageLog / AiTask / AiTaskStep / TaskStateLog
│  └─ dto/          ApiKeyView / UsageLogView / TaskView / StateHistoryView / Chat DTOs
├─ src/main/resources/application.yaml
├─ docs/contract/   接口契约（5 个模块）
├─ docs/db/         schema.sql（5 张表 + 种子数据）
├─ web/             前端：Vue3 + Vite + TS + Element Plus
├─ scripts/         build.sh / start.sh
├─ Dockerfile / docker-compose.yml（全栈一键：应用 + MySQL + Redis + RabbitMQ）
├─ .env.example / start.sh / start.cmd
└─ pom.xml
```

## 快速开始

> 运行依赖：JDK 21 + Maven、Node 20+、MySQL 8（3307，库 `ai_intergration`）、Redis（6379，限流 / 熔断 / 每日预算用；连不上时 fail-open 放行）；RabbitMQ（可选，`TASK_MQ_ENABLED=true` 时用于任务派发，compose 会一起启动）。

### 方式 A：一条命令一键全栈（Docker，推荐）

> 需要先装好 Docker（Windows 装 Docker Desktop，依赖 WSL2；Linux 装 docker + docker compose 插件）。国内网络首次构建会拉取 node / maven / JRE / mysql 等镜像，耗时取决于网速；Docker Hub 直连不通时在 Docker Desktop 设置里配 `registry-mirrors` 镜像源。
> 注意：compose 会把 MySQL / Redis / RabbitMQ 映射到宿主机 3307 / 6379 / 5672 / 15672。如果本机已经单独装了 MySQL 或 Redis 正在占用这些端口（比如本地开发模式起的），先停掉它们再执行，否则会报端口被占用。

```bash
docker compose up -d --build     # 起 MySQL 8.4 + Redis 7 + RabbitMQ 3 + 应用（前端 dist 已打包进 jar 的 static/）
# 浏览器打开 http://localhost:8080 （8080 同端口同时提供页面 + API）
```

构建过程（`Dockerfile` 多阶段）：`node:22-alpine` 里 `npm ci + npm run build` 出 `web/dist` → `maven:3.9-eclipse-temurin-21`（阿里云镜像）构建 jar，并把 `web/dist` 拷进 `src/main/resources/static` → `eclipse-temurin:21-jre` 只运行 jar。`SpaForwardController` 负责把 `/admin/**`、`/play/**` 这类前端路由转发到 `index.html`，刷新页面不 404。

- 管理员登录 `/admin/login`：`admin-dev-token`
- 业务方登录 `/play/login`：种子密钥 `sk-4db5f72afd454ef8a1b2c3d4`
- 需要真实模型：复制 `.env.example` 为 `.env`，填 `LLM_API_KEY`，再 `docker compose up -d --build`
- 需要任务走 RabbitMQ：`.env` 里设 `TASK_MQ_ENABLED=true`
- 停止：`docker compose down`（加 `-v` 连数据库数据卷一起删）

### 方式 B：本地开发（中间件 Docker + 应用本机跑，热更新）

```bash
docker compose up -d mysql redis rabbitmq   # 只起中间件
mvn spring-boot:run                          # 后端 8080
cd web && npm install && npm run dev         # 前端 5173（/api 代理到 8080）
# 或者根目录一键：./start.sh（Windows 双击 start.cmd，自动起中间件 + 后端 + 前端）
# start.sh 会自动加载根目录 .env（如果有）；日志写到 backend.log / frontend.log
```

### 方式 C：使用你自己的 MySQL

> 还需要一个 Redis（默认 localhost:6379，限流 / 熔断 / 每日预算用；连不上时 fail-open 放行）。
> RabbitMQ 默认关闭（`TASK_MQ_ENABLED=false` 走线程池）；需要时启动 RabbitMQ 并设 `TASK_MQ_ENABLED=true`。

1. 建库建账号并执行建表脚本：

```sql
CREATE DATABASE ai_intergration CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER 'ai_intergration'@'localhost' IDENTIFIED BY 'ai_intergration';
GRANT ALL PRIVILEGES ON ai_intergration.* TO 'ai_intergration'@'localhost';
FLUSH PRIVILEGES;
```

```bash
mysql -u ai_intergration -p ai_intergration < docs/db/schema.sql
```

> 如果库名、账号、端口不同，用环境变量覆盖即可（见下表），不用改代码。

2. 启动项目：

```bash
mvn spring-boot:run
```

3. 验证：浏览器/Apifox 访问

```
GET http://localhost:8080/api/v1/admin/keys
Header: X-Admin-Token: admin-dev-token
```

应返回 `{"code":0,"message":"ok","data":[...]}`。

### 默认演示数据

- 种子密钥：`sk-4db5f72afd454ef8a1b2c3d4`（"演示密钥"，额度 1,000,000）

### 前端开发模式（web/）

```bash
cd web
npm install
npm run dev        # http://localhost:5173 ，/api 代理到 http://localhost:8080
```

- 管理员登录：`/admin/login`，输入 `admin-dev-token`（`X-Admin-Token`）
- 业务方登录：`/play/login`，输入一把虚拟密钥 `sk-...`（`X-Api-Key`，可在管理台"密钥管理"页新建）

## 配置项（环境变量可覆盖）

| 环境变量 | 默认值 |
| --- | --- |
| `DB_URL` | `jdbc:mysql://localhost:3307/ai_intergration?useUnicode=true&characterEncoding=utf8&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true` |
| `DB_USERNAME` | `ai_intergration` |
| `DB_PASSWORD` | `ai_intergration` |
| `ADMIN_TOKEN` | `admin-dev-token` |
| `REDIS_HOST` | `localhost` |
| `REDIS_PORT` | `6379` |
| `RATELIMIT_CAPACITY` | `20` |
| `RATELIMIT_REFILL_PER_SECOND` | `5` |
| `LLM_API_KEY` | （空；不配则不启用 deepseek 提供方） |
| `LLM_BASE_URL` | `https://api.deepseek.com/v1` |
| `DAILY_BUDGET_TOKENS` | `100000` |
| `TASK_LEASE_SECONDS` | `6` |
| `TASK_MQ_ENABLED` | `false`（true 时任务提交发 RabbitMQ 队列） |
| `SPRING_AI_PROVIDER_ENABLED` | `false`（true 且配 `LLM_API_KEY` 启用 Spring AI 提供方） |
| `DEEPSEEK_PROVIDER_ENABLED` | `true`（可设 false 单独测 Spring AI 提供方） |

## 约定

- 接口统一前缀 `/api/v1/`；管理端 `/api/v1/admin/**`；响应统一 `{code, message, data}`（见 [00-common.md](docs/contract/00-common.md)）
- 所有时间字段为 ISO-8601 UTC（带 `Z`）
- 数据库里的时间存 UTC（JDBC 连接时区设为 UTC）
