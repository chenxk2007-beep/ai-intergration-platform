# 接口契约 · ai-intergration-platform

> 版本：v1.0（2026-12-21）· 全部 5 个契约模块已确认
> 状态：契约先行 —— 后端/前端实现以此为准

## 契约目录

| 文件 | 内容 | 状态 |
| --- | --- | --- |
| [00-common.md](./00-common.md) | 公共约定：统一响应外壳、错误码表、鉴权、时间格式 | v1.0 |
| [01-keys.md](./01-keys.md) | 密钥管理（`/api/v1/admin/keys`） | v1.0 |
| [02-logs.md](./02-logs.md) | 调用日志（`/api/v1/admin/logs`） | v1.0 |
| [03-tasks.md](./03-tasks.md) | 任务状态机（`/api/v1/tasks`） | v1.0 |
| [04-chat.md](./04-chat.md) | 调试台：对话 + SSE 流式（`/api/v1/chat`） | v1.0 |

## 页面 → 接口矩阵

| 页面 / 能力 | 接口 | 契约 |
| --- | --- | --- |
| 密钥管理页 · 查看列表 | `GET /api/v1/admin/keys` | 01-keys.md |
| 密钥管理页 · 新建 | `POST /api/v1/admin/keys` | 01-keys.md |
| 密钥管理页 · 启用/禁用 | `POST /api/v1/admin/keys/{id}/enabled` | 01-keys.md |
| 密钥管理页 · 重置用量 | `POST /api/v1/admin/keys/{id}/reset` | 01-keys.md |
| 调用日志页 · 分页查询 | `GET /api/v1/admin/logs` | 02-logs.md |
| 任务页 · 提交任务 | `POST /api/v1/tasks` | 03-tasks.md |
| 任务页 · 任务列表 | `GET /api/v1/tasks?page=&size=` | 03-tasks.md |
| 任务页 · 任务详情 | `GET /api/v1/tasks/{taskId}` | 03-tasks.md |
| 任务页 · 状态历史 | `GET /api/v1/tasks/{taskId}/history` | 03-tasks.md |
| 任务页 · 状态订阅（SSE） | `GET /api/v1/tasks/{taskId}/events` | 03-tasks.md |
| 任务页 · 取消任务 | `POST /api/v1/tasks/{taskId}/cancel` | 03-tasks.md |
| 管理员任务页 · 全部任务列表 | `GET /api/v1/admin/tasks` | 03-tasks.md |
| 管理员任务页 · 任意任务详情 | `GET /api/v1/admin/tasks/{taskId}` | 03-tasks.md |
| 管理员任务页 · 任意任务历史 | `GET /api/v1/admin/tasks/{taskId}/history` | 03-tasks.md |
| 调试台 · 普通对话 | `POST /api/v1/chat` | 04-chat.md |
| 调试台 · 流式对话（SSE） | `POST /api/v1/chat/stream` | 04-chat.md |
| 调试台 · 模型列表 | `GET /api/v1/models` | 04-chat.md |

## 角色

| 角色 | 接口范围 | 鉴权 |
| --- | --- | --- |
| 管理员 | `/api/v1/admin/**` | v1.0 暂未鉴权（⚠ 缺口，生产前必须补） |
| 业务调用方 | `/api/v1/**`（除 admin 外：chat、tasks 等） | 请求头 `X-Api-Key: <虚拟密钥>`（后续模块定义） |

## 仓库布局约定（前后端同仓库）

```
ai-intergration-platform/
├─ pom.xml, src/            ← 后端：Spring Boot + MyBatis + MySQL
├─ web/                     ← 前端：Vue3 + Vite + TS（后续新建）
└─ docs/contract/           ← 接口契约（本目录）
```

## 已确认（2026-12-21）

1. 用量条配色**反转**：可用部分 = 绿，已用部分 = 灰（绿代表“还能用”）。
2. 完整密钥只在**新建响应**里展示一次，列表始终打码（UI 约定；真脱敏需后端配合，见 01-keys 缺口）。
3. 所有接口统一带 `/v1` 版本前缀：`/api/v1/admin/keys`、后续 `/api/v1/...`。
4. 调用日志字段全要（含 `requestId` / `apiKeyId` / `fallbackUsed` / `errorMessage`）；`errorMessage` **只返回脱敏摘要**，不得暴露原始异常/上游报文/密钥等敏感信息。
5. 日志排序 `createdAt` 倒序（最新在前）；分页默认 `page=1, size=20`，上限 100；时间筛选命名 `startTime` / `endTime`；返回 `{list, total}` 即可，不回显 page/size。
6. 任务状态采用 8 个状态，终态为 COMPLETED / FAILED / CANCELLED。
7. 任务鉴权：业务接口 `/api/v1/tasks/**` 要 X-Api-Key（只能看/操作本密钥的任务，越权 → 404）；管理员查看全部走 `/api/v1/admin/tasks/**`（待补管理员鉴权）。
8. 任务状态变化用 SSE 推送（`state` / `heartbeat`（10s）/ `done` / `error`），终态推 `done` 后关闭；取消只允许 CREATED / GENERATING / RETRYING 三个状态，其他状态取消 → 409。
9. 任务列表支持 `state` 筛选；管理员任务列表另支持 `apiKeyId` 筛选；分页同日志（`page=1, size=20`，上限 100，返回 `{list, total}`）。
10. 调试台请求体接受 `model` / `temperature` / `maxTokens` 可选字段；响应保留 `requestId` / `provider` / `usage` 拆分 / `fallbackUsed` / `attemptCount`。
11. 流式 SSE 事件为 `delta`（只放 `{"text"}`）/ `done`（带统计）/ `error`（带 `alreadyEmitted`）；流开始前错误用普通 JSON（HTTP 401/402/400/429），流中错误用 `error` 事件；已吐字后不降级。
12. 新增 `GET /api/v1/models` 提供模型下拉选项（需 X-Api-Key）；停止生成写 `usage_log`（`CLIENT_ABORTED`）。

